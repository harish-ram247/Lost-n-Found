# 0033. Hosting: one Oracle Always Free Arm VM running Docker Compose, with Caddy for HTTPS

- **Status:** Superseded by [0034](0034-hosting-azure-students-vm.md) (Oracle sign-up needs a credit card)
- **Date:** 2026-12-06
- **Phase:** Phase 5
- **Area:** DevOps

## Context

The pilot needs the API reachable over HTTPS from students' phones, with secrets kept out of the code.

**What has to run:**
- the API (Spring Boot), 419 MiB at idle with no heap limit;
- the ML service, 198 MiB;
- PostgreSQL with pgvector, 50 MiB;
- photos on disk (decision [0013](0013-photo-storage-and-access.md)).

That's about 670 MB before any traffic. So the host needs at least 1 GB, and 2 GB or more to be comfortable.

**The jobs must stay awake.** The embedding job, the match-alert job, the notification outbox and the nightly cleanup all poll on a timer. A host that sleeps when no requests arrive would hold back alerts until someone opens the app.

**Budget:** none. It's a student project, and the pilot runs for a few weeks to a few months.

Free tiers as checked on 2026-12-06 (they change often):
- Oracle Always Free cut its Arm allowance in mid-2026 from 4 OCPUs and 24 GB to 2 OCPUs and 12 GB.
- DigitalOcean's GitHub Student Pack credit ended on 1 August 2026.

## Options

| Option | For | Against |
| :--- | :--- | :--- |
| **Oracle Always Free Arm VM** (2 OCPU, 12 GB) | Free with no end date; 12 GB fits everything with room to spare; the same Docker Compose setup as on the laptop | Needs a card for identity checks; Arm capacity in Indian regions is often full; idle free VMs can be reclaimed; Arm images must build |
| Azure for Students VM | $100 credit, no card | The free VM sizes have 1 GB: the stack only fits with swap and a squeezed JVM. Ends after 12 months |
| Render or Koyeb free web services | No server to manage | 512 MB per service and sleeps when idle, which stops the jobs; the database is separate and time-limited |
| Neon free Postgres plus a VM | Managed database, backups included | The free database sleeps after 5 idle minutes, so every job poll wakes it, and wake-ups add delay. More moving parts for a pilot |
| A small paid VPS (2–4 GB) | Simplest and most reliable | Costs money every month of the pilot |

**HTTPS:**
- **Caddy as the reverse proxy:** gets and renews Let's Encrypt certificates by itself, from a three-line config.
- nginx plus certbot: better known, but two tools plus a renewal timer to look after.
- **The hostname is a free DuckDNS subdomain:** Let's Encrypt needs a name, not a bare IP. A bought domain would look more polished, but costs money and adds nothing to the pilot.

## Decision

**Hosting:** one Oracle Cloud Always Free Arm VM running Ubuntu 24.04, with Docker Compose running four containers from [`deploy/compose.yml`](../../deploy/compose.yml):
- **caddy:** the only container with open ports (80 and 443). It terminates HTTPS and forwards to the API.
- **api:**
  - its heap is capped (`-XX:MaxRAMPercentage`) so it can't grow into the others' memory;
  - Swagger UI is off.
- **ml:** with `EMBEDDING_THREADS` set to the VM's cores (see 0032's results).
- **db:** no published port. It's reachable only inside the Compose network.

**Secrets:**
- They live only on the VM: `deploy/.env` (mode 600) and `secrets/fcm-service-account.json`, copied over with `scp`.
- Git never has them, and the images don't contain them.

**Images:** built on the VM from the repository, so they're Arm64 with no registry to manage.

**Hostname:** a DuckDNS subdomain pointing at the VM's public IP. Caddy gets the certificate for it.

The steps are in [docs/deploy.md](../deploy.md).

## Why

- **The stack needs RAM and must not sleep,** and only the Oracle VM gives both for free. 12 GB leaves room for the JVM, the model, Postgres and the build itself.
- **The same Compose setup as development.** One extra container (Caddy) and a production Compose file are all that's new. It's small enough to learn and explain properly.
- **The database never faces the internet.** No published port means no password-guessing attacks against it.
- **Caddy removes a whole failure mode:** forgetting to renew a certificate.

## Limitations and consequences

- **One machine, no redundancy.** If the VM or its disk is lost, everything is lost, including photos. Backups (the next Phase 5 step) must copy both the database and the photo volume off the VM.
- **Oracle may reclaim an idle Always Free VM.** The pilot's own traffic and jobs should keep it busy. If Oracle reclaims it, the backups and this runbook are how to rebuild.
- **Arm64:** every image must have an Arm build. All four do (pgvector, Temurin, Python slim with onnxruntime wheels, Caddy). A future dependency without one would block deploys.
- **Building on the VM** takes a few minutes per deploy and uses the VM's CPU while it runs. That's fine at pilot scale.
- **DuckDNS is a free third-party service.** If it goes down, the name stops resolving. Moving to a bought domain later means a new release build, because the app has the address built in.
- **A card is needed to sign up,** even though the tier is free.

## Revisit if

- **The VM is reclaimed, or Arm capacity can't be found:** move the same Compose setup to a paid VPS.
- **Pilot traffic needs more than one machine.** Unlikely for one campus.
- **The app goes beyond a pilot:** buy a domain and move the database somewhere with managed backups.

## Questions an interviewer might ask

- **Why not Kubernetes?** One machine and four containers. Kubernetes would add a control plane to learn and pay for, and solve no problem this pilot has.
- **Why does the database have no public port?** Nothing outside the VM needs it. Not publishing it removes the whole attack surface; there's nothing to firewall or brute-force.
- **How do secrets reach the server?** They're copied by hand over SSH into files only root and the deploy user can read. Compose passes them in as environment variables or a read-only mounted file. They're never in Git or in an image.
- **What happens when the certificate expires?** Caddy renews it about 30 days before expiry. Nothing has to be done by hand.
- **Why cap the JVM heap?** Java sizes its heap from the machine's RAM, not from what other containers need. Uncapped, the API could take memory the ML service and Postgres need.
- **What's your recovery plan if the VM disappears?** Restore the latest backup onto a new VM by following the runbook. It must be practised once (the backup step in Phase 5).

## What I learned (fill in at the phase review)

-
