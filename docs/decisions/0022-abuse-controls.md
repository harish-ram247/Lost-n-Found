# 0022. Abuse controls: per-user rate limits, reports that hide after three, and staff blocks

- **Status:** Accepted
- **Date:** 2026-12-05
- **Phase:** Phase 3
- **Area:** Security, Backend, Product

## Context

Phase 3 ends with "rate limits, abuse reporting and a minimal admin screen". It's done when we can say how fake claims, scraping and exposure of personal details are each limited.

[0006](0006-notification-reliability-and-claim-abuse.md) planned a report button, staff who "see accounts with many rejections or reports and can block them", and staff who can lift a claim pause. [0012](0012-photo-processing-and-privacy.md) left photo uploads unlimited, though each decode takes about 100 MB. Until now, the only abuse limits were the claim rules ([0018](0018-claim-state-machine.md)).

The user decided three product questions:
- **Hiding:** a post reported by 3 different people is hidden until staff review it.
- **Who blocks:** staff and admins.
- **What a block does:** a blocked user can browse, but can't post, claim, upload or report.

## Options

**Rate limits**

| Option | For | Against |
| :--- | :--- | :--- |
| **Token bucket per user, in memory, written by hand** | Allows short bursts (scrolling the feed loads 20 photos at once); about 60 lines; easy to explain | Forgotten on restart; each server counts separately |
| Bucket4j library | Well tested, and can store buckets in Redis later | A dependency hiding the one algorithm worth understanding |
| Count requests in Postgres | Survives restarts and works across servers | A database write on every request, reads included |
| Per IP address | Works before sign-in | Hundreds of students share one campus Wi-Fi address |
| Fixed window ("100 per minute") | Simplest | Allows double the rate at a window boundary; no smooth refill |

**Reported posts**

| Option | For | Against |
| :--- | :--- | :--- |
| **Hide after reports from 3 different people, until staff restore or remove** | Junk disappears fast, and one person alone can't hide anything | Three friends could hide a genuine post until staff restore it |
| Stay visible until staff act | Can't be misused | Junk stays up until someone at the desk looks |
| Hide after one report | Fastest | Anyone can hide anything |

**Blocks**

| Option | For | Against |
| :--- | :--- | :--- |
| **`blocked_until` and a reason on `users`; checked in each write path; browsing still allowed** | They can follow claims already made; time-limited by default; they see why | Every new write path must remember the check |
| Every call returns 403 | One check in one place | Locks them out of their own claims and notifications |
| Disable the Firebase account | Stops sign-in completely | Needs the Admin SDK and a service-account key; hard to undo; no time limit |

## Decision

**Rate limits**
- Applied by a Spring MVC interceptor after the token check, so each request is limited per signed-in user, never per IP address.
- Three buckets per user:
  - **reads** (GET): 300 a minute;
  - **writes** (POST, PUT, DELETE): 30 a minute;
  - **photo uploads:** 20 an hour.
- A full bucket allows a burst; then tokens refill evenly.
- Over the limit: `429` with `Retry-After` and a problem-details message.
- Settings are under `app.rate-limits`. Tests turn the limiter off in the shared app and test it directly with a clock the test moves.

**Reports**
- `POST /api/items/{id}/reports {reason, note?}`. The reasons are spam, offensive, fake, personal details, or other.
- Rules:
  - one report per person per item, ever (a unique constraint);
  - you can't report your own item;
  - at most 10 reports a day;
  - a blocked user can't report.
- **Hiding:** when an item reaches 3 open reports, `items.hidden_at` is set. Locking the item row means it's hidden exactly once.
  - The item leaves the feed.
  - Anyone but its poster and staff gets 404 on its page and on claiming.
  - Staff get one grouped `ITEMS_HIDDEN` notification ([0021](0021-grouped-claim-alerts.md)).

**Staff tools (`/api/admin/*`, a staff screen in the app)**
- **Review queue:** items with open reports, hidden ones first.
  - Each shows the reasons and notes, and the poster's email.
  - It never shows who reported.
- **Restore:** un-hides the item and dismisses its reports. The same reporters can't report it again.
- **Remove:** the existing staff delete.
- **Users:** shows users who are blocked, or have 2 or more rejected claims in the claim window, or 2 or more open reports against their posts. Staff can also look anyone up by email.
- **Block:** 1–365 days, with a reason the user sees.
  - Staff and admins can block members.
  - Nobody can block staff (roles change through [0016](0016-staff-role-and-desk-custody.md)'s script) or themselves.
- **Unblock:** ends the block and lifts the automatic claim pause (`users.claims_reset_at`): rejections before then stop counting.
- **Log:** every action (hide, restore, remove, block, unblock) writes a row to `moderation_log` in the same transaction. The actor is null for the automatic hide. The log has no foreign key to the item, so it outlives a removed post.

**App**
- A "Report this post" dialog on the item page.
- On hidden items, a notice for the poster and a Restore button for staff.
- In the feed, a blocked user sees a banner explaining the block, and staff see a shield icon that opens the staff screen (Reports and Users tabs).

## Why

- **A token bucket** allows the burst a real person makes (opening the feed fetches many thumbnails) while capping the steady rate a script needs. The algorithm is small enough to write and test by hand, and that understanding is what an interview asks about.
- **In memory, not Redis:** one server; plan.md already defers Redis until there are several. A restart resetting the counts is harmless.
- **Per user, not per IP:** sign-in is required and limited to the campus email domain, so a user ID is a real person. Requests without a valid token never reach the limiter.
- **Hide at 3:** removing junk shouldn't wait for the desk to be open. A hide is reversible and never deletes anything; three different verified accounts are needed, and staff are notified at once.
- **Reporters stay anonymous** to staff and posters, so people aren't afraid to report a classmate.
- **Blocks are time-limited and visible** to the blocked user. A mistaken block costs days, not an account, and they know to go to the desk.
- **Logging in the same transaction** as each action means no moderation action exists without its record, as with the outbox.

### How the three risks are limited (the Phase 3 "done when")

| Risk | Limits |
| :--- | :--- |
| **Fake claims** | Campus email; one active claim per user per item; 5 claims a day; 5 pending per item; no re-claim after rejection; a pause after 3 rejections in a week; the finder's question; desk ID check for valuable items; staff see repeat offenders and block them ([0006](0006-notification-reliability-and-claim-abuse.md), [0018](0018-claim-state-machine.md), this record) |
| **Scraping** | Every endpoint needs a verified campus account; pages of at most 50; 300 reads a minute per user; API docs off in production ([0015](0015-api-docs-springdoc.md)). Above all, there's little worth scraping: no names or emails on items, and photos stripped of location data ([0012](0012-photo-processing-and-privacy.md)) |
| **Exposure of personal details** | Items never carry the poster's identity. Emails are shared only between the two people in an approved claim. Pushes carry no personal details. Photo metadata is stripped. Items, photos and notifications are deleted on a schedule ([0014](0014-data-retention-and-cleanup-job.md), [0020](0020-notification-list-and-dedup.md)). A post that exposes someone can be reported as "personal details" and is hidden at 3 reports |

## Limitations and consequences

- **Rate limits are per server and forgotten on restart.** Two servers would each allow the full rate. Fine for one server.
- **A determined member can still scrape** the whole feed slowly: about 15,000 items an hour at the read limit. The protection that matters is that there's little personal data to take.
- **Three accounts working together can hide a genuine post** until staff restore it. Their reports are logged, they can't hide it again, and staff can block them.
- **Staff see the poster's email.** They're trusted desk staff, and they need it to act. They never see who reported.
- **Every write path must call `requireNotBlocked()`.** A new endpoint that forgets it lets a blocked user through. Tests cover the current four (post, claim, upload, report).
- **The moderation log is never deleted.** It holds user IDs, not names. Add a retention rule if that's a concern.
- **The staff screen is minimal:**
  - no paging (50 items, 50 users);
  - no history view of the log (read it in SQL);
  - no way to hide a post by hand, only remove it.
- **"Report" means two things in the app:** a lost/found report and an abuse report. The dialog says "Report this post" to keep them apart.

## Revisit if

- **More than one server,** or limits need to survive restarts: move the buckets to Redis (Bucket4j supports it).
- **Pilot data shows** real users hitting the read limit, or scripts getting under it: tune `app.rate-limits`.
- **Hides from groups** working together on genuine posts happen: raise the threshold, or count only reporters whose accounts are older than a week.
- **Staff want a history** of actions, or more than 50 items in the queue.

## Questions an interviewer might ask

- What's a token bucket, and how is it different from a fixed window?
- Why rate-limit per user rather than per IP?
- What happens to your rate limits with two servers?
- How do you stop one person hiding any post they don't like?
- What makes "hide at 3 reports" happen exactly once under concurrent reports?
- Why is a block time-limited, and why can a blocked user still browse?
- How do you make sure a moderation action is never missing from the log?
- How have you limited fake claims, scraping and exposure of personal details? (The table above.)

## What I learned (fill in at the phase review)

-
