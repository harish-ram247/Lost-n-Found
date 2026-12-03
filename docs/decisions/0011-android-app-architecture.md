# 0011. Android app architecture: one Activity, MVVM, Hilt, Navigation 3

- **Status:** Accepted
- **Date:** 2026-12-03
- **Phase:** Phase 2
- **Area:** Client

## Context

[0004](0004-client-platform.md) chose a native Android app in Kotlin with Jetpack Compose. Before writing screens I had to decide how the code is split, how screens get their data, how objects are wired together, how the app moves between screens, and where sign-in fits. These choices touch every screen, so changing them later means touching every file.

## Options

**Screen structure**

| Option | For | Against |
| :--- | :--- | :--- |
| **MVVM: Composable screen + ViewModel exposing `StateFlow<UiState>`** | Google's recommended pattern; ViewModels survive screen rotation; state logic testable without a device | A little boilerplate per screen |
| MVI (one reducer, intents, side-effect channel) | Very predictable state changes | More ceremony than four simple screens need |
| Logic inside composables | Least code | Can't unit test; state lost on rotation |

**Wiring objects together (dependency injection)**

| Option | For | Against |
| :--- | :--- | :--- |
| **Hilt** | Android standard; ViewModels get dependencies automatically; common in job descriptions | Annotation processing slows builds; lags new Kotlin versions (see below) |
| Koin | Simple, no code generation | Errors appear at runtime, not at compile time |
| Manual (a hand-written container) | No library; nothing hidden | More code to keep in sync as screens grow |

**Navigation**

| Option | For | Against |
| :--- | :--- | :--- |
| **Navigation 3** | The app owns the back stack as a plain list; type-safe keys; current Google library for Compose | New (1.x), fewer answers online |
| Navigation Compose (Navigation 2) | Mature, many examples | Library owns the back stack; being replaced by Navigation 3 |
| Hand-rolled `when (screen)` | Trivial | No back-stack saving, per-screen ViewModels or animations |

## Decision

- **One Activity**; every screen is a composable.
- **MVVM.** Each screen has a ViewModel that exposes one immutable `UiState` as a `StateFlow`, plus functions for user actions. Screens only draw state and call those functions.
- **Repositories** between ViewModels and the network. `ItemRepository` is an interface, so tests use a fake. It also emits a `changes` signal after a create or delete, so the feed reloads.
- **Hilt** for dependency injection. The item-detail ViewModel uses assisted injection, because its item id comes from navigation, not from Hilt.
- **Navigation 3** for signed-in screens (feed, report, detail). Each screen gets its own ViewModel, cleared when the screen is popped.
- **Sign-in sits outside navigation.** The root picks a screen from the Firebase sign-in state: signed out, needs verification, or signed in. Signing out throws away the whole signed-in back stack, so Back can never return to a signed-in screen.
- **Networking:** Retrofit + OkHttp + kotlinx.serialization. An OkHttp interceptor adds the Firebase ID token to every request.
- **Email verification:** after the user taps "I've verified", the app reloads the user and forces a new token (`getIdToken(true)`). The old token still says `email_verified: false`, and the server would keep rejecting it for up to an hour.
- **Client checks mirror the server's** (campus email domain, field lengths, date range, custody only for found items) for quick feedback. The server remains the authority ([0009](0009-verify-firebase-tokens-in-spring-security.md), [0010](0010-api-and-schema-conventions.md)).

## Why

- MVVM with a single `UiState` keeps each screen easy to reason about and to test: 18 unit tests cover feed paging, filters, reporting rules, deletion and email checks without an emulator.
- Hilt is what most Android teams use, and compile-time wiring errors are easier to learn from than runtime ones.
- Navigation 3's back stack is just a list I add to and remove from, which makes navigation easy to explain and to change (for example, "replace the report form with the new item's page").
- Keeping sign-in outside the back stack removes a whole class of bugs where Back leads to a screen that needs a signed-in user.

## Limitations and consequences

- **No offline cache yet.** The feed needs the network; Room is planned but is first on the cut list in [plan.md](../../plan.md).
- **Hilt 2.61 can't read Kotlin 2.5's class metadata.** Fixed by putting a current `kotlin-metadata-jvm` on the `annotationProcessor` path. This is a workaround to remove once Hilt catches up (see the dev log).
- **`AuthRepository` is a concrete Firebase wrapper**, so the sign-in ViewModel's Firebase calls aren't unit tested; only its input checks are. Would need an interface and a fake to test.
- **CI builds with a fake `google-services.json`.** CI proves the app compiles and the unit tests pass, not that Firebase works.
- **Strings are hard-coded in English** in composables, not in `strings.xml`. Fine for the pilot; translation would mean moving them.
- **No UI (instrumented) tests yet**; screens are checked by hand on an emulator.

## Revisit if

- Screens get complex enough that state changes become hard to follow (then MVI).
- Build times hurt because of Hilt's code generation (then manual injection).
- Navigation 3 proves unstable or blocks something like deep links from notifications in Phase 3.
- The pilot shows weak campus Wi-Fi is common (then the Room cache moves up).

## Questions an interviewer might ask

- Why does a ViewModel survive rotation, and where does its state go when the process dies?
- What's the difference between `StateFlow` and `SharedFlow`, and why does the feed use each?
- Why do you cancel the previous request when the filter changes?
- What does Hilt generate, and what would you lose by wiring things by hand?
- Why does the app force-refresh the token after email verification?
- Your app checks the email domain. Why does the server check it again?
- How do you test a ViewModel that uses coroutines on the main thread?

## What I learned (fill in at the phase review)

-
