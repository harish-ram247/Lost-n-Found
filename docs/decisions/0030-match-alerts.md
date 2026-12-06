# 0030. Match alerts: a job checks each newly embedded item once, alerts lost-report owners through the outbox, at most 3 a day per report

- **Status:** Accepted
- **Date:** 2026-12-06
- **Phase:** Phase 4
- **Area:** Backend, Product

## Context

Plan step 7: two tiers. Strong matches send a push notification; possible matches only appear in the app. [0029](0029-alert-threshold.md) set the line between them at a HYBRID score of 0.85. [0006](0006-notification-reliability-and-claim-abuse.md) set the limits: about 3 alerts per lost report per day, never twice for the same pair, and none once the item is claimed.

Suggestions in the app ([0028](0028-match-suggestions.md)) are worked out when the owner opens their item. Alerts can't wait for that: they're for owners who aren't looking. So something has to notice the new pair. The natural moment is when the second item of a pair gets its vector, since a pair can only be scored once both have one ([0026](0026-embedding-pipeline.md)).

These choices are costly to change: they add a table, change when people are interrupted, and every alert already sent stays sent.

## Options

**When to look for strong pairs**

| Option | For | Against |
| :--- | :--- | :--- |
| **A separate job: every item whose vector hasn't been checked yet is checked once** | The embedding job stays about embeddings; a crash mid-check leaves the item unchecked, to be tried again; catches up after an ML outage on its own | A second job; a few seconds more delay |
| Inside the embedding job, right after saving a vector | No extra polling | Mixes two jobs; a failed alert check would hold up embeddings |
| When the item is posted | Immediate | The item has no vector yet, so only the text fallback could be used, and its scores aren't on the 0.85 scale |
| A nightly batch | Simple | An owner hears about their wallet the next day |

**Which side is told**

| Option | For | Against |
| :--- | :--- | :--- |
| **Only the owner of the lost report, whichever item arrived second** | The owner is the one waiting; a finder just needs to hand it in | An owner who posts a lost report after the item was found is told by push too, though they may still be in the app |
| Both sides | Finders could nudge owners | Finders get pushes about strangers' items: noise, and a way to probe who lost what |

**The daily cap**

| Option | For | Against |
| :--- | :--- | :--- |
| **3 pushes per lost report in any 24 hours; pairs over the cap are recorded but not pushed** | Bounds the worst case (a run of look-alike umbrellas); the pair still shows under "Possible matches" | A 4th true match in a day isn't pushed |
| Group them like claim alerts ([0021](0021-grouped-claim-alerts.md)): one push until read | Fewer pushes | Folds different found items into one notification, so tapping it can't open one match; more moving parts |
| No cap | Never misses one | The plan's top risk: too many weak alerts and people switch notifications off |

**What to store**

| Option | For | Against |
| :--- | :--- | :--- |
| **`match_alerts`: one row per strong pair, with score, model and whether it was pushed** | "Never twice" is a primary key; the cap is a count; precision can be measured later | Only strong pairs; "Not mine" on a weaker suggestion needs its own table (step 8) |
| The plan's `match_suggestions` for every pair shown | One table for everything | Suggestions are worked out per request ([0028](0028-match-suggestions.md)); storing every one would be a copy to keep in sync |

## Decision

**A `MatchAlertJob`**, every 5 seconds, takes up to 50 vectors whose `alerts_checked_at` is empty. Each item is checked in its own transaction:

1. **Mark the vector checked.** The `UPDATE ... WHERE alerts_checked_at IS NULL` doubles as a lock: if a second server got there first, it changes no row and we skip.
2. **Check the item can still match:** it must be open, visible and unexpired. If not, it stays checked and nothing is sent.
3. **Score its top 20 candidates** (`alert-candidates`, kept apart from the app's page size) with the same HYBRID query as suggestions, and keep those at or above `alert-threshold`.
4. **For each strong pair**, oriented as (lost report, found item), in order of the lost report's id:
   - lock the lost report's row, so two found items arriving at once can't both slip under the cap;
   - count the pushes for that report in the last 24 hours;
   - insert the pair into `match_alerts`, with `notified` true if the count is under `alerts-per-day` (3). If the pair is already there, stop: never twice;
   - if notified, put a `MATCH_FOUND` notification in the outbox ([0019](0019-notification-outbox.md)) for the lost report's owner.

Steps 1 to 4 commit together, or not at all.

**The notification:**
- It reads: "Possible match: Someone found something that looks like your "Black wallet". Check if it's yours."
- `itemId` is the lost report, so tapping it opens the screen with "Possible matches". `matchItemId` is the found item.
- The app needs no change: it already stores notification types as text and opens `itemId`.

**On deploy:** the migration marks every existing vector as checked, so the first run doesn't alert for pairs that have sat in the app all along.

**Settings:** `app.matching.alerts-per-day` (3), `app.matching.alert-candidates` (20), `app.matching.alert-poll-delay` (5 s).

## Why

- **A separate job checking each vector once** fits "a pair is scored when its second item gets a vector". The item embedded later finds the earlier one. If both are embedded in the same batch, the first one checked finds the other, and the primary key stops the second check alerting again.
- **Marking checked first, in the same transaction:** if the check fails, everything rolls back, and the item is tried again on the next run. If it succeeds, it's never checked again.
- **Only owners are told:** they're the ones who need to act. A finder learning by push that someone lost something like what they found adds nothing they can do.
- **Cap with a row lock:** counting and inserting without the lock lets two concurrent checks both see 2 and both send a 3rd. Locking the lost report's row makes them take turns. The lock is held for milliseconds. Locks are always taken in id order: if one check locked A then B while another locked B then A, each would wait for the other (a deadlock).
- **Recording pairs over the cap:** otherwise the next run, or the next day, would push a stale match. "Never twice" covers "never late" too.
- **Top 20:** with a cap of 3, a found item matching more than 20 lost reports at 0.85 or more means something is wrong with the item, not a reason for 20 pushes.

## Limitations and consequences

- **A 4th strong match in a day isn't pushed,** only shown in the app. With 0.87 precision that's rare and acceptable.
- **An item hidden when it's checked is never alerted for,** even if staff later restore it. It still shows in the app.
- **Changing the model starts unchecked rows for every item,** which would alert for old pairs. The migration that switches models must mark them checked, as V12 does.
- **Alerts wait for vectors:** while the ML service is down, no alerts go out. They catch up a few seconds after it's back, and posting is never blocked.
- **Precision on real posts is unknown** until the pilot. `match_alerts` keeps every alert with its score, so step 8's "Not mine" can be counted against it.
- **The owner's own item title appears in the push,** as in claim alerts. It's their own words, but it shows on the lock screen.

## Revisit if

- **"Not mine" on alerts is above 30%** during the pilot: raise the cut-off ([0029](0029-alert-threshold.md)), or lower the cap.
- **Owners say they missed a match** that was over the cap: raise it, or group the extra ones.
- **More than one server runs the job:** the check-first UPDATE and the row lock already allow that. Measure before adding anything.
- **Thousands of open items:** scoring each new item against all of them is an exact scan; then consider an HNSW index ([0025](0025-embedding-model.md)).

## Questions an interviewer might ask

- How does a new found item lead to a notification on the owner's phone? (Post, then the embedding job, then the alert job, then the outbox, then FCM.)
- How do you make sure the same pair is never alerted twice, even with two servers? (The primary key on the pair, and a check-first UPDATE that only one server can win.)
- How do you stop two concurrent checks both slipping under the daily cap? (Lock the lost report's row before counting.)
- Could those locks deadlock? (Not while every check takes them in the same order, by id.)
- What happens if the server crashes halfway through a check? (One transaction: nothing is saved, and the item is checked again.)
- Why not alert when the item is posted?
- Why didn't old items trigger alerts when you deployed this?

## What I learned (fill in at the phase review)

-
