import pytest

from eval.metrics import mrr, rank_of, recall_at_k


def test_recall_counts_matches_within_k():
    ranks = [1, 3, 6, None]
    assert recall_at_k(ranks, 1) == 0.25
    assert recall_at_k(ranks, 5) == 0.5
    assert recall_at_k(ranks, 10) == 0.75


def test_mrr_rewards_the_top_and_counts_misses_as_zero():
    assert mrr([1, 2, 4, None]) == pytest.approx((1 + 0.5 + 0.25 + 0) / 4)


def test_empty_input_scores_zero():
    assert recall_at_k([], 5) == 0.0
    assert mrr([]) == 0.0


def test_rank_is_one_based_and_missing_is_none():
    assert rank_of("b", ["a", "b", "c"]) == 2
    assert rank_of("z", ["a", "b"]) is None
