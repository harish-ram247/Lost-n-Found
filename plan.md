# LostnFound: Project Plan

Drafted 3 Dec 2026. A new project, built from scratch.

## 1. Goal

Build a campus lost-and-found system that real students use, with a backend we design ourselves and AI matching whose accuracy we have measured.

We are successful if:

- Real students use it in a pilot.
- A lost report gets ranked suggestions of found items, with a published comparison of matching methods.
- We can explain and defend every part in an interview.

### What it does

1. A student who loses something posts a **lost report**: description, category, where and when.
2. A student who finds something posts a **found report**, with a photo and a question only the owner could answer.
3. Campus **staff** (security desk or lost-property office) post every item handed in to them.
4. The system **suggests likely matches** and **notifies the owner** when a strong one appears.
5. The owner **claims** the item by answering the question. The finder or staff accept or reject.
6. Contact details are shared only after a claim is accepted, or the item is collected from the desk. It is marked returned.

Why staff and notifications are in the core build: [0005](docs/decisions/0005-notifications-and-staff-role.md).

### Assumptions (correct these if wrong)

| Assumption | Value |
| :--- | :--- |
| Team | Solo |
| Duration | About 20 weeks, 7 Dec 2026 to late April 2027 |
| Strongest skill | Android with Kotlin |
| Client platform | Android app ([0004](docs/decisions/0004-client-platform.md)) |
| Scale | One campus: thousands of users, not millions |
| Budget | Free or very low cost |

## 2. Architecture

```text
Android app (Kotlin, Compose)
   |  HTTPS + Firebase ID token
   v
Spring Boot API (Kotlin) ---------> PostgreSQL + pgvector
   |          |
   |          +-------------------> Photo storage (disk, later object storage)
   v
Embedding service (Python, FastAPI)

Firebase Auth issues sign-in tokens; the API verifies them.
```

One backend application plus one small ML service. No further microservices.

## 3. Tech stack

Decision records for the main choices are in [docs/decisions/](docs/decisions/README.md).

### Needed now

| Area | Choice | Why | Limitations |
| :--- | :--- | :--- | :--- |
| Android UI | Kotlin, Jetpack Compose, Material 3, MVVM | Modern Android standard; builds on your strongest skill | Complex state and navigation take care |
| Networking | Retrofit + OkHttp + kotlinx.serialization | Typed API calls; one place for auth headers and errors | Generated code can hide what the HTTP request really is |
| Dependency injection | Hilt | Standard in Android jobs; makes ViewModels testable | Boilerplate and slower builds |
| Offline cache | Room | Feed still opens on weak campus Wi-Fi | We must decide when cached data is stale |
| Images in app | Coil | Simple, Compose-friendly image loading | Cache tuning needed for large feeds |
| Backend | Spring Boot (Kotlin), Spring Security | Skills transfer to backend roles; same language as the app | Heavy framework, steep start, much hidden behaviour |
| Database | PostgreSQL | Relational data; the database itself can enforce claim rules | Needs schema design and migration discipline |
| Vector search | pgvector | Embeddings sit beside item rows, so one query filters and ranks | Not a dedicated vector database; check hosting support |
| Flexible fields | JSONB column | Category-specific details (phone model, jacket size) without new tables | Weaker validation than real columns |
| Migrations | Flyway | Schema changes are versioned and repeatable | Applied migrations can't be edited; fixes need new ones |
| Push notifications | Firebase Cloud Messaging (FCM) | Owners hear about matches without checking the app; same Firebase project as sign-in | Delivery isn't guaranteed or instant; on web, iPhone needs the app installed to the home screen |
| Sign-in | Firebase Auth | Email verification and password reset done properly; we don't write password security ourselves | Google dependency; the backend must verify tokens correctly |
| Embedding service | Python, FastAPI, fastembed (ONNX Runtime; was sentence-transformers, changed in [0025](docs/decisions/0025-embedding-model.md)) | ML tooling lives in Python; no per-call API fee; no PyTorch, so a small image and little RAM | A second language and service; slower on CPU; only the models fastembed packages |
| Starting model | `all-MiniLM-L6-v2` | Small and fast enough for CPU; compared against three others and kept ([0025](docs/decisions/0025-embedding-model.md)) | Mainly English; may be weak on very short text |
| Photos | Local disk behind a storage interface | Simple to start; swappable later | Lost if the server disk is lost; one server only |
| Location | List of named campus places, plus optional GPS point | "Library 2nd floor" is how students describe places; easy to match | No map view at first |
| Local environment | Docker Compose | Same setup on every machine | Not a production orchestrator |
| CI | GitHub Actions | Builds and tests every pull request | Free minutes depend on plan and repo visibility |
| Testing | JUnit, Testcontainers, pytest | Backend tests run against a real PostgreSQL | Testcontainers needs Docker and is slower |

Pin exact versions when Phase 0 starts and check each project's current documentation.

### Added later, only when there is a reason

| Tool | Add when | Why wait |
| :--- | :--- | :--- |
| Redis | Rate limits or jobs must survive restarts or span servers | In-memory limits are enough for one server |
| k6 | Before the pilot | Nothing stable to load-test earlier |
| Prometheus + Grafana | After the pilot starts | Little value until there is traffic |
| Map view | Users ask for it | Needs a tile provider or a Maps API key |
| Object storage (S3-compatible) | Disk is not enough, or the host has no persistent disk | Extra service and cost |
| Image similarity (CLIP-style) | Text matching has been evaluated | Much more work and compute |
| PostGIS | Distance queries become complex | Simple math is enough on one campus |

### Considered and not chosen

| Option | Reason |
| :--- | :--- |
| MongoDB | Would work, but "only one accepted claim per item" and the joins are easier to guarantee in PostgreSQL |
| Firebase for everything | Fast, but leaves little backend design to learn or defend |
| Node.js / Express | Fine choice; Kotlin keeps one language across app and backend |
| Ktor | Lighter; Spring Boot appears more often in job listings (a judgment, not a measurement) |
| Web app instead of Android | Easier to share, but iPhone notifications are limited and it means learning React; see [0004](docs/decisions/0004-client-platform.md) |

## 4. Core design

### Data model

| Table | Key fields |
| :--- | :--- |
| `users` | id, firebase_uid, email, display_name, role (MEMBER/STAFF/ADMIN) |
| `device_tokens` | user_id, fcm_token, updated_at |
| `notifications` | id, user_id, type, item_id, created_at, attempts, next_attempt_at, sent_at, read_at |
| `match_alerts` | lost_item_id, found_item_id, model_name, score, notified, created_at; strong pairs only, suggestions are worked out per request ([0030](docs/decisions/0030-match-alerts.md)) |
| `not_mine` | lost_item_id, found_item_id, created_at ([0031](docs/decisions/0031-not-mine.md)) |
| `places` | id, name, building, latitude, longitude |
| `items` | id, type (LOST/FOUND), reporter_id, title, description, category, attributes (JSONB), place_id, event_time, custody (WITH_FINDER/AT_DESK), status, expires_at |
| `item_photos` | id, item_id, position (0–2), width, height; files named by id ([0013](docs/decisions/0013-photo-storage-and-access.md)) |
| `item_embeddings` | item_id, model_name, embedding |
| `verification_questions` | item_id, question |
| `claims` | id, item_id, claimant_id, answer, status, decided_at |
| `abuse_reports` | id, item_id, reporter_id, reason, status |

One `items` table holds both lost and found reports, so claims and matching are written once.

### Claim flow

```text
PENDING --> ACCEPTED --> RETURNED
   |            |
   v            v
REJECTED    CANCELLED   (item opens for claims again)
```

The database enforces one winner:

```sql
CREATE UNIQUE INDEX one_winning_claim ON claims (item_id)
WHERE status IN ('ACCEPTED', 'RETURNED');

-- one active claim per user per item
CREATE UNIQUE INDEX one_active_claim_per_user ON claims (item_id, claimant_id)
WHERE status IN ('PENDING', 'ACCEPTED');
```

Claim limits, the notification outbox and the alert threshold are in [0006](docs/decisions/0006-notification-reliability-and-claim-abuse.md).

### Security and privacy rules (from day one)

- Every write requires a signed-in user with a verified campus email, checked on the server.
- Users can only change their own items; admin actions check the role on the server.
- Contact details and verification answers are never returned to other users before a claim is accepted.
- Uploads: images only, size limit, re-encoded to strip EXIF location data.
- Secrets live in environment variables, never in the repository. Database files and uploads are git-ignored.
- HTTPS everywhere outside your own machine.

## 5. Essential phases (build now)

### Phase 0: Setup (weeks 1–2)

- [x] New repository with `android/`, `backend/`, `ml/` folders, `.gitignore`, README and licence.
- [x] Empty Android app, Spring Boot app and FastAPI app that each start. (Android app built, not yet run on a device.)
- [x] Docker Compose runs PostgreSQL (with pgvector), the backend and the ML service.
- [x] GitHub Actions builds and tests all three.
- [ ] Branch and pull-request workflow set up. (Deferred: not needed while working solo; feature branches in use.)
- [x] `docs/` folder (dev log, decision records, phase reviews) committed with the code.

**Done when:** a fresh clone runs with one command and CI is green.
**Learn:** project structure, Docker, CI.

### Phase 1: Validate the problem (weeks 1–3, alongside Phase 0)

- [ ] Interview at least 10 students, plus campus security or a department office.
- [ ] Ask how things get lost, where people look, and what stops finders returning items.
- [ ] Collect the campus places list.
- [ ] Meet the security desk or lost-property office. Ask if they'll post items handed in, and agree how handovers work.
- [ ] Set three success measures, for example share of lost reports matched and time to recovery.
- [ ] Line up pilot users.
- [ ] Ask what phones students and staff use, to check the Android-only assumption.
- [ ] Check Google Play's current rules for releasing an app from a new developer account.

**Done when:** findings and measures are written down. If they contradict this plan, change the plan.

### Phase 2: Core app and backend (weeks 3–9)

- [x] Database schema with Flyway; Firebase token verification; campus-domain check.
- [x] API for items, photos, places and profiles, with validation, ownership checks, pagination and OpenAPI docs.
- [x] Integration tests, including "user A cannot change user B's item".
- [x] Android screens: sign-in, feed, item detail, report lost, report found, my items.
- [ ] Retrofit, Hilt and a Room cache for the feed. (Done: Retrofit, Hilt. Deferred: Room cache, to Phase 5; the feed needs the network to be useful anyway.)
- [x] Staff role: post items handed in, mark items "at the desk".
- [x] FCM set up end to end: register devices, send a test notification.
- [x] Posts expire after a set time and are actually deleted by a scheduled job.

**Done when:** two phones can post and browse each other's items against the local backend.
**Learn:** REST design, SQL and indexing, authorization, Compose, testing.

### Phase 3: Claims, trust and privacy (weeks 10–12)

- [x] Claim state machine and verification question. ([0018](docs/decisions/0018-claim-state-machine.md); desk staff decide items at the desk.)
- [x] Notification outbox: write notifications in the same transaction as the event; a background job sends, retries and records them. ([0019](docs/decisions/0019-notification-outbox.md))
- [x] App fetches unread notifications on open and ignores duplicates by ID. ([0020](docs/decisions/0020-notification-list-and-dedup.md): list from the outbox rows, duplicates replaced by tag.)
- [x] Notify the finder of a new claim (grouped after the first), and the claimant of the decision. ([0021](docs/decisions/0021-grouped-claim-alerts.md): one push per item until the decider has read it.)
- [x] Claim limits: per user per day, per item pending, no re-claim after rejection, temporary block after repeated rejections.
- [x] Test: a crash between saving a claim and sending its notification loses nothing.
- [x] Test that two simultaneous accepts yield exactly one winner.
- [x] Rate limits, abuse reporting and a minimal admin screen. ([0022](docs/decisions/0022-abuse-controls.md): per-user token buckets; hidden at 3 reports; staff block for 1 to 365 days.)
- [x] Data retention rule: when posts and photos are deleted. ([0014](docs/decisions/0014-data-retention-and-cleanup-job.md): 7 days after expiry; revisit for claims.)

**Done when:** we can explain how fake claims, scraping and exposure of personal details are each limited.
**Learn:** transactions, concurrency, state machines, privacy design.

### Phase 4: AI matching (weeks 13–17)

In this order:

1. Build a labelled test set of 100 or more lost/found pairs, including hard look-alikes. Mark which are synthetic. Hold some back for the final score. *(First version done: 102 synthetic pairs, 34 held back; [0023](docs/decisions/0023-matching-test-set.md). Replace drafts with real pairs as Phase 1 provides them.)*
2. Baseline: PostgreSQL full-text search with category, place and time filters. *(Done: `fts_english_time`, dev MRR 0.888 against 0.690 for the rules alone. The category filter was dropped because it can never find the 9 pairs where people disagree on the category; place only breaks ties. [0024](docs/decisions/0024-full-text-baseline.md).)*
3. Embeddings stored in pgvector. *(Model chosen: `all-MiniLM-L6-v2` through fastembed, dev MRR 0.923 against 0.888 for full text, about 7 ms a query; [0025](docs/decisions/0025-embedding-model.md). Done in the app too: the ML service's `/embed`, and a job that stores each item's vector a few seconds after posting; [0026](docs/decisions/0026-embedding-pipeline.md).)*
4. Hybrid score combining text similarity, category, place distance and time gap. *(Done in the harness: MiniLM similarity + place and time bonuses, dev MRR 0.993 against 0.923; category adds nothing and is left out. The set probably flatters time: a worst case gives 0.971. [0027](docs/decisions/0027-hybrid-score.md). Into the backend with step 5.)*
5. Show the top suggestions in the app. *(Done: `GET /api/items/{id}/matches` for the poster and staff, and "Possible matches" on your own item; falls back to full-text search while an item has no vector. [0028](docs/decisions/0028-match-suggestions.md).)*
6. Choose the alert cut-off from precision and recall on the test set (aim for about 70% precision). *(Done on the dev split, to keep test untouched: hybrid score 0.85, precision 0.87 and recall 0.88 per alert; 0.80 just reached 70%. [0029](docs/decisions/0029-alert-threshold.md).)*
7. Two tiers: strong matches send a notification; possible matches appear only in the app. Cap alerts per lost report per day. *(Done: a job checks each newly embedded item once and pushes strong pairs to the lost report's owner through the outbox, at most 3 a day per report, never twice per pair; every strong pair is kept in `match_alerts`. [0030](docs/decisions/0030-match-alerts.md).)*
8. "Not mine" button to record wrong matches. *(Done: the lost report's owner rules a found item out; the pair leaves both sides' suggestions and is never alerted, with an undo while the screen is open. [0031](docs/decisions/0031-not-mine.md).)*

- [x] Report recall@k, MRR and response time for each method. *(Held-back split, run once: hybrid MRR 0.978 against 0.892 for its text-only part and 0.882 for the full-text baseline. [Results](docs/matching-results.md).)*
- [x] Report how many alerts at the chosen threshold point to a true match. *(31 of 35 at 0.85 on the held-back split: precision 0.89, recall 0.91; worst case 0.84. [Results](docs/matching-results.md).)*
- [x] If the embedding service is down, posting still works and search falls back to the baseline. *(Done: posting never waits for the service ([0026](docs/decisions/0026-embedding-pipeline.md)), and suggestions fall back to full-text search ([0028](docs/decisions/0028-match-suggestions.md)).)*

**Done when:** a results table compares the methods on the held-back pairs.
**Learn:** information retrieval, vector search, evaluation.

Embeddings may not beat keyword search on short text such as "black wallet". Report whatever the numbers show.

### Phase 5: Deploy and pilot (weeks 18–20)

*Re-scoped on 2026-12-06: first a complete showcase that runs entirely on my own laptop and accounts (demo data, a live link for demos, an APK, a README and a demo video). The college-wide pilot, and the Phase 1 work it needs, come later. Items marked (later) wait for it.*

- [x] Demo data: campus places, demo students, lost and found items and claims, with planted matches the app's own jobs find. *(`scripts/demo-data.ps1`; removable.)*
- [x] Deploy with HTTPS and secrets outside the code. Check current free-tier limits first. *(The laptop behind an ngrok static domain for demos, [0036](docs/decisions/0036-live-demo-ngrok-laptop.md); a VM setup is ready in [docs/deploy.md](docs/deploy.md).)*
- [x] Automated database backup, and one practised restore. *(Nightly `pg_dump` and photo archive, kept 7 days and pulled to the laptop; restore practised on a throwaway copy of the production stack. [0035](docs/decisions/0035-backups.md).)*
- [ ] Load-test the feed and matching endpoints with k6. (optional)
- [x] Get the app to pilot users through a Play Store testing track (or an APK if that isn't ready). *(A signed release APK, shared directly; [docs/demo.md](docs/demo.md).)*
- [ ] (later) Pilot with real students; track the Phase 1 measures.
- [ ] (later) Track alert precision ("Not mine" rate) and claim rejection rate; retune the cut-off and limits.
- [ ] README with architecture diagram, screenshots, evaluation results, load numbers and a short demo video.

**Done when:** real users have used it and every number in the README was measured by us.

## 6. Later (not part of the essential build)

Redis and background jobs, dashboards, map view, image similarity, multiple campuses.

## 7. Risks

| Risk | Response |
| :--- | :--- |
| Too much new technology at once | Add one tool at a time; keep the "later" list closed |
| Building the app and backend from scratch takes longer than planned | Build one feature end to end (post an item) before widening |
| Exams and assignments take weeks away | The 20 weeks has no real buffer; re-plan after Phase 2 |
| Solo: no one catches my mistakes or covers when I'm busy | Small pull requests, tests, phase reviews; cut scope early rather than late |
| Too few pilot users | Recruit from Phase 1, not at the end |
| iPhone users can't take part | Check the phone mix in Phase 1; if large, plan a web client after the pilot |
| Play Store release rules delay the pilot | Check the rules in Phase 1; start a testing track early |
| Staff won't take part | Ask in Phase 1; fall back to hostel wardens or department offices |
| Too many weak-match alerts | Threshold from the test set, daily cap, a setting to turn alerts down |
| Test set is small or biased | Document how it was built and state that limit |
| Hosting cannot fit the ML service | Measure its memory use early in Phase 4 |

**If time runs short, cut in this order:** Room cache, admin screen polish, load testing, Hilt. Keep security, the claim rules, the matching evaluation and a small pilot.

## 8. Recording decisions and progress

Everything is written down as I go, so I can learn from it at each phase review and at the end.

| What | Where | When |
| :--- | :--- | :--- |
| Every working session: did, decided, broke, learned | [docs/devlog.md](docs/devlog.md) | End of each session |
| Big decisions: options, reasons, limitations, interview questions | [docs/decisions/](docs/decisions/README.md) | When the choice is made |
| What worked, what didn't, whether the reasoning held | [docs/phase-reviews/](docs/phase-reviews/README.md) | End of each phase |
| Lessons across the whole project | `docs/phase-reviews/final.md` | End of the project |

Working alone, I have no reviewer. To make up for it:

- Work in small pull requests and read each diff before merging, even my own.
- At each phase review, explain the system out loud as if to an interviewer, and note the parts I can't explain.

## 9. Open questions

1. What are the real deadline and exam dates?
2. What share of students and staff use iPhones?
3. Does the college give students verifiable email addresses?
4. Does the college need to approve a pilot that handles student data?
5. Is there a security desk or lost-property office, and will it take part?
