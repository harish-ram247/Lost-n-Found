# 0024. Full-text baseline: OR-joined English lexemes, a time filter but no category filter, scored in a throwaway PostgreSQL

- **Status:** Accepted
- **Date:** 2026-12-05
- **Phase:** Phase 4
- **Area:** AI, Database

## Context

Plan step 2 is the baseline every later method must beat: PostgreSQL full-text search with category, place and time filters. Embeddings (step 3) and the hybrid score (step 4) are judged against it. It's also the fallback when the embedding service is down. So the query shape chosen here will probably become the backend's search query.

Several choices change the score a lot, and later results would no longer compare if they changed:
- how a lost report becomes a query;
- which text configuration to use;
- which rules are hard filters and which only sort.

Where the baseline runs also matters. A Python imitation of full-text search would measure the imitation, not PostgreSQL.

## Options

**How a lost report becomes a query**

| Option | For | Against |
| :--- | :--- | :--- |
| `plainto_tsquery` as is (AND of every word) | Built in; precise | A found item must contain every word the owner wrote. A long lost report matches almost nothing |
| **`plainto_tsquery`, with `&` swapped for `|` (OR), ranked by `ts_rank_cd`** | Any shared word makes a candidate; the ranking rewards more shared words, close together, in the title | Common words ("black", "found") pull in many weak candidates; relies on ranking to sort them |
| `websearch_to_tsquery` | Handles quotes and minus signs | Built for people typing search syntax, which lost reports aren't; still AND |
| Trigram similarity (`pg_trgm`) | Survives typos ("calculater") | A different extension and index; measures spelling, not words. A later candidate, not the baseline |

**Text configuration**

| Option | For | Against |
| :--- | :--- | :--- |
| **`english`** | Stems words ("bottles" = "bottle") and drops stop words | Stems Tanglish and brand names oddly; English only |
| `simple` | Keeps every word exactly as written | "bottle" doesn't match "bottles" |

**Filters**

| Option | For | Against |
| :--- | :--- | :--- |
| Category, time and place as filters | What the plan said | Owner and finder often pick different categories or places; a filter makes those pairs impossible to find |
| Category and time as filters, place only to sort | Place guesses are the least reliable | The category filter still loses pairs |
| **Time as a filter, place only to sort, category not used** | Time is the only rule that can't be wrong by much (with 3 hours' slack) | Ignores a useful signal when the categories do agree |

**Where it runs**

| Option | For | Against |
| :--- | :--- | :--- |
| **A throwaway PostgreSQL 18 (Docker profile `eval`, CI service container), loaded into a temp table per run** | The real feature, the same version as production; nothing kept | Needs Docker locally; the tests need a database |
| The development database | Already running | Mixes test data with app data |
| Testcontainers from Python | Starts itself | Slower; one more dependency |

## Decision

**Query:** title and description go through `plainto_tsquery`, and its `&` is swapped for `|`. Candidates are found items whose `tsvector` matches. They're ordered by `ts_rank_cd`, with title words at weight A and description words at weight B, and a GIN index on the vector.

**Configuration:** `english`.

**Baseline for later comparisons:** `fts_english_time`:
- **hard filter:** found no more than 3 hours before the loss;
- **ties broken by place:** same place, then same building, then the smallest time gap;
- **category is not used.**

**Kept for comparison:** `fts_simple`, `fts_english` (no filters), and `fts_english_filtered` (the plan's category and time filters).

**Where it runs:** service `eval-db` in `docker-compose.yml`:
- `pgvector/pgvector:pg18`, so step 3 can use the same database;
- profile `eval`, not started by default;
- `127.0.0.1:5435`, user, password and database all `eval`;
- data in tmpfs.

CI runs the same image as a service container for the ml job. The full-text tests skip locally when it isn't running, but fail when `CI` is set, so CI can't hide a broken baseline.

**First scores** (dev split, 68 queries, all synthetic):

| Method | R@1 | R@3 | R@5 | R@10 | MRR | Hard R@5 | ms/query |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| random | 0.03 | 0.04 | 0.06 | 0.07 | 0.062 | 0.04 | 0.03 |
| category_time (rules) | 0.50 | 0.88 | 0.93 | 0.93 | 0.690 | 0.91 | 0.01 |
| fts_simple | 0.63 | 0.87 | 0.90 | 0.99 | 0.757 | 0.85 | 3.29 |
| fts_english | 0.76 | 0.93 | 0.96 | 1.00 | 0.849 | 0.94 | 1.54 |
| fts_english_filtered | 0.81 | 0.90 | 0.93 | 0.93 | 0.855 | 0.91 | 1.05 |
| **fts_english_time** | **0.82** | **0.94** | **0.97** | **1.00** | **0.888** | **0.96** | 1.27 |

## Why

- **OR, not AND.** Owners and finders describe the same object in different words; they share a few, not all. AND would leave the long reports with no candidates. With OR, every dev pair is somewhere in the top 10 (R@10 1.00), so the ranking decides the rest.
- **`english` over `simple`:** MRR 0.849 against 0.757. Stemming joins "bottles" and "bottle", "keys" and "key". The Tanglish words it might mangle are rare in titles, where most of the weight is.
- **No category filter.** It is the only change that lowers R@10, from 1.00 to 0.93: the 9 pairs where owner and finder picked different categories (5 of them in dev) can never be found. With the time filter alone, nothing is lost and MRR is the best of all. Category goes back in as a weighted signal in the hybrid score (step 4), where a disagreement costs points instead of the match.
- **Time as a filter** removes items found well before the loss, which can't be the match. With 3 hours' slack for guessed times, no dev pair was lost.
- **Place only sorts.** Owners guess where they lost something; a filter on a guess loses real matches.
- **A real PostgreSQL** means the number measures what the backend would actually do, and the query can move into the backend unchanged.
- **About 1 ms per query** on 114 items, with a GIN index. Not a concern at campus scale.

## Limitations and consequences

- **Differences of about 5 points are noise** on 68 queries (one hit is 1.5 points). `fts_english_time` and `fts_english_filtered` differ by 0.03 MRR, so the argument against the category filter rests on R@10 and on the 9 unreachable pairs, not on MRR.
- **It can't see meaning.** To it, "iPhone" and "phone" are unrelated words, and so are "lunch" and "tiffin". The owner of an iPhone ranks the finder's "Phone" post 9th, below posts that share only "black". Words have to overlap. Most remaining misses are this, or the designed look-alike distractors (D01–D08) that a text-only method can't tell apart. That's what step 3 is for.
- **No typo tolerance.** "calculater" doesn't match "calculator". Trigrams could help; not tried yet.
- **The English stemmer isn't built for Tanglish** ("kaanom", "irukku"). Their share in real posts is a Phase 1 question.
- **Common words are weak evidence** ("black", "found", "near"); `ts_rank_cd` doesn't weight by rarity the way BM25 does.
- **The eval database is one more thing to start.** The README gives the command; locally the tests skip without it.
- **The scores come from synthetic pairs written by one author** ([0023](0023-matching-test-set.md)); words they share may be more alike than real posts.

## Revisit if

- **Real pairs arrive** and owner and finder agree on the category far more often than the drafts do: try category as a filter again.
- **Typos or Tanglish cause many misses** in real data: add trigram similarity, or a `simple` vector alongside `english`.
- **Embeddings or the hybrid score clearly beat this** on the held-back pairs: this stays only as the fallback.
- **The feed grows past tens of thousands of open items:** measure latency again.

## Questions an interviewer might ask

- What's a `tsvector` and a `tsquery`, and what does the GIN index do?
- Why OR the words instead of AND? What does that cost?
- What's the difference between `ts_rank` and `ts_rank_cd`? Why weight the title higher?
- Why did stemming help? When would it hurt?
- Why did you drop the category filter the plan asked for? (It can never find the pairs where people disagree on the category; R@10 dropped from 1.00 to 0.93.)
- How is this different from BM25 or Elasticsearch?
- Your two best methods differ by 0.03 MRR. Is that real? (No; on 68 queries that's noise. The choice rests on recall@10.)
- Why score it in a real database instead of in Python?

## What I learned (fill in at the phase review)

-
