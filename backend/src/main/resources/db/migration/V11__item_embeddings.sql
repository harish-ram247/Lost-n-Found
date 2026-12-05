-- One vector per item and model, for matching (decisions 0025 and 0026).
-- Filled in by the embedding job a few seconds after an item is posted. An item with no row
-- yet is still posted and shown; it just isn't matched by meaning until the job catches up.
--
-- model_name is part of the key: vectors from different models can't be compared, so changing
-- the model means embedding every item again under the new name, then dropping the old rows.
-- 384 is the size all-MiniLM-L6-v2 produces; a model of another size needs a new migration.
--
-- No vector index (HNSW): campus scale is hundreds of open items, an exact scan is about a
-- millisecond, and an approximate index can miss the true match (decision 0025).
CREATE TABLE item_embeddings (
    item_id    UUID NOT NULL REFERENCES items (id) ON DELETE CASCADE,
    model_name TEXT NOT NULL,
    embedding  vector(384) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (item_id, model_name)
);
