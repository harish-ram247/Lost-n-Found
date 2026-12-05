"""The hybrid score (decision 0027): the formula, the tuner, and the SQL agreeing with Python."""

from datetime import datetime, timedelta, timezone

import numpy as np

from eval import dataset, run, tune
from eval.dataset import LostReport, MatchingSet, Place, Report
from eval.embed import MODELS, fastembed_model
from eval.hybrid import CHOSEN, Weights, features, hybrid_method, rank_of_match, score
from tests.eval_db import requires_eval_db

T0 = datetime(2026, 11, 3, 10, 0, tzinfo=timezone.utc)
PLACES = {
    "library": Place("library", "Main library", "central"),
    "reading-hall": Place("reading-hall", "Reading hall", "central"),
    "canteen": Place("canteen", "Main canteen", "food-court"),
}


def _found(id, place="library", hours=1.0, category="WALLET"):
    return Report(id, "Black wallet", "", category, place, T0 + timedelta(hours=hours), True)


LOST = LostReport("Q-L", "Black wallet", "", "WALLET", "library", T0, True, match="F1", split="dev", difficulty="hard")
same_text = lambda texts: [np.array([1.0, 0.0]) for _ in texts]  # every report reads alike


def _features(found):
    return features(MatchingSet(PLACES, found, [LOST]), [LOST], same_text)[0]


def test_with_identical_text_place_then_time_decide():
    f = _features([_found("F1", "library", 1), _found("F2", "reading-hall", 1), _found("F3", "canteen", 1)])
    w = Weights(category=0, place=0.1, time=0, tau_hours=24)
    assert np.allclose(score(f, w), [1.1, 1.05, 1.0])  # same place, same building, elsewhere

    f = _features([_found("F0", hours=30), _found("F1", hours=1)])
    assert rank_of_match(f, Weights(0, 0, 0.2, 24)) == 1  # posted an hour after: closer in time wins
    assert rank_of_match(f, Weights(0, 0, 0, 24)) == 2  # no time bonus: a tie, and F0 sorts first


def test_found_long_before_the_loss_is_never_a_candidate():
    f = _features([_found("F1", hours=1), _found("F2", hours=-5)])
    assert f.ids == ["F1"]


def test_the_tuner_prefers_smaller_weights_when_scores_tie():
    f = _features([_found("F1", hours=1), _found("F2", place="canteen", hours=40)])
    grid = [Weights(0.2, 0.2, 0.3, 24), Weights(0, 0.05, 0, 24)]
    assert tune.best([f], grid) == Weights(0, 0.05, 0, 24)


def test_the_worst_case_moves_every_distractor_next_to_a_true_match():
    s = dataset.load()
    worst = tune.crowded(s, fastembed_model(MODELS["minilm"]))
    real = {f.id: f for f in s.found if not f.id.startswith("D")}
    for d in (f for f in worst.found if f.id.startswith("D")):
        twins = [f for f in real.values() if f.place == d.place and d.time - f.time == timedelta(minutes=30)]
        assert twins, d.id


@requires_eval_db
def test_the_sql_query_ranks_exactly_like_the_python_score():
    s = dataset.load()
    queries = s.queries("dev")
    fs = features(s, queries, fastembed_model(MODELS["minilm"]))
    python_mrr = sum(1 / r for r in (rank_of_match(f, CHOSEN) for f in fs) if r) / len(fs)
    sql = run.evaluate("hybrid", hybrid_method(CHOSEN), s, "dev")
    assert abs(sql.mrr - python_mrr) < 1e-9
