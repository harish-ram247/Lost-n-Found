# 0003. Firebase Auth for sign-in

- **Status:** Accepted
- **Date:** 2026-12-03
- **Phase:** Before Phase 0
- **Area:** Security

## Context

Only students with a verified campus email should post or claim items. Password storage, email verification and password reset are easy to get wrong.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| Firebase Auth | Email verification and reset built in; SDKs for Android and web; free at this scale | Google dependency; backend must verify tokens correctly |
| Write my own (passwords + JWT) | Full control; teaches how auth works | Easy to make serious security mistakes; email sending to build |
| Spring Authorization Server or Keycloak | Standard protocols, self-hosted | Another server to run and learn |

## Decision

Firebase Auth issues sign-in tokens. The Spring Boot backend verifies each token and checks the email is verified and on the campus domain.

## Why

- I shouldn't write password security myself for a system real students use.
- Learning to verify tokens and enforce rules on the server is still the important part.

## Limitations and consequences

- Depends on Google's service and pricing.
- The campus-domain rule must be enforced on the server, not only in the app.
- Users are stored in two places (Firebase and my `users` table), linked by Firebase UID.

## Revisit if

- The college offers its own single sign-on.

## Questions an interviewer might ask

- How does your backend know a token is genuine?
- What happens if a token is stolen?

## What I learned (fill in at the phase review)

-
