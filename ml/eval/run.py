"""Scores matching methods on the test set and prints a results table (decision 0023).

    python -m eval.run                       # every method, dev split
    python -m eval.run -m category_time      # one method
    python -m eval.run --split test --final  # the held-back split: only once tuning is finished

The test split is held back: looking at its scores while still choosing or tuning a method lets
the choice fit those particular pairs, and the final number would overstate real accuracy.
"""

from __future__ import annotations

import argparse
import sys
import time
from dataclasses import dataclass

from eval import dataset
from eval.methods import METHODS, Method
from eval.metrics import mrr, rank_of, recall_at_k

KS = (1, 3, 5, 10)


@dataclass(frozen=True)
class Result:
    method: str
    split: str
    queries: int
    recall: dict[int, float]
    mrr: float
    hard_recall_at_5: float
    ms_per_query: float


def evaluate(name: str, method: Method, s: dataset.MatchingSet, split: str) -> Result:
    queries = s.queries(split)
    ranks, hard_ranks = [], []
    start = time.perf_counter()
    for q in queries:
        r = rank_of(q.match, method(q, s.found))
        ranks.append(r)
        if q.difficulty == "hard":
            hard_ranks.append(r)
    elapsed = time.perf_counter() - start
    return Result(
        method=name,
        split=split,
        queries=len(queries),
        recall={k: recall_at_k(ranks, k) for k in KS},
        mrr=mrr(ranks),
        hard_recall_at_5=recall_at_k(hard_ranks, 5),
        ms_per_query=1000 * elapsed / max(len(queries), 1),
    )


def table(results: list[Result]) -> str:
    head = ["Method", "Split", "Queries", *(f"R@{k}" for k in KS), "MRR", "Hard R@5", "ms/query"]
    rows = [
        [r.method, r.split, str(r.queries), *(f"{r.recall[k]:.2f}" for k in KS),
         f"{r.mrr:.3f}", f"{r.hard_recall_at_5:.2f}", f"{r.ms_per_query:.2f}"]
        for r in results
    ]
    lines = ["| " + " | ".join(head) + " |", "|" + "|".join(" :--- " for _ in head) + "|"]
    lines += ["| " + " | ".join(row) + " |" for row in rows]
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("-m", "--method", action="append", choices=sorted(METHODS), help="default: all")
    parser.add_argument("--split", choices=sorted(dataset.SPLITS), default="dev")
    parser.add_argument("--final", action="store_true", help="required to score the held-back test split")
    args = parser.parse_args(argv)

    if args.split == "test" and not args.final:
        print("The test split is held back for the final score. Add --final once tuning is finished.", file=sys.stderr)
        return 2

    s = dataset.load()
    counts = dataset.summary(s)
    print(
        f"Set: {counts['pairs']} pairs ({counts['pairs_dev']} dev, {counts['pairs_test']} test, "
        f"{counts['pairs_hard']} hard), {counts['found']} found items, "
        f"{counts['lost_never_found']} lost never found; {counts['synthetic']} synthetic, {counts['real']} real reports.\n"
    )
    names = args.method or list(METHODS)
    print(table([evaluate(n, METHODS[n], s, args.split) for n in names]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
