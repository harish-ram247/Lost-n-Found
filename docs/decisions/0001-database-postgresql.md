# 0001. PostgreSQL with pgvector as the database

- **Status:** Accepted
- **Date:** 2026-12-02
- **Phase:** Before Phase 0
- **Area:** Database

## Context

Users post items, items receive claims, and claims have verification answers and abuse reports. The rule "only one accepted claim per item" must hold even when two people act at once. AI matching needs to filter by category, place and time, then rank by similarity.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| PostgreSQL + pgvector | Joins, constraints and transactions built in; vectors next to item rows; JSONB for flexible fields | Schema and migrations need discipline; steeper start |
| MongoDB | Flexible schema, fast start, built-in sharding | Joins are clumsier; integrity rules mostly in app code; vector search may depend on the managed Atlas service |
| Firestore | No server to run | Weak querying; little backend design to learn or defend |

## Decision

PostgreSQL, with pgvector for embeddings and a JSONB column for category-specific fields.

## Why

- The data is relational.
- A partial unique index enforces one winning claim inside the database, not in app code.
- One query can filter and rank matches; no second system to keep in sync.
- SQL, indexing and query plans are commonly tested in product-company interviews.

## Limitations and consequences

- Schema changes need migrations (Flyway).
- pgvector speed depends on the index type and data size; fine at campus scale.
- Hosting must support the pgvector extension. Check before choosing a host.

## Revisit if

- The data turns out to be mostly standalone documents with few relationships.

## Questions an interviewer might ask

- What happens if two finders accept two claims for the same item at the same moment?
- Why not MongoDB?
- How would this scale to 50 campuses?

## What I learned (fill in at the phase review)

-
