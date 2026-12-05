# 0021. Grouped claim alerts: one push per item until the decider has looked

- **Status:** Accepted
- **Date:** 2026-12-05
- **Phase:** Phase 3
- **Area:** Backend, Product

## Context

[0006](0006-notification-reliability-and-claim-abuse.md) said to notify the finder on the first claim and group later ones, so a popular item (or a spammer working around the per-user limit) can't flood the finder's phone. Before this change, each claim wrote its own notification and push ([0018](0018-claim-state-machine.md), [0019](0019-notification-outbox.md)). The per-item limit caps pending claims at 5, but that is still 5 pushes, and staff get one for every claim on every desk item.

We needed to decide what "grouped" means: grouped by time, or by whether the person has seen it.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| **Fold into the decider's unread notification for the item; push again only after they've read it** | Ties pushes to attention: no new push until they've looked; no timers; easy to explain | Someone who never opens the app gets only one push per item |
| A time window (one push per item per hour) | Familiar | Pushes again while the first is still unread; needs a window to tune |
| A digest job (every N minutes, "3 new claims") | Fewest pushes | Delays the first alert, which is the one that matters; a second job to run |
| Leave one notification per claim | Simplest | The flood 0006 warned about |

## Decision

- **V9:** `notifications.group_key` (e.g. `claims:<item id>`) and `group_count`. A partial unique index allows one *unread* notification per user per group.
- **`NotificationOutbox.enqueueGrouped`:**
  - **No unread notification in the group:** insert one ("New claim … Check their answer."), which is pushed.
  - **One exists:** add one to its count, and change the text to "N people say … is theirs. Check their answers." Its `push_status` is left alone: if the push went out, it isn't sent again; if it's still waiting, it goes out with the new count.
  - **Once the user reads it** (the list marks it read, [0020](0020-notification-list-and-dedup.md)), the next claim starts a new notification and a new push.
- **Each decider has their own group.** Each staff member is grouped separately, so one staff member reading doesn't silence the others.
- **Race safety:** the update locks the row, and the insert uses `ON CONFLICT … DO NOTHING` against the partial index, with a second update attempt if it lost a race. The item lock in `ClaimService.create` already runs claims on one item one at a time; this also holds for any future caller without that lock.
- Only claim alerts are grouped. Decisions go to the claimant one by one, because each one matters.

## Why

- A push is for "come and look". Once you've been told and haven't looked yet, another push adds noise, not information. The list shows the current count.
- Grouping by "read or not" needs no timer or window to tune, and no extra job.
- The database enforces "one unread group" with an index, the same pattern as the claim limits: rules that must always hold live in the schema.

## Limitations and consequences

- **A finder who ignores the app** gets one push per item, however many claims arrive. That's acceptable: the claims wait, and the pending limit caps them at 5.
- **The grouped notification keeps the first claim's time** (`created_at`), so it doesn't move to the top of the list. The badge and the unread highlight still show it.
- **`data.claimId` points to the latest claim.** The app only uses `itemId`.
- **No mute yet.** 0006 also mentions letting a finder mute an item; not built.
- **Dismissing the push from the notification shade doesn't count as read;** only opening the list does.

## Revisit if

- Finders say they miss claims after the first: add a reminder push after some hours while claims stay pending.
- Many staff: send desk alerts to the desk on duty instead of grouping per staff member.

## Questions an interviewer might ask

- How do you stop a popular item spamming the finder's phone?
- Why group by "unread", not by time?
- How does `INSERT … ON CONFLICT` work with a partial unique index, and why do you need a retry loop?
- What happens when a claim arrives while the job is sending the first push?
- Where else could you use this pattern? (Comment notifications, chat messages, "N people liked your post".)

## What I learned (fill in at the phase review)

-
