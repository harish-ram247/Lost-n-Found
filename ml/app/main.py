"""Embedding service for LostnFound matching (decision 0026).

The backend sends report texts; this returns one vector per text from the model chosen in
decision 0025. It holds no data and keeps no state besides the loaded model.

Settings (environment variables):
- EMBEDDING_MODEL: the fastembed model id. Every stored vector is tagged with it, and the backend
  refuses vectors from a model it wasn't configured for.
- MODEL_CACHE: where the model files are. The Docker image downloads them at build time, so the
  service starts without network access.
- EMBEDDING_THREADS: how many threads ONNX Runtime uses. Unset: one per core the machine has,
  which is wrong in a container limited to fewer CPUs than the host shows. There the extra
  threads take turns on the allowed CPU and every request slows down several times over. Set it to
  the CPUs the host actually gives the container.
"""

from __future__ import annotations

import os
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field

DEFAULT_MODEL = "sentence-transformers/all-MiniLM-L6-v2"
DEFAULT_CACHE = Path(__file__).resolve().parent.parent / ".cache" / "fastembed"

# One title (80) and description (1000) with a separator fits easily. The model reads only its
# first 256 tokens anyway; the limit is there so nobody can make us embed a book.
MAX_TEXT_LENGTH = 2000
MAX_BATCH = 64


def model_id() -> str:
    return os.environ.get("EMBEDDING_MODEL", DEFAULT_MODEL)


def threads() -> int | None:
    value = os.environ.get("EMBEDDING_THREADS", "").strip()
    if not value:
        return None
    n = int(value)
    if n < 1:
        raise ValueError(f"EMBEDDING_THREADS must be at least 1, not {n}")
    return n


def load_model(name: str):
    from fastembed import TextEmbedding  # imported here so /health tests don't load ONNX Runtime

    return TextEmbedding(name, cache_dir=os.environ.get("MODEL_CACHE", str(DEFAULT_CACHE)), threads=threads())


@asynccontextmanager
async def lifespan(app: FastAPI) -> AsyncIterator[None]:
    # Load once at start-up (about a second), not on the first request.
    app.state.model_name = model_id()
    app.state.model = load_model(app.state.model_name)
    yield


app = FastAPI(title="LostnFound ML service", version="0.2.0", lifespan=lifespan)


class EmbedRequest(BaseModel):
    texts: list[str] = Field(min_length=1, max_length=MAX_BATCH)

    model_config = {"json_schema_extra": {"examples": [{"texts": ["Black wallet. Lost near the canteen."]}]}}


class EmbedResponse(BaseModel):
    model: str
    dimensions: int
    vectors: list[list[float]]


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok"}


# A plain `def`, not `async def`: FastAPI runs it in a worker thread, so a slow batch on the CPU
# doesn't stop the server answering /health meanwhile.
@app.post("/embed")
def embed(req: EmbedRequest) -> EmbedResponse:
    if any(not t.strip() or len(t) > MAX_TEXT_LENGTH for t in req.texts):
        raise HTTPException(422, f"Each text must be non-empty and at most {MAX_TEXT_LENGTH} characters.")
    vectors = [v.tolist() for v in app.state.model.embed(req.texts)]
    return EmbedResponse(model=app.state.model_name, dimensions=len(vectors[0]), vectors=vectors)
