# 0034. Hosting: an Azure for Students 1 GB VM, with images built by GitHub Actions

- **Status:** Accepted
- **Date:** 2026-12-06
- **Phase:** Phase 5
- **Area:** DevOps
- **Supersedes:** [0033](0033-hosting-oracle-vm-compose-caddy.md)

## Context

[0033](0033-hosting-oracle-vm-compose-caddy.md) chose an Oracle Always Free Arm VM. At sign-up, Oracle requires a credit card for identity checks, and I can't add one. There's no other route.

**What's left without a card:**

| Option | Card? | Memory | How long |
| :--- | :--- | :--- | :--- |
| **Azure for Students** | No: verified with the college email | 1 GB (B2ats v2 or B1s) | 12 months, plus a $100 credit |
| AWS free plan | Yes | 1 GB (t3.micro or t4g.micro) | About 6 months of credit |
| My laptop plus a Cloudflare Tunnel | No | Plenty | Only while the laptop is on |
| A college server | No | Unknown | Depends on the IT team's approval |

So the question became: **does the stack fit in 1 GB?** 0033 measured 670 MB at idle with no limits set. I set limits per service and tested on the laptop: 200 items inserted at once, all embedded and checked for alerts in about 15 seconds.

| Service | Limit | Peak while working |
| :--- | :--- | :--- |
| API (heap at 50% of its limit) | 512 MiB | 262 MiB |
| ML service | 320 MiB | 228 MiB |
| PostgreSQL (`shared_buffers` 64 MB) | 256 MiB | 62 MiB |
| Caddy | 64 MiB | 14 MiB |
| **Total** | | **about 566 MiB** |

Nothing ran out of memory and nothing restarted. With Ubuntu's own 200–300 MB, that's about 800–850 MB of 1 GB: tight, but it fits.

**The images can't be built on 1 GB.** The Gradle build of the API alone needs more than that.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| **Azure for Students, images built by GitHub Actions** | No card; college email verification; the same Compose and Caddy setup; images built once, tested, and pulled by the VM | 1 GB is tight; it ends after 12 months; a new workflow to keep |
| Azure, images built on the laptop and copied over SSH (`docker save`) | No registry | Sends every image whole on each deploy (about 1.3 GB), over a home connection |
| Laptop plus Cloudflare Tunnel | Free; no memory limit | The app is down whenever the laptop is off. Not a real pilot |
| AWS | Better known | Needs a card, the same blocker as Oracle |

## Decision

**Hosting:** an **Azure for Students** VM in Central India, size **B2ats v2** (2 vCPUs, 1 GB; on the free list), running Ubuntu 24.04 (x86-64).

**Kept from 0033:**
- the same `deploy/compose.yml`, with Caddy and the DuckDNS name;
- only Caddy has open ports;
- secrets exist only on the VM.

**New:**
- **Memory limits per service,** set in `deploy/.env` (`API_MEM`, `ML_MEM`, `DB_MEM`), with defaults from the table above. Postgres runs with `shared_buffers=64MB` and at most 30 connections.
- **A 2 GB swap file on the VM** as a safety margin. It's for short spikes, not to run on.
- **Images built by GitHub Actions:**
  - after CI passes on `main`, `.github/workflows/images.yml` builds the API and ML images and pushes them to GitHub's container registry (`ghcr.io`);
  - each image is tagged with the commit and `latest`;
  - the VM runs `docker compose pull`, then `up -d`.
  - The packages are public: the images contain code that's already public, and no secrets.

## Why

- **It's the only option that's free, needs no card, and stays on,** and the measurements show the stack fits.
- **Building in CI fixes the 1 GB problem and makes deploys better.** The VM runs exactly the image that was built after the tests passed. A deploy is a download, not a 5-minute build on the server.
- **The college email proves student status,** which is the whole point of this offer.

## Limitations and consequences

- **Little headroom.** About 150–200 MB is free once everything runs. A memory leak or a traffic spike could push the VM into swap and slow it down. Watch `docker stats` during the pilot.
- **It ends after 12 months.** That's fine for a pilot. After that: a paid VM, or a college server.
- **The credit pays for anything that isn't on the free list,** such as a public IP or extra disks. Check the cost view in Azure after the first week, so the $100 isn't spent by surprise.
- **Images are public on GHCR.** Anyone can download them; they contain only the public repository's code. Secrets are never put into an image.
- **Deploys depend on GitHub Actions.** If Actions is down, the old images keep running.
- **x86-64, not Arm:** the same architecture as the laptop and GitHub's runners, so nothing needs a cross-build.

## Revisit if

- **Memory regularly goes past about 900 MB, or the VM swaps for long periods:** trim the services, or move to a 2 GB VM.
- **The 12 months run out** before the pilot ends.
- **The college offers a server.**
- **I get a card later.** 0033's Oracle setup would give 12 GB.

## Questions an interviewer might ask

- **How did you know 1 GB would be enough?** I set the production limits, then gave the stack real work on my laptop: 200 items embedded and checked for matches. I measured the peaks and checked that nothing was killed for running out of memory. I didn't guess.
- **Why does the JVM get only half its container's memory for heap?** The JVM also needs memory outside the heap: thread stacks, class data, JIT-compiled code, buffers. Give the heap all of it, and the container runs out while Java thinks it has room left.
- **Why build images in CI instead of on the server?** The server is too small to build them. Building in CI also means the image you deploy is the exact artefact built after the tests passed.
- **Why is swap a safety net and not a plan?** Swap is disk, which is far slower than RAM. If the server lives in swap, every request slows down. Swap only stops a short spike from killing a process.
- **Why are the images public?** They contain nothing that isn't already in the public repository. Credentials are supplied when the containers start.

## What I learned (fill in at the phase review)

-
