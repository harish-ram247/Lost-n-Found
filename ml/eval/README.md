# Matching evaluation

Scores matching methods on a labelled set of lost and found reports (plan.md Phase 4,
[decision 0023](../../docs/decisions/0023-matching-test-set.md)).

The full-text methods run their SQL in a throwaway PostgreSQL ([decision 0024](../../docs/decisions/0024-full-text-baseline.md)).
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

Another database can be used with `EVAL_DATABASE_URL`. The full-text tests skip when the database
isn't running, except in CI, where they fail.

The **test split is held back**. Score it once, after choosing and tuning a method:
`python -m eval.run --split test --final`.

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
