"""The full-text methods against a real PostgreSQL (decision 0024).

Locally these skip when the eval database isn't running
(`docker compose --profile eval up -d eval-db`). In CI they must run: a skipped test there would
hide a broken baseline, so a missing database fails instead.
"""

import os
from datetime import datetime, timedelta, timezone

import psycopg
import pytest

from eval import dataset, fts, run
from eval.dataset import LostReport, MatchingSet, Place, Report
from eval.methods import category_time


def _database_up() -> bool:
    try:
        psycopg.connect(fts.database_url(), connect_timeout=2).close()
        return True
    except psycopg.OperationalError:
        if os.environ.get("CI"):
            raise
        return False


pytestmark = pytest.mark.skipif(not _database_up(), reason="eval database not running")

T0 = datetime(2026, 11, 3, 10, 0, tzinfo=timezone.utc)


def _found(id, title, description, category="BOTTLE", place="library", hours=1):
    return Report(id, title, description, category, place, T0 + timedelta(hours=hours), True)


def _lost(title, description, category="BOTTLE", place="library"):
    return LostReport("Q-L", title, description, category, place, T0, True, match=None, split="dev", difficulty="easy")


PLACES = {
    "library": Place("library", "Main library", "central"),
    "reading-hall": Place("reading-hall", "Reading hall", "central"),
    "canteen": Place("canteen", "Main canteen", "food-court"),
}


def _rank(method, found, lost):
    with method(MatchingSet(PLACES, found, [])) as rank:
        return rank(lost)


def test_english_stems_words_so_plural_and_singular_match():
    found = [_found("F1", "Bottles", "two steel bottles near the racks")]
    lost = _lost("lost my bottle", "steel")
    assert _rank(fts.METHODS["fts_english"], found, lost) == ["F1"]
    assert _rank(fts.METHODS["fts_simple"], found, lost) == ["F1"]  # "steel" still matches exactly
    assert _rank(fts.METHODS["fts_simple"], found, _lost("bottle", "")) == []  # no stemming: bottle != bottles


def test_any_shared_word_is_enough_and_more_shared_words_rank_higher():
    found = [
        _found("F1", "Bottle", "found near the gate"),
        _found("F2", "Blue Milton bottle", "blue steel bottle with a dent"),
        _found("F3", "Umbrella", "black umbrella"),
    ]
    assert _rank(fts.METHODS["fts_english"], found, _lost("Blue Milton bottle", "has a dent on the side")) == ["F2", "F1"]


def test_title_words_count_more_than_description_words():
    found = [
        _found("F1", "Keys", "found a charger next to them"),
        _found("F2", "Charger", "white charger with cable"),
    ]
    assert _rank(fts.METHODS["fts_english"], found, _lost("charger", ""))[0] == "F2"


def test_filters_drop_other_categories_and_items_found_long_before_the_loss():
    found = [
        _found("F1", "Bottle", "steel bottle"),
        _found("F2", "Bottle", "steel bottle", category="OTHER"),
        _found("F3", "Bottle", "steel bottle", hours=-5),  # found 5 h before it was lost: past the 3 h slack
    ]
    lost = _lost("steel bottle", "")
    assert _rank(fts.METHODS["fts_english_filtered"], found, lost) == ["F1"]
    assert sorted(_rank(fts.METHODS["fts_english_time"], found, lost)) == ["F1", "F2"]


def test_place_breaks_ties_same_place_then_same_building():
    found = [
        _found("F1", "Bottle", "steel bottle", place="canteen"),
        _found("F2", "Bottle", "steel bottle", place="reading-hall"),
        _found("F3", "Bottle", "steel bottle", place="library"),
    ]
    assert _rank(fts.METHODS["fts_english_time"], found, _lost("steel bottle", "")) == ["F3", "F2", "F1"]


def test_full_text_beats_the_rules_alone_on_the_dev_split():
    s = dataset.load()
    rules = run.evaluate("category_time", category_time, s, "dev")
    text = run.evaluate("fts_english", fts.METHODS["fts_english"], s, "dev")
    assert text.mrr > rules.mrr
