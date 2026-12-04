# 0015. API docs generated from the code with springdoc, off unless switched on

- **Status:** Accepted
- **Date:** 2026-12-04
- **Phase:** Phase 2
- **Area:** Backend

## Context

The API now has seven endpoints across items, photos, places and the signed-in user. The plan asks for OpenAPI docs. I need a reliable description of every endpoint for testing by hand, for the Android client, and to show in interviews. Hand-written docs go stale as soon as the code changes.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| **springdoc-openapi: generated from the controllers at runtime** | Can't drift from the code; Swagger UI included; standard for Spring | Summaries need annotations; extra dependency; exposes the API's shape if left on |
| Write `openapi.yaml` by hand ("design first") | Full control; can generate client code from it | Drifts from the code unless checked in CI; double work for a solo project |
| A README table of endpoints | No tooling | Always out of date; no way to try requests |
| Postman collection | Easy to try requests | Separate tool; not a standard spec; also drifts |

## Decision

- springdoc-openapi 3.2.1 (the line for Spring Boot 4) builds the description from the controllers. Each controller has a `@Tag`, and each endpoint has a one-line `@Operation` summary.
- The description is at `/v3/api-docs` and Swagger UI at `/swagger-ui.html`. Only paths under `/api/**` are included.
- **Off by default** (`API_DOCS_ENABLED=false`). `docker-compose.yml` switches it on for local development. Security allows the docs pages without a token only when they're on.
- The spec declares the Firebase bearer token scheme for every endpoint, so Swagger UI's **Authorize** button works. `scripts/get-firebase-token.ps1` gets a token by signing in with your own email and password.
- `AppUser`, which comes from the token, is hidden from the docs so clients aren't told to send it.

## Why

- Generated docs stay true to the code: tests check the list of endpoints, so adding one without noticing fails the build.
- Switching it off on deployed servers avoids publishing a map of the API to anyone who finds the URL. It's not a secret, since the app contains the same information, but there's no reason to make attackers' work easier.
- Swagger UI lets me call the real API with a real token in a browser, which is faster than writing curl commands.

## Limitations and consequences

- **Kotlin documentation comments are not used.** Descriptions live in annotations, which repeats some text.
- **No client code is generated from the spec.** The Android app's Retrofit interface is still written by hand and could drift. A CI check comparing the two would catch it later.
- **Error responses are only partly described.** Problem-details errors (400, 403, 404, 409) aren't listed per endpoint yet.
- **The token script needs the Firebase web API key** from the git-ignored `google-services.json`. If the key is later restricted to Android apps, the script will need its own key.

## Revisit if

- Someone else builds a client (web app, staff dashboard) and needs a stable published spec: then publish the spec file in CI.
- The Retrofit interface and the API drift apart: generate the client, or add a contract test.

## Questions an interviewer might ask

- Code-first or design-first API docs: what are the trade-offs?
- Why switch the docs off in production? Isn't that security by obscurity?
- How would you keep a mobile client in sync with the API?
- How does Swagger UI send the token, and why doesn't that create a CSRF risk?

## What I learned (fill in at the phase review)

-
