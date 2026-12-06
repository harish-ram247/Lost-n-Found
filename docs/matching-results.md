# Matching results: the held-back test split (Phase 4)

Run once, on 2026-12-06, after every choice in Phase 4 was made and merged (`main` at 06e258a). Nothing was changed after seeing these numbers ([0023](decisions/0023-matching-test-set.md)): retuning to them would make them overstate real accuracy.

```powershell
docker compose --profile eval up -d eval-db
cd ml
.venv\Scripts\python -m eval.run --split test --final
.venv\Scripts\python -m eval.threshold --split test --final
```

**The set:**
- 102 pairs: 68 dev and 34 test, 72 of them marked hard;
- 114 found items in the pool;
- 12 lost reports whose item was never found, all in dev;
- all 228 reports are synthetic, drafted by Claude and edited by me.

## Ranking: does the true found item come first?

The question each method answers: for each lost report, rank every found item; where does the true one land?
- **R@k:** the share of true items in the top k.
- **MRR:** the average of 1/rank.
- **Hard R@5:** R@5 on the pairs marked hard.
- **ms/query:** time to rank one lost report on the laptop, after setup.

| Method | Dev MRR | **Test MRR** | Test R@1 | Test R@3 | Test R@5 | Test Hard R@5 | Test ms/query |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| random | 0.062 | 0.059 | 0.00 | 0.06 | 0.06 | 0.08 | 0.07 |
| category_time | 0.690 | 0.718 | 0.59 | 0.85 | 0.88 | 0.88 | 0.03 |
| fts_simple | 0.757 | 0.685 | 0.53 | 0.82 | 0.88 | 0.88 | 5.41 |
| fts_english | 0.849 | 0.787 | 0.65 | 0.88 | 0.94 | 0.92 | 4.56 |
| fts_english_filtered | 0.855 | 0.804 | 0.74 | 0.88 | 0.88 | 0.88 | 3.47 |
| fts_english_time (the baseline, [0024](decisions/0024-full-text-baseline.md)) | 0.888 | **0.882** | 0.79 | 0.97 | 0.97 | 0.96 | 4.16 |
| emb_minilm (in use, [0025](decisions/0025-embedding-model.md)) | 0.923 | **0.892** | 0.82 | 0.94 | 0.97 | 0.96 | 9.73 |
| emb_bge_small | 0.936 | 0.894 | 0.82 | 0.97 | 0.97 | 0.96 | 13.96 |
| emb_multilingual_minilm | 0.925 | 0.951 | 0.91 | 1.00 | 1.00 | 1.00 | 17.25 |
| emb_jina_small | 0.949 | 0.956 | 0.94 | 0.94 | 1.00 | 1.00 | 9.13 |
| **hybrid (in use, [0027](decisions/0027-hybrid-score.md))** | 0.993 | **0.978** | **0.97** | 0.97 | 1.00 | 1.00 | 12.07 |
| hybrid_category_only | 0.923 | 0.892 | 0.82 | 0.94 | 0.97 | 0.96 | 8.20 |
| hybrid_place_only | 0.953 | 0.960 | 0.94 | 0.97 | 0.97 | 0.96 | 8.88 |
| hybrid_time_only | 0.961 | 0.946 | 0.91 | 1.00 | 1.00 | 1.00 | 8.28 |

The dev numbers come from the same run, for comparison. The `hybrid_*_only` rows add one bonus at a time to `emb_minilm`.

## Alerts: how many point to the true item?

Hybrid score at each cut-off ([0029](decisions/0029-alert-threshold.md)). Every pair at or above the cut-off counts as one alert.

| Cut-off | Alerts | Right | Precision | Recall | Owners with a wrong alert |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 0.75 | 49 | 33 | 0.67 | 0.97 | 12 |
| 0.80 | 41 | 33 | 0.80 | 0.97 | 7 |
| **0.85 (in use)** | **35** | **31** | **0.89** | **0.91** | **4** |
| 0.90 | 29 | 28 | 0.97 | 0.82 | 1 |
| 0.95 | 24 | 24 | 1.00 | 0.71 | 0 |

**At 0.85, 31 of 35 alerts point to the true item:** precision 0.89, recall 0.91. On dev it was 0.87 and 0.88.

**Worst case,** with each look-alike moved next to its pair: 37 alerts, 31 right, precision 0.84 (dev 0.82).

## What this says

- **The hybrid score holds up on pairs it never saw.** MRR is 0.978 against 0.993 on dev, and it ranks the true item first for 33 of 34 lost reports.
  - It beats its own text-only part (emb_minilm, 0.892) and the full-text baseline (0.882) by about 0.09.
  - That is the same gap as on dev, so the place and time bonuses weren't fitted to the dev pairs.
- **The alert cut-off holds too:** precision 0.89 against the 70% aim, and 0.84 in the worst case. Choosing 0.85 over 0.80 costs 2 of 34 pairs here (recall 0.97 to 0.91), and halves the owners who get a wrong alert (7 to 4).
- **Text alone drops a little on test,** except for two models:
  - emb_minilm goes from 0.923 to 0.892, and full-text search barely moves (0.888 to 0.882);
  - emb_jina_small (0.956) and emb_multilingual_minilm (0.951) score higher than on dev.
  - So **on text alone, the model in use (0.892) now trails jina (0.956) and the multilingual model (0.951) by about 0.06.**
  - On dev, jina was already ahead (0.949 against 0.923). [0025](decisions/0025-embedding-model.md) called that a tie within noise and chose MiniLM for being 5 to 10 times faster.
  - On test, the gap is 4 lost reports at R@1 out of 34. One report moves MRR by up to 0.03, so this is still a small sample, but it now points the same way on both splits.
  - With the hybrid bonuses, MiniLM gets 33 of 34 first, which leaves one report for any other model to improve on.
  - **Speed:** in this run, with the models already cached, every embedding model ranks a lost report in 9 to 17 ms, and jina takes 9.1 ms against MiniLM's 9.7. 0025 measured 7 against 40 to 70 ms. That speed reason needs measuring again in the ML service before it's relied on.
  - **Not acted on here:** switching models because of the test split is exactly the overfitting the split exists to prevent. It's a question for the Phase 4 review and for real pairs, as 0025's "Revisit if" says.
- **Speed is not a concern for ranking:**
  - every method ranks a lost report against 114 found items in under 20 ms on the laptop;
  - the hybrid takes about 12 ms;
  - in the app, the embedding is made once in the background, so suggestions only pay for the SQL scan.

## Limits

- **Small:** 34 test pairs. One pair is 3 points of R@1. A difference of a few hundredths is noise.
- **Synthetic:** every report was written for this set, by Claude and edited by me, not by students who lost something. Real posts are shorter, vaguer and more mixed in language.
- **No never-found owners in test:** all 12 are in dev. So the test alert precision only counts wrong alerts about look-alikes, not alerts to someone whose item never turned up.
- **Time flattered:** decoys were drafted a day or more from their look-alikes, which helps the time bonus ([0027](decisions/0027-hybrid-score.md)). The worst case removes that for places, not for time.
- **These are offline numbers.** The real check is the "Not mine" rate on alerts during the pilot ([0031](decisions/0031-not-mine.md)).
