-- "Not mine" (decision 0031): the owner of a lost report says a found item isn't theirs.
-- The pair is then left out of both posters' suggestions and is never alerted.
-- Deleting either item deletes the row (decision 0014).
CREATE TABLE not_mine (
    lost_item_id  UUID NOT NULL REFERENCES items (id) ON DELETE CASCADE,
    found_item_id UUID NOT NULL REFERENCES items (id) ON DELETE CASCADE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- One row per pair: saying it twice changes nothing
    PRIMARY KEY (lost_item_id, found_item_id)
);
-- The finder's side looks pairs up by the found item, and deleting a found item cascades by it.
CREATE INDEX not_mine_found_idx ON not_mine (found_item_id);
