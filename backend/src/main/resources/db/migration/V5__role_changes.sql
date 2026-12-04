-- Staff role (decision 0016). users.role already exists (V2); this records every change to it.

CREATE TABLE role_changes (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Deleting a user deletes their history too: it names them, so it is their personal data.
    user_id    UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    old_role   TEXT NOT NULL,
    new_role   TEXT NOT NULL,
    -- Who made the change: set by the admin script, otherwise the database login
    changed_by TEXT NOT NULL,
    reason     TEXT,
    changed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX role_changes_user_idx ON role_changes (user_id, changed_at DESC);

-- A trigger, not application code, so a change made any way at all is recorded:
-- the admin script, a future admin screen, or someone typing SQL by hand.
-- The script passes who and why with SET LOCAL app.changed_by / app.reason.
CREATE FUNCTION record_role_change() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO role_changes (user_id, old_role, new_role, changed_by, reason)
    VALUES (
        NEW.id,
        OLD.role,
        NEW.role,
        COALESCE(NULLIF(current_setting('app.changed_by', true), ''), session_user),
        NULLIF(current_setting('app.reason', true), '')
    );
    RETURN NEW;
END;
$$;

CREATE TRIGGER users_role_change
    AFTER UPDATE OF role ON users
    FOR EACH ROW
    WHEN (OLD.role IS DISTINCT FROM NEW.role)
    EXECUTE FUNCTION record_role_change();
