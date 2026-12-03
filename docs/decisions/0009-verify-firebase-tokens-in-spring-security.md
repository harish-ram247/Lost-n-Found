# 0009. Verify Firebase sign-in tokens with Spring Security's JWT support

- **Status:** Accepted
- **Date:** 2026-12-03
- **Phase:** Phase 2
- **Area:** Security

## Context

[0003](0003-auth-firebase.md) chose Firebase Auth for sign-in. The app sends the user's Firebase ID token with each request, and the backend must decide whether to trust it. Then it must enforce the campus rules: a verified email on an allowed domain.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| **Spring Security OAuth2 resource server (standard JWT checks)** | Standard, widely used; no Firebase library on the server; shows I understand JWT verification | I must configure the Firebase-specific checks myself (issuer, audience) |
| Firebase Admin SDK `verifyIdToken` | Firebase does the checks; can also detect revoked tokens | Extra dependency and service-account credentials; hides how verification works |
| Accept the token without checking, trust the app | No work | Anyone could fake any user. Never acceptable. |

## Decision

Spring Security's OAuth2 resource server decodes each token with Google's public keys and checks:

| Check | Rule |
| :--- | :--- |
| Signature | Signed by Google's Firebase keys (fetched from Google and cached) |
| Expiry | Not expired |
| Issuer | `https://securetoken.google.com/<project-id>` |
| Audience | Contains our project ID |
| Subject | Present (the Firebase user ID) |

Then the app's own rules, also on the server:

- `email_verified` must be true.
- The email domain must be in `ALLOWED_EMAIL_DOMAINS`.
- On first sign-in, a row is created in `users`.

No sessions or cookies: each request stands alone, so CSRF protection is off.

## Why

- These are the checks Firebase's documentation lists for verifying tokens with a third-party JWT library.
- No service-account secret is needed on the server for sign-in.
- Being able to explain each check is good interview material.
- Domain and verification checks on the server mean a modified app can't skip them.

## Limitations and consequences

- **Revoked tokens stay valid until they expire** (Firebase tokens last about an hour). The Admin SDK can check revocation; I can't without it. Acceptable for now; banned users are blocked through the `users` table later.
- **Without `FIREBASE_PROJECT_ID`, every sign-in is rejected.** That fails safe, but a Firebase project is needed before the app can sign in.
- Changing a user's email in Firebase doesn't update our `users` row yet.
- Tests simulate signed-in users with test tokens. They prove our rules, not Google's keys; the validator test covers the claim checks.

## Revisit if

- I need instant revocation (banning abusive users mid-session).
- Firebase changes its token format or key endpoint.

## Questions an interviewer might ask

- How does your backend know a token is genuine without calling Firebase every time?
- What's in a JWT, and why can't a user edit theirs?
- Why is CSRF protection disabled, and when would that be wrong?
- What happens when a stolen token is used?

## What I learned (fill in at the phase review)

-
