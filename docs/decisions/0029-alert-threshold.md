# 0029. Alert cut-off: a hybrid score of 0.85, measured per alert, with a margin above the plan's 70% precision

- **Status:** Accepted
- **Date:** 2026-12-05
- **Phase:** Phase 4
- **Area:** AI, Product

## Context

Plan step 6: choose the alert cut-off from precision and recall on the test set, aiming for about 70% precision. [0006](0006-notification-reliability-and-claim-abuse.md) set the principle: alert only on strong matches, and show the rest in the app.

Suggestions in the app ([0028](0028-match-suggestions.md)) are shown whatever their score. A push notification interrupts someone. If too many are wrong, people turn notifications off and miss the right one. If the cut-off is too high, owners never hear about their item.

The number is costly to change later. It's tied to the hybrid formula ([0027](0027-hybrid-score.md)), and once alerts are live, changing it changes how often people get notified.

## Options

**What to measure**

| Option | For | Against |
| :--- | :--- | :--- |
| **Per alert: every (lost, found) pair at or above the cut-off counts as one alert** | What the server would do as found items arrive; it can't know a better one will come later | Stricter than a top-1 measure; looks worse |
| Per owner: only each owner's top suggestion | Simple | Assumes the server waits until every found item is in, which it can't |

**Which data**

| Option | For | Against |
| :--- | :--- | :--- |
| **The dev split: 68 pairs and the 12 never-found owners** | Keeps the test split untouched ([0023](0023-matching-test-set.md)); the never-found owners are all in dev, and they're the ones a false alert hurts most | Chosen and measured on the same data |
| The test split, as the plan says | An unbiased number | Then the test split was used to choose, and the final table would have nothing untouched left |

**The cut-off** (dev split, 80 owners; the user chose)

| Cut-off | Alerts | Right | Precision | Recall | Never-found owners alerted | Owners with a wrong alert |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| 0.75 | 108 | 68 | 0.63 | 1.00 | 6 | 27 |
| 0.80 | 85 | 63 | 0.74 | 0.93 | 2 | 15 |
| **0.85** | **69** | **60** | **0.87** | **0.88** | **1** | **8** |
| 0.90 | 58 | 53 | 0.91 | 0.78 | 0 | 4 |
| 0.95 | 47 | 45 | 0.96 | 0.66 | 0 | 2 |

With each decoy moved next to its look-alike (the worst case from [0027](0027-hybrid-score.md)), 0.85 gives precision 0.82 at the same recall.

## Decision

**The cut-off:** a match is strong, and worth a push alert, when its HYBRID score is at least 0.85.
- Below 0.85, a match only appears under "Possible matches" in the app.
- TEXT-fallback scores are on a different scale and never alert.

**Where the number lives:**
- `ALERT_THRESHOLD` in `ml/eval/threshold.py`;
- `app.matching.alert-threshold` in `application.yml`.

**A test keeps them in step:** `tests/test_eval_threshold.py` reads `application.yml` and fails if the backend's weights, time slack or cut-off differ from the tuned ones. That closes the "kept in step by a comment" gap that [0028](0028-match-suggestions.md) named.

**Measuring:** `python -m eval.threshold` prints the table and the worst case.

**What this step doesn't do:** sending the alerts is step 7.

## Why

- **0.85 over 0.80** (the user's choice). 0.80 is the lowest cut-off that reaches the plan's 70%. It reaches it by only 4 points, on a small synthetic set whose decoys are easier than real ones. 0.85 costs 3 of 68 pairs (recall 0.93 to 0.88). In return it halves the owners who get a wrong alert (15 to 8), and holds 0.82 precision even in the worst case. A missed alert isn't lost: the match still shows in the app.
- **Per-alert counting** matches how alerts will really be sent, one as each found item arrives. The cap per lost report in step 7 can only lower the wrong alerts further.
- **The dev split for choosing** keeps the test split untouched for the final table. The plan's "on the test set" would have spent it on a choice.
- **Testing that the backend matches** turns a comment into a check: changing a weight in one place and not the other now fails CI.

## Limitations and consequences

- **Chosen and measured on the same 80 dev owners,** all synthetic. Precision on real posts is unknown until the pilot. With 69 alerts, one more wrong one moves precision by about 1.4 points.
- **The cut-off belongs to this formula and this model.** Retuning the weights, or changing the model, means running `eval.threshold` again.
- **The time bonus helps the score as time passes.** A found item posted long after the loss scores lower and may not alert, though it may be the item. It still appears in the app.
- **Only 12 never-found owners.** "1 never-found owner alerted" is a rough count, not a rate.
- **No alert is sent yet.** Until step 7, 0.85 is a recorded number.

## Revisit if

- **The pilot shows real precision well below 70%,** or students say alerts are noisy: raise the cut-off.
- **Owners miss items that were in "Possible matches" all along:** lower it, or remind them in the app.
- **The weights or the model change:** re-run `python -m eval.threshold` before shipping.
- **The final test-split table** shows precision at 0.85 far from dev's: the set or the choice was off.

## Questions an interviewer might ask

- How did you pick the notification threshold?
- What's the difference between precision and recall here, in plain words? (Of the alerts sent, how many were right; of the items found, how many owners were told.)
- Why not just take the lowest threshold that hits 70%?
- Why did you count every pair above the threshold, not just the top suggestion?
- Why choose on the dev split when the plan said the test set?
- How do you stop the Python and Kotlin copies of the numbers drifting apart?

## What I learned (fill in at the phase review)

-
