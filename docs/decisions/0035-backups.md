# 0035. Backups: a nightly pg_dump and photo archive, kept 7 days, pulled to the laptop

- **Status:** Accepted
- **Date:** 2026-12-06
- **Phase:** Phase 5
- **Area:** DevOps

## Context

The pilot runs on one VM ([0034](0034-hosting-azure-students-vm.md)). If the VM, its disk or the database is lost, so is every report, claim and photo.

Two things hold data:
- **PostgreSQL:** 9 MB in testing.
- **The photos volume:** most of the size.

The project should stay simple: something I can run and explain, not a backup platform.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| **`pg_dump` and `tar`, nightly by cron, pulled to the laptop with `scp`** | Standard tools; easy to read and explain; no new accounts | The off-site copy depends on me running `scp` |
| Same, plus automatic upload to Google Drive (rclone) | Off-site without me doing anything | A token for my Drive would sit on the server; one more thing to set up |
| Disk snapshots in Azure | One click | Uses the credit; a snapshot lives in the same account as the VM; restoring means a whole disk |
| Continuous archiving (WAL) for point-in-time recovery | Loses minutes of data, not a day | Far more to set up and understand than a pilot needs |

## Decision

**[`deploy/backup.sh`](../../deploy/backup.sh) runs every night at 02:30 India time,** from cron on the VM. It:
1. dumps the database with `pg_dump -Fc` (compressed, restorable with `pg_restore`);
2. then archives the photos folder with `tar`;
3. keeps 7 days of backups in `~/backups`.

**Off-site:** I pull `~/backups` to the laptop with `scp` at least once a week.

**Restore:** [`deploy/restore.sh`](../../deploy/restore.sh) stops the API, replaces the database in one transaction, replaces the photos, and starts the API again.

## Why

- **`pg_dump` gives a consistent snapshot** of the whole database while the app keeps running.
- **Database first, then photos.** A photo is only deleted after its row is gone, so every photo the dump mentions is still on disk when the folder is copied. The other order could miss photos the dump refers to.
- **The run finishes an hour before the nightly cleanup (03:30),** so the two never overlap.
- **Files are written as `.part` and renamed when complete,** so a failed run never leaves a file that looks like a good backup.
- **Restore runs in one transaction,** so a failed restore leaves the database as it was.
- **I practised a restore** on a throwaway copy of the production stack. I seeded 200 items with vectors and a photo, took a backup, deleted everything, and restored into an empty stack. The counts, the photo's checksum and the migration history all matched, and the API started normally.

## Limitations and consequences

- **Up to a day of data can be lost:** whatever was posted after the last backup.
- **The off-site copy is manual.** If I forget, a lost VM takes up to a week of off-site history with it; the server keeps only its own 7 days.
- **Backups aren't encrypted.** They contain student emails and photos. They live only on the VM and on my laptop; the laptop's disk should be encrypted (BitLocker), and backups must never go anywhere public.
- **Restore replaces everything.** It can't recover one deleted item without bringing back everything else.

## Revisit if

- **The pilot has more users than a day's loss is acceptable for:** back up more often, or use WAL archiving.
- **I keep forgetting to pull:** add the automatic Drive upload.
- **Backups need to go anywhere other than my own machine:** encrypt them first.

## Questions an interviewer might ask

- **How do you know your backups work?** I restored one into an empty stack and compared the data. An untested backup is only a hope.
- **What's your RPO and RTO?**
  - RPO (how much data you can lose): up to 24 hours.
  - RTO (how long recovery takes): about as long as setting up a new VM from the runbook and running the restore, roughly an hour.
- **Why dump the database before copying the photos?** So every photo the database refers to is in the archive. The opposite order can capture rows whose photos weren't copied.
- **Why not just snapshot the disk?** A snapshot of a running database can catch it mid-write. `pg_dump` gives a consistent snapshot, and a dump is portable to any PostgreSQL.
- **Where are the backups, and why there?** On the VM, and pulled to my laptop. A backup kept only on the machine it protects is lost along with it.

## What I learned (fill in at the phase review)

-
