# Matching evaluation

Scores matching methods on a labelled set of lost and found reports (plan.md Phase 4,
[decision 0023](../../docs/decisions/0023-matching-test-set.md)).

The full-text and embedding methods run their SQL in a throwaway PostgreSQL ([decision 0024](../../docs/decisions/0024-full-text-baseline.md)).
Start it once from the repository root; it keeps nothing on disk:

```powershell
docker compose --profile eval up -d eval-db
```

Then run from `ml/`:

```powershell
.venv\Scripts\python -m eval.check     # validate the set after every edit, and see its counts
.venv\Scripts\python -m eval.run       # score every method on the dev split
.venv\Scripts\python -m eval.run -m category_time
.venv\Scripts\python -m eval.run -m fts_english_time --misses   # which lost reports it gets wrong, and what came first
```

The embedding methods (`emb_*`, [decision 0025](../../docs/decisions/0025-embedding-model.md)) download
their model the first time, 65 to 240 MB each, into `ml/.cache/fastembed` (git-ignored;
`EVAL_MODEL_CACHE` moves it). Scoring all four takes a few minutes; pick one with `-m emb_minilm`.

The hybrid score (`hybrid`, [decision 0027](../../docs/decisions/0027-hybrid-score.md)) adds
category, place and time bonuses to the text similarity. Its weights come from the tuner, which
uses the dev split only:

```powershell
.venv\Scripts\python -m eval.tune   # grid of weights, a 2-fold overfitting check, and a worst case
.venv\Scripts\python -m eval.tune --model jina_small   # the same for another model
```

If you change a weight, change `CHOSEN` in `hybrid.py` and say why in the dev log.

The alert cut-off ([decision 0029](../../docs/decisions/0029-alert-threshold.md)) comes from
`.venv\Scripts\python -m eval.threshold`: precision and recall of push alerts at each cut-off,
on the dev split, including owners whose item was never found.

The backend runs the same numbers from `app.matching` in `backend/src/main/resources/application.yml`.
`tests/test_eval_threshold.py` fails if the two disagree, so change both in one commit.

To compare models as served (image size, memory, start-up, speed), build an image per model and run
`python -m eval.bench_service` (see its help; `--one-core` imitates a 1-vCPU host). Results are in
[docs/matching-results.md](../../docs/matching-results.md).

Another database can be used with `EVAL_DATABASE_URL`. The full-text and embedding tests skip when the database
isn't running, except in CI, where they fail.

The **test split is held back**. Score it once, after choosing and tuning a method:
`python -m eval.run --split test --final` and `python -m eval.threshold --split test --final`.
That was done on 2026-12-06; the results are in [docs/matching-results.md](../../docs/matching-results.md).

## Editing the set

`data/matching-set.yaml` holds one entry per physical object; its header lists the rules.

- **To add a real case,** write both sides as the owner and the finder actually wrote them, and set `synthetic: false`.
- **When you replace a draft,** keep its `split`. Moving pairs between dev and test after seeing scores defeats the point of holding them back.
- **Places** come from `data/places.yaml`. That list is a draft until the Phase 1 campus walk.

## Adding a method

A method is a context manager: it is set up once with the whole set (load the found items, build
an index; not timed), then yields a function `lost report -> list of found ids, best first` (timed).
See `category_time` in `methods.py` for the smallest example and `fts.py` for one that uses a database.
Add it to `METHODS` in `run.py`.
It may leave items out (a hard filter); a true match left out counts as a miss.
