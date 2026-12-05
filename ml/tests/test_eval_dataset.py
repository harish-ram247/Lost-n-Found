import textwrap

import pytest

from eval import dataset

PLACES = "places:\n  - {id: library, name: Library}\n  - {id: canteen, name: Canteen}\n"


def load(tmp_path, entries: str):
    (tmp_path / "places.yaml").write_text(PLACES, encoding="utf-8")
    (tmp_path / "set.yaml").write_text("entries:\n" + textwrap.indent(textwrap.dedent(entries), "  "), encoding="utf-8")
    return dataset.load(tmp_path / "set.yaml", tmp_path / "places.yaml")


PAIR = """
- id: P1
  split: dev
  lost:  {title: Wallet, description: Black wallet, category: WALLET, place: canteen, time: 2026-11-02T13:00:00+05:30}
  found: {title: Wallet, description: Found a wallet, category: WALLET, place: canteen, time: 2026-11-02T14:00:00+05:30}
"""


def test_a_pair_links_the_lost_report_to_its_found_item(tmp_path):
    s = load(tmp_path, PAIR + """
- id: D1
  found: {title: Bottle, description: Blue bottle, category: BOTTLE, place: library, time: 2026-11-02T10:00:00+05:30}
- id: N1
  lost: {title: Keys, description: Keys, category: KEYS, place: library, time: 2026-11-02T10:00:00+05:30}
""")
    assert [q.id for q in s.queries("dev")] == ["P1-L"]
    assert s.queries("dev")[0].match == "P1-F"
    assert {f.id for f in s.found} == {"P1-F", "D1-F"}
    assert dataset.summary(s)["lost_never_found"] == 1
    assert all(r.synthetic for r in [*s.found, *s.lost])  # unmarked means synthetic


def test_every_problem_is_reported_at_once(tmp_path):
    with pytest.raises(dataset.InvalidSet) as e:
        load(tmp_path, """
- id: P1
  split: later
  lost:  {title: Wallet, description: Wallet, category: PURSE, place: moon, time: 2026-11-03T13:00:00+05:30}
  found: {title: Wallet, description: Wallet, category: WALLET, place: canteen, time: 2026-11-02T13:00:00+05:30}
""")
    message = str(e.value)
    for expected in ["split must be dev or test", "unknown category 'PURSE'", "unknown place 'moon'", "found before it was lost"]:
        assert expected in message


def test_a_pair_needs_an_explicit_split(tmp_path):
    with pytest.raises(dataset.InvalidSet, match="split must be dev or test"):
        load(tmp_path, PAIR.replace("  split: dev\n", ""))


def test_duplicate_ids_and_times_without_a_zone_are_refused(tmp_path):
    with pytest.raises(dataset.InvalidSet) as e:
        load(tmp_path, PAIR + PAIR.replace("T14:00:00+05:30", "T14:00:00"))
    assert "time needs a date, time and zone" in str(e.value)
    with pytest.raises(dataset.InvalidSet, match="used more than once"):
        load(tmp_path, PAIR + PAIR)


def test_found_a_little_before_the_owner_says_they_lost_it_is_allowed(tmp_path):
    load(tmp_path, PAIR.replace("T14:00:00", "T11:30:00"))  # 1.5 hours early: within the slack


def test_the_real_set_is_valid_and_big_enough():
    s = dataset.load()
    counts = dataset.summary(s)
    assert counts["pairs"] >= 100  # plan.md Phase 4, step 1
    assert counts["pairs_test"] >= 30  # enough held back for a final score
    assert counts["pairs_hard"] > 0 and counts["lost_never_found"] > 0
