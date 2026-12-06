# 0037. Frosted glass on the home screen with the Haze library

- **Status:** Accepted
- **Date:** 2026-12-06
- **Phase:** Phase 5
- **Area:** Client

## Context

For the showcase I wanted the home screen to feel premium: a header the list scrolls under, frosted like glass, and a "liquid glass" Report button.

Compose can blur a composable's own content (`Modifier.blur`), but not what is drawn behind it. A backdrop blur means capturing the content underneath, blurring it, and drawing it inside the glass shape, every frame while the list scrolls.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| **Haze (`dev.chrisbanes.haze`)** | Real backdrop blur on Android 12+ using RenderEffect, translucent fallback before; a glass module with refraction and highlights; widely used, Apache 2.0 | A new dependency; a 2.x API that is still moving |
| Translucent colours, no blur | Nothing new | Content under the header shows through sharply and looks busy; not really glass |
| Write the backdrop blur myself | No dependency | Graphics-layer capture and RenderEffect plumbing for a cosmetic feature; easy to get slow or wrong |
| No glass | Simplest | Gives up the look I wanted for screenshots and the demo |

## Decision

- **Haze 2.2.0:** `haze-blur` with `haze-blur-materials` for the header, and `haze-glass` for the Report button.
- **Used only on the home screen,** where content scrolls under fixed elements. Other screens stay standard Material 3.
- **The list (with the screen colour) is the only blur source.** The header uses the `thin` material; the button is tinted with the brand indigo at 86%, so its white label stays readable in both themes.

## Why

- **Glass only works if what's behind it is blurred;** a library that already handles capture, Android versions and performance is the sensible way to get that.
- **It fails safe:** on Android 8–11 the same code draws a translucent tint, and the app works the same.
- **One screen only** keeps the effect special and the cost small.

## Limitations and consequences

- **One more dependency to keep up to date,** with an API that changed a lot between 1.x and 2.x.
- **Blur costs GPU time,** most on older phones with Android 12. The blurred areas are small (header and one button).
- **Contrast depends on what's behind.** The button's tint is strong enough for white text; the header uses a mostly opaque material.

## Revisit if

- **Scrolling stutters on low-end phones:** switch the header to a plain translucent colour.
- **Compose gains a built-in backdrop blur:** drop the library.

## Questions an interviewer might ask

- **Why not `Modifier.blur`?** It blurs the composable itself. Glass needs the content behind it blurred, which means capturing that content first.
- **What happens on older Android versions?** RenderEffect arrived in Android 12. Before that Haze draws a translucent tint instead, so nothing breaks.
- **Why a library for a visual effect?** Capturing and blurring the backdrop every frame is real graphics work. A maintained library is safer than my own version for a cosmetic feature.

## What I learned (fill in at the phase review)

-
