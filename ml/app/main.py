"""Embedding service for LostnFound matching.

Phase 0 only exposes a health check. The embedding endpoint arrives in Phase 4.
"""

from fastapi import FastAPI

app = FastAPI(title="LostnFound ML service", version="0.1.0")


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok"}
