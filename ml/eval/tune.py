"""Chooses the hybrid score's weights on the dev split (decision 0027).

    python -m eval.tune                    # the model in use
    python -m eval.tune --model jina_small # another model from eval.embed.MODELS

Tries every combination on a small grid and ranks them by MRR. With 68 dev queries, many
combinations score almost the same, and the very best one partly fits these particular pairs.
So it also runs a 2-fold check: tune on half the dev queries, score on the other half, and
the other way round. If the held-out score is much lower than the in-sample one, the grid is
fitting noise.

Only the dev split is used. The test split stays untouched until the final score.
"""

from __future__ import annotations

import argparse
import dataclasses
import itertools
from datetime import timedelta

import numpy as np

from eval import dataset
from eval.embed import MODELS, Embed, fastembed_model, text_of
from eval.hybrid import CHOSEN, Features, Weights, features, rank_of_match
from eval.metrics import mrr, recall_at_k

GRID = {
    "category": (0.0, 0.05, 0.1, 0.2),
    "place": (0.0, 0.05, 0.1, 0.2),
    "time": (0.0, 0.1, 0.2, 0.3),
    "tau_hours": (6.0, 24.0, 72.0),
}


def all_weights() -> list[Weights]:
    return [Weights(*combo) for combo in itertools.product(*GRID.values())]


def evaluate(fs: list[Features], w: Weights) -> tuple[float, float]:
    ranks = [rank_of_match(f, w) for f in fs]
    return mrr(ranks), recall_at_k(ranks, 1)


def best(fs: list[Features], grid: list[Weights]) -> Weights:
    # Ties go to the smaller weights: the simplest combination that does as well.
    return max(grid, key=lambda w: (round(evaluate(fs, w)[0], 6), -(w.category + w.place + w.time)))


def crowded(s: dataset.MatchingSet, embed: Embed) -> dataset.MatchingSet:
    """A worst case for place and time: every distractor (found item nobody lost, ids D..) is
    moved to the place of the true match it most resembles, 30 minutes after it was found.
    In the set as written, distractors were posted a day or more away from their look-alike,
    so time alone tells them apart; on a busy campus a look-alike can turn up the same hour."""
    found = s.found
    targets = [f for f in found if not f.id.startswith("D")]
    tv = np.array(embed([text_of(f) for f in targets]))
    tv /= np.linalg.norm(tv, axis=1, keepdims=True)
    moved = []
    for f in found:
        if f.id.startswith("D"):
            v = np.array(embed([text_of(f)])[0])
            twin = targets[int(np.argmax(tv @ (v / np.linalg.norm(v))))]
            f = dataclasses.replace(f, place=twin.place, time=twin.time + timedelta(minutes=30))
        moved.append(f)
    return dataclasses.replace(s, found=moved)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--model", choices=sorted(MODELS), default="minilm")
    args = parser.parse_args(argv)

    s = dataset.load()
    embed = fastembed_model(MODELS[args.model])
    fs = features(s, s.queries("dev"), embed)
    grid = all_weights()
    print(f"Model: {MODELS[args.model]}.")
    results = sorted(((evaluate(fs, w), w) for w in grid), key=lambda r: -r[0][0])

    print(f"{len(grid)} combinations on {len(fs)} dev queries. Text only (all weights 0):"
          f" MRR {evaluate(fs, Weights(0, 0, 0, 24))[0]:.3f}\n")
    print("| MRR | R@1 | category | place | time | tau (h) |\n| :--- | :--- | :--- | :--- | :--- | :--- |")
    for (m, r1), w in results[:10]:
        print(f"| {m:.3f} | {r1:.2f} | {w.category} | {w.place} | {w.time} | {w.tau_hours:g} |")
    print(f"\nBest: {best(fs, grid)}.  In use (hybrid.CHOSEN): {CHOSEN}, MRR {evaluate(fs, CHOSEN)[0]:.3f}")

    # 2-fold check, split by position so it's the same every run.
    halves = [fs[0::2], fs[1::2]]
    print("\n2-fold check (tune on one half, score the other):")
    for i, (train, held) in enumerate([(halves[0], halves[1]), (halves[1], halves[0])], 1):
        w = best(train, grid)
        print(f"  fold {i}: tuned {evaluate(train, w)[0]:.3f} -> held-out {evaluate(held, w)[0]:.3f}"
              f" (text only {evaluate(held, Weights(0, 0, 0, 24))[0]:.3f}), {w}")

    # Worst case: look-alikes at the same place and hour as the true match.
    worst = features(crowded(s, embed), s.queries("dev"), embed)
    text_only = Weights(0, 0, 0, 24)
    print(f"\nWorst case (each distractor moved next to its look-alike): text only MRR"
          f" {evaluate(worst, text_only)[0]:.3f}, weights in use {evaluate(worst, CHOSEN)[0]:.3f},"
          f" best weights for this model {evaluate(worst, best(fs, grid))[0]:.3f}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
