# 0006. Alert threshold, reliable delivery and claim spam limits

- **Status:** Accepted
- **Date:** 2026-12-03
- **Phase:** Before Phase 0 (built in Phases 3–4)
- **Area:** Product, Backend, Security

## Context

[0005](0005-notifications-and-staff-role.md) put notifications in the core build and left three open questions:

1. When is a match good enough to notify the owner?
2. What happens if the phone is offline when a notification is sent?
3. How do we stop someone spamming claims, which would flood finders with alerts?

All numbers below are starting values to tune during the pilot, not measured results.

## Options

| Question | Options considered | Chosen |
| :--- | :--- | :--- |
| Alert threshold | A fixed guess (say 0.8); alert on every match; a cut-off chosen from measured precision and recall | Measured cut-off, plus two tiers |
| Offline delivery | Send directly from the request and hope; rely only on FCM's storage; save in the database first and send from a background job | Save first, send from a background job (outbox) |
| Claim spam | Trust users; rate limits only; layered limits, grouped alerts and staff review | Layered approach |

## Decision

### 1. Alert threshold

- **Hard rules first:** same or related category, and found after lost (with a little slack). Matches that fail are never shown.
- **Cut-off from data:** on the labelled test set, compute precision and recall at each possible cut-off. Choose the lowest cut-off with about 70% precision, and confirm on the held-back pairs.
- **Two tiers:**
  - **Strong match** (above the cut-off): push notification.
  - **Possible match** (lower): shown in the app's "possible matches" list only, no notification.
- **Limits:** at most about 3 alerts per lost report per day; never alert twice for the same pair; stop once the item is claimed.
- **Feedback:** a "Not mine" button records wrong matches. Track alert precision during the pilot and adjust.
- **Tied to the model:** store the model name with each score. A new model means choosing the cut-off again.

### 2. Reliable delivery (transactional outbox)

- Write the notification row **in the same database transaction** as the event that caused it, such as a new claim.
- A background job sends unsent rows through FCM, retries with growing gaps, and records attempts and the time sent.
- When the app opens, it fetches unread notifications from the API. A missed push is never a lost notification.
- Every notification carries its database ID. The app ignores IDs it has already shown, because a retry may deliver the same one twice.
- Re-register the device token on app start and when FCM issues a new one. Delete tokens FCM reports as invalid.
- Messages carry no personal details, only a short line and an ID. The app fetches details over the authenticated API.

### 3. Claim spam

| Layer | Rule |
| :--- | :--- |
| Identity | Only verified campus-email accounts can claim |
| Database | One active claim per user per item (unique index) |
| Per user | About 5 claims a day, counted with a database query |
| Per item | About 5 pending claims at once |
| After rejection | No second claim on the same item; several rejections in a short time block claiming for a while |
| Guessing | Claimants never see others' answers; a rejection reveals nothing |
| Finder alerts | Notify on the first claim, then group later ones; the finder can mute an item |
| Staff | Report button; staff see accounts with many rejections or reports and can block them |
| Valuable items | Phones, wallets and ID cards are handed over at the desk with a student ID check |

## Why

- **A measured cut-off** can be defended in an interview; a guessed one can't. Favouring precision protects trust, and the second tier means a missed alert isn't a lost match.
- **The outbox** means a notification can't be lost when FCM is down or a phone is offline, because the database is the source of truth. It's a standard pattern worth knowing.
- **Layered spam limits** mean no single rule has to be perfect. Database checks are enough at campus scale, so Redis stays deferred.

## Limitations and consequences

- **A small test set gives a rough cut-off.** About 100 pairs can't pin down precision exactly. State this, and retune with pilot data.
- **The 70% target is a judgment,** not derived from data. Pilot feedback should confirm or change it.
- **Alerts can be delayed** by up to one run of the background job. Acceptable here; a lost item isn't an emergency.
- **Duplicates are possible.** Delivery is "at least once", so the app must ignore repeats.
- **Limits can block honest users,** such as a student who lost several things at once. Staff can lift a block.
- **New work:**
  - Phase 3: the outbox job, claim limits and grouped alerts.
  - Phase 4: a match suggestions table, the two tiers and the "Not mine" button.
  - Data model: delivery-tracking fields on notifications.

## Revisit if

- Pilot alert precision falls well below the target, or users turn notifications off.
- The background job's delay becomes a complaint.
- Real abuse gets past the limits, or honest users keep hitting them.
- The system grows beyond one server, where database-counted limits and a single job may need Redis or a queue.

## Questions an interviewer might ask

- How did you decide when a match is good enough to notify someone?
- What if the notification is sent but the device is offline?
- How do you stop someone spamming claims to trigger alerts?
- Why not send the notification directly in the request handler?
- What does "at least once" delivery mean, and how does the app cope with duplicates?
- How would this change at 50 campuses?

## What I learned (fill in at the phase review)

-
