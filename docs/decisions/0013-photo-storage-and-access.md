# 0013. Photo storage: local disk behind an interface, served only to signed-in users

- **Status:** Accepted
- **Date:** 2026-12-04
- **Phase:** Phase 2
- **Area:** Backend

## Context

Processed photos ([0012](0012-photo-processing-and-privacy.md)) must be stored somewhere, linked to their item, shown in the app, and deleted when the item is deleted or expires. Hosting isn't chosen yet, and the pilot is small: a few hundred items with up to three photos each, roughly 100 MB in total.

## Options

**Where the bytes live**

| Option | For | Against |
| :--- | :--- | :--- |
| **Files on local disk (a Docker volume), behind a `PhotoStorage` interface** | Free; no account; works offline; easy to test | Tied to one server; must be backed up with the database |
| Object storage (S3, Cloudflare R2, Firebase Storage) | Scales; survives server loss; can serve directly to phones | Account and keys to manage; costs; harder to run locally |
| In PostgreSQL as `bytea` | One place to back up; deletes are transactional | Bloats the database and its backups; slower |

**How the app gets them**

| Option | For | Against |
| :--- | :--- | :--- |
| **Through the API, which checks the sign-in token** | Same rule as items: only campus users see photos | Every image passes through the API server |
| Public URLs | Simplest; cacheable by CDNs | Anyone with the link sees the photo, forever |
| Signed URLs that expire (with object storage) | Private and offloads the server | Needs object storage first |

## Decision

- An `item_photos` table holds each photo's id, item, position (0–2) and dimensions. File names come from the photo id (`<id>/large.jpg`, `<id>/thumb.jpg`), so no path is stored. A unique `(item_id, position)` and a check `position BETWEEN 0 AND 2` cap an item at three photos, even if two uploads race.
- Bytes are stored on local disk under `app.photos.dir`, in a Docker volume, through a `PhotoStorage` interface (`save`, `load`, `delete`).
- `POST /api/items/{id}/photos` uploads one photo (reporter only). `GET /api/photos/{id}?size=thumb|large` returns it to any signed-in user. `DELETE /api/photos/{id}` removes one (reporter or staff).
- Item responses list their photos' ids and sizes; the app builds the URLs.
- Deleting an item deletes its photo rows in the same transaction (`ON DELETE CASCADE`), and the files only after the transaction commits.

## Why

- Disk is enough for the pilot and costs nothing. The interface means moving to object storage later changes one class, not the endpoints or the app.
- Serving through the API applies the same campus-only rule as the rest of the data with no new mechanism.
- Deleting files only after commit avoids the worst failure: a file deleted while its row survives a rolled-back transaction, leaving a broken photo. The opposite failure (row gone, file left behind) only wastes disk and can be cleaned up.
- The database constraint, not just application code, enforces the three-photo limit, so concurrent uploads can't exceed it.

## Limitations and consequences

- **Backups:** the photo volume must be backed up together with the database, or restores will have missing images.
- **One server only:** two API servers would each have their own disk. Moving to object storage is required before scaling out.
- **Leftover files are possible** if the server crashes between saving a file and its row, or between the commit and the file delete. A periodic sweep can remove files with no row; not built yet.
- **Every image goes through the API.** Fine for a pilot; with many users, signed URLs from object storage would take the load off.
- Photo responses are marked private-cacheable so the phone can cache them, but no CDN can.

## Revisit if

- Hosting is chosen and offers cheap object storage.
- Photos exceed a few GB, or image traffic slows the API.
- A second API server is needed.

## Questions an interviewer might ask

- Why not store images in the database?
- How do you make sure an item never has more than three photos, even with simultaneous uploads?
- What happens to the files if the transaction that deletes an item rolls back?
- How would you move to S3 without changing the app?
- Why do photos need a sign-in token? What do signed URLs change?

## What I learned (fill in at the phase review)

-
