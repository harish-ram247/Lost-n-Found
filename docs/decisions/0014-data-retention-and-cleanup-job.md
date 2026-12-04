# 0014. Data retention: delete items and photos 7 days after they expire

- **Status:** Accepted
- **Date:** 2026-12-04
- **Phase:** Phase 2
- **Area:** Security

## Context

An item leaves the feed 30 days after it is posted ([0010](0010-api-and-schema-conventions.md)), but until now its row and its photos ([0013](0013-photo-storage-and-access.md)) stayed on the server forever. Lost-and-found posts carry personal details: what someone owns, where they were, photos of their belongings. Keeping them with no end date means a growing pile of personal data that nobody needs, and it breaks the plan's promise that posts are "actually deleted".

## Options

**When to delete**

| Option | For | Against |
| :--- | :--- | :--- |
| **7 days after expiry** | Owners can still see in "My items" why their post left the feed; then it's gone | A week of data nobody else can see |
| At expiry | Least data kept | Posts vanish from "My items" without warning |
| Never (only hide) | Useful history for statistics | Personal data kept forever; against the plan |
| Soft delete (a `deleted_at` flag) | Can undo mistakes | Data still on the server; every query must filter it |

**How the job runs**

| Option | For | Against |
| :--- | :--- | :--- |
| **Spring `@Scheduled` inside the API, in batches, with `FOR UPDATE SKIP LOCKED`** | No extra service; safe if two API servers run it at once | Runs only while the API runs |
| A database job (`pg_cron`) | Runs even if the API is down | Can't delete photo files on disk; another extension |
| A separate worker service | Isolated from API load | Another thing to deploy, for one small job |

## Decision

- Every night at 03:30 India time, the API deletes items whose `expires_at` is more than **7 days** in the past, whatever their status.
- Deletion is a hard delete: the item row and its photo rows (via `ON DELETE CASCADE`), then the photo files after the transaction commits.
- The job works in batches of 100. Each batch is its own transaction that picks rows with `FOR UPDATE SKIP LOCKED`, so a second API server running the job at the same moment takes different rows instead of waiting or deleting twice.
- API responses include `deletesAt`, so the app can tell owners the exact date.
- An index on `expires_at` lets each batch find expired rows without scanning the whole table.

## Why

- Seven days balances transparency (owners see "Expired" and when it will be deleted) against keeping data no one needs.
- Hard delete means the data is really gone, which is the promise. Soft delete would keep the data and add a filter to every query.
- Small transactions hold locks briefly, so the feed stays responsive even if thousands of items expire at once.
- `SKIP LOCKED` is a standard way to share work between several workers with only the database, no extra coordination service.
- Deleting files after commit follows [0013](0013-photo-storage-and-access.md): a rolled-back batch keeps its files.

## Limitations and consequences

- **Backups still hold deleted data** until they are rotated. The retention period of backups must be set when hosting is chosen.
- **If the API is down at 03:30, that night's run is skipped.** The next run catches up, because it deletes everything past the cut-off, not just one day's worth.
- **Claims (Phase 3) will need a rule.** An item with an accepted claim may need to be kept longer as a record of the handover. This record will be superseded then.
- **No statistics survive.** If the pilot needs numbers (items returned per month), they must be counted before deletion, without personal details.
- A crash between the commit and deleting files leaves orphan files; a sweep for files with no row is still to be built.

## Revisit if

- Phase 3 claims need records kept for disputes.
- The pilot needs anonymous statistics.
- Students or staff ask for posts to stay longer (or shorter).

## Questions an interviewer might ask

- Why delete in batches instead of one big `DELETE`?
- What does `FOR UPDATE SKIP LOCKED` do, and what would go wrong without it if two servers ran the job?
- Why hard delete instead of a `deleted_at` column?
- Your job missed a night. What happens?
- Deleted data is still in your backups. Is that a problem?

## What I learned (fill in at the phase review)

-
