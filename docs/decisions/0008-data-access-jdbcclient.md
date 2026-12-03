# 0008. Hand-written SQL with JdbcClient, not JPA

- **Status:** Accepted
- **Date:** 2026-12-03
- **Phase:** Phase 2
- **Area:** Backend, Database

## Context

The backend needs to read and write PostgreSQL. Later features depend on PostgreSQL-specific SQL: pgvector similarity search, partial unique indexes for claims, row-value comparisons for keyset pagination, and JSONB. A learning goal is to be able to explain every query the app runs.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| **JdbcClient (Spring's plain SQL client)** | Every query is visible SQL; PostgreSQL features need no workarounds; little hidden behaviour | More code for mapping rows; no automatic change tracking |
| Spring Data JPA (Hibernate) | Very common in jobs; less boilerplate for simple CRUD | Generates SQL I don't see; lazy loading and N+1 queries are easy to get wrong; pgvector and JSONB need extra libraries or native queries anyway |
| Spring Data JDBC | Simple aggregates with repository interfaces | Still hides SQL for basic operations; awkward for custom queries |
| jOOQ | Type-safe SQL | Code generation step; another tool to learn now |

## Decision

JdbcClient with hand-written SQL in one repository class per table group. Rows are mapped to Kotlin data classes by small row mappers.

## Why

- **The interesting queries are PostgreSQL-specific.** With JPA they'd become native queries anyway.
- **Visible SQL helps learning and interviews.** "What query does the feed run, and which index does it use?" has a direct answer in [ItemRepository.kt](../../backend/src/main/kotlin/com/lostnfound/api/item/ItemRepository.kt).
- **No hidden queries.** There's no lazy loading, so no surprise N+1 problems.

## Limitations and consequences

- More mapping code to write and keep in step with the schema. A renamed column fails at runtime, not compile time; the integration tests catch it.
- JPA is common in job listings, and this project won't show it. I should still understand how JPA works to discuss the trade-off.
- Dynamic queries (the feed filters) are built from strings. Values always go in as named parameters, never pasted into the SQL text, which prevents SQL injection.

## Revisit if

- The number of tables grows large and the mapping code becomes the main cost.
- I want type-checked SQL: consider jOOQ.

## Questions an interviewer might ask

- Why not JPA? What's the N+1 problem?
- How do you prevent SQL injection when building queries dynamically?
- How do you know your queries use the right indexes? (`EXPLAIN ANALYZE`)

## What I learned (fill in at the phase review)

-
