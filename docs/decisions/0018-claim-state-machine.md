# 0018. Claims: a four-state machine, a finder's question, and desk staff decide items at the desk

- **Status:** Accepted
- **Date:** 2026-12-05
- **Phase:** Phase 3
- **Area:** Backend, Security, Product

## Context

Phase 3 lets an owner claim a found item. The claim has to be checked by someone who can tell a real owner from a guesser, and the item must go to exactly one person. [0006](0006-notification-reliability-and-claim-abuse.md) already set the spam limits. [0016](0016-staff-role-and-desk-custody.md) gave us desk staff and the `AT_DESK` custody, but left open who decides claims on items held at the desk.

We needed answers to four questions:
- What states can a claim be in?
- How does the claimant prove the item is theirs?
- Who decides?
- How do we guarantee one winner when two people press Approve at once?

## Options

**How the claimant proves it**

| Option | For | Against |
| :--- | :--- | :--- |
| **The finder writes a question; a person judges the free-text answer** | Works for any item; nothing secret stored; simple | The finder must judge; a poor question helps guessers |
| The finder stores an expected answer and the server compares | Automatic | Fuzzy matching on free text is unreliable; a stored answer is a secret that can leak; people still need to review mismatches |
| No question; the claimant just says "mine", then meets the finder | Easiest | Nothing stops guessers; finders meet strangers for nothing |

**Who decides a claim on an item held at the desk** (the open question from 0016)

| Option | For | Against |
| :--- | :--- | :--- |
| **Desk staff** | They hold the item and check student ID at handover; they don't depend on the finder answering | Staff need to use the app; the finder's knowledge of the item is lost |
| The finder, always | One simple rule | The desk can't hand over until the finder replies; finders who handed an item in have moved on |
| Either of them, first to act | Flexible | Two people act on one claim; less clear who is responsible |

**State changes in the API**

| Option | For | Against |
| :--- | :--- | :--- |
| **One POST per action (`/approve`, `/reject`, `/withdraw`)** | Each action has its own permission rule; easy to read in logs | More endpoints |
| `PATCH /claims/{id}` with `{status}` | One endpoint | Permission rules depend on which status you ask for; easy to get wrong |

## Decision

- **States:** `PENDING`, then `APPROVED`, `REJECTED` or `WITHDRAWN`. Only `PENDING` can change.
  - Approve and reject: the decider.
  - Withdraw: the claimant.
  - Approving one claim sets the item to `CLAIMED` and rejects every other pending claim with `decided_by = NULL`. These system closes don't count towards the claimant's rejection block.
- **The question:** found items have an optional `claim_question`. Without one, the server uses a default ("Describe something only the owner would know…"). The claim keeps a copy of the question it answered. No expected answer is stored.
- **Who decides (the owner's answer to the open question):** if the item is `AT_DESK`, any staff member or admin; otherwise the finder. This is one function, `ClaimRules.canDecide`. It's worked out on each request, not stored, so an item handed in to the desk after a claim moves to staff. The app never repeats the rule: `GET /api/items/{id}/claims` returns `canDecide`.
- **Who sees what:**
  - The decider sees every claim and answer.
  - A claimant sees only their own claim.
  - Everyone else sees nothing.
  - Emails are shown only after approval, and only to the two sides of that claim. For desk items, the claimant is told to bring their student ID and isn't given anyone's email.
- **One winner:**
  - Every create and decision locks the item row (`SELECT … FOR UPDATE`) before reading claims, so decisions on one item happen one at a time.
  - A partial unique index allows one `APPROVED` claim per item, and another allows one active claim per user per item.
  - Locks are always taken in the order user → item → claim, so two transactions can't deadlock.
- **Retries are safe:** repeating an action that already happened (approve an approved claim) returns 200 with no new notification. A conflicting one (reject an approved claim) returns 409.
- **Limits** (from 0006, in `app.claims`):
  - 5 claims a day per user;
  - 5 pending claims per item;
  - no new claim after a rejection on the same item;
  - 3 rejections in 7 days pause claiming.

  Limits return 429. The user's row is locked (`FOR NO KEY UPDATE`) while counting, so two requests at once can't both squeeze under a limit.

## Why

- A person judging an answer is how lost-and-found desks already work, and it avoids storing a secret. The copied question means the answer is always read against what was actually asked.
- Desk staff physically hold desk items and check ID at handover, so they can actually verify. Making the finder decide would leave the desk waiting on someone who has moved on. Keeping the rule in one server function makes it a one-line change if the pilot shows otherwise.
- The row lock makes concurrent approvals queue up. The unique index means even a future bug or a hand-written `UPDATE` can't create two winners: defence in depth.
- Idempotent actions matter on phones, where a request can succeed on the server but the reply is lost.

## Limitations and consequences

- **Answers are judged by people,** so a careless finder can approve a guesser. The student ID check at the desk only covers desk items.
- **No handover step yet.** `APPROVED` sets the item to `CLAIMED`; `RETURNED` (handed over) and undoing an approval come later.
- **An approved claim can't be withdrawn** in this slice. A mistaken approval needs the item reposted.
- **Deleting an item deletes its claims** (`ON DELETE CASCADE`), including pending ones, without telling the claimants. Fine for the retention rule in 0014; revisit if it confuses people.
- **All staff are told about each desk claim.** Fine for one desk with a few staff; noisy for many.
- **The finder sees the claimant's email after approval.** This is needed for a handover, but it is personal data shared with a stranger.
- **The question is public** to signed-in users. A badly written question can give the answer away; the app warns finders.

## Revisit if

- Pilot shows desk staff don't use the app: the finder (or "either") may need to decide desk items. Change `ClaimRules`.
- Many approvals turn out wrong: add a handover check (a code shown to the claimant), or require desk handover for valuable categories (0006).
- Several desks: notify only the desk that holds the item.

## Questions an interviewer might ask

- Two staff press Approve on different claims at the same moment. Walk me through what happens in the database.
- Why lock the item row and also have a unique index?
- How do you avoid deadlocks when different requests lock different rows?
- Why POST to action URLs instead of PATCHing a status field?
- What makes your approve endpoint safe to retry?
- Why not store the right answer and compare automatically?
- How do you stop someone guessing their way to a free phone?
- What personal data does a claim expose, to whom, and when?

## What I learned (fill in at the phase review)

-
