-- Match alerts (decision 0030): strong matches are pushed to the lost report's owner.

-- When the alert job looked at this vector. NULL: not yet. Each vector is checked once: the item
-- embedded second finds the one embedded first, so every pair is scored as soon as it can be.
ALTER TABLE item_embeddings ADD COLUMN alerts_checked_at TIMESTAMPTZ;
-- Vectors from before this migration have been in "Possible matches" all along. Without this,
-- the first run after deploying would alert for all of them at once.
UPDATE item_embeddings SET alerts_checked_at = now();
-- The job's query. Partial, so checked rows (nearly all of them) don't make it slower.
CREATE INDEX item_embeddings_unchecked_idx ON item_embeddings (created_at) WHERE alerts_checked_at IS NULL;

-- One row per strong (lost, found) pair ever found. The primary key is "never alert twice".
-- notified = false: over the daily cap, so it was recorded but only shown in the app.
CREATE TABLE match_alerts (
    lost_item_id  UUID NOT NULL REFERENCES items (id) ON DELETE CASCADE,
    found_item_id UUID NOT NULL REFERENCES items (id) ON DELETE CASCADE,
    -- Scores belong to a model and its cut-off (decision 0029)
    model_name    TEXT NOT NULL,
    score         DOUBLE PRECISION NOT NULL,
    notified      BOOLEAN NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (lost_item_id, found_item_id)
);
-- The primary key starts with lost_item_id, so it also serves the daily-cap count. Deleting a found
-- item cascades by found_item_id, which needs its own index to avoid scanning the table.
CREATE INDEX match_alerts_found_idx ON match_alerts (found_item_id);

ALTER TABLE notifications DROP CONSTRAINT notifications_type_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_type_check
    CHECK (type IN ('CLAIM_RECEIVED', 'CLAIM_APPROVED', 'CLAIM_REJECTED', 'ITEMS_HIDDEN', 'MATCH_FOUND'));
