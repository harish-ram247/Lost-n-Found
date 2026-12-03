# 0005. Match notifications and a staff role in the core build

- **Status:** Accepted
- **Date:** 2026-12-03
- **Phase:** Before Phase 0
- **Area:** Product

## Context

Walking through the workflow showed that the app only solves the problem if owners and finders both use it. Two gaps stood out:

1. **Owners give up.** The plan put push notifications off until later. Without them, an owner has to keep opening the app to see whether a match has appeared, and most will stop checking. Matching has little value if nobody sees the result.
2. **Too few finders.** Finders have little reason to post. Many hand items to a security desk or lost-property office, or leave them where they are. Students who post one at a time can't be relied on to cover the finder side.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| Keep both deferred (original plan) | Smaller core build | Owners stop checking; few found items; the pilot likely fails for product reasons, not technical ones |
| Notifications only | Fixes the owner side | Finder side still thin |
| Staff role only | Reliable stream of found items | Owners still miss matches |
| **Both in the core build** | Covers both sides of the problem | More work in Phases 2–4; depends on staff agreeing to take part |

## Decision

Both join the essential build:

- **Notifications:** Firebase Cloud Messaging (FCM). Owners are told when a new found item scores above a match threshold. Finders are told when someone claims their item. Claimants are told when a claim is accepted or rejected.
- **Staff role:** a `STAFF` user role for the security desk or lost-property office. Staff post items handed in, mark items as held at the desk, and review abuse reports. Any item can be marked "at the desk" so the handover happens there.

## Why

- These two features address the main reasons the app could fail, which are about people rather than code.
- A desk handover is also safer than meeting a stranger, and it makes false claims harder.
- FCM is already part of the Firebase setup used for sign-in ([0003](0003-auth-firebase.md)).

## Limitations and consequences

- **Spam risk.** Too many weak-match alerts will make owners turn notifications off. The match threshold must be chosen from the evaluation set in Phase 4, and alerts limited per day.
- **FCM on web.** If the client becomes a web app ([0004](0004-client-platform.md)), iPhone users get notifications only after installing the app to their home screen. This counts in favour of Android.
- **Depends on staff.** If the college won't take part, the staff role still exists but goes unused, and the finder side stays weak.
- **New work:** a device-token table, a notification sender, notification settings in the app, and a staff screen.
- Phases 2–4 grow by roughly a week in total (estimate), taken from the buffer that was already thin.

## Revisit if

- Phase 1 interviews find no lost-property office or desk on campus.
- Staff decline to take part. Then look for another reliable finder source, such as hostel wardens or department offices.
- Pilot users report too many alerts.

## Questions an interviewer might ask

- How did you decide when a match is good enough to notify someone?
- What if the notification is sent but the device is offline?
- How do you stop someone spamming claims to trigger alerts?
- Why did you change the plan before writing code?

## What I learned (fill in at the phase review)

-
