# 0027. Hybrid score: embedding similarity plus place and time bonuses, weights tuned on dev, no category bonus

- **Status:** Accepted
- **Date:** 2026-12-05
- **Phase:** Phase 4
- **Area:** AI, Database

## Context

Plan step 4: a hybrid score combining text similarity, category, place distance and time gap. With embeddings alone ([0025](0025-embedding-model.md)), 9 of 68 dev lost reports don't have their true match first. 7 of those lose to a look-alike: another black wallet, another bike key. Text can't separate two identical descriptions. Where and when the item was found can.

This choice is costly to change later:
- **The formula becomes the backend's matching query** (step 5).
- **Its score is what the alert cut-off is chosen on** (step 6). Changing the formula afterwards means choosing the cut-off again.

The weights are fitted to data, so the main risk is fitting them to these 68 synthetic queries rather than to how people really post.

## Options

**How to combine the signals**

| Option | For | Against |
| :--- | :--- | :--- |
| **A weighted sum: cosine similarity plus small bonuses** | Easy to explain, to write in SQL and to tune with a small grid. Each weight reads as "how much text similarity a matching place is worth" | Assumes the signals add up; the weights are hand-tuned |
| Hard filters on category and place, then sort by text | Simplest | Loses every pair where people disagree on category or place ([0024](0024-full-text-baseline.md) measured that cost) |
| A learned model, such as logistic regression or gradient boosting on pair features | Learns the weights and interactions from data | 68 queries is far too little to train it without overfitting; harder to explain and to run in SQL |
| Reciprocal rank fusion of separate rankings (text, time, place) | Needs no tuning of scales | Throws away how close two scores are; still needs a weight per ranking |

**How to pick the weights**

| Option | For | Against |
| :--- | :--- | :--- |
| **A small grid on dev (192 combinations), the best MRR, ties broken towards smaller weights, checked with 2-fold** | Cheap; the 2-fold check shows whether the grid fits noise | Still tuned on 68 synthetic queries |
| Pick by judgement | No overfitting to the set | No evidence |
| Tune on dev and test together | More data | Then there's no honest final number ([0023](0023-matching-test-set.md)) |

## Decision

**The score:**

```
score = cosine similarity of the MiniLM embeddings
      + 0.1 if same place, 0.05 if same building
      + 0.2 × exp(-hours between lost and found / 24)
```

- **Filter:** an item found more than 3 hours before the loss is still excluded.
- **Category:** no bonus (weight 0).
- **Ties:** broken by ID.

**Where it lives:**
- `ml/eval/hybrid.py` holds the formula twice: in numpy for tuning, and as one SQL query in pgvector, which the backend can use. A test checks that both give the same MRR on dev.
- `CHOSEN` holds the weights.
- `python -m eval.tune` shows the grid, the 2-fold check and a worst case.

**Scores** (dev split, 68 queries):

| Method | R@1 | R@3 | MRR | ms/query |
| :--- | :--- | :--- | :--- | :--- |
| category_time (rules) | 0.50 | 0.88 | 0.690 | 0.01 |
| fts_english_time ([0024](0024-full-text-baseline.md)) | 0.82 | 0.94 | 0.888 | 1.4 |
| emb_minilm ([0025](0025-embedding-model.md)) | 0.87 | 0.99 | 0.923 | 5.4 |
| text + category bonus only | 0.87 | 0.99 | 0.923 | 5.5 |
| text + place bonus only | 0.91 | 1.00 | 0.953 | 5.5 |
| text + time bonus only | 0.93 | 1.00 | 0.961 | 6.9 |
| **hybrid (text + place + time)** | **0.99** | **1.00** | **0.993** | **6.6** |

**Checks on the gain:**
- **The 2-fold check:** tuning on one half of dev and scoring the other gave held-out MRR 0.985 and 0.971. Text alone scored 0.931 and 0.914 on the same halves.
- **The worst case:** every decoy moved to the place of its look-alike, 30 minutes after it was found. Text alone scored 0.920 and the hybrid 0.971.

## Why

- **Time and place separate look-alikes.** The 9 text-only misses had their true match found 0.5 to 6 hours after the loss. The decoys that beat them were mostly found a day or more away, or somewhere else.
- **Bonuses, not filters.** A matching place adds 0.1, about the gap between a good text match and a close one, so it breaks near-ties without overruling clearly different text. The same holds for time. A pair where the owner guessed the place wrong only loses the bonus; with a filter it would never be found.
- **No category bonus.** It changed nothing: 0.923 with or without it. The text already says "wallet" or "keys", and a bonus would only hurt the pairs where owner and finder chose different categories. The grid's tie-break chose 0.
- **A 24-hour time scale.** After a day, the time bonus is 37% of its full value. Most items are handed in within hours. The grid scored 6, 24 and 72 hours about the same, so the middle value was kept.
- **A weighted sum,** because with 68 queries the only defensible models have very few parameters. Four numbers on a coarse grid, checked by 2-fold, is about as much as this set can support.
- **The 2-fold check came out healthy.** The held-out scores (0.985, 0.971) are close to the tuned ones, and well above text alone, so the gain isn't the grid memorising pairs.

## Limitations and consequences

- **The set probably flatters time.** The decoys were drafted a day or more away from their look-alike (`--misses` and `eval.tune` show this). On a busy campus, look-alikes can turn up the same hour. The worst case shows the gain shrinking, from about 0.07 to about 0.05 MRR, but not vanishing. The true number needs real reports from the pilot.
- **The test split hasn't been scored.** These are dev numbers, and the weights were chosen on dev. The test split is held for the final table (plan step "Done when"), as [0023](0023-matching-test-set.md) requires.
- **Grid ties.** Many combinations reach 0.993; the chosen one is the simplest of them. Real data may favour others, so re-run the tuner when real pairs arrive.
- **Not a probability.** A score of 1.2 doesn't mean "very likely". Step 6 must choose the alert cut-off on this score's own scale, and choose it again if the formula changes.
- **Place uses only the place list.** A free-text place note scores 0 for place. Places without a building can't earn the half bonus.
- **The time bonus rewards closeness either way.** An item found 2 hours before the loss (inside the 3-hour slack) scores like one found 2 hours after it. With a slack that small, that's acceptable.

## Revisit if

- **Real pairs arrive:** re-run `eval.tune`. If the best weights move a lot, or the 2-fold check drops, the set was misleading.
- **Owners and finders turn out to agree on category almost always:** try the category bonus again.
- **The place list gets coordinates:** replace same place / same building with a distance.
- **There are several hundred real pairs:** a learned model (logistic regression on these features) becomes possible, and gives probabilities for alerts.

## Questions an interviewer might ask

- Why a weighted sum and not a machine-learned ranker?
- How did you choose the weights, and how do you know you didn't overfit 68 queries? (2-fold check; ties towards smaller weights; the test split untouched.)
- Why is category not in the score, when the plan asked for it? (It added nothing on top of the text, and could only hurt when people disagree.)
- Your score went from 0.92 to 0.99. Do you believe it? (Partly. The decoys are a day away from their look-alikes; the worst case gives 0.97. Real data decides.)
- What's an ablation, and what did yours show?
- How would you turn this score into a yes or no for sending an alert?

## What I learned (fill in at the phase review)

-
