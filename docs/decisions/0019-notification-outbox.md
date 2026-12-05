# 0019. Notification outbox: saved with the event, sent by a polling job with leases and backoff

- **Status:** Accepted
- **Date:** 2026-12-05
- **Phase:** Phase 3
- **Area:** Backend

## Context

Claims need two notifications: one to the decider when a claim arrives, and one to the claimant when it's decided. [0006](0006-notification-reliability-and-claim-abuse.md) chose a transactional outbox. [0017](0017-push-notifications-fcm.md) built the FCM sender but sent inside the request, with no retries, and said real notifications must leave the request path.

Sending from the request has two failure modes:
- the claim commits but the send fails (FCM down, server restarts), and the notification is lost;
- the send succeeds but the transaction then rolls back, so someone is told about a claim that doesn't exist.

It also makes the user wait for FCM.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| **Outbox table + scheduled polling job in the API** | One database, no new infrastructure; the notification commits or rolls back with the claim; easy to test | Polling delay (seconds); the job runs in the API process |
| Send after commit (`@TransactionalEventListener(AFTER_COMMIT)`) | Instant; no polling | A crash between commit and send still loses it; no retries without more code |
| Message broker (RabbitMQ, Kafka) | Scales; standard for many services | New infrastructure to run; still needs an outbox to publish atomically; far too much for one campus |
| Postgres `LISTEN/NOTIFY` to wake the job | Lower delay than polling | Notifications are lost if nobody is listening; still need the polling fallback |

## Decision

- **Table `notifications`**:
  - who it's for, type, title, body, and a JSON `data` of IDs;
  - push tracking: `push_status` (`PENDING`, `SENT`, `NO_DEVICE`, `FAILED`), `attempts`, `next_try_at`, `sent_at`, `last_error`.
- **Writing:** `NotificationOutbox.enqueue` is `@Transactional(propagation = MANDATORY)`. It joins the caller's transaction, and throws if there isn't one, so a notification can't be saved apart from its event.
- **Sending:** `NotificationOutboxJob` runs every 10 seconds (`app.outbox.poll-delay`).
  - **Lease:** one SQL statement takes due rows with `FOR UPDATE SKIP LOCKED`, bumps `attempts`, and moves `next_try_at` 2 minutes ahead. That short transaction commits before anything is sent, so no database lock is held during network calls.
  - **Send:** to each of the user's devices through `PushSender`. Each message carries `notificationId` and `type` in `data`.
  - **Record the outcome:**
    - any device reached: `SENT`;
    - no devices, or all gone: `NO_DEVICE`;
    - otherwise retry after 30 s, doubling each time up to 1 hour;
    - after 6 attempts: `FAILED`.
  - If the server dies mid-send, the lease runs out and the row is taken again.
- **Notifications off:** if there's no FCM key, the job does nothing, so rows keep all their attempts until it's switched on.
- **Content:** a short line and IDs only; the item title, which is public in the feed, is the only user text. No emails or answers.
- **Scheduling switch:** renamed `app.cleanup.enabled` to `app.jobs.enabled`, because it turns on all scheduled jobs. Tests set it to false and call `run()` directly.

## Why

- The outbox makes "claim saved" and "notification owed" one atomic fact. Whatever crashes afterwards, the row is still there.
- Leases rather than holding locks: talking to FCM can take seconds, and a transaction held open that long would hold row locks and a pooled connection.
- `SKIP LOCKED` lets a second API instance share the work without double-sending, ready for when we deploy more than one.
- Exponential backoff stops us hammering FCM during an outage, and a cap means a recovered FCM is used within an hour.
- Polling every 10 s is a few cheap index scans a minute (a partial index covers only `PENDING` rows). A lost item isn't urgent enough to need a broker.

## Limitations and consequences

- **At least once, not exactly once.** A crash after FCM accepted a message but before `SENT` was written means it is sent again. Partial success also counts as `SENT`, so a device that failed isn't retried. The app must ignore repeated `notificationId`s; that is the next slice ("app fetches unread notifications on open and ignores duplicates by ID").
- **Up to ~10 s delay**, plus backoff during outages.
- **No grouping yet.** Five claims on one item mean five notifications to the finder. Grouping is the next plan item.
- **The table grows.** Rows go when the user is deleted; a retention rule for old sent rows is still needed (with the in-app list, which will want to keep them a while).
- **A long-running batch could outlive its lease** (2 min for 50 rows). Then another instance could send a row twice. That's acceptable under at-least-once, but keep batches small.

## Revisit if

- More than a few API instances, or notification volume makes polling costly: wake the job with `LISTEN/NOTIFY`, or move to a queue.
- Users complain about duplicates or delays.
- FCM changes its error model (see 0017).

## Questions an interviewer might ask

- What problem does a transactional outbox solve? Why not send after commit?
- Your job crashes after sending but before recording it. What does the user see?
- What does `FOR UPDATE SKIP LOCKED` do, and why is it good for job queues?
- Why release the lock before calling FCM? What is the lease for?
- How do you test "a crash loses nothing"?
- What does `Propagation.MANDATORY` guarantee?
- How would this change with Kafka? (You'd still need the outbox: a relay publishes from it.)

## What I learned (fill in at the phase review)

-
