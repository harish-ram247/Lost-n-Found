# 0017. Push notifications: FCM addressed by installation ID, sent from the API over HTTP v1

- **Status:** Accepted
- **Date:** 2026-12-04
- **Phase:** Phase 2
- **Area:** Backend

## Context

Phase 3 tells finders about new claims and claimants about decisions; Phase 4 alerts owners to likely matches. People won't keep the app open, so the server must be able to reach their phones. On Android that means Firebase Cloud Messaging (FCM), which we already use for sign-in.

Three things changed recently and shaped this decision:
- **Since mid-2026, FCM addresses an app install by its Firebase Installation ID (FID).** The older registration-token API (`getToken`, `deleteToken`, `onNewToken`) is deprecated. It rests on Instance ID, which Firebase says may shut down as early as September 2027.
- **Senders use the HTTP v1 API.** The `message.token` field is deprecated in favour of `message.fid`.
- **Since Android 13, apps must ask permission** before showing notifications.

## Options

**Sending from the server**

| Option | For | Against |
| :--- | :--- | :--- |
| **FCM HTTP v1 API directly, with Google's auth library for OAuth tokens** | Small dependency; every request is visible in our code; teaches the protocol | We write error handling and retries ourselves |
| Firebase Admin SDK | Official; handles auth and errors | Pulls in Firestore, Cloud Storage and gRPC that we don't use; hides the HTTP |
| A third-party push service (OneSignal and others) | Dashboards, scheduling | Another company sees every message; more to set up; less to learn |

**Identifying the device**

| Option | For | Against |
| :--- | :--- | :--- |
| **Firebase Installation ID (FID), with `register()`, `unregister()`, `onRegistered()`** | Current API; no periodic refresh jobs; stable until reinstall | New (2026), so fewer examples; needs a manifest flag |
| Registration token (`getToken()`) | Many tutorials | Deprecated; depends on Instance ID, which is being shut down |

## Decision

**Server**
- A `devices` table: `(user_id, fid UNIQUE, created_at, last_seen_at)`. Each user keeps at most 10 devices; the oldest are dropped.
- Endpoints (signed-in user only):
  - `PUT /api/me/devices {fid}` registers. If the FID belonged to another account, it moves to this one.
  - `DELETE /api/me/devices {fid}` removes only your own device.
  - `POST /api/me/devices/test` sends a test notification to your own devices only.
- Sending: one `POST https://fcm.googleapis.com/v1/projects/{project}/messages:send` per device, with `message.fid`, a notification, and the `general` Android channel.
- `UNREGISTERED` or `SENDER_ID_MISMATCH` means the install is gone, so its row is deleted. Any other error keeps the row.
- **The key:** a Firebase service-account key at `secrets/fcm-service-account.json`.
  - The `secrets/` folder is git-ignored, except its README, and Docker mounts it read-only.
  - Without the key the API starts with notifications off; the test endpoint returns 503.
  - A key for a different Firebase project from the one that signs users in is refused.

**App**
- The manifest sets `firebase_messaging_installation_id_enabled`.
- **At sign-in and each app start:** the app calls `FirebaseMessaging.register()`, then sends the FID to the server. `PushService.onRegistered(fid)` re-sends it whenever FCM reports a registration, for example a new FID after a reinstall, but only if someone is signed in.
- **At sign-out**, before the Firebase sign-in ends, each step limited to 3 seconds:
  1. remove the FID from the server;
  2. `FirebaseMessaging.unregister()`;
  3. `FirebaseInstallations.delete()`.
- Android 13+: the app asks for notification permission once the user is signed in.
- Notifications use one channel, "Updates". In the background Android shows them itself; in the foreground the app shows them.

## Why

- **HTTP v1 directly:** one well-documented POST is simpler than an SDK this size. The auth library does the hard part, signing a JWT with the key and exchanging it for an access token that's cached for about an hour.
- **FID:** the token API is on its way out. Building on it now would mean a forced migration before the pilot ends.
- **One account per device** (`fid UNIQUE`, and moved on re-register): on a shared or handed-down phone, the previous user's claim notifications would otherwise leak.
- **Deleting the FID at sign-out:** `unregister()` alone isn't enough, because auto-init registers the same FID again at the next app start. If the server missed the sign-out (offline), it would still map that FID to the old account. A deleted FID can't be reached at all: the next send gets 404, and the server removes the row.
- **Only two error codes delete rows:** Firebase says `INVALID_ARGUMENT` can mean a bad message as well as a bad address. Deleting on it could wipe every device after one buggy send.
- **The project check on the key:** a mismatched key turns every send into `SENDER_ID_MISMATCH`, which deletes every device.
- **Best effort, with time limits:** notifications must never stop someone signing in or out.

## Limitations and consequences

- **No retries yet.** A failed send is counted and dropped. Phase 3's notification outbox will save notifications with the event and retry them in a background job.
- **Sends are one at a time, inside the request.** Fine for a test endpoint; real notifications will be sent by the outbox job, not inside user requests.
- **The error handling follows the docs, not experience.** Firebase documents `UNREGISTERED` (404) for dead registrations, but doesn't name the code for an FID after `unregister()`. To confirm with a real send.
- **New API, few examples.** If Firebase changes the FID API again, `PushRegistration` is the one class that touches it.
- **The key is a long-lived secret on disk.** Anyone with it can send notifications as our app. A deployed server should use its platform's secret store or workload identity, not a file.
- **Google Play services required.** Phones without it (some Huawei models) get no notifications. To check in the Phase 1 phone survey.
- **If the user refuses permission**, nothing is shown. The app only links to settings in a later phase.

## Revisit if

- Phase 3 needs retries, grouping or quiet hours: build the outbox and send from a job.
- Many sends at once: send concurrently, or use topics for broadcasts.
- Hosting is chosen: replace the key file with the platform's secret store or workload identity.
- Firebase changes the FID API again, or documents a different error for unregistered FIDs.

## Questions an interviewer might ask

- How does the server authenticate to FCM, and how long does that credential last?
- What happens to notifications on a shared phone when one student signs out and another signs in?
- When should the server delete a device, and why not on every error?
- Why not send notifications inside the request that caused them?
- How do you keep the service-account key secret, locally and in production?
- Registration tokens are deprecated: what replaced them, and why might Firebase have changed this?

## What I learned (fill in at the phase review)

-
