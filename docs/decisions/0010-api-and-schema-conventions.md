# 0010. API and database conventions

- **Status:** Accepted
- **Date:** 2026-12-03
- **Phase:** Phase 2
- **Area:** Backend, Database

## Context

The first tables and endpoints set patterns that every later feature copies. Changing them later means migrating data and updating the app, so they're worth choosing deliberately.

## Decisions

| Topic | Choice | Main alternative | Why this one |
| :--- | :--- | :--- | :--- |
| Primary keys | UUID (`gen_random_uuid()`) | Auto-increment numbers | Item IDs appear in URLs; sequential numbers let anyone count or walk through all items |
| Fixed value lists | `TEXT` + `CHECK (...)` constraint | PostgreSQL `ENUM` types | Adding a value is a simple migration; ENUMs are harder to change |
| Times | `TIMESTAMPTZ`, sent as ISO 8601 UTC (`2026-12-03T10:15:00Z`) | Local times or epoch numbers | No time-zone confusion between phone, server and database |
| Rules | In the database (constraints) **and** in the service (friendly messages) | Only in code | The database stops bad data even if the code has a bug |
| Feed pagination | Keyset: `(created_at, id) < (cursor)`, opaque `nextCursor` | `OFFSET` / page numbers | Stays fast on deep pages; no repeated or skipped items when new ones are posted |
| Errors | RFC 9457 "problem details" JSON (`status`, `title`, `detail`) | Custom error format | A standard the app can parse the same way everywhere |
| Privacy in responses | Items never include the reporter's identity or contact | Return everything | Contact is shared only after an accepted claim (Phase 3) |
| Deleting | Hard delete of the row for now | Soft delete (status `CLOSED`) | Simplest until claims exist |
| Expiry | `expires_at` set on creation (30 days), feed hides expired items | Delete on a timer only | The feed is correct even before the cleanup job exists |

## Limitations and consequences

- **UUIDs** are larger than numbers and random, so inserts spread across the index. Not a problem at campus scale.
- **Keyset pagination** can't jump to "page 7", only go forward. Fine for a scrolling feed.
- **Hard delete** will need revisiting in Phase 3: once claims reference items, deleting an item would break them. Likely switch to setting `status = CLOSED`.
- **Expired items** still sit in the database until a cleanup job deletes them (still to build in Phase 2).
- **Categories** are a fixed list in three places: the database constraint, the Kotlin enum and the app. Phase 1 interviews may change the list.

## Revisit if

- Phase 3 claims need items to stay after "deletion".
- Phase 1 shows different categories are needed.

## Questions an interviewer might ask

- Why UUIDs? What does an auto-increment ID leak?
- Explain keyset pagination and why `OFFSET` gets slow.
- Why duplicate validation in the database and the code?
- What's a partial index, and why is the feed index partial?

## What I learned (fill in at the phase review)

-
