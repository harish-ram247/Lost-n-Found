# 0020. Notification list: the outbox rows are the inbox, duplicates replaced by tag, kept 30 days

- **Status:** Accepted
- **Date:** 2026-12-05
- **Phase:** Phase 3
- **Area:** Backend, Client

## Context

The outbox ([0019](0019-notification-outbox.md)) sends at least once. That leaves two gaps:
- **Missed pushes:** a push can fail, the user may have no device registered, or someone else may be signed in on the shared phone. The phone test showed both claim notifications ending as `NO_DEVICE`. The person must still find out.
- **Repeated pushes:** a retried send can reach a phone twice. [0006](0006-notification-reliability-and-claim-abuse.md) asked the app to ignore repeats by ID.

When Android's app is in the background, Android itself shows FCM "notification" messages, and none of our code runs. So de-duplication that lives only in app code can't cover the background case.

## Options

**Where the list lives**

| Option | For | Against |
| :--- | :--- | :--- |
| **Reuse the outbox rows, add `read_at`** | One table; every notification sent is listed; nothing to keep in step | Mixes delivery fields with inbox fields |
| A separate `inbox` table written alongside the outbox | Clean split | Two rows per event; they can disagree |
| Store notifications only on the phone (Room) | Works offline | Lost on reinstall; misses anything whose push never arrived, which is the whole problem |

**De-duplicating pushes**

| Option | For | Against |
| :--- | :--- | :--- |
| **Android notification `tag` = notification ID** | Android replaces instead of adding, even when it shows the push itself in the background; no storage | Only covers the notification shade; the list needs its own check |
| Data-only messages, with the app remembering shown IDs | Full control | The app must build every notification, background delivery is less reliable, and we'd need a store of shown IDs |
| Ignore it | Simple | Users see doubles after a retry |

## Decision

- **V8:** `notifications.read_at`, a partial index of unread rows per user, and an index on `created_at` for cleanup.
- **API:**
  - `GET /api/me/notifications?limit=50` returns your newest notifications and `unreadCount`;
  - `POST /api/me/notifications/read {ids}` marks the read ones (1 to 100 IDs, only yours, and repeating it is harmless).
- **Pushes:** each push carries `android.notification.tag` = its notification ID. In the foreground, `PushService` shows it with the same tag. A second delivery replaces the first.
- **App:**
  - A bell with an unread badge in the feed.
  - The count is fetched each time the app comes to the front, and when a push arrives while it's open. It's cleared at sign-out.
  - Opening the list marks what it shows as read; the unread ones stay highlighted until the next visit.
  - The list drops repeated IDs (`distinctBy`).
  - Tapping a row opens its item.
- **Retention:** the nightly cleanup deletes notifications more than 30 days old (`app.cleanup.notification-days`).

## Why

- The outbox row already is the notification. Reading it back means "sent" and "listed" can't disagree, and there's no second write to forget.
- The tag fixes duplicates where they actually appear (the notification shade), including in the background, where our code never runs. The ID still lets the list ignore repeats.
- Fetching on resume, not only at cold start, covers the common case of an app left in memory.
- Marking read on open is how most apps behave, and it keeps the API to one call.
- 30 days: claims resolve in days, and keeping everyone's claim history forever isn't needed.

## Limitations and consequences

- **The badge can be stale** while the app is open and a push is missed: it updates on the next resume.
- **Opening the list marks everything read,** even notifications the user scrolled past without looking at. Fine for a short list.
- **No paging:** the newest 50 only. With 30-day retention and claim limits, users won't reach that.
- **Rows link to items** that may since have been deleted; the item page then says "Item not found".
- **Tapping a system notification** opens the app at the feed, not at the item. Deep links come later.
- **Pending pushes are deleted too** if they're older than 30 days. A notification that old isn't worth sending.

## Revisit if

- People miss notifications because the badge is stale: poll while the app is open, or refresh on a data message.
- Users want to keep their history: separate the inbox from the outbox and keep it longer.
- Deep links from the notification shade are needed.

## Questions an interviewer might ask

- If the push fails, how does the user still find out?
- How do you stop a retried push showing twice when your app isn't even running?
- Why reuse the outbox table instead of a separate inbox?
- How do you make sure one user can't mark another's notifications as read?
- Why mark as read on the server, not just on the phone?
- What would you change for millions of users? (Paging, a separate inbox table, an unread counter column instead of a count query.)

## What I learned (fill in at the phase review)

-
