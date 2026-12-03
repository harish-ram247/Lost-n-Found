# 0004. Client platform: Android app

- **Status:** Accepted
- **Date:** 2026-12-03
- **Phase:** Before Phase 0
- **Area:** Client

## Context

Students report lost and found items, take photos, browse matches and claim items. Campus staff (security desk, lost-property office) post items handed in and review abuse reports. I'm building alone in about 20 weeks, and Android with Kotlin is my strongest skill. The biggest project risk is getting enough real pilot users.

## Options

| Factor | Android app (Kotlin, Compose) | Mobile-first web app (React, TypeScript, installable PWA) |
| :--- | :--- | :--- |
| Who can use it | Android phones only | Any phone, tablet or laptop with a browser |
| Getting it to students | Play Store listing (developer account fee, review) or sharing an APK file, which shows "unknown sources" warnings | Share a link in a class group; it opens at once |
| Staff and admin use | Needs a phone or tablet at the desk | Same app works on the office PC |
| My current skill | Strongest; fastest start | New: React and TypeScript to learn (estimate 2–3 weeks) |
| Camera and photos | Full control | Good enough: the browser can open the camera for an upload |
| Push notifications | Full support through FCM | Works on Android browsers; on iPhone only after the student installs the app to the home screen |
| Offline use | Strong (Room database) | Possible with a service worker, but harder |
| Releasing updates | New version through the store or a new APK | Deploy once, everyone gets it on next load |
| Resume signal | Android developer roles | Full-stack and web roles (judgment, not data) |

## Decision

A native Android app in Kotlin with Jetpack Compose.

My first recommendation was a mobile-first web app, mainly because a link is easier to share than an app to install. It changed after [0005](0005-notifications-and-staff-role.md) made match notifications part of the core build.

## Why

1. **Notifications are now core.** FCM works fully on Android. On the web, iPhone users only get notifications after installing the app to the home screen, and many won't.
2. **Fastest start for a solo builder.** No new language or framework for the client, so the weeks go to the backend, claim rules and matching, where the learning and interview depth sit.
3. **Most students on an Indian campus probably use Android.** That makes the web's wider reach matter less. This is an assumption to check in Phase 1.
4. **Offline use and photos** are simpler and more reliable natively.
5. **One language across app and backend** (Kotlin), which keeps [0002](0002-backend-spring-boot.md)'s reasoning intact.

## Limitations and consequences

- **iPhone users are left out.** Both owners and finders on iPhone can't take part, which weakens matching.
- **Getting the app to students is harder.** Options are a Play Store listing or sharing an APK. Google Play's rules for new developer accounts may require a closed test with a number of testers for some days before public release. Check the current rules early, because they could delay the pilot.
- **Staff need an Android device** at the desk. If they only use a PC, a small web page for staff may be needed later.
- **Updates reach users more slowly** than on the web.

## Revisit if

- Phase 1 finds a large share of students use iPhones.
- Staff can only work from a desktop computer.
- Play Store release rules would delay the pilot past the deadline.

## Questions an interviewer might ask

- Why Android and not web or cross-platform (Flutter, Kotlin Multiplatform)?
- What do you lose by excluding iPhone users, and how would you add them?
- How does the app behave on weak campus Wi-Fi?

## What I learned (fill in at the phase review)

-
