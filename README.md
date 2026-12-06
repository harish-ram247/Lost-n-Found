# LostnFound

A campus lost-and-found system. Students report lost and found items, the system suggests likely matches using AI, and owners claim items by answering a question only they could know.

**Status:** Phase 0 (project setup). See [plan.md](plan.md) for the full plan.

## Structure

| Folder | What | Tech |
| :--- | :--- | :--- |
| [android/](android) | Mobile app | Kotlin, Jetpack Compose |
| [backend/](backend) | API | Kotlin, Spring Boot, PostgreSQL + pgvector, Flyway |
| [ml/](ml) | Embedding service for matching | Python, FastAPI |
| [docs/](docs) | Decision records, dev log, phase reviews | Markdown |

Why each choice was made: [docs/decisions/](docs/decisions/README.md).

## Prerequisites

- JDK 21
- Python 3.12
- Docker Desktop (running)
- Android Studio, or the Android SDK with platform 37

## Run the backend stack

```bash
cp .env.example .env        # first time only; then edit the password
docker compose up --build
```

| Service | Check |
| :--- | :--- |
| API | <http://localhost:8080/actuator/health> |
| ML service | <http://localhost:8000/health>. `POST /embed` turns texts into vectors; try it at <http://localhost:8000/docs>. The model is downloaded when the image is built. On a host that limits the container to fewer CPUs than it shows, set `EMBEDDING_THREADS` to the CPUs it really gets: otherwise every request is several times slower. |
| Embeddings | A few seconds after an item is posted, the API stores its vector in `item_embeddings`. If the ML service is down, items are still posted and get their vectors when it's back. Settings under `app.embeddings` in `application.yml`. |
| Match alerts | A few seconds after an item gets its vector, the API checks it once for strong matches (hybrid score 0.85 or more) and pushes them to the lost report's owner, at most 3 a day per report; weaker ones only appear under "Possible matches". Every strong pair is kept in `match_alerts`. Settings under `app.matching`. |
| Not mine | On their own lost report, an owner can say a suggested found item isn't theirs. The pair leaves both posters' suggestions and is never alerted; it's kept in `not_mine`, and the share of alerts marked "Not mine" is the real-world precision check (query in [0031](docs/decisions/0031-not-mine.md)). |
| Demo data | `.\scripts\demo-data.ps1` fills the local stack with campus places, demo students, lost and found items and claims; the app's jobs then find the planted matches by themselves. Loading again replaces it; `-Remove` deletes it. Demo users can't sign in, and real accounts are never touched. |
| PostgreSQL | `localhost:5433`, database `lostnfound` (5433 avoids clashing with a locally installed PostgreSQL) |
| Photos | Docker volume `photos`, mounted at `/data/photos` in the API container. Back it up with the database. |
| API docs | <http://localhost:8080/swagger-ui.html> (local only). Get a sign-in token with `.\scripts\get-firebase-token.ps1`, then click **Authorize** and paste it. |
| Staff | Make someone security desk staff (they must have signed in once): `.\scripts\set-role.ps1 -Email someone@citchennai.net -Role STAFF -Reason "Main gate desk"`. `-List` shows roles and recent changes. |
| Notifications | Put the Firebase service-account key at `secrets/fcm-service-account.json` (see [secrets/README.md](secrets/README.md)); without it the API runs with notifications off. Test: in Swagger UI, `POST /api/me/devices/test`. |
| Cleanup | Every night at 03:30 (India time) the API deletes items, and their photos, 7 days after they expire. Settings under `app.cleanup` in `application.yml`. |

## Run the tests

```bash
cd backend && ./gradlew build            # needs Docker running (Testcontainers)
cd ml && pip install -r requirements-dev.txt && pytest
cd android && ./gradlew testDebugUnitTest assembleDebug
```

## Run the app

1. Get `google-services.json` for the Android app from the Firebase console (Project settings, Your apps) and put it at `android/app/google-services.json`. It is git-ignored; CI builds with a fake one from `android/ci/`.
2. In `.env`, set `FIREBASE_PROJECT_ID` and `ALLOWED_EMAIL_DOMAINS`, then start the backend stack.
3. On your Android phone, turn on Developer options and USB debugging (or wireless debugging), and connect it.
4. Tunnel the phone's port 8080 to the laptop (repeat after each reconnect): `adb reverse tcp:8080 tcp:8080`
5. Install and start the app: `cd android && ./gradlew installDebug`, or run the `app` configuration in Android Studio. Debug builds call `http://localhost:8080`, which the tunnel carries to the backend.

Sign up with an email on the allowed domain, open the verification link, then tap "I've verified my email".

## Deploy

The pilot server runs the same stack on one VM, behind Caddy for HTTPS: see [docs/deploy.md](docs/deploy.md) and [`deploy/`](deploy/).

## Licence

[MIT](LICENSE)
