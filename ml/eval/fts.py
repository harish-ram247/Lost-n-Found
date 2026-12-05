"""PostgreSQL full-text search methods (plan.md Phase 4, step 2; decision 0024).

The found items go into a temporary table in a throwaway PostgreSQL 18, with a `tsvector` built the
way the backend would build it. Each lost report becomes one SQL query. So the score measures the
real database feature, not a Python imitation of it.

How a lost report becomes a query: its title and description are turned into lexemes (normalised
words) and joined with OR. AND would demand that a found post use every word the owner used;
"black leather wallet with college ID and two ATM cards" would then match nothing.
`ts_rank_cd` then scores how many query words a found item has, how close together, and whether
they are in the title (weight A) or the description (weight B).

Two text configurations are compared:
- `english` stems words and drops stop words ("bottles" and "bottle" match; "the" is ignored);
- `simple` only lower-cases, which keeps Tanglish words and brand names exactly as written.

Start the database first:  docker compose --profile eval up -d eval-db
"""

from __future__ import annotations

import os
from collections.abc import Iterator
from contextlib import contextmanager

import psycopg

from eval.dataset import TIME_SLACK, LostReport, MatchingSet
from eval.methods import Method, Rank

DEFAULT_URL = "postgresql://eval:eval@127.0.0.1:5435/eval"


def database_url() -> str:
    return os.environ.get("EVAL_DATABASE_URL", DEFAULT_URL)


SCHEMA = """
CREATE TEMP TABLE found (
    id         text PRIMARY KEY,
    title      text NOT NULL,
    description text NOT NULL,
    category   text NOT NULL,
    place      text NOT NULL,
    building   text,
    event_time timestamptz NOT NULL,
    doc        tsvector
);
"""

# Title words count more than description words: weight A versus B.
BUILD_DOCS = """
UPDATE found SET doc = setweight(to_tsvector(%(cfg)s::regconfig, title), 'A')
                    || setweight(to_tsvector(%(cfg)s::regconfig, description), 'B')
"""
# A GIN index maps each lexeme to the rows containing it, so @@ doesn't scan every row.
INDEX = "CREATE INDEX found_doc_idx ON found USING gin (doc)"

# The OR query: plainto_tsquery gives 'black' & 'wallet'; swapping & for | asks for any of them.
QUERY = """
WITH q AS (
    SELECT replace(plainto_tsquery(%(cfg)s::regconfig, %(text)s)::text, ' & ', ' | ')::tsquery AS query
)
SELECT f.id
FROM found f, q
WHERE f.doc @@ q.query
  {filters}
ORDER BY ts_rank_cd(f.doc, q.query) DESC{tiebreak}, f.id
"""

# The plan's baseline filters: same category, and not found long before it was lost. Place isn't a
# filter (owners often guess it wrong); it only breaks ties: same place, then same building.
CATEGORY_FILTER = "AND f.category = %(category)s"
TIME_FILTER = "AND f.event_time >= %(lost_time)s"
TIEBREAK = """,
         (f.place = %(place)s) DESC,
         (f.building IS NOT DISTINCT FROM %(building)s) DESC,
         abs(extract(epoch FROM f.event_time - %(lost_time_exact)s))"""


def full_text(config: str, category: bool = False, time: bool = False) -> Method:
    """[category] and [time] add the hard filters; either one also adds the place tie-break."""
    filters = " ".join(f for f, on in ((CATEGORY_FILTER, category), (TIME_FILTER, time)) if on)
    tiebreak = TIEBREAK if (category or time) else ""

    @contextmanager
    def method(s: MatchingSet) -> Iterator[Rank]:
        with psycopg.connect(database_url(), autocommit=True) as conn:
            conn.execute(SCHEMA)
            with conn.cursor() as cur:
                cur.executemany(
                    "INSERT INTO found (id, title, description, category, place, building, event_time)"
                    " VALUES (%s, %s, %s, %s, %s, %s, %s)",
                    [(f.id, f.title, f.description, f.category, f.place, s.places[f.place].building, f.time)
                     for f in s.found],
                )
            conn.execute(BUILD_DOCS, {"cfg": config})
            conn.execute(INDEX)
            sql = QUERY.format(filters=filters, tiebreak=tiebreak)

            def rank(lost: LostReport) -> list[str]:
                params = {
                    "cfg": config,
                    "text": f"{lost.title} {lost.description}",
                    "category": lost.category,
                    "lost_time": lost.time - TIME_SLACK,
                    "lost_time_exact": lost.time,
                    "place": lost.place,
                    "building": s.places[lost.place].building,
                }
                return [row[0] for row in conn.execute(sql, params)]

            yield rank

    return method


METHODS: dict[str, Method] = {
    "fts_simple": full_text("simple"),
    "fts_english": full_text("english"),
    # The plan's baseline: text plus the category and time filters.
    "fts_english_filtered": full_text("english", category=True, time=True),
    # Time only: category stays out of the filter, because owner and finder often pick different ones.
    "fts_english_time": full_text("english", time=True),
}
