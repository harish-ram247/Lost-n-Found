# 0026. Embedding pipeline: a background job fills in vectors after posting, from a model baked into the ML service image

- **Status:** Accepted
- **Date:** 2026-12-05
- **Phase:** Phase 4
- **Area:** AI, Backend, DevOps

## Context

[0025](0025-embedding-model.md) chose the model: all-MiniLM-L6-v2 through fastembed. Now every item needs its vector stored beside it in PostgreSQL, so matching (steps 4 and 5) can rank by meaning.

plan.md sets a hard rule: "If the embedding service is down, posting still works and search falls back to the baseline." Several choices follow from it, and they'd be awkward to change once matching depends on them:
- when an item gets its vector;
- what happens when the ML service is down, or runs the wrong model;
- how the table is keyed;
- how the service gets its model files.

## Options

**When the vector is made**

| Option | For | Against |
| :--- | :--- | :--- |
| Inside the post request: call the service, then save | The vector exists the moment the item does | Posting waits for the service (about 100 ms, or the full timeout when it's down). A down service means failing the post or saving without a vector anyway |
| **A background job finds items without a vector and fills them in** | Posting never touches the service; outages and catch-up are the same code path | A few seconds' delay before an item can be matched |
| A queue (the outbox pattern from [0019](0019-notification-outbox.md), with a row per item) | Explicit retries and attempt counts | A second table that duplicates what "has no vector" already says |

**How the service gets the model**

| Option | For | Against |
| :--- | :--- | :--- |
| **Download it while building the image** | Starts without network access; every container runs exactly the same files | A bigger image (+92 MB); changing the model means rebuilding |
| Download at start-up | A smaller image | Start-up depends on Hugging Face being reachable; slower restarts |
| A volume shared between containers | Download once | One more thing to set up on the host |

## Decision

**ML service** (`ml/app/main.py`): `POST /embed` takes `{"texts": [...]}` and answers `{"model", "dimensions", "vectors"}`.
- **Limits:** 1 to 64 texts, each 1 to 2,000 characters.
- **Loading:** the model loads once at start-up. The endpoint is a plain `def`, so FastAPI runs it in a worker thread and `/health` still answers during a slow batch.
- **Model files:** the Dockerfile downloads them at build time into `/models`, using the `EMBEDDING_MODEL` and `MODEL_CACHE` environment variables.
- **Access:** the service has no authentication. It's reached only from the API container, and compose binds its port to 127.0.0.1.

**Table** (V11): `item_embeddings` has these columns:
- `item_id`, deleted with the item;
- `model_name`;
- `embedding vector(384)`;
- `created_at`.

The primary key is `(item_id, model_name)`. There is no vector index ([0025](0025-embedding-model.md)).

**Job** (`EmbeddingJob`, every 5 seconds):
- **What it picks up:** open, unexpired items with no vector from the configured model, oldest first, 32 per request to the service. It embeds `"{title}. {description}"`, the same text the model was scored on.
- **Saving:** each vector is inserted with `ON CONFLICT DO NOTHING`. An item deleted meanwhile is skipped.
- **When the service fails:** the job stops for this run and tries again in 5 seconds. It logs one warning when the outage starts and one line when the service answers again.
- **Safety checks:** the job refuses, and saves nothing, if the service reports a different model from `app.embeddings.model` or vectors that aren't 384 numbers long.
- **Settings:** under `app.embeddings`. An empty `ML_BASE_URL` turns embeddings off.

**HTTP client:** the backend's HTTP client is pinned to HTTP/1.1 (see Why).

## Why

- **The job satisfies the plan's rule by construction.** Posting never calls the service, so a slow or dead service can't slow or fail a post. There's no separate retry path to forget, because "the service was down" and "the item is new" are the same state: no vector yet.
- **A few seconds' delay doesn't matter.** Owners and finders post hours apart. The matching that uses the vector (step 5) can run when the vector arrives.
- **No queue table.** "Open item with no vector for this model" is already the queue. An outbox would only repeat it. Unlike notifications, embedding twice is harmless: the same text gives the same vector, and the insert ignores duplicates. So two servers need no leases.
- **The model name is part of the key,** so a model change can never mix vectors that aren't comparable. The job refuses a mismatched service instead of quietly storing vectors in a different space. This follows the same idea as the push sender refusing a key from the wrong Firebase project ([0017](0017-push-notifications-fcm.md)).
- **Baking the model into the image** makes start-up independent of the internet and pins the exact files.
- **HTTP/1.1.** Running the full stack showed that every request reached the service with an empty body. Java's HttpClient tries HTTP/2 first, which over plain `http` means an `Upgrade: h2c` request, and uvicorn dropped the body of that request. The unit test with a fake server couldn't show it; only running both real services did.

**Measured:**
- **The service:** with the model loaded, the container uses about 220 MiB of RAM and embeds a batch of 32 items in about 96 ms on this laptop.
- **The image:** 92 MB of model, 276 MB of Python libraries, and the Python base. With PyTorch it would be far larger.
- **In the running stack:** the 3 open items in the dev database got vectors right after start-up. An item posted with the service stopped got its vector 10 seconds after the service came back.

## Limitations and consequences

- **A new item can't be matched for up to about 5 seconds,** longer if the service is down.
- **A text the service always rejects would block the queue,** because the job retries the same oldest batch on every run. The API's limits (title up to 80 characters, description up to 1,000) keep every text well inside the service's limits, so this shouldn't happen. If it does, the warning in the log names the error.
- **An item edited after posting would keep its old vector.** There's no edit endpoint today. Adding one must delete the item's vector so the job makes it again.
- **Changing the model is a migration:** embed everything under the new name (the job does this once `app.embeddings.model` changes), switch matching over, then delete the old rows. A different vector size needs a new column type.
- **The service has no authentication.** That's fine on one host's private network. A deployment that exposes it needs a shared secret or network rules (Phase 5).
- **One job thread embeds everything.** Hundreds of posts a day is far below its capacity (about 300 items a second), but a bulk import would take a while.
- **The image grows with the model,** and each model change means rebuilding it.

## Revisit if

- **Matching needs the vector the instant an item is posted:** call the job right after the post commits, keeping the scheduled run as the fallback.
- **Items become editable:** delete the vector on edit.
- **The ML service is deployed apart from the API** (Phase 5): add authentication, and check the timeout against the network.
- **A poisoned text ever blocks the queue:** add an attempts count per item and skip after a few failures.

## Questions an interviewer might ask

- Why not call the embedding service when the item is posted?
- How does posting keep working when the ML service is down? How do the items catch up?
- Two backend servers run the job at once. What happens? (Both may embed the same item; the second insert does nothing. No harm, so no lock.)
- Why is the model name part of the primary key?
- Why bake the model into the Docker image?
- Your tests passed, but the real services didn't work together. What was wrong, and why didn't the tests catch it? (HTTP/2 upgrade over plain HTTP; the fake server never made a real connection.)
- What would you change before deploying the ML service on its own host?

## What I learned (fill in at the phase review)

-
