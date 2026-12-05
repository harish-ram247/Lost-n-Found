# 0025. Embeddings: all-MiniLM-L6-v2 run by fastembed, exact cosine search in pgvector

- **Status:** Accepted
- **Date:** 2026-12-05
- **Phase:** Phase 4
- **Area:** AI, Database

## Context

Plan step 3 adds embeddings. An embedding model turns a report's text into a vector, so that reports with similar meaning are close together even when they share no words. The full-text baseline ([0024](0024-full-text-baseline.md)) misses exactly those cases: "iPhone" against a post titled "Phone", "lunch bag" against "tiffin bag".

Three choices would be costly to change later:
- **The runtime** decides the service's image size, its memory, and how fast CI runs. Phase 5 needs a free hosting tier.
- **The model** fixes the vector size in the database. Changing it means re-embedding every item.
- **The search method** (exact or an approximate index) decides whether a true match can be skipped.

plan.md named sentence-transformers with `all-MiniLM-L6-v2` as a starting model, "compare before settling".

## Options

**Runtime** (the user chose, after seeing the trade-off)

| Option | For | Against |
| :--- | :--- | :--- |
| sentence-transformers | The standard library; any Hugging Face model; what most tutorials use | Needs PyTorch: an image of about 1 GB and 600 MB or more of RAM. Heavy for free hosting and for every CI run |
| **fastembed** | The same models exported to ONNX and run by ONNX Runtime. A much smaller install and about a third of the RAM; no GPU needed | Only the models fastembed packages (several of them quantized); less to learn about PyTorch |
| A hosted embedding API | Nothing to run | A cost per call, and every report leaves the campus system |

**Model** (all small enough for a CPU; all scored on the same dev split)

| Model | Size on disk | Dimensions | Notes |
| :--- | :--- | :--- | :--- |
| **`all-MiniLM-L6-v2`** | 87 MB | 384 | The plan's starting model; English; 6 layers |
| `bge-small-en-v1.5` (quantized) | 65 MB | 384 | English; strong on retrieval benchmarks |
| `paraphrase-multilingual-MiniLM-L12-v2` (quantized) | 241 MB | 384 | 50+ languages, in case Tanglish needs it |
| `jina-embeddings-v2-small-en` | 125 MB | 512 | English; long inputs |

**Search**

| Option | For | Against |
| :--- | :--- | :--- |
| **Exact: `ORDER BY embedding <=> query`, no vector index** | Never misses the nearest item; nothing to tune | Reads every open item; slow past tens of thousands |
| HNSW index | Fast at any size | Approximate: can skip the true match, and with a filter it can return too few rows unless tuned |
| IVFFlat index | Smaller than HNSW | Also approximate; needs training data |

## Decision

- **Runtime:** fastembed 0.9.1 (ONNX Runtime). This replaces sentence-transformers in plan.md's stack table.
- **Model:** `sentence-transformers/all-MiniLM-L6-v2`, giving vectors of 384 numbers.
- **Text embedded:** title and description, as `"{title}. {description}"`.
- **Search:** exact cosine distance (`<=>`) in pgvector, with no vector index. It uses the same time filter as the full-text baseline: the found item can't have been found more than 3 hours before the loss. Category isn't used.
- **The method for later comparisons** is `emb_minilm`. The other three stay in the harness.
- **The harness:** `ml/eval/embed.py` embeds found items once during set-up, which isn't timed. Each lost report is embedded and searched while the clock runs, because both happen while the owner waits.
- **Model files** are cached in `ml/.cache/fastembed`, which git ignores. CI caches them between runs.

**Scores** (dev split, 68 queries, all synthetic; ms is per query, including embedding the lost report on this laptop's CPU):

| Method | R@1 | R@3 | R@5 | R@10 | MRR | Hard R@5 | ms |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| fts_english_time ([0024](0024-full-text-baseline.md)) | 0.82 | 0.94 | 0.97 | 1.00 | 0.888 | 0.96 | 1.5 |
| **emb_minilm** | **0.87** | **0.99** | **1.00** | **1.00** | **0.923** | **1.00** | **7** |
| emb_bge_small | 0.88 | 1.00 | 1.00 | 1.00 | 0.936 | 1.00 | 70 |
| emb_multilingual_minilm | 0.87 | 0.99 | 1.00 | 1.00 | 0.925 | 1.00 | 72 |
| emb_jina_small | 0.91 | 0.99 | 0.99 | 1.00 | 0.949 | 0.98 | 40 |

## Why

- **Embeddings beat full text.** All four models put every true match in the top 5 (or top 6 for jina). They fix the misses where the words differ, like "iPhone" against "Phone".
- **The models are tied within noise.** jina's MRR lead over MiniLM (0.949 against 0.923) is 3 more first places out of 68. [0023](0023-matching-test-set.md) says differences of a few points on this set mean nothing.
- **When quality ties, speed and size decide.** MiniLM is 5 to 10 times faster than the others here: about 7 ms a query against 40 to 70. That matters on a shared free-tier CPU. It's also the plan's starting model, so nothing else changes.
- **The multilingual model didn't help.** The set has very little Tanglish, so this is a question for real data, not a result.
- **fastembed** keeps the service small enough for free hosting and keeps CI fast. The user chose it after seeing the size and memory difference.
- **Exact search is affordable and can't miss.** A campus has hundreds of open items, not millions. Scanning 114 rows takes well under a millisecond, and the time goes into embedding the query. An approximate index would add a way to lose true matches, and filters make it harder to tune.

## Limitations and consequences

- **The models are trained on general English.** Tamil words, Tanglish, and campus words ("xerox", "tiffin") may be poorly represented. Only real posts can show how much this matters.
- **The remaining misses are look-alikes.** With MiniLM, 9 of 68 dev reports aren't ranked first. Most of those lost to a designed distractor ("Black wallet" against another black wallet). Text alone can't separate them. Time, place and category can, which is step 4, the hybrid score.
- **The vector size is fixed by the model.** Switching models means re-embedding every stored item and storing the model name beside each vector. plan.md's `item_embeddings` table already has a `model_name` column.
- **fastembed limits the choice of model** to the ones it packages. Two of the four candidates run quantized, which may cost a little accuracy and, on this CPU, was slower.
- **ms per query was measured on one laptop** while other programs were running. Treat it as a ratio between models, not a server number.
- **The first run downloads the models**, 65 to 240 MB each. CI caches them. The service image will have to include its model, or download it at start-up.

## Revisit if

- **Real pairs arrive** and the models separate by more than the noise, or Tanglish misses show up: try the multilingual model again.
- **Open items grow past tens of thousands:** add an HNSW index and measure recall against exact search.
- **A free host can't fit even this model in memory:** consider a hosted embedding API, if privacy allows.
- **fastembed stops packaging the model**, or falls far behind current small models.

## Questions an interviewer might ask

- What is an embedding? Why does cosine distance measure similarity?
- Why did embeddings beat full-text search here, and when would they lose?
- Four models scored between 0.92 and 0.95 MRR. How did you choose? (Within noise, so by speed and size.)
- Why ONNX Runtime instead of PyTorch? What is ONNX?
- What's the difference between exact and approximate nearest-neighbour search? Why no HNSW index?
- What happens to the stored vectors if you change the model?
- How did you time it, and what does the number include?

## What I learned (fill in at the phase review)

-
