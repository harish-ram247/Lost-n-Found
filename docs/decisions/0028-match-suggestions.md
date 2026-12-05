# 0028. Match suggestions: the poster sees the top 5 on their own item, hybrid when it has a vector, words otherwise

- **Status:** Accepted
- **Date:** 2026-12-05
- **Phase:** Phase 4
- **Area:** Backend, Client, AI, Security

## Context

Plan step 5: show the top suggestions in the app. The score exists ([0027](0027-hybrid-score.md)) and every item gets a vector shortly after posting ([0026](0026-embedding-pipeline.md)). This step decides:
- who may ask for an item's matches;
- what they see, and where in the app;
- what happens when an item has no vector yet.

The plan's rule: "If the embedding service is down, posting still works and search falls back to the baseline."

Changing the API shape later means changing the app too, and the access rule is a privacy decision.

## Options

**Who may see an item's matches**

| Option | For | Against |
| :--- | :--- | :--- |
| **Only the item's poster, and staff** | Suggestions serve the person who lost or found the thing; desk staff match on people's behalf | Someone browsing can't see "items like this one" |
| Any signed-in user | A "similar items" list on every page | Turns the matcher into a search-by-example over everyone's posts, which makes scraping easier |

**When the item has no vector**

| Option | For | Against |
| :--- | :--- | :--- |
| **Fall back to the full-text baseline, and say so in the response** | Always gives something useful; meets the plan's rule | Two score scales; the app has to say which one it got |
| Return nothing until the vector arrives | One method | Blank for the first seconds, and for as long as the service is down |
| Call the ML service during the request | Fresh vector | Ties reading suggestions to the service being up, the thing [0026](0026-embedding-pipeline.md) avoided |

**Where in the app**

| Option | For | Against |
| :--- | :--- | :--- |
| **A "Possible matches" section on the poster's own item page** | No new screen; the owner opens their post and sees candidates; tapping one leads to the existing claim flow | Only visible to those who open their item |
| A separate "Matches" tab | Easy to find | A new screen to build, for a list that's usually one or two items long |

## Decision

**Endpoint:** `GET /api/items/{id}/matches?limit=5` (limit 1 to 20). It answers `{"method": "HYBRID" | "TEXT", "matches": [{"item": ..., "score": 1.234}]}`.

**Who may call it:** the item's poster, and staff and admins. Anyone else gets 403. A hidden item returns 404 to anyone else, as everywhere ([0022](0022-abuse-controls.md)).

**Which items are candidates:**
- open, visible, unexpired items of the other type;
- posted by someone else;
- within the time rule: the found item can't have been found more than 3 hours before the loss. A FOUND source applies the same rule from the other side.
- A closed or expired source returns an empty list.

**Ranking:**
- **HYBRID,** when the source has a vector from the configured model. This is the [0027](0027-hybrid-score.md) formula in one SQL query. Candidates without a vector yet are left out until the job gives them one, a few seconds later.
- **TEXT,** otherwise. This is the [0024](0024-full-text-baseline.md) baseline: shared English words ranked by `ts_rank_cd`, with ties broken by place and then the time gap. Search vectors are built in the query; there's no stored column or index.

**Settings:** the weights are under `app.matching` in `application.yml`, with a comment to keep them equal to `CHOSEN` in `ml/eval/hybrid.py`.

**The app:** a "Possible matches" section on the poster's own open item.
- It shows the top 5 cards, each with the title, category, place and date. Tapping a card opens that item.
- It notes when the matches came from shared words only.
- If loading fails, the section shows its own error and a retry; the rest of the page still works.

## Why

- **Poster only.** The people who need suggestions are the owner and the finder of that item. A stranger who could ask "what's similar to this?" for any item would have an easier way to sweep the feed. Staff are included because they match items for people at the desk.
- **Fallback to text** keeps suggestions working while the ML service is down, or in the first seconds after posting, which is exactly what the plan asks. The response says which method ran, so the app can be honest that the list is rougher.
- **Leaving out candidates without a vector** in hybrid mode keeps one scale for the whole list. They join a few seconds later.
- **Five suggestions.** [0023](0023-matching-test-set.md)'s recall@5 is 1.00 for the hybrid on dev, so five almost always contain the true match, and five cards fit on a phone screen.
- **The score is in the response** for debugging and for step 6, but the app doesn't show it. A number like 1.19 means nothing to a student.

## Limitations and consequences

- **Owners must open their item to see suggestions.** Telling them when a strong match appears is step 7 (alerts), which needs the cut-off from step 6.
- **Every suggestion is shown, however weak.** With no cut-off yet, a lone weak candidate still appears as the top "possible match". Step 6 sets the threshold; then weak ones can be hidden or labelled.
- **The weights live in two places** (`application.yml` and `hybrid.py`). Only a comment keeps them in step; a mismatch would mean the app runs a score that wasn't tuned.
- **The TEXT fallback builds search vectors for every candidate on each request.** That's fine for hundreds of open items, but needs a stored column and an index at tens of thousands.
- **The two methods score on different scales.** They're never mixed in one list, but step 6's cut-off applies only to HYBRID.
- **A free-text place note gets no place bonus.**

## Revisit if

- **Step 6 picks a cut-off:** hide or label suggestions below it, and alert on the strong ones (step 7).
- **The feed reaches thousands of open items:** store the search vector, index it, and measure the hybrid query.
- **Pilot users want "similar items" while browsing:** reconsider wider access, with rate limits.
- **The weights are retuned:** change both places in one commit, or move them into one shared file.

## Questions an interviewer might ask

- Who can see suggestions, and why not everyone?
- What happens when the ML service is down?
- Why does the API say which method it used?
- How do you keep the tuned weights in Python and the production query in step?
- Why five suggestions?
- How would you add "Not mine" feedback, and what would you do with it? (Step 8: record it per pair, leave that pair out, and use it as labelled data.)

## What I learned (fill in at the phase review)

-
