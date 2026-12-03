# Dev log

Newest entries at the top. One entry per working session: what I did, what I decided, what broke, what I learned. Link a decision record when a choice is big enough to need one.

## Entry template

```markdown
## YYYY-MM-DD · Phase N

**Did:**
-

**Decided:**
- (small choices here; big ones get a record in docs/decisions/)

**Broke / stuck:**
-

**Learned:**
-

**Next:**
-
```

---

## 2026-12-03 · Phase 2, slice 1: sign-in and items API (backend)

**Did:**
- Branch `phase-2/items-api`.
- Migration V2: `users`, `places`, `items` tables with constraints and a partial index for the feed.
- Firebase token verification with Spring Security, plus server-side checks for verified email and campus domain. Users are created on first sign-in.
- Endpoints: `GET /api/me`, `GET /api/places`, `POST /api/items`, `GET /api/items` (feed with filters and pages), `GET /api/items/{id}`, `DELETE /api/items/{id}`.
- Errors returned as standard "problem details" JSON.
- Recorded [0008](decisions/0008-data-access-jdbcclient.md) (JdbcClient, not JPA), [0009](decisions/0009-verify-firebase-tokens-in-spring-security.md) (token verification), [0010](decisions/0010-api-and-schema-conventions.md) (UUIDs, keyset pagination, constraints, error format).

**Verified:**
- 16 backend tests pass: 11 API tests against real PostgreSQL (sign-in rules, validation, ownership, feed paging and filters), 4 token-rule tests, 1 migration test.
- Docker stack: migration V2 applied; health `UP`; requests without a token or with a fake token get 401.
- Not yet verified: a real Firebase sign-in (no Firebase project yet).

**Decided:**
- Left branch protection for later: not needed while solo.
- Items expire after 30 days; the feed hides expired items. Event time can't be in the future or more than 90 days ago.
- Places table starts empty; the real list comes from Phase 1 interviews. Items can use a free-text place note meanwhile.

**Broke / stuck:**
- Spring Security 7 marks a token's subject as nullable, so Kotlin refused to compile `token.subject` as a `String`. Handled it explicitly.

**Learned:**
- A JWT is checked locally with the issuer's public keys; the server doesn't call Firebase per request. Issuer and audience stop tokens from other projects being accepted.
- Keyset pagination compares `(created_at, id)` with the last row seen. PostgreSQL can compare two-column rows directly.
- The PostgreSQL driver accepts `OffsetDateTime` but not `Instant` for `timestamptz` parameters.

**Next:**
- Create a Firebase project (needed for real sign-in); set `FIREBASE_PROJECT_ID` and `ALLOWED_EMAIL_DOMAINS` in `.env`.
- Android: sign-in screen, feed, report lost/found, connected to this API.
- Backend: photo upload with EXIF stripping, expired-item cleanup job, OpenAPI docs.

## 2026-12-03 · Phase 0

**Did:**
- Created the Git repository (branch `main`) with `android/`, `backend/`, `ml/`, `docs/`.
- Backend: Spring Boot 4.2 + Kotlin skeleton, Flyway migration V1 enabling pgvector, a Testcontainers test checking the migration, Dockerfile.
- ML: FastAPI service with `/health`, a pytest test, Dockerfile.
- Android: Compose app with one screen, Gradle version catalog.
- `docker-compose.yml` for PostgreSQL 18 + pgvector, the API and the ML service; `.env.example` for the database password.
- GitHub Actions workflow with a job per part.
- Recorded [0007](decisions/0007-repository-layout-and-toolchain.md): one repo, three builds, pinned versions.

**Verified:**
- Backend test passes against a real PostgreSQL 18 + pgvector (Testcontainers).
- ML test passes.
- Android debug APK builds.
- `docker compose up --build`: API health `UP`, ML health `ok`, database has pgvector 0.8.7 and Flyway migration V1 applied.
- Pushed to GitHub (`harish-ram247/Lost-n-Found`). First CI run passed: backend, ml and android jobs all green.
- Not yet verified: the app on a phone or emulator.

**Decided:**
- JDK 21 everywhere, PostgreSQL 18 rather than 19 (hosting support), minSdk 26. Reasons in 0007.
- Switched the ML test client from `httpx` to `httpx2`, because Starlette marks `httpx` as deprecated for its test client.

**Broke / stuck:**
- Android build failed: Compose 1.13 needs compileSdk 37.1+, only 37.0 was installed. Fixed with `compileSdk { version = release(37) { minorApiLevel = 2 } }`; the build installed SDK Platform 37.2.
- Docker Desktop didn't start from the command line; started it by hand.
- Backend Docker image build kept timing out downloading Gradle through the wrapper, although plain connections worked. Switched the build stage to the official `gradle:9.9.3-jdk21` image, which has Gradle preinstalled. Its version must stay in step with the wrapper.
- Port 5432 was taken by a PostgreSQL 18 installed on Windows. Mapped the project database to host port 5433 instead of stopping that service.
- `JAVA_HOME` on this machine has a stray quote character in it, so builds were run with JDK 21 set explicitly.

**Learned:**
- Android API levels now have minor versions (37.0, 37.1, 37.2), and libraries can require a minimum minor version.
- Spring Boot 4 splits starters by module: `spring-boot-starter-webmvc` and `spring-boot-starter-flyway` instead of the old `-web` and plain `flyway-core`.
- Inside Docker, services talk to each other by service name (`db:5432`); the host port mapping (`5433`) only matters from my own machine.

- Added the MIT licence: anyone may reuse the code if they keep the copyright notice. Common for portfolio projects.

- GitHub had created the repository with its own MIT `LICENSE` commit, identical to mine. Put my commit on top of it (rebase) instead of force-pushing over it.

**Next:**
- Protect `main` on GitHub so changes go through pull requests with passing CI.
- Run the app once on an emulator or phone.
- Phase 1: student and security-desk interviews.

## 2026-12-03 · Planning

**Did:**
- Decided to build LostnFound as a new project, alone, not on the earlier course-project code.
- Set up this log, decision records and phase reviews.
- Walked through the app's workflow for owners, finders and staff, and asked whether it would really solve the problem.

**Decided:**
- Solo project, about 20 weeks.
- Recorded decisions 0001–0003 and proposed 0004 (Android or web).
- Recorded [0005](decisions/0005-notifications-and-staff-role.md): match notifications and a staff role move into the core build.

- Chose Android as the client ([0004](decisions/0004-client-platform.md)). My first leaning was web; notifications becoming core tipped it to Android.
- Recorded [0006](decisions/0006-notification-reliability-and-claim-abuse.md): alert cut-off chosen from precision and recall with two tiers, a transactional outbox for notifications, and layered claim limits.

**Learned:**
- The app's biggest risk is people, not code: it only works if owners and finders both use it. Matching is useless if owners never see the result, and students alone may not post enough found items.
- One decision can change another: making notifications core (0005) changed the platform choice (0004).
- A push notification is a nudge, not the record. The database is the source of truth, so a missed push is never a lost notification.

**Next:**
- Start Phase 0 (repository, empty apps, Docker Compose, CI).
- Start Phase 1 interviews, including the security desk and which phones students use.

## 2026-12-02 · Planning

**Did:**
- Compared project ideas and chose a campus lost-and-found system with AI matching.
- Drafted plan.md.

**Decided:**
- PostgreSQL with pgvector ([0001](decisions/0001-database-postgresql.md)).
