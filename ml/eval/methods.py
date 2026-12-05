"""Matching methods to compare (decision 0023).

A method is set up once with the whole set, the way the feed already holds every found item,
and then answers one lost report at a time: found item ids, best first. It may leave items out
(a hard filter), which counts as a miss. Set-up isn't timed; each answer is.

    with category_time(matching_set) as rank:
        ids = rank(lost_report)

The two here are reference points, not candidates: any real method must beat both.
- `random`: the floor. What a score means when a method knows nothing.
- `category_time`: the rules alone (0006's "hard rules first"): same category, found after lost,
  then closest in time. What text matching has to add to.
The full-text methods are in `fts.py`; `run.METHODS` lists every method by name.
"""

from __future__ import annotations

import random as _random
from collections.abc import Callable, Iterator
from contextlib import AbstractContextManager, contextmanager

from eval.dataset import TIME_SLACK, LostReport, MatchingSet

Rank = Callable[[LostReport], list[str]]
Method = Callable[[MatchingSet], AbstractContextManager[Rank]]


@contextmanager
def random_order(s: MatchingSet) -> Iterator[Rank]:
    ids = sorted(f.id for f in s.found)

    def rank(lost: LostReport) -> list[str]:
        # Seeded per query, so the "random" score is the same on every run and machine.
        shuffled = list(ids)
        _random.Random(lost.id).shuffle(shuffled)
        return shuffled

    yield rank


@contextmanager
def category_time(s: MatchingSet) -> Iterator[Rank]:
    def rank(lost: LostReport) -> list[str]:
        candidates = [f for f in s.found if f.category == lost.category and f.time >= lost.time - TIME_SLACK]
        return [f.id for f in sorted(candidates, key=lambda f: (abs(f.time - lost.time), f.id))]

    yield rank

