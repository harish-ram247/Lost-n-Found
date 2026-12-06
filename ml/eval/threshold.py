"""Chooses the alert cut-off for the hybrid score on the dev split (plan.md Phase 4, step 6; decision 0029).

    python -m eval.threshold                       # dev split: where the cut-off was chosen
    python -m eval.threshold --split test --final  # the held-back split: once, to confirm it

Suggestions in the app ([0028]) are shown whatever their score. A push notification is
different: it interrupts someone, so it should usually be right. The server will alert the owner
about a found item when the pair's hybrid score reaches the cut-off. For each cut-off:

- precision: of all the alerts that would be sent, the share pointing at the true item;
- recall: of the true pairs, the share that would get an alert;
- false alerts to owners whose item was never found (the N.. entries), which are always wrong.

Every pair the time rule allows is counted, not only each owner's top suggestion: as found items
arrive one by one, the server can't know a better one will come later. A daily cap per lost
report (step 7) only lowers the number of wrong alerts further.

The plan aims for about 70% precision. The script reports the lowest cut-off that reaches it
(a lower cut-off means more owners hear about their item); the one in use sits a step above,
for a margin on a small synthetic set (decision 0029).
"""

from __future__ import annotations

import argparse
import sys
from dataclasses import dataclass

import numpy as np

from eval import dataset
from eval.embed import MODELS, fastembed_model
from eval.hybrid import CHOSEN, Features, Weights, features, score
from eval.tune import crowded

TARGET_PRECISION = 0.70

# Chosen on the dev split (decision 0029): 0.80 just reaches 70% precision; 0.85 gives 0.87 and
# still alerts for 88% of true pairs. The backend has the same value in application.yml
# (app.matching.alert-threshold): change both together.
ALERT_THRESHOLD = 0.85


@dataclass(frozen=True)
class Point:
    threshold: float
    alerts: int
    correct: int
    pairs: int
    never_found_alerted: int  # never-found owners who'd get at least one (wrong) alert
    owners_with_wrong_alert: int  # owners, of any kind, who'd get at least one wrong alert

    @property
    def precision(self) -> float:
        return self.correct / self.alerts if self.alerts else 1.0

    @property
    def recall(self) -> float:
        return self.correct / self.pairs if self.pairs else 0.0


def curve(fs: list[Features], w: Weights, thresholds: np.ndarray) -> list[Point]:
    scored = [(f, score(f, w)) for f in fs]
    pairs = sum(f.match is not None for f in fs)
    points = []
    for t in thresholds:
        alerts = correct = never = wrong_owners = 0
        for f, s in scored:
            hit = s >= t
            n_true = sum(1 for i, h in enumerate(hit) if h and f.ids[i] == f.match)
            n_wrong = int(hit.sum()) - n_true
            alerts += int(hit.sum())
            correct += n_true
            never += f.match is None and n_wrong > 0
            wrong_owners += n_wrong > 0
        points.append(Point(round(float(t), 3), alerts, correct, pairs, never, wrong_owners))
    return points


def choose(points: list[Point], target: float = TARGET_PRECISION) -> Point | None:
    """The lowest cut-off whose precision reaches [target], and stays there for every higher one."""
    ok = None
    for p in sorted(points, key=lambda p: -p.threshold):
        if p.precision < target:
            break
        ok = p
    return ok


def table(points: list[Point]) -> str:
    lines = ["| Cut-off | Alerts | Right | Precision | Recall | Never-found alerted | Owners with a wrong alert |",
             "| :--- | :--- | :--- | :--- | :--- | :--- | :--- |"]
    for p in points:
        lines.append(f"| {p.threshold:.2f} | {p.alerts} | {p.correct} | {p.precision:.2f} | {p.recall:.2f}"
                     f" | {p.never_found_alerted} | {p.owners_with_wrong_alert} |")
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--split", choices=sorted(dataset.SPLITS), default="dev")
    parser.add_argument("--final", action="store_true", help="required to score the held-back test split")
    args = parser.parse_args(argv)
    if args.split == "test" and not args.final:
        print("The test split is held back for the final score. Add --final once tuning is finished.", file=sys.stderr)
        return 2

    s = dataset.load()
    embed = fastembed_model(MODELS["minilm"])
    queries = [q for q in s.lost if q.split == args.split]  # pairs and never-found owners
    thresholds = np.round(np.arange(0.70, 1.16, 0.05), 2)

    fs = features(s, queries, embed)
    points = curve(fs, CHOSEN, thresholds)
    print(f"{args.split.capitalize()} split: {sum(q.match is not None for q in queries)} pairs and "
          f"{sum(q.match is None for q in queries)} never-found owners, against {len(s.found)} found items.\n")
    print(table(points))
    if args.split == "dev":
        best = choose(points)
        print(f"\nLowest cut-off with precision >= {TARGET_PRECISION:.0%}: "
              f"{best.threshold if best else 'none'}. In use: {ALERT_THRESHOLD}.")
    else:
        # Chosen on dev (decision 0029); here it is only measured, never chosen again.
        [at] = [p for p in points if np.isclose(p.threshold, ALERT_THRESHOLD)]
        print(f"\nAt the cut-off in use ({ALERT_THRESHOLD}): {at.alerts} alerts, {at.correct} right "
              f"(precision {at.precision:.2f}), recall {at.recall:.2f}.")

    worst = curve(features(crowded(s, embed), queries, embed), CHOSEN, thresholds)
    print("\nWorst case (each distractor moved next to its look-alike):\n")
    print(table(worst))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
