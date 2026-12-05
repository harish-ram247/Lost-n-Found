"""The matching test set: loading it, and checking it can be trusted (decision 0023).

The set is a hand-edited YAML file of entries, each one physical object reported by its owner,
its finder, or both (see `load`). A method is
scored on how high it ranks that true match among every found item in the set.

Mistakes in this file would silently change every score, so `validate` refuses anything odd:
unknown places or categories, a found item matched twice, a match found long before it was lost.
"""

from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime, timedelta
from pathlib import Path

import yaml

DATA_DIR = Path(__file__).parent / "data"
DEFAULT_SET = DATA_DIR / "matching-set.yaml"
DEFAULT_PLACES = DATA_DIR / "places.yaml"

# The same categories as the backend (backend/.../item/ItemModel.kt).
CATEGORIES = {
    "ELECTRONICS", "ID_CARD", "WALLET", "KEYS", "BAG", "CLOTHING", "BOTTLE", "BOOKS", "JEWELLERY", "OTHER",
}
SPLITS = {"dev", "test"}
DIFFICULTIES = {"easy", "hard"}

# Found before it was lost? Allowed a little, because people guess the time they lost something.
TIME_SLACK = timedelta(hours=3)


@dataclass(frozen=True)
class Place:
    id: str
    name: str
    building: str | None


@dataclass(frozen=True)
class Report:
    """A lost or found report, with the same fields the app collects."""

    id: str
    title: str
    description: str
    category: str
    place: str
    time: datetime
    synthetic: bool


@dataclass(frozen=True)
class LostReport(Report):
    match: str | None
    split: str
    difficulty: str
    note: str | None = None


@dataclass(frozen=True)
class MatchingSet:
    places: dict[str, Place]
    found: list[Report]
    lost: list[LostReport]

    def queries(self, split: str) -> list[LostReport]:
        """Lost reports in [split] that have a true match: the ones a method is scored on."""
        return [q for q in self.lost if q.split == split and q.match is not None]


class InvalidSet(ValueError):
    """The test set breaks a rule; the message lists every problem found."""


def load(path: Path = DEFAULT_SET, places_path: Path = DEFAULT_PLACES) -> MatchingSet:
    """Reads the set. The file is a list of entries, each one physical object:

    - `lost` and `found`: a pair, the same object reported by its owner and by its finder;
    - `lost` only: an owner whose item was never handed in (a method should find nothing strong);
    - `found` only: an item nobody reported lost (a distractor for every query).

    Writing both sides of a pair together means a match can't point at the wrong item by a typo.
    """
    places = _load_places(places_path)
    raw = yaml.safe_load(path.read_text(encoding="utf-8"))
    problems: list[str] = []
    found: list[Report] = []
    lost: list[LostReport] = []
    for entry in raw.get("entries") or []:
        eid = str(entry.get("id", "<entry without id>"))
        synthetic = bool(entry.get("synthetic", True))  # unmarked means synthetic: real must be said
        f = l = None
        if "found" in entry:
            f = _report(entry["found"], f"{eid}-F", synthetic, problems)
        if "lost" in entry:
            l = _report(entry["lost"], f"{eid}-L", synthetic, problems)
        if f is None and l is None:
            problems.append(f"{eid}: needs a lost side, a found side, or both")
            continue
        if f:
            found.append(f)
        if l:
            lost.append(LostReport(
                **vars(l),
                match=f.id if f else None,
                split=str(entry.get("split", "dev" if f is None else "")),
                difficulty=str(entry.get("difficulty", "easy")),
                note=entry.get("note"),
            ))
    if problems:
        raise InvalidSet("\n".join(problems))
    matching_set = MatchingSet(places, found, lost)
    validate(matching_set)
    return matching_set


def validate(s: MatchingSet) -> None:
    """Raises InvalidSet listing every broken rule, not just the first."""
    problems: list[str] = []
    ids = [r.id for r in s.found] + [r.id for r in s.lost]
    for dup in sorted({i for i in ids if ids.count(i) > 1}):
        problems.append(f"{dup}: id used more than once")

    found_by_id = {f.id: f for f in s.found}
    for r in [*s.found, *s.lost]:
        if r.category not in CATEGORIES:
            problems.append(f"{r.id}: unknown category {r.category!r}")
        if r.place not in s.places:
            problems.append(f"{r.id}: unknown place {r.place!r} (add it to places.yaml)")
        if not r.title.strip() or not r.description.strip():
            problems.append(f"{r.id}: title and description can't be empty")

    matched: dict[str, str] = {}
    for q in s.lost:
        if q.split not in SPLITS:
            problems.append(f"{q.id}: split must be dev or test, not {q.split!r}")
        if q.difficulty not in DIFFICULTIES:
            problems.append(f"{q.id}: difficulty must be easy or hard, not {q.difficulty!r}")
        if q.match is None:
            continue
        target = found_by_id.get(q.match)
        if target is None:
            problems.append(f"{q.id}: match {q.match} isn't a found item")
            continue
        # One physical object: one owner. Two lost reports claiming the same found item is a typo.
        if q.match in matched:
            problems.append(f"{q.id}: {q.match} is already the match of {matched[q.match]}")
        matched[q.match] = q.id
        if target.time < q.time - TIME_SLACK:
            problems.append(f"{q.id}: its match {q.match} was found before it was lost")

    if problems:
        raise InvalidSet("\n".join(problems))


def summary(s: MatchingSet) -> dict[str, int]:
    """Counts worth reporting next to any score."""
    pairs = [q for q in s.lost if q.match is not None]
    return {
        "found": len(s.found),
        "lost": len(s.lost),
        "pairs": len(pairs),
        "pairs_dev": sum(q.split == "dev" for q in pairs),
        "pairs_test": sum(q.split == "test" for q in pairs),
        "pairs_hard": sum(q.difficulty == "hard" for q in pairs),
        "lost_never_found": len(s.lost) - len(pairs),
        "synthetic": sum(r.synthetic for r in [*s.found, *s.lost]),
        "real": sum(not r.synthetic for r in [*s.found, *s.lost]),
    }


# --- parsing --------------------------------------------------------------------------------

def _load_places(path: Path) -> dict[str, Place]:
    raw = yaml.safe_load(path.read_text(encoding="utf-8"))
    return {p["id"]: Place(p["id"], p["name"], p.get("building")) for p in raw["places"]}


def _report(r: dict, rid: str, synthetic: bool, problems: list[str]) -> Report | None:
    missing = [k for k in ("title", "description", "category", "place", "time") if k not in r]
    if missing:
        problems.append(f"{rid}: missing {', '.join(missing)}")
        return None
    time = r["time"]
    if isinstance(time, str):
        time = datetime.fromisoformat(time)
    if not isinstance(time, datetime) or time.tzinfo is None:
        problems.append(f"{rid}: time needs a date, time and zone, e.g. 2026-11-10T13:00:00+05:30")
        return None
    return Report(
        id=rid,
        title=str(r["title"]),
        description=str(r["description"]),
        category=str(r["category"]),
        place=str(r["place"]),
        time=time,
        synthetic=synthetic,
    )
