"""Matching methods to compare. Each takes one lost report and every found item, and returns
found item ids, best first. It may leave items out (a hard filter), which counts as a miss.

The two here are reference points, not candidates: any real method must beat both.
- `random`: the floor. What a score means when a method knows nothing.
- `category_time`: the rules alone (0006's "hard rules first"): same category, found after lost,
  then closest in time. What text matching has to add to.
"""

from __future__ import annotations

import random as _random
from collections.abc import Callable, Sequence

from eval.dataset import TIME_SLACK, LostReport, Report

Method = Callable[[LostReport, Sequence[Report]], list[str]]


def random_order(lost: LostReport, found: Sequence[Report]) -> list[str]:
    # Seeded per query, so the "random" score is the same on every run and machine.
    ids = sorted(f.id for f in found)
    _random.Random(lost.id).shuffle(ids)
    return ids


def category_time(lost: LostReport, found: Sequence[Report]) -> list[str]:
    candidates = [f for f in found if f.category == lost.category and f.time >= lost.time - TIME_SLACK]
    return [f.id for f in sorted(candidates, key=lambda f: (abs(f.time - lost.time), f.id))]


METHODS: dict[str, Method] = {
    "random": random_order,
    "category_time": category_time,
}
