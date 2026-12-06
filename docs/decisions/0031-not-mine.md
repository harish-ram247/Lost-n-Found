# 0031. "Not mine": the lost report's owner rules out a pair, which disappears from both sides and is never alerted

- **Status:** Accepted
- **Date:** 2026-12-06
- **Phase:** Phase 4
- **Area:** Product, Backend, Client

## Context

Plan step 8: a "Not mine" button to record wrong matches. [0006](0006-notification-reliability-and-claim-abuse.md) wants it for two things:
- **Feedback:** the alert cut-off ([0029](0029-alert-threshold.md)) was chosen on synthetic data. "Not mine" taps on real alerts are the only measure of real precision we'll have.
- **Relief:** a wrong suggestion otherwise sits at the top of "Possible matches" until the item expires, and pushes the right one down.

The table design and API shape are costly to change once the pilot has collected data under them.

## Options

**Who can say it**

| Option | For | Against |
| :--- | :--- | :--- |
| **Only the owner of the lost report** | Only they know whether it's theirs; their answer is the precision signal | A finder can't tidy their own list |
| Either poster | Finders can hide lost reports that obviously aren't it | A finder's "not it" is a guess about a stranger's item, and would hide a real match from both |

**What it does to the pair**

| Option | For | Against |
| :--- | :--- | :--- |
| **Rules the pair out everywhere:** gone from the owner's list and the finder's, and never alerted | One meaning; the finder isn't shown an owner who has said no | One mistaken tap hides the true match from both, so undo matters |
| Hide only from the owner's list | Smallest change | The finder keeps seeing it; an alert could still fire for the pair later |

**Where to keep it**

| Option | For | Against |
| :--- | :--- | :--- |
| **A `not_mine` table: (lost item, found item, when)** | The primary key makes a second tap harmless; joins with `match_alerts` give the alert precision | One more table |
| A `feedback` column on `match_alerts`, as the plan sketched | No new table | Only covers alerted pairs; most suggestions are never alerted |

**Undo**

| Option | For | Against |
| :--- | :--- | :--- |
| **An inline "Hidden. Undo" line under the list, until the screen closes** | Simple; no snackbar host on this screen | Gone once you leave the screen |
| A list of hidden matches somewhere | Can be undone any time | More UI for a rare need |
| No undo | Simplest | A slip hides the real item for good |

## Decision

**API:**
- `PUT /api/items/{id}/matches/{matchId}/not-mine` records it. Answers 204, and repeating it is harmless.
- `DELETE` on the same path undoes it. Also 204, and harmless if there's nothing to undo.
- `{id}` must be the caller's own lost report: someone else's gets 403, and a found item gets 400.
- `{matchId}` must be a found item: a lost report gets 400, and a missing one gets 404.
- Staff can't say it for an owner: it's the owner's knowledge.

**Effect:** the shared candidate rule ([0028](0028-match-suggestions.md)) leaves out pairs in `not_mine`. So the pair is gone from:
- the owner's suggestions;
- the finder's suggestions;
- the alert job ([0030](0030-match-alerts.md)).

The next-best match moves up into its place.

**Storage:** V13 `not_mine (lost_item_id, found_item_id, created_at)`. The primary key is the pair, and both columns cascade when an item is deleted ([0014](0014-data-retention-and-cleanup-job.md)).

**App:**
- A "Not mine" button on each card under "Possible matches", on the user's own lost reports only.
- The card disappears at once, and a "Hidden "Wallet". Undo" line shows the last one hidden.
- If the request fails, the card comes back with the error.

**Measuring alert precision** in the pilot:

```sql
-- NULL until the first alert, rather than a division-by-zero error
SELECT count(*) FILTER (WHERE n.lost_item_id IS NOT NULL)::float / NULLIF(count(*), 0) AS not_mine_rate
FROM match_alerts a
LEFT JOIN not_mine n USING (lost_item_id, found_item_id)
WHERE a.notified;
```

## Why

- **Owner only:** "this isn't mine" is something only the owner knows, so it's the only feedback that measures precision. A finder's opinion would be a second guess on top of the model's.
- **Both sides:** once the owner has said no, showing the pair to the finder only invites a pointless claim conversation. Alerting for it later would be exactly the wrong alert the cut-off tries to avoid.
- **A table of its own:** "Not mine" applies to every suggestion, and only a few of them are alerted. The precision query still works by joining the two tables.
- **PUT and DELETE on one path:** both are idempotent, so a retry after a dropped connection can't double-count or fail. It's simpler than a POST that creates something with its own id.
- **Inline undo:** the slip happens right after the tap. That's when undo is needed, and it's cheap to offer there.

## Limitations and consequences

- **A lower bound on wrong alerts:** many people will ignore a wrong alert rather than tap "Not mine". The true precision is somewhere below the measured one.
- **Undo is only offered while the screen is open.** After that, a wrongly hidden match stays hidden. The owner can still find the item in the feed.
- **Finders get no way to tidy their list.** Fine for now: a finder's list matters less, because the owner is the one who acts.
- **Not used to retrain or retune anything automatically.** It's a number for a person to read at the pilot review.

## Revisit if

- **The "Not mine" rate on alerts is above 30%:** raise the cut-off ([0029](0029-alert-threshold.md)).
- **Owners ask to see hidden matches again:** add a "Hidden matches" list.
- **Finders ask to hide lost reports:** add a finder-only "hide" that affects only their list, and doesn't count as feedback.

## Questions an interviewer might ask

- How do you know whether your matching works on real data? (The "Not mine" rate on alerts, with the caveat that it undercounts.)
- Why can only the owner say "Not mine"?
- Why PUT and DELETE rather than POST?
- What happens to the alert job after someone says "Not mine"?
- Why not feed the "Not mine" pairs back into the model?

## What I learned (fill in at the phase review)

-
