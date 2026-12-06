# 0036. Live demo: the laptop behind an ngrok static domain, with a signed release APK

- **Status:** Accepted
- **Date:** 2026-12-06
- **Phase:** Phase 5
- **Area:** DevOps

## Context

The goal for now is a working showcase that runs entirely on my side (dev log, 2026-12-06). The always-on server ([0034](0034-hosting-azure-students-vm.md), Azure for Students) is on hold until my student verification goes through, and Oracle needs a credit card ([0033](0033-hosting-oracle-vm-compose-caddy.md)).

Until then, someone checking the project should still be able to install the app on their own phone and use it on their own network. The debug build only works over USB, through `adb reverse`.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| **ngrok with its free static domain, in front of the laptop** | One command; real HTTPS; the address never changes, so it can be built into the APK; no card | Works only while the laptop is on; about 1 GB a month free |
| Cloudflare Tunnel | Free, no traffic cap | A fixed address needs my own domain on Cloudflare; a quick tunnel gets a new address every run |
| Same Wi-Fi only (laptop's LAN address) | Nothing to install | Plain HTTP; doesn't work on mobile data or another network; the address changes |
| Wait for a server | Always on | Blocked on Azure verification; nothing to show meanwhile |

## Decision

- **The Docker stack runs on my laptop. ngrok forwards `https://pucker-dolphin-aerospace.ngrok-free.dev` to the API on port 8080.**
- **The release build's server address is a Gradle property,** `lostnfound.releaseApiUrl` in `android/gradle.properties`. Moving to a VM later means changing one line and rebuilding.
- **The release APK is signed with my own key,** kept outside the repository. `android/keystore.properties` (git-ignored) points to it. Without that file the build is unsigned, so CI needs no secrets.
- **The API docs are switched off** (`API_DOCS_ENABLED=false`) while the API is public.
- How to run it: [docs/demo.md](../demo.md).

## Why

- **A fixed address** is what lets the address be built into the APK. Anything that changes per run would need a new APK each time.
- **HTTPS comes from ngrok,** so Android's block on plain HTTP needs no exceptions.
- **No card, no domain, no one else's approval,** which matches the showcase goal.
- **The same images and Compose file** run here and on a VM later, so nothing is thrown away.
- **Signing with a fixed key** means a later build can update an installed copy. Debug keys differ per machine.

## Limitations and consequences

- **The app is only up while my laptop, Docker and the tunnel are running.** The README and a demo video cover the rest of the time.
- **About 1 GB of traffic a month on the free plan,** mostly photos. Fine for demos; not for a pilot.
- **My laptop is reachable from the internet** on the API port. Everything except the health check needs a Firebase token, only campus email addresses are accepted, and per-user rate limits apply ([0022](0022-abuse-controls.md)). Backups ([0035](0035-backups.md)) cover the VM, not the laptop.
- **A lost signing key** means uninstalling every copy before a new build installs.
- **Browsers see an ngrok warning page** before the API. The app doesn't, since only browsers get it.

## Revisit if

- **Azure verification goes through** (or I get another always-on server): move the stack there and change `lostnfound.releaseApiUrl`.
- **Real students start using it:** a laptop and a 1 GB cap aren't enough.
- **The free plan changes** its static domain or limits.

## Questions an interviewer might ask

- **How does a phone reach your laptop?** The ngrok agent opens an outgoing connection to ngrok's servers. Requests to my ngrok address come back down that connection to port 8080. No router port is opened.
- **Why is the server address a Gradle property, not in the code?** It differs per build type and per environment. Debug uses `localhost` through `adb reverse`; release uses the public address; a VM later is a one-line change.
- **Why sign the APK yourself?** Android only installs signed apps, and only updates an app with one signed by the same key. A fixed key keeps updates working.
- **Why keep the signing key and passwords out of git?** Anyone with them could publish an update that phones accept as mine.
- **What's exposed, and how is it protected?** Only the API, over HTTPS, with token checks, a campus email rule, rate limits and the docs turned off.

## What I learned (fill in at the phase review)

-
