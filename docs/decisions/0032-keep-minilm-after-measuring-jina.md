# 0032. Keep all-MiniLM-L6-v2 after measuring jina in the service and inside the hybrid

- **Status:** Accepted
- **Date:** 2026-12-06
- **Phase:** Phase 4 (follow-up)
- **Area:** AI

## Context

[0025](0025-embedding-model.md) chose all-MiniLM-L6-v2 over jina-embeddings-v2-small-en. It treated their quality as a tie (dev MRR 0.923 against 0.949) and let speed decide: 7 ms a query against 40–70.

Two later measurements questioned that:
- **The held-back split** ([results](../matching-results.md)): on text alone, jina scored 0.956 against MiniLM's 0.892. jina was ahead on both splits.
- **The real ML service, one core and one thread:** jina is 1.1–1.7 times slower, not 5–10. It uses 327 MiB at peak against 244. The speed reason in 0025 doesn't hold.

So the choice had to be made again, on what the app actually uses: the hybrid score and its alerts. It only matters if it's made before real data and a cut-off build up around one model.

0025's decision stands, so it isn't superseded. This record replaces its *reasons*.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| **Keep MiniLM** | Tied on ranking inside the hybrid; a cut-off that tolerates drift; nothing to migrate | Slightly worse alerts on dev (within noise); behind on text alone on both splits |
| Switch to jina now | Better text-only scores on both splits; slightly better alerts on dev | A migration to 512-number vectors, re-embedding, and a cut-off chosen again in a fragile band, with no held-back pairs left to confirm it |
| Run both and decide on the pilot | Real evidence | Two vectors per item, two cut-offs, and more memory, for a choice that may not matter |

**On dev, each model with its own tuned weights** (`python -m eval.tune --model …`):

| | MiniLM | jina |
| :--- | :--- | :--- |
| Hybrid MRR, in-sample | 0.993 | 0.993 |
| Hybrid MRR, 2-fold held-out halves | 0.985 and 0.971 | 0.985 and 0.980 |
| Worst-case MRR | 0.971 | 0.978 |
| Alerts at about the same recall | 0.85: precision 0.87, recall 0.88 | 0.975: precision 0.91, recall 0.91 |
| Worst-case alert precision | 0.82 | 0.85 |
| Precision points per 0.01 of cut-off | about 2.6 | 3–10 |

## Decision

**Keep all-MiniLM-L6-v2** for the hybrid score, the suggestions and the alerts, with the weights from [0027](0027-hybrid-score.md) and the cut-off from [0029](0029-alert-threshold.md).

**Kept from this work:**
- `--build-arg EMBEDDING_MODEL` in the Dockerfile;
- `eval.tune --model`;
- `eval.bench_service`;
- the service's `EMBEDDING_THREADS` setting.

Comparing a model later is now a few commands, not a project.

## Why

- **The app ranks with the hybrid, not with text alone,** and there the two tie. Both put 67 of 68 true items first, and the held-out halves differ by one query. Place and time already correct what the weaker text model misses.
- **The alert gain is within noise.** It's 2 more right alerts out of about 68, on synthetic pairs.
- **MiniLM's cut-off is more robust.** jina gives unrelated texts high cosine scores, so its useful cut-offs are squeezed between 0.95 and 1.00. A small shift in scores on real posts, which are shorter and more mixed in language, would swing jina's precision much more.
- **Switching costs are real, and the result couldn't be checked:**
  - a migration;
  - re-embedding every item, without the alert job treating the new vectors as new;
  - new weights and a new cut-off;
  - and the test split is spent.
- **0025's speed reason is withdrawn,** not reused. jina's extra 83 MiB and 1.1–1.7 times slowdown are small, and they aren't why MiniLM stays.

## Limitations and consequences

- **On text alone, MiniLM is the weaker model on both splits.** If a future feature ranks by text without place and time (a search box, say), this choice should be revisited for that feature.
- **All the evidence is synthetic.** Real posts may separate the models more, either way.
- **The multilingual model** (0.951 on test, text only) wasn't put through the hybrid. The set has very little Tanglish, so it couldn't show its strength anyway.

## Revisit if

- **The pilot gives real pairs:** score both models' hybrids on them, and switch if jina is ahead by more than the noise.
- **The "Not mine" rate on alerts is high** ([0031](0031-not-mine.md)), and text similarity is to blame when the misses are read.
- **A feature ranks by text alone.**
- **Real posts show much Tanglish:** try the multilingual model in the hybrid.

## Questions an interviewer might ask

- Your test set said another model was better. Why didn't you switch?
- Why compare models at the same recall rather than the same cut-off?
- What made your first speed measurement wrong?
- Why is a model whose scores are bunched up riskier for a threshold?
- How would you switch models in production without alerting everyone again?

## What I learned (fill in at the phase review)

-
