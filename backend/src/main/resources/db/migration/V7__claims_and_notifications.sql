-- Phase 3: claims on found items (decision 0018) and the notification outbox (decision 0019).

-- The finder's question for claimants, e.g. "What's on the keyring?". NULL: the app shows a default
-- question. Shown to every signed-in user, so it must not give the answer away.
ALTER TABLE items ADD COLUMN claim_question TEXT CHECK (char_length(claim_question) BETWEEN 5 AND 200);

CREATE TABLE claims (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    -- Deleting an item deletes its claims too (decision 0014): answers are personal data.
    item_id       UUID NOT NULL REFERENCES items (id) ON DELETE CASCADE,
    claimant_id   UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- Copied from the item when the claim is made, so a later edit can't change what was answered
    question      TEXT NOT NULL,
    answer        TEXT NOT NULL CHECK (char_length(answer) BETWEEN 3 AND 500),
    status        TEXT NOT NULL DEFAULT 'PENDING'
                  CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    decided_at    TIMESTAMPTZ,
    -- Who approved or rejected. NULL on a decided claim means the system closed it
    -- (another claim won), which doesn't count against the claimant.
    decided_by    UUID REFERENCES users (id) ON DELETE SET NULL,
    decision_note TEXT CHECK (char_length(decision_note) <= 300),

    -- PENDING has no decision; every other state has a time
    CONSTRAINT claims_decided_iff_not_pending CHECK ((status = 'PENDING') = (decided_at IS NULL))
);

-- One active claim per user per item. Enforced by the database, so two quick taps can't make two.
CREATE UNIQUE INDEX claims_one_active_per_user_item
    ON claims (item_id, claimant_id) WHERE status IN ('PENDING', 'APPROVED');
-- At most one approved claim per item: the last line of defence for "exactly one winner".
CREATE UNIQUE INDEX claims_one_approved_per_item ON claims (item_id) WHERE status = 'APPROVED';
-- "My claims", and the per-user limits (claims today, recent rejections)
CREATE INDEX claims_claimant_idx ON claims (claimant_id, created_at DESC);

-- The transactional outbox. A row is written in the same transaction as the event that causes it;
-- a background job sends it, retries with growing gaps, and records the result.
CREATE TABLE notifications (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    type        TEXT NOT NULL CHECK (type IN ('CLAIM_RECEIVED', 'CLAIM_APPROVED', 'CLAIM_REJECTED')),
    -- Short and free of personal details: the app fetches details over the API (decision 0006)
    title       TEXT NOT NULL,
    body        TEXT NOT NULL,
    -- IDs the app needs, e.g. {"itemId": "…", "claimId": "…"}
    data        JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- PENDING: waiting or retrying. SENT: reached at least one device. NO_DEVICE: nothing to send to.
    -- FAILED: gave up after the last attempt.
    push_status TEXT NOT NULL DEFAULT 'PENDING' CHECK (push_status IN ('PENDING', 'SENT', 'NO_DEVICE', 'FAILED')),
    attempts    INT NOT NULL DEFAULT 0,
    -- Earliest time the job may (re)try. While a send is in progress it is pushed ahead (a lease),
    -- so a crash mid-send leaves the row to be picked up again later instead of lost.
    next_try_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    sent_at     TIMESTAMPTZ,
    last_error  TEXT
);

-- The job's query: due rows still to send. Partial, so sent rows don't make it slower.
CREATE INDEX notifications_due_idx ON notifications (next_try_at) WHERE push_status = 'PENDING';
CREATE INDEX notifications_user_idx ON notifications (user_id, created_at DESC);
