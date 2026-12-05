# 0023. Matching test set: one object per entry, a fixed held-back split, and recall@k and MRR over the whole pool

- **Status:** Accepted
- **Date:** 2026-12-05
- **Phase:** Phase 4
- **Area:** ML, Evaluation

## Context

Phase 4 compares matching methods: full-text search, embeddings, then a combined score. It also picks the alert cut-off ([0006](0006-notification-reliability-and-claim-abuse.md)). Every one of those claims rests on a labelled test set, so its design decides what the numbers mean.

Once scores are published, changing the set's format, its split or the metric makes old and new results impossible to compare. That's why it gets a record.

There's no real data yet: Phase 1 interviews and the places list haven't happened. The user decided the first version:
- **Sourcing:** I draft synthetic pairs, and the user edits them and adds real ones over time.
- **Style:** a realistic student mix of English, typos, very short posts and some Tanglish.
- **Places:** a generic draft list of campus places, to be replaced by the real one.

## Options

**File format**

| Option | For | Against |
| :--- | :--- | :--- |
| **YAML, one entry per physical object with its lost and/or found side** | Easy to read and edit by hand; a pair can't point at the wrong item by a typo | Needs PyYAML; long lines |
| Two lists (lost, found) linked by IDs | Mirrors the database | Hand edits break links silently |
| CSV | Opens in a spreadsheet | Multi-line text and nesting are awkward |
| Rows in PostgreSQL | Same place as the real data | Hard to review in a pull request; needs a database just to read |

**What a method is scored on**

| Option | For | Against |
| :--- | :--- | :--- |
| **Rank the true match among every found item in the set** | What the app actually does: one owner, the whole feed | Score depends on how many look-alikes the set holds |
| Classify each pair as match or not | Simple | Says nothing about ranking, which is what the owner sees |
| Rank among a few hand-picked candidates | Cheap | The picker decides how hard it is |

**Held-back data**

| Option | For | Against |
| :--- | :--- | :--- |
| **A `split` field fixed in the file, and a `--final` flag to score test** | Visible in review; the split can't drift; the flag stops casual peeking | Relies on discipline: the flag only reminds |
| Random split at run time | No field to maintain | Different every run unless seeded, and easy to tune on everything |
| Cross-validation | Uses all the data | Overkill for 100 pairs, and no single untouched number at the end |

## Decision

**Files:** `ml/eval/data/matching-set.yaml` holds the set, and `ml/eval/data/places.yaml` holds the draft places.
- **Each entry is one object**, written in one of three shapes:
  - **lost and found:** a pair;
  - **lost only:** never found, for alert precision later;
  - **found only:** a distractor nobody reported lost.
- **Fields on each side:** title, description, category, place and time, the same fields the app collects.
- **Fields on each entry:**
  - `split` (dev or test);
  - `difficulty` (hard when a look-alike could fool a method);
  - `synthetic` (unmarked counts as synthetic).
- **Categories are chosen per side,** as each person would in the app. They can disagree.

**Validation:** `python -m eval.check` refuses any of these, and reports every problem at once:
- unknown categories or places;
- duplicate IDs;
- times without a zone;
- a pair without an explicit split;
- a match found more than 3 hours before it was lost.

**Scoring:** `python -m eval.run`. For each lost report with a match, a method ranks every found item in the set. A method may also filter items out, which counts as a miss.
- **Metrics:** recall@1, 3, 5 and 10; MRR; recall@5 on the hard pairs; and milliseconds per query.
- **The test split** is only scored with `--final`.

**Reference methods** that every real method must beat:
- `random`, seeded, so it's the same on every run;
- `category_time`, the rules alone: same category, found after lost, then closest in time.

**First version:** 102 pairs (68 dev, 34 test, 72 marked hard), 12 distractors and 12 never-found reports. All of it is synthetic, and every report says so.

**Time density:** the drafts first spanned 18 days, which made time alone nearly decisive (rules R@1 0.87). They were folded into one week (2–7 November), keeping each pair's own time gap, so look-alikes overlap as they would on a busy campus. The rules' R@1 fell to 0.50.

## Why

- **Ranking the whole pool** is what the owner experiences: their item somewhere in a list of found items. Recall@k answers "did they see it in the first k?" and MRR answers "how near the top?".
- **One entry per object** makes the label (which found item is the true match) impossible to mistype. In a hand-edited file, label errors would quietly distort every score.
- **A fixed split** is the only defence against overfitting a small set. The test pairs give one honest number at the end; looking earlier makes it optimistic.
- **Reference methods give scale.** "Embeddings get MRR 0.7" means nothing without knowing that random gets 0.06 and the rules alone get 0.69.
- **Synthetic is the default** so no draft passes for real data. The report states the count.

## Limitations and consequences

- **All 102 pairs are synthetic and written by one author.** They share one writer's phrasing, and the hardest real cases (posts in Tamil script, photo-only posts, wrong places) are under-represented. Scores show how methods compare on this set, not real-world accuracy, until real pairs replace drafts.
- **Time density changes every score.** The one-week fold is a guess at campus volume (about 23 found items a day). Phase 1 should give a real number; a denser feed makes every method look worse.
- **"Hard" is a rough hand label** (72 of 102). Hard-pair recall is a pointer, not a measurement.
- **Each lost report has exactly one true match.** Two people reporting the same lost item, and items handed in twice, aren't modelled.
- **About 100 pairs give wide error bars.** On 34 test pairs, one more hit moves recall by about 3 points, so differences of a few points between methods mean nothing.
- **The category filter can't reach 9 pairs** where owner and finder picked different categories, so the rules method stops at R@10 0.93. Whether category should be a hard filter or only a signal is now a measured question for the combined score, not an assumption.
- **The `--final` flag only reminds.** Nothing stops running it early except the commitment in this record.

## Revisit if

- **Real reports arrive** (Phase 1, the pilot): replace drafts with them, keep the split field, and report synthetic and real scores separately.
- **The pilot shows a different daily volume:** re-fold the times, or weight the pool to match.
- **Photos are added to matching:** entries need image references, and the scorer needs image methods.
- **Two methods differ by less than the noise:** grow the set before choosing.

## Questions an interviewer might ask

- How did you evaluate your matching, and why those metrics?
- What's the difference between recall@k and MRR, and when would they disagree?
- How did you stop yourself overfitting to your test set?
- Your data is synthetic. What can and can't you conclude from it?
- Why did your simple baseline score so high at first, and what did you change? (Time leaked the answer; the feed wasn't dense enough.)
- How many test pairs do you need before a 3-point difference means something?

## What I learned (fill in at the phase review)

-
