-- Push notifications (decision 0017): the app installs that can receive each user's notifications.
-- Each install is identified by its Firebase Installation ID (FID); FCM addresses messages to it.

CREATE TABLE devices (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id      UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- UNIQUE: an install belongs to one account at a time,
    -- so a shared phone never gets the previous user's notifications.
    fid          TEXT NOT NULL UNIQUE CHECK (char_length(fid) BETWEEN 1 AND 4096),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Updated each time the app registers. FCM forgets installs inactive for 270 days.
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Sending to a user, and trimming their oldest devices
CREATE INDEX devices_user_idx ON devices (user_id, last_seen_at DESC);
