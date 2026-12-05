"""Ranking metrics (decision 0023).

Each scored lost report has exactly one true match, so a method's result for it is one number:
the 1-based rank of the true match in the method's list, or None if the method left it out
(filtered it away, or ranked it beyond what it returned).
"""

from __future__ import annotations

from collections.abc import Sequence

Rank = int | None


def recall_at_k(ranks: Sequence[Rank], k: int) -> float:
    """Share of lost reports whose true match is in the top k. With one true match each, this is
    also "hit rate at k": did the owner see their item without scrolling past k suggestions?"""
    if not ranks:
        return 0.0
    return sum(r is not None and r <= k for r in ranks) / len(ranks)


def mrr(ranks: Sequence[Rank]) -> float:
    """Mean reciprocal rank: 1 for first place, 1/2 for second, ..., 0 if missing. Rewards putting
    the true match at the very top, where recall@k only asks whether it's somewhere in the top k."""
    if not ranks:
        return 0.0
    return sum(1 / r for r in ranks if r is not None) / len(ranks)


def rank_of(target: str, ranking: Sequence[str]) -> Rank:
    try:
        return list(ranking).index(target) + 1
    except ValueError:
        return None
