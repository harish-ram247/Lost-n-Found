# Decision records

One file per decision that would be hard or costly to change later: a tool, a design rule, a trade-off. Small choices go in the [dev log](../devlog.md) instead.

## Index

| # | Decision | Status | Date |
| :--- | :--- | :--- | :--- |
| [0001](0001-database-postgresql.md) | PostgreSQL with pgvector as the database | Accepted | 2026-12-02 |
| [0002](0002-backend-spring-boot.md) | Spring Boot with Kotlin for the backend | Accepted | 2026-12-03 |
| [0003](0003-auth-firebase.md) | Firebase Auth for sign-in | Accepted | 2026-12-03 |
| [0004](0004-client-platform.md) | Android app as the client platform | Accepted | 2026-12-03 |
| [0005](0005-notifications-and-staff-role.md) | Match notifications and a staff role in the core build | Accepted | 2026-12-03 |
| [0006](0006-notification-reliability-and-claim-abuse.md) | Alert threshold, reliable delivery and claim spam limits | Accepted | 2026-12-03 |
| [0007](0007-repository-layout-and-toolchain.md) | One repository, three independent builds, pinned toolchain | Accepted | 2026-12-03 |
| [0008](0008-data-access-jdbcclient.md) | Hand-written SQL with JdbcClient, not JPA | Accepted | 2026-12-03 |
| [0009](0009-verify-firebase-tokens-in-spring-security.md) | Verify Firebase sign-in tokens with Spring Security's JWT support | Accepted | 2026-12-03 |
| [0010](0010-api-and-schema-conventions.md) | API and database conventions | Accepted | 2026-12-03 |
| [0011](0011-android-app-architecture.md) | Android app architecture: one Activity, MVVM, Hilt, Navigation 3 | Accepted | 2026-12-03 |
| [0012](0012-photo-processing-and-privacy.md) | Photo processing: shrink on the phone, re-encode on the server | Accepted | 2026-12-04 |
| [0013](0013-photo-storage-and-access.md) | Photo storage: local disk behind an interface, served only to signed-in users | Accepted | 2026-12-04 |
| [0014](0014-data-retention-and-cleanup-job.md) | Data retention: delete items and photos 7 days after they expire | Accepted | 2026-12-04 |
| [0015](0015-api-docs-springdoc.md) | API docs generated from the code with springdoc, off unless switched on | Accepted | 2026-12-04 |
| [0016](0016-staff-role-and-desk-custody.md) | Staff role: granted in the database, checked on every request, and only staff say "at the desk" | Accepted | 2026-12-04 |
| [0017](0017-push-notifications-fcm.md) | Push notifications: FCM addressed by installation ID, sent from the API over HTTP v1 | Accepted | 2026-12-04 |
| [0018](0018-claim-state-machine.md) | Claims: a four-state machine, a finder's question, and desk staff decide items at the desk | Accepted | 2026-12-05 |
| [0019](0019-notification-outbox.md) | Notification outbox: saved with the event, sent by a polling job with leases and backoff | Accepted | 2026-12-05 |
| [0020](0020-notification-list-and-dedup.md) | Notification list: the outbox rows are the inbox, duplicates replaced by tag, kept 30 days | Accepted | 2026-12-05 |
| [0021](0021-grouped-claim-alerts.md) | Grouped claim alerts: one push per item until the decider has looked | Accepted | 2026-12-05 |
| [0022](0022-abuse-controls.md) | Abuse controls: per-user rate limits, reports that hide after three, and staff blocks | Accepted | 2026-12-05 |
| [0023](0023-matching-test-set.md) | Matching test set: one object per entry, a fixed held-back split, and recall@k and MRR over the whole pool | Accepted | 2026-12-05 |
| [0024](0024-full-text-baseline.md) | Full-text baseline: OR-joined English lexemes, a time filter but no category filter, scored in a throwaway PostgreSQL | Accepted | 2026-12-05 |
| [0025](0025-embedding-model.md) | Embeddings: all-MiniLM-L6-v2 run by fastembed, exact cosine search in pgvector | Accepted | 2026-12-05 |
| [0026](0026-embedding-pipeline.md) | Embedding pipeline: a background job fills in vectors after posting, from a model baked into the ML service image | Accepted | 2026-12-05 |
| [0027](0027-hybrid-score.md) | Hybrid score: embedding similarity plus place and time bonuses, weights tuned on dev, no category bonus | Accepted | 2026-12-05 |
| [0028](0028-match-suggestions.md) | Match suggestions: the poster sees the top 5 on their own item, hybrid when it has a vector, words otherwise | Accepted | 2026-12-05 |
| [0029](0029-alert-threshold.md) | Alert cut-off: a hybrid score of 0.85, measured per alert, with a margin above the plan's 70% precision | Accepted | 2026-12-05 |
| [0030](0030-match-alerts.md) | Match alerts: a job checks each newly embedded item once, alerts lost-report owners through the outbox, at most 3 a day per report | Accepted | 2026-12-06 |
| [0031](0031-not-mine.md) | "Not mine": the lost report's owner rules out a pair, which disappears from both sides and is never alerted | Accepted | 2026-12-06 |
| [0032](0032-keep-minilm-after-measuring-jina.md) | Keep all-MiniLM-L6-v2 after measuring jina in the service and inside the hybrid | Accepted | 2026-12-06 |
| [0033](0033-hosting-oracle-vm-compose-caddy.md) | Hosting: one Oracle Always Free Arm VM running Docker Compose, with Caddy for HTTPS | Superseded by 0034 | 2026-12-06 |
| [0034](0034-hosting-azure-students-vm.md) | Hosting: an Azure for Students 1 GB VM, with images built by GitHub Actions | Accepted | 2026-12-06 |
| [0035](0035-backups.md) | Backups: a nightly pg_dump and photo archive, kept 7 days, pulled to the laptop | Accepted | 2026-12-06 |
| [0036](0036-live-demo-ngrok-laptop.md) | Live demo: the laptop behind an ngrok static domain, with a signed release APK | Accepted | 2026-12-06 |
| [0037](0037-frosted-glass-haze.md) | Frosted glass on the home screen with the Haze library | Accepted | 2026-12-06 |

## Rules

- Number files in order: `0005-short-name.md`.
- Never rewrite an accepted record. If the decision changes, write a new record and set the old one's status to "Superseded by 00NN".
- Fill in "What I learned" at the end of the phase in which the decision was tested.

## Template

```markdown
# 00NN. Title

- **Status:** Proposed | Accepted | Superseded by 00NN
- **Date:** YYYY-MM-DD
- **Phase:** which phase
- **Area:** Client | Backend | Database | AI | DevOps | Security | Product

## Context
What problem forced a choice, and what constraints apply.

## Options
Each option considered, with its main pros and cons.

## Decision
What was chosen.

## Why
The reasons, tied to this project.

## Limitations and consequences
What this costs, what becomes harder, what new work it creates.

## Revisit if
The evidence that would make me change it.

## Questions an interviewer might ask
And short answers.

## What I learned (fill in at the phase review)
What actually happened, and whether the reasoning held.
```
