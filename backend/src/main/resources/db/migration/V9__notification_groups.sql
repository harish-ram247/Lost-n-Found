-- Grouped claim alerts (decision 0021): later claims on an item fold into the decider's unread
-- notification for it, instead of each sending a new push.

-- What a notification groups by, e.g. 'claims:<item id>'. NULL: never grouped.
ALTER TABLE notifications ADD COLUMN group_key TEXT;
-- How many events this notification stands for ("3 people say ... is theirs").
ALTER TABLE notifications ADD COLUMN group_count INT NOT NULL DEFAULT 1 CHECK (group_count >= 1);

-- At most one UNREAD notification per user per group. Once read, the next event starts a new one
-- (and a new push). Partial, so read notifications and ungrouped ones are unaffected.
CREATE UNIQUE INDEX notifications_one_unread_group
    ON notifications (user_id, group_key) WHERE read_at IS NULL AND group_key IS NOT NULL;
