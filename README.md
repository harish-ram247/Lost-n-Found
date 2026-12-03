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
| ML service | <http://localhost:8000/health> |
| PostgreSQL | `localhost:5433`, database `lostnfound` (5433 avoids clashing with a locally installed PostgreSQL) |

## Run the tests

```bash
cd backend && ./gradlew build            # needs Docker running (Testcontainers)
cd ml && pip install -r requirements-dev.txt && pytest
cd android && ./gradlew assembleDebug
```

## Run the app

Open `android/` in Android Studio and run the `app` configuration on an emulator or phone.

## Licence

[MIT](LICENSE)
