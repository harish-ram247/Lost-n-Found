"""Embedding methods: each report becomes a vector, and found items are ranked by cosine distance
in pgvector (plan.md Phase 4, step 3; decision 0025).

An embedding model maps a piece of text to a list of numbers (384 of them for these models) so
that texts with similar meaning land close together, even with no word in common: "iPhone" and
"phone", "lunch bag" and "tiffin bag". Full-text search (`fts.py`) needs shared words; this doesn't.

The models run on the CPU through fastembed (ONNX Runtime, no PyTorch). Each is downloaded once,
about 90 to 220 MB, into `ml/.cache/fastembed` (or `EVAL_MODEL_CACHE`).

Setting up a method embeds every found item and stores the vectors in a temp table: the backend
would do the same when an item is posted. Answering a lost report embeds it and runs one SQL
query, both timed, because both happen while the owner waits.

Same filter as the chosen full-text baseline (decision 0024): the found item can't be found more
than 3 hours before the loss. Category isn't used.

Start the database first:  docker compose --profile eval up -d eval-db
"""

from __future__ import annotations

import os
from collections.abc import Callable, Iterator, Sequence
from contextlib import contextmanager
from pathlib import Path

import numpy as np
import psycopg
from pgvector.psycopg import register_vector

from eval.dataset import TIME_SLACK, LostReport, MatchingSet, Report
from eval.fts import database_url
from eval.methods import Method, Rank

DEFAULT_CACHE = Path(__file__).resolve().parent.parent / ".cache" / "fastembed"

# name in results -> fastembed model id. All small enough for a free-tier CPU.
MODELS = {
    "minilm": "sentence-transformers/all-MiniLM-L6-v2",  # plan.md's starting model, English
    "bge_small": "BAAI/bge-small-en-v1.5",  # English, stronger on retrieval benchmarks
    "multilingual_minilm": "sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2",  # 50+ languages
    "jina_small": "jinaai/jina-embeddings-v2-small-en",  # English, longer input
}

# Turns texts into vectors; a real model in use, hand-made vectors in tests.
Embed = Callable[[Sequence[str]], list[np.ndarray]]


def model_cache() -> Path:
    return Path(os.environ.get("EVAL_MODEL_CACHE", DEFAULT_CACHE))


def fastembed_model(model_id: str) -> Embed:
    from fastembed import TextEmbedding  # imported here: loading ONNX Runtime takes a second

    model = TextEmbedding(model_id, cache_dir=str(model_cache()))
    return lambda texts: list(model.embed(list(texts)))


def text_of(r: Report) -> str:
    """What gets embedded: title and description together, as the owner or finder wrote them."""
    return f"{r.title}. {r.description}"


SCHEMA = """
CREATE TEMP TABLE found (
    id         text PRIMARY KEY,
    event_time timestamptz NOT NULL,
    embedding  vector({dim}) NOT NULL
)
"""

# `<=>` is pgvector's cosine distance: 0 for the same direction, up to 2 for opposite ones.
# No index: at campus scale (hundreds of open items) an exact scan takes about a millisecond,
# and an approximate index (HNSW) could miss the true match. See decision 0025.
QUERY = """
SELECT id
FROM found
WHERE event_time >= %(lost_time)s
ORDER BY embedding <=> %(query)s, id
"""


def embedding_method(make_embed: Callable[[], Embed]) -> Method:
    """[make_embed] loads the model; it's called in set-up so loading isn't timed."""

    @contextmanager
    def method(s: MatchingSet) -> Iterator[Rank]:
        embed = make_embed()
        vectors = embed([text_of(f) for f in s.found])
        with psycopg.connect(database_url(), autocommit=True) as conn:
            conn.execute("CREATE EXTENSION IF NOT EXISTS vector")
            register_vector(conn)  # lets numpy arrays be passed as vector parameters
            conn.execute(SCHEMA.format(dim=len(vectors[0])))
            with conn.cursor() as cur:
                cur.executemany(
                    "INSERT INTO found (id, event_time, embedding) VALUES (%s, %s, %s)",
                    [(f.id, f.time, v) for f, v in zip(s.found, vectors)],
                )

            def rank(lost: LostReport) -> list[str]:
                [query] = embed([text_of(lost)])
                params = {"query": query, "lost_time": lost.time - TIME_SLACK}
                return [row[0] for row in conn.execute(QUERY, params)]

            yield rank

    return method


METHODS: dict[str, Method] = {
    f"emb_{name}": embedding_method(lambda model_id=model_id: fastembed_model(model_id))
    for name, model_id in MODELS.items()
}
