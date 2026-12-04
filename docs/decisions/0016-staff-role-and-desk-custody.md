# 0016. Staff role: granted in the database, checked on every request, and only staff say "at the desk"

- **Status:** Accepted
- **Date:** 2026-12-04
- **Phase:** Phase 2
- **Area:** Security

## Context

Most found items on campus end up at the security desk. The plan has desk staff post the items handed in to them and mark items "at the desk" when a finder hands one in. Phase 3 claims will also need someone trusted to hand items over.

The `users.role` column (MEMBER, STAFF, ADMIN) has existed since the first schema ([0010](0010-api-and-schema-conventions.md)), and staff could already delete any item. Three things were missing: a safe way to make someone staff, a record of who did it, and rules for what staff can do that members can't.

There was also a trust problem. Until now any finder could post an item as "At the security desk". People will walk to the desk because of that label, so a wrong one wastes their time and makes the desk look unreliable.

## Options

**How someone becomes staff**

| Option | For | Against |
| :--- | :--- | :--- |
| **`role` column, set by an admin script; a trigger records every change** | Takes effect on the next request; removal is instant; full history; no redeploy | Needs database access to grant; one database read per request (already happening) |
| List of staff emails in server settings | Simplest | Restart to change; the list sits in config files; no history |
| Firebase custom claims on the token | No database read; standard | Removing staff takes up to an hour (token lifetime); needs the Admin SDK and a service-account key |
| An admin screen in the app | Easy for non-developers | Needs the admin role to be safe first; more UI to secure; planned for Phase 3 |

**Who may say an item is at the desk**

| Option | For | Against |
| :--- | :--- | :--- |
| **Only staff** | The label can be trusted | A finder who hands an item in can't post it as at the desk; the desk must post or mark it |
| Anyone (as before) | Simple | The label can be wrong or a prank |
| Anyone, but "unconfirmed" until staff confirm | Keeps finders' reports | A third state to show and explain; more code for little gain |

## Decision

- **Granting:** `scripts/set-role.ps1 -Email … -Role STAFF -Reason …` sets `users.role` in one transaction. The user must have signed in once. `-List` shows everyone with a role and the last 20 changes.
- **Audit:** a database trigger writes every role change to `role_changes` (old role, new role, who, why, when). The script passes who and why with `set_config(..., true)`, which lasts only until the transaction ends. A change made by hand in SQL is still recorded, under the database login.
- **Checking:** the API already loads the user's row on every request ([0009](0009-verify-firebase-tokens-in-spring-security.md)), so `AppUser.requireStaff()` checks the current role in the service layer. Nothing about roles is trusted from the token or the app.
- **Staff can:**
  - post found items as `AT_DESK`;
  - mark any open found item `AT_DESK`, or undo it, with `PUT /api/items/{id}/custody`;
  - delete any item and manage its photos (as before).

  Admins can do everything staff can.
- **Members:** posting a found item as `AT_DESK` returns 403. The app no longer offers the choice to members; it sends `WITH_FINDER` and tells finders the desk will mark the item when they hand it in.
- **App:** the report and detail screens ask `/api/me` for the role when they open. Staff see the custody choice and buttons; if the role can't be loaded, the member view is shown.

## Why

- Removing someone's access must be instant: a staff member who leaves the desk should lose the role on their next request. Only a role read from the database each time does that without extra work.
- A trigger records changes made by any route, including ones I haven't built yet. An audit log written by the script alone would miss manual SQL.
- The server is the only place a check counts. Hiding buttons in the app is for clarity; a modified app or a direct API call meets the same `requireStaff()` check.
- Limiting "at the desk" to staff keeps the label truthful, which matters more than the small cost to finders.
- `PUT` with the desired custody is idempotent: a retried request after a dropped connection changes nothing. The item row is locked while it is checked and changed, so a delete or the cleanup job can't interleave.

## Limitations and consequences

- **Granting needs database access.** Fine for a solo project; a deployed system needs the admin screen (Phase 3) or an equivalent protected endpoint.
- **`changed_by` is whatever the script is told.** It defaults to the Windows user name and isn't verified. Anyone with database access could also disable the trigger. The log keeps honest people honest; it isn't tamper-proof.
- **Deleting a user deletes their role history** (`ON DELETE CASCADE`), because it names them.
- **Finders who hand items in can't say so themselves.** If the desk doesn't use the app, the item shows "with the finder". To check in the Phase 1 desk meeting.
- **The app asks for the role each time a screen opens.** One small extra request; caching would save it but delay role changes.
- **No record of which staff member changed custody, or when.** Add it if disputes about handovers come up in Phase 3.
- **Existing items** posted as `AT_DESK` by members (test data only) keep that value.

## Revisit if

- The desk won't use the app: then finders need a way to say they handed an item in, perhaps "unconfirmed" until staff check.
- More than a handful of staff, or staff on several desks: then build the admin screen and record which desk holds each item.
- Phase 3 handovers need an audit of custody changes.

## Questions an interviewer might ask

- Why check roles in the database on every request instead of putting them in the token?
- Why hide the staff buttons in the app if the server checks anyway?
- How do you audit role changes, and could an admin cover their tracks?
- Why `PUT` for changing custody, and why lock the row?
- Why `set_config(..., true)` instead of a plain `SET`? (Hint: connection pools.)
- Where would you put authorization: in the controller, a security annotation, or the service?

## What I learned (fill in at the phase review)

-
