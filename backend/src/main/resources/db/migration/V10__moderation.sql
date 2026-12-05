-- Abuse reports, hidden items, user blocks and a moderation log (decision 0022).

-- An item reported by enough different people is hidden from everyone except its reporter and
-- staff until staff restore or remove it. NULL: visible.
ALTER TABLE items ADD COLUMN hidden_at TIMESTAMPTZ;

-- A member's report that an item is spam, offensive, fake or exposes someone's details.
-- OPEN until staff look at it: DISMISSED when they restore the item. (Removing the item deletes it,
-- and its reports with it; the moderation log keeps the record.)
CREATE TABLE item_reports (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    item_id     UUID NOT NULL REFERENCES items (id) ON DELETE CASCADE,
    reporter_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    reason      TEXT NOT NULL CHECK (reason IN ('SPAM', 'OFFENSIVE', 'FAKE', 'PERSONAL_INFO', 'OTHER')),
    note        TEXT CHECK (char_length(note) <= 300),
    status      TEXT NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'DISMISSED')),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- One report per person per item, ever: the same three people can't hide an item again
    -- after staff restored it.
    CONSTRAINT item_reports_one_per_user UNIQUE (item_id, reporter_id)
);
CREATE INDEX item_reports_open_idx ON item_reports (item_id) WHERE status = 'OPEN';
CREATE INDEX item_reports_reporter_idx ON item_reports (reporter_id, created_at);

-- A blocked user can still browse, but can't post, claim, upload photos or report until then.
ALTER TABLE users ADD COLUMN blocked_until TIMESTAMPTZ;
-- Shown to the blocked user, so they know why and can ask the desk.
ALTER TABLE users ADD COLUMN blocked_reason TEXT CHECK (char_length(blocked_reason) <= 300);
-- Rejected claims before this time don't count towards the claim pause (decision 0006):
-- staff set it to lift a pause for an honest user.
ALTER TABLE users ADD COLUMN claims_reset_at TIMESTAMPTZ;

-- Who did what, for every moderation action, including ones the system takes (actor NULL).
-- item_id and user_id have no foreign keys on purpose: the record must outlive a removed item.
CREATE TABLE moderation_log (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id   UUID REFERENCES users (id) ON DELETE SET NULL,
    action     TEXT NOT NULL CHECK (action IN ('HIDE_ITEM', 'RESTORE_ITEM', 'REMOVE_ITEM', 'BLOCK_USER', 'UNBLOCK_USER')),
    item_id    UUID,
    user_id    UUID,
    reason     TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX moderation_log_created_idx ON moderation_log (created_at DESC);

-- Staff are told when an item is hidden, so it doesn't wait unseen in the queue.
ALTER TABLE notifications DROP CONSTRAINT notifications_type_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_type_check
    CHECK (type IN ('CLAIM_RECEIVED', 'CLAIM_APPROVED', 'CLAIM_REJECTED', 'ITEMS_HIDDEN'));
