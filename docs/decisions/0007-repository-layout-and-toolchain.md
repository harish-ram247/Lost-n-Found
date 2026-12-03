# 0007. One repository, three independent builds, pinned toolchain

- **Status:** Accepted
- **Date:** 2026-12-03
- **Phase:** Phase 0
- **Area:** DevOps

## Context

The project has three parts in three ecosystems: an Android app (Gradle, Android plugin), a backend (Gradle, Spring Boot) and an ML service (Python). I work alone, so setup cost and "does a fresh clone still work?" matter more than team boundaries.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| **One repository, three independent builds** | One clone, one CI file, one history; changes to API and app land together | CI runs everything on every change unless filtered |
| Three repositories | Clean separation | Three CIs, cross-repo changes are awkward, harder to show as one project |
| One repository, one shared Gradle build for app and backend | Shared versions | Android and Spring plugins in one build often conflict; slower builds |

## Decision

One repository with `android/`, `backend/` and `ml/`, each with its own build and its own Gradle wrapper. `docs/` holds the records. One GitHub Actions workflow with a job per part.

Pinned versions (latest stable on 2026-12-03):

| Part | Versions |
| :--- | :--- |
| Shared | JDK 21 (LTS), Gradle 9.9.3, Kotlin 2.5.0 |
| Backend | Spring Boot 4.2.0, PostgreSQL 18 with pgvector (`pgvector/pgvector:pg18`) |
| Android | Android Gradle Plugin 9.5.3, Compose BOM 2026.12.00, compileSdk 37.2, targetSdk 37, minSdk 26 |
| ML | Python 3.12, FastAPI 0.165.1, pytest 9.2.0 |

## Why

- **One repo** keeps the API, the app and the docs in step, and a recruiter sees the whole system in one place.
- **Separate builds** avoid plugin conflicts and let each part be built and understood alone.
- **JDK 21** is a long-term-support release, installed here, supported by Spring Boot 4 and the Android tools. JDK 25 is newer, but 21 has the widest tool support.
- **PostgreSQL 18, not 19:** 19 is newer, but hosting providers adopt new major versions slowly. 18 is more likely to be offered with pgvector when I deploy.
- **minSdk 26 (Android 8.0):** covers almost all phones still in use while avoiding old-API workarounds. Check against the phones seen in Phase 1.
- **compileSdk 37.2:** the current Compose libraries refuse to compile against anything older than 37.1.

## Limitations and consequences

- Every push runs all three CI jobs. Fine now; add path filters if CI gets slow.
- Two Gradle wrappers to keep updated.
- The backend test needs Docker (Testcontainers). Without Docker running, `./gradlew build` fails locally.
- The Docker image build skips tests; CI is where tests run.
- `applicationId` `com.lostnfound.app` is permanent after the first Play Store upload. Confirm it before Phase 5.
- Brand-new versions (Spring Boot 4.2.0, Kotlin 2.5.0) may have early bugs and fewer answers online.

## Revisit if

- CI takes too long: add path filters per job.
- A pinned version blocks something: upgrade and note it in the dev log.
- The chosen host doesn't offer PostgreSQL 18 with pgvector.

## Questions an interviewer might ask

- Why a monorepo? How would this change with a team of ten?
- Why do tests run against a real PostgreSQL instead of an in-memory database?
- What's the difference between compileSdk, targetSdk and minSdk?

## What I learned (fill in at the phase review)

-
