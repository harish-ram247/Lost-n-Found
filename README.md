# LostnFound

A campus lost-and-found app that matches lost reports to found items with AI.

Students report what they lost or found. The app suggests likely matches as soon as an item is posted, and pushes an alert to the owner when a strong match turns up. Owners get their item back by answering a question only they could know.

**Status:** working end to end. The Android app runs against the backend on my laptop, published over HTTPS for demos ([how](docs/demo.md)). The plan and progress are in [plan.md](plan.md).

<!-- Demo video: link here when recorded. -->

## The problem

On campus, lost things end up in WhatsApp groups, notice boards and the security desk drawer. The owner has to keep checking all of them. A finder who posts a photo has no way to know whose it is, or whether the person asking really owns it.

LostnFound puts lost reports and found items in one place, and does the checking for you:

- **Matching:** every new item is compared with every open report on the other side. "Black JBL earbuds case" and "lost my JBL buds near the library" match even though the words differ.
- **Alerts:** a strong match sends a push notification to the owner, so nobody has to keep checking.
- **Safe handover:** the finder sets a question about the item ("What's the sticker on the back?"). A claim shows the answer only to the finder, who accepts or rejects it. Items handed to the security desk are decided by desk staff.

## Screenshots

| Home | Dark mode | A found item | Matches for a lost report |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" width="200" alt="Home feed of lost and found items, with a frosted header and a glass Report button"> | <img src="docs/screenshots/home-dark.png" width="200" alt="The home feed in dark mode"> | <img src="docs/screenshots/found-item.png" width="200" alt="A found water bottle with its place, date and a This is mine button"> | <img src="docs/screenshots/matches.png" width="200" alt="Possible matches for a lost earphones report, the right found item first"> |

## How it works

```mermaid
flowchart LR
    phone["Android app<br/>Kotlin, Jetpack Compose"]
    firebase["Firebase<br/>Auth + Cloud Messaging"]

    subgraph server["Docker Compose on one machine"]
        api["API<br/>Spring Boot, Kotlin"]
        db[("PostgreSQL<br/>+ pgvector")]
        ml["ML service<br/>FastAPI, MiniLM"]
        photos[("Photos<br/>volume")]
    end

    phone -- "sign in" --> firebase
    phone -- "HTTPS + Firebase token<br/>(ngrok for the demo)" --> api
    api -- "verify token<br/>(Google's public keys)" --> firebase
    api -- "SQL" --> db
    api -- "text → vector" --> ml
    api --> photos
    api -- "push alerts<br/>(FCM HTTP v1)" --> firebase
    firebase -- "notification" --> phone
```

**Posting an item:**

1. The app shrinks the photo and sends the item to the API, which saves it and answers straight away.
2. A background job asks the ML service for the item's embedding (a 384-number vector of its title, description and category) and stores it in pgvector.
3. Another job scores the new item against open items of the other type. If a pair scores 0.85 or more, it writes an alert to the notification outbox.
4. The outbox job sends the push through Firebase, with retries. Saving the alert and sending it are separate steps, so a crash in between loses nothing.

If the ML service is down, posting still works: the item gets its vector when the service is back, and suggestions fall back to full-text search.

**The match score** is the cosine similarity of the two embeddings, plus 0.1 for the same campus place (0.05 for the same building), plus up to 0.2 when the times are close (decaying over a day): [0027](docs/decisions/0027-hybrid-score.md).

## Matching results

I measured matching on a test set of 102 lost/found pairs (written for this, with hard look-alikes): 68 for tuning, 34 held back and run once at the end. For each lost report, every found item is ranked; MRR is the average of 1 / (rank of the true item).

| Method | Test MRR | Test R@1 |
| :--- | :--- | :--- |
| Random | 0.059 | 0.00 |
| Full-text search (PostgreSQL, the baseline) | 0.882 | 0.79 |
| Embeddings only (all-MiniLM-L6-v2) | 0.892 | 0.82 |
| **Hybrid: embeddings + place + time (in use)** | **0.978** | **0.97** |

**Alerts at the 0.85 cut-off:** 31 of 35 point to the true item (precision 0.89, recall 0.91). The aim was 70% precision.

Full tables, the method and what the numbers don't show: [docs/matching-results.md](docs/matching-results.md).

## Tech

| Part | Folder | Tech |
| :--- | :--- | :--- |
| Mobile app | [android/](android) | Kotlin, Jetpack Compose, Material 3, Hilt, Retrofit, Coil, Navigation 3, Haze (frosted glass) |
| API | [backend/](backend) | Kotlin, Spring Boot 4, Spring Security (JWT), JdbcClient with hand-written SQL, Flyway |
| Database | | PostgreSQL 18 with pgvector |
| Matching | [ml/](ml) | Python, FastAPI, fastembed (all-MiniLM-L6-v2); an evaluation harness |
| Sign-in and push | | Firebase Auth (campus email only), Firebase Cloud Messaging |
| Ops | [deploy/](deploy), [.github/](.github) | Docker Compose, GitHub Actions CI, nightly backups |

**Tests:** 161 backend (with Testcontainers PostgreSQL), 87 Android unit, 37 ML. CI runs all three on every push.

Some backend tests worth reading: user A can't change user B's item, two accepts on the same item at once produce exactly one winner, and a crash between saving a claim and sending its notification loses nothing.

## Decisions

Every choice that would be costly to change has a short record: the options, why, the limits and what would make me revisit it. 37 so far, from the database to the alert cut-off: [docs/decisions/](docs/decisions/README.md). How it was built, day by day: [docs/devlog.md](docs/devlog.md).

## Try it

- **Android APK:** signed release builds talk to the live demo server while my laptop is running it ([docs/demo.md](docs/demo.md)). Sign-up needs a campus email.
- **Run it yourself:** below.

## Run locally

**You need:** JDK 21, Python 3.12, Docker Desktop (running), and Android Studio or the Android SDK with platform 37.

### Backend stack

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

### Tests

```bash
cd backend && ./gradlew build            # needs Docker running (Testcontainers)
cd ml && pip install -r requirements-dev.txt && pytest
cd android && ./gradlew testDebugUnitTest assembleDebug
```

### The app

1. Get `google-services.json` for the Android app from the Firebase console (Project settings, Your apps) and put it at `android/app/google-services.json`. It is git-ignored; CI builds with a fake one from `android/ci/`.
2. In `.env`, set `FIREBASE_PROJECT_ID` and `ALLOWED_EMAIL_DOMAINS`, then start the backend stack.
3. On your Android phone, turn on Developer options and USB debugging (or wireless debugging), and connect it.
4. Tunnel the phone's port 8080 to the laptop (repeat after each reconnect): `adb reverse tcp:8080 tcp:8080`
5. Install and start the app: `cd android && ./gradlew installDebug`, or run the `app` configuration in Android Studio. Debug builds call `http://localhost:8080`, which the tunnel carries to the backend.

Sign up with an email on the allowed domain, open the verification link, then tap "I've verified my email".

### Live demo and deploy

- **From the laptop:** the stack published through an ngrok static domain, and a signed release APK that talks to it: [docs/demo.md](docs/demo.md).
- **On a server:** the same stack on one VM behind Caddy for HTTPS, with nightly backups: [docs/deploy.md](docs/deploy.md) and [`deploy/`](deploy/).

## Licence

[MIT](LICENSE)
