-- First real tables (Phase 2). Conventions are in decision 0010:
-- UUID keys, TEXT + CHECK instead of Postgres ENUM types, timestamptz everywhere.

CREATE TABLE users (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    firebase_uid TEXT NOT NULL UNIQUE,
    email        TEXT NOT NULL UNIQUE,
    display_name TEXT,
    role         TEXT NOT NULL DEFAULT 'MEMBER' CHECK (role IN ('MEMBER', 'STAFF', 'ADMIN')),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Named campus places ("Main library, 2nd floor"). The real list comes from Phase 1 interviews.
CREATE TABLE places (
    id        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name      TEXT NOT NULL UNIQUE,
    building  TEXT,
    latitude  DOUBLE PRECISION,
    longitude DOUBLE PRECISION
);

CREATE TABLE items (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    type        TEXT NOT NULL CHECK (type IN ('LOST', 'FOUND')),
    reporter_id UUID NOT NULL REFERENCES users (id),
    title       TEXT NOT NULL CHECK (char_length(title) BETWEEN 3 AND 80),
    description TEXT NOT NULL CHECK (char_length(description) BETWEEN 1 AND 1000),
    category    TEXT NOT NULL CHECK (category IN (
                    'ELECTRONICS', 'ID_CARD', 'WALLET', 'KEYS', 'BAG',
                    'CLOTHING', 'BOTTLE', 'BOOKS', 'JEWELLERY', 'OTHER')),
    -- Category-specific details, such as {"brand": "Milton", "colour": "blue"}
    attributes  JSONB NOT NULL DEFAULT '{}'::jsonb,
    place_id    UUID REFERENCES places (id),
    place_note  TEXT CHECK (char_length(place_note) <= 200),
    event_time  TIMESTAMPTZ NOT NULL,
    custody     TEXT CHECK (custody IN ('WITH_FINDER', 'AT_DESK')),
    status      TEXT NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'CLAIMED', 'RETURNED', 'CLOSED')),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at  TIMESTAMPTZ NOT NULL,

    -- Every item says where: a known place, a free-text note, or both
    CONSTRAINT items_has_location CHECK (place_id IS NOT NULL OR place_note IS NOT NULL),
    -- Only found items have custody (who is holding the item)
    CONSTRAINT items_custody_only_for_found CHECK ((type = 'FOUND') = (custody IS NOT NULL)),
    CONSTRAINT items_expiry_after_creation CHECK (expires_at > created_at)
);

-- The feed: newest open items first. Partial index, because closed items are never in the feed.
CREATE INDEX items_open_feed_idx ON items (created_at DESC, id DESC) WHERE status = 'OPEN';
-- "My items" screen and ownership checks
CREATE INDEX items_reporter_idx ON items (reporter_id);
