"""The hybrid score: text similarity plus category, place and time (plan.md Phase 4, step 4; decision 0027).

Embeddings (decision 0025) rank by meaning, but they can't tell two black wallets apart. What
can: the owner and finder usually agree on the category, were near the same place, and posted
within hours of each other. Each of those becomes a small bonus added to the text similarity:

    score = cosine similarity of the embeddings              (about 0.1 to 0.9)
          + w_category  if both picked the same category
          + w_place     if the same place, half of it if the same building
          + w_time      * exp(-hours between lost and found / tau)

and found more than 3 hours before the loss is still a hard filter (decision 0024). Category
and place are bonuses, not filters, because people disagree on them (decision 0024).

The weights are tuned on the dev split by `python -m eval.tune`. The method here runs the same
formula as one SQL query in pgvector, the query the backend can use (step 5).
"""

from __future__ import annotations

from collections.abc import Iterator, Sequence
from contextlib import contextmanager
from dataclasses import dataclass

import numpy as np
import psycopg
from pgvector.psycopg import register_vector

from eval.dataset import TIME_SLACK, LostReport, MatchingSet
from eval.embed import MODELS, Embed, fastembed_model, text_of
from eval.fts import database_url
from eval.methods import Method, Rank


@dataclass(frozen=True)
class Weights:
    category: float
    place: float
    time: float
    tau_hours: float  # how fast the time bonus fades: after tau hours it's 37% of w_time


# Chosen by `python -m eval.tune` on the dev split (decision 0027). Don't tune on test.
# The backend runs the same weights from `app.matching` in application.yml: change both together.
CHOSEN = Weights(category=0.0, place=0.1, time=0.2, tau_hours=24)


# --- the same score in Python, for tuning -------------------------------------------------

@dataclass(frozen=True)
class Features:
    """One lost report against every found item it may match (the time filter already applied)."""

    lost: str
    match: str | None
    ids: list[str]
    cosine: np.ndarray
    same_category: np.ndarray
    place: np.ndarray  # 1 same place, 0.5 same building, 0 otherwise
    hours: np.ndarray  # absolute gap between the lost and found times


def features(s: MatchingSet, queries: Sequence[LostReport], embed: Embed) -> list[Features]:
    """Embeds every report once, then measures every allowed (lost, found) pair."""
    found = s.found
    fv = _normalise(np.array(embed([text_of(f) for f in found])))
    lv = _normalise(np.array(embed([text_of(q) for q in queries])))
    out = []
    for q, v in zip(queries, lv):
        keep = [i for i, f in enumerate(found) if f.time >= q.time - TIME_SLACK]
        fs = [found[i] for i in keep]
        out.append(Features(
            lost=q.id,
            match=q.match,
            ids=[f.id for f in fs],
            cosine=fv[keep] @ v,
            same_category=np.array([f.category == q.category for f in fs], dtype=float),
            place=np.array([_place(s, q.place, f.place) for f in fs], dtype=float),
            hours=np.array([abs((f.time - q.time).total_seconds()) / 3600 for f in fs]),
        ))
    return out


def score(f: Features, w: Weights) -> np.ndarray:
    return (f.cosine + w.category * f.same_category + w.place * f.place
            + w.time * np.exp(-f.hours / w.tau_hours))


def rank_of_match(f: Features, w: Weights) -> int | None:
    """1-based rank of the true match, ties broken by id as the SQL does."""
    if f.match not in f.ids:
        return None
    s = score(f, w)
    order = sorted(range(len(f.ids)), key=lambda i: (-s[i], f.ids[i]))
    return [f.ids[i] for i in order].index(f.match) + 1


def _place(s: MatchingSet, a: str, b: str) -> float:
    if a == b:
        return 1.0
    ba, bb = s.places[a].building, s.places[b].building
    return 0.5 if ba is not None and ba == bb else 0.0


def _normalise(m: np.ndarray) -> np.ndarray:
    return m / np.linalg.norm(m, axis=1, keepdims=True)


# --- the method: one SQL query per lost report ----------------------------------------------

SCHEMA = """
CREATE TEMP TABLE found (
    id         text PRIMARY KEY,
    category   text NOT NULL,
    place      text NOT NULL,
    building   text,
    event_time timestamptz NOT NULL,
    embedding  vector({dim}) NOT NULL
)
"""

# `1 - (a <=> b)` turns pgvector's cosine distance back into cosine similarity.
QUERY = """
SELECT id
FROM found
WHERE event_time >= %(lost_time)s - %(slack)s
ORDER BY (1 - (embedding <=> %(query)s))
         + %(w_category)s * (category = %(category)s)::int
         + %(w_place)s * CASE WHEN place = %(place)s THEN 1.0
                              WHEN building = %(building)s THEN 0.5
                              ELSE 0.0 END
         + %(w_time)s * exp(-abs(extract(epoch FROM event_time - %(lost_time)s)) / 3600 / %(tau)s)
         DESC,
         id
"""


def hybrid_method(weights: Weights, model_id: str = MODELS["minilm"]) -> Method:
    @contextmanager
    def method(s: MatchingSet) -> Iterator[Rank]:
        embed = fastembed_model(model_id)
        vectors = embed([text_of(f) for f in s.found])
        with psycopg.connect(database_url(), autocommit=True) as conn:
            conn.execute("CREATE EXTENSION IF NOT EXISTS vector")
            register_vector(conn)
            conn.execute(SCHEMA.format(dim=len(vectors[0])))
            with conn.cursor() as cur:
                cur.executemany(
                    "INSERT INTO found (id, category, place, building, event_time, embedding)"
                    " VALUES (%s, %s, %s, %s, %s, %s)",
                    [(f.id, f.category, f.place, s.places[f.place].building, f.time, v)
                     for f, v in zip(s.found, vectors)],
                )

            def rank(lost: LostReport) -> list[str]:
                [query] = embed([text_of(lost)])
                params = {
                    "query": query,
                    "lost_time": lost.time,
                    "slack": TIME_SLACK,
                    "category": lost.category,
                    "place": lost.place,
                    "building": s.places[lost.place].building,
                    "w_category": weights.category,
                    "w_place": weights.place,
                    "w_time": weights.time,
                    "tau": weights.tau_hours,
                }
                return [row[0] for row in conn.execute(QUERY, params)]

            yield rank

    return method


METHODS: dict[str, Method] = {
    "hybrid": hybrid_method(CHOSEN),
    # Each signal alone on top of the text, to see what each one adds (an "ablation").
    "hybrid_category_only": hybrid_method(Weights(CHOSEN.category, 0, 0, CHOSEN.tau_hours)),
    "hybrid_place_only": hybrid_method(Weights(0, CHOSEN.place, 0, CHOSEN.tau_hours)),
    "hybrid_time_only": hybrid_method(Weights(0, 0, CHOSEN.time, CHOSEN.tau_hours)),
}
