"""Embedding methods against a real PostgreSQL with pgvector (decision 0025).

The model test downloads all-MiniLM-L6-v2 (about 90 MB) the first time; CI caches it.
"""

from datetime import datetime, timedelta, timezone

import numpy as np

from eval import embed
from eval.dataset import LostReport, MatchingSet, Place, Report
from tests.eval_db import requires_eval_db

pytestmark = requires_eval_db

T0 = datetime(2026, 11, 3, 10, 0, tzinfo=timezone.utc)
PLACES = {"library": Place("library", "Main library", "central")}


def _found(id, title, hours=1):
    return Report(id, title, "", "OTHER", "library", T0 + timedelta(hours=hours), True)


def _lost(title):
    return LostReport("Q-L", title, "", "OTHER", "library", T0, True, match=None, split="dev", difficulty="easy")


def _rank(make_embed, found, lost):
    with embed.embedding_method(make_embed)(MatchingSet(PLACES, found, [])) as rank:
        return rank(lost)


def test_found_items_are_ranked_by_cosine_distance_and_old_ones_dropped():
    # Hand-made 2-d vectors: the direction is all that counts, not the length.
    vectors = {
        "north. ": [0.0, 1.0],
        "north-east. ": [1.0, 1.0],
        "east. ": [5.0, 0.0],
        "north, but old. ": [0.0, 1.0],
    }
    fake = lambda: lambda texts: [np.array(vectors[t], dtype=np.float32) for t in texts]
    found = [_found("F1", "east"), _found("F2", "north-east"), _found("F3", "north"),
             _found("F4", "north, but old", hours=-5)]  # found 5 h before the loss: past the slack
    assert _rank(fake, found, _lost("north")) == ["F3", "F2", "F1"]


def test_a_real_model_puts_meaning_before_shared_words():
    found = [_found("F1", "Phone"), _found("F2", "Black umbrella"), _found("F3", "Tiffin box")]
    model = lambda: embed.fastembed_model(embed.MODELS["minilm"])
    assert _rank(model, found, _lost("Lost my iPhone"))[0] == "F1"
    assert _rank(model, found, _lost("Lunch box"))[0] == "F3"
