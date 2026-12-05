-- In-app notification list (decision 0020): the outbox rows double as each user's notifications.
-- NULL: unread. Set when the app shows the notification in its list.
ALTER TABLE notifications ADD COLUMN read_at TIMESTAMPTZ;

-- The unread badge counts these on every app start, so keep the count an index-only lookup.
CREATE INDEX notifications_unread_idx ON notifications (user_id) WHERE read_at IS NULL;
-- The nightly cleanup deletes old notifications by age.
CREATE INDEX notifications_created_idx ON notifications (created_at);
