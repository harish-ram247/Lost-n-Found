# Matching evaluation

Scores matching methods on a labelled set of lost and found reports (plan.md Phase 4,
[decision 0023](../../docs/decisions/0023-matching-test-set.md)).

Run from `ml/`:

```powershell
.venv\Scripts\python -m eval.check     # validate the set after every edit, and see its counts
.venv\Scripts\python -m eval.run       # score every method on the dev split
.venv\Scripts\python -m eval.run -m category_time
```

The **test split is held back**. Score it once, after choosing and tuning a method:
`python -m eval.run --split test --final`.

## Editing the set

`data/matching-set.yaml` holds one entry per physical object; its header lists the rules.

- **To add a real case,** write both sides as the owner and the finder actually wrote them, and set `synthetic: false`.
- **When you replace a draft,** keep its `split`. Moving pairs between dev and test after seeing scores defeats the point of holding them back.
- **Places** come from `data/places.yaml`. That list is a draft until the Phase 1 campus walk.

## Adding a method

Write a function `(lost, found_items) -> list of found ids, best first` in `methods.py`, and add it to `METHODS`.
It may leave items out (a hard filter); a true match left out counts as a miss.
