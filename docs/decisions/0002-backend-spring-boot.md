# 0002. Spring Boot with Kotlin for the backend

- **Status:** Accepted (0004 chose Android, so the same-language reason holds)
- **Date:** 2026-12-03
- **Phase:** Before Phase 0
- **Area:** Backend

## Context

The backend holds the important logic: who may change what, the claim rules, and calling the matching service. I want to design it myself, so I can explain it in interviews.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| Spring Boot (Kotlin) | Widely used in product-company backends; strong security, data and testing support; Kotlin is familiar | Heavy; much happens by convention, which hides how things work |
| Ktor (Kotlin) | Light and explicit | Smaller ecosystem; I believe it is less common in job listings (judgment) |
| Node.js / Express (TypeScript) | Same language as a web front end; quick start | Fewer guard rails; easy to write unstructured code |
| Firebase only | Least work | Little backend design to learn |

## Decision

Spring Boot with Kotlin.

## Why

- Kotlin is already my strongest language, so I learn backend ideas rather than a new language.
- Spring Security, Spring Data and Testcontainers cover what this project needs.
- The skills transfer to many backend roles.

## Limitations and consequences

- Steep start. I must learn what the framework does for me, not just use it.
- Slower startup and more memory than lighter options, which matters on free hosting.
- If the client is a web app (0004), "same language as the app" no longer applies.

## Revisit if

- 0004 chooses web and I'd rather use one language (TypeScript) everywhere.

## Questions an interviewer might ask

- What does Spring do when a request arrives, step by step?
- How do you prevent user A from editing user B's item?

## What I learned (fill in at the phase review)

-
