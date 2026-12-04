-- Photos of an item (decision 0013). The image files live in PhotoStorage under keys built
-- from the photo id; this table links them to their item.
CREATE TABLE item_photos (
    id         UUID PRIMARY KEY,
    -- Deleting an item deletes its photo rows in the same transaction
    item_id    UUID NOT NULL REFERENCES items (id) ON DELETE CASCADE,
    -- Display order. Three slots per item; the unique constraint makes the limit hold
    -- even when two uploads arrive at the same moment.
    position   SMALLINT NOT NULL CHECK (position BETWEEN 0 AND 2),
    -- Size of the large version, so the app can reserve space before the image loads
    width      INT NOT NULL CHECK (width > 0),
    height     INT NOT NULL CHECK (height > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT item_photos_one_per_slot UNIQUE (item_id, position)
);
-- No separate index on item_id: the unique constraint's index starts with item_id and serves those lookups.
