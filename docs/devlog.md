# Dev log

Newest entries at the top. One entry per working session: what I did, what I decided, what broke, what I learned. Link a decision record when a choice is big enough to need one.

## Entry template

```markdown
## YYYY-MM-DD · Phase N

**Did:**
-

**Decided:**
- (small choices here; big ones get a record in docs/decisions/)

**Broke / stuck:**
-

**Learned:**
-

**Next:**
-
```

---

## 2026-12-07 · Phase 5: README rewrite

**Did:**
- Took four screenshots with demo data loaded (home, dark mode, a found item, matches for a lost report) into docs/screenshots/.
- Rewrote README.md for people seeing the project for the first time: the problem, how matching works, an architecture diagram (Mermaid, so GitHub draws it from text), the held-back matching results, the stack, test counts, decision records, and how to run it. Kept all the run details from the old README.
- Ticked "Deploy with HTTPS" (the laptop through ngrok, [0036](decisions/0036-live-demo-ngrok-laptop.md)) and "Get the app to pilot users" (a signed APK) in plan.md.

**Decided:**
- Results table shows only four rows (random, full-text baseline, embeddings only, hybrid) and links to the full tables. A reader needs the comparison, not every variant.
- Mermaid rather than an image for the diagram: it lives in the README as text, so it changes with the code in the same commit.

**Broke / stuck:**
- Demo mode cleaned the clock and battery but this phone still showed notification icons, so the status bar is cropped off the screenshots. My own test posts (with personal photos) stay out of them: only demo data is shown.

**Learned:**
- A README is read top-down by someone deciding in a minute whether to keep reading: the problem and the result first, setup last.

**Next:**
- Record the demo video and link it at the top of the README.

---

## 2026-12-06 · Phase 5: glossier glass Report button

**Did:**
- **The Report button is lighter lavender glass:** an indigo tint over a light base, light from the top for a sheen, and a bright rim, the same in both themes. I picked this from a screenshot of an earlier build.

**Broke / stuck:**
- **Switching between light and dark mode made every card disappear** until the app restarted. The cause was the screen background I had added to the blur source (to stop the button vanishing in dark mode). The button's own light base (`backgroundColor` in its glass style) solves that instead, so the background is gone and cards survive the theme switch.

**Learned:**
- **Test a theme switch, not just a fresh start.** Android recreates the screen when the theme changes, which is a different path from opening the app.

---

## 2026-12-06 · Phase 5: UI polish

**Decided:**
- **Fixed brand colours instead of the wallpaper's (dynamic colour).** With dynamic colour the app looked different on every phone, and screenshots and the demo video looked random. I picked **electric indigo** from three bright options. Lost is a **coral** label and Found a **green** one, the same in light and dark mode. Every text colour was checked for contrast (at least 4.5:1).
- **"Strong match" uses the alert cut-off (0.85, [0029](decisions/0029-alert-threshold.md)),** and only for hybrid scores, since word-match scores are on a different scale. The number is in the app and the server; a comment on each side says to change both together.
- **No new libraries:** Material 3 theming, Material icons, and Android's own relative-time formatting.

**Did:**
- **App icon:** a white map pin with a check mark on indigo, as an adaptive icon with a one-colour layer for Android 13 themed icons. The sign-in screen shows the same mark.
- **Item cards:**
  - a Lost/Found label;
  - a category icon when there's no photo, so cards line up;
  - "8 hours ago" or "Yesterday" instead of a full date.
- **Empty lists:** an icon, a title, one line of help, and a "Report an item" button on the home list.
- **Sign-in:** the logo, a one-line pitch, and a show/hide password eye button.
- **Match cards:** strong matches get a label and an indigo tint.
- **Report button:** solid indigo.
- Checked on my phone in light and dark mode.

**Then, glass and motion on the home screen** ([0037](decisions/0037-frosted-glass-haze.md)):
- **Frosted header:** the app bar and filter chips float over the list, and cards scroll underneath, blurred. A hairline fades in under the header once you scroll.
- **Liquid-glass Report button,** tinted indigo. It shows "Report" at the top of the list and shrinks to its + icon while you browse.
- **Cards** fade and rise into place the first time they appear, each a little after the one above, sink slightly when pressed, and glide to new places when the filter changes.
- **Library:** Haze, because Compose can't blur what's behind a view. It falls back to a translucent tint before Android 12.

**Broke / stuck:**
- **The list opened scrolled to the bottom.** The first entrance animation started each card at zero height (AnimatedVisibility), which confused the list's scroll anchoring. Animating only opacity and offset (graphicsLayer) fixed it.
- **The glass button vanished over empty space in dark mode:** the glass had nothing behind it to tint. The list now draws the screen colour as part of the blur source.
- **In light mode the icon squares were invisible** (the same grey as the card). Fixed by giving cards and tiles different surface colours.

**Learned:**
- **Material 3 colour roles** (primary, container, surface levels) make dark mode mostly automatic. Colours that must look the same in both modes, like the Lost and Found labels, sit outside the scheme.
- **An adaptive icon is two layers plus a safe zone:** launchers crop the 108 dp canvas to different shapes, so the artwork stays in the middle 66 dp.

---

## 2026-12-06 · Phase 5: live link through ngrok, and a signed release APK

**Did:**
- **Live link:** the laptop stack is reachable at `https://pucker-dolphin-aerospace.ngrok-free.dev` through ngrok's free static domain ([0036](decisions/0036-live-demo-ngrok-laptop.md)). The health check answers from outside.
- **Release APK:** signed with my own key, which lives outside the repository. `android/keystore.properties` (git-ignored) points to it; without that file the release build is unsigned, so CI is unaffected. The server address is the Gradle property `lostnfound.releaseApiUrl`.
- **Turned the API docs off for the public link:** `API_DOCS_ENABLED` in docker-compose.yml, set to false in `.env`.
- **Tested on my phone over mobile data,** with USB and `adb reverse` off: sign-in, the item list with photos, and posting all worked through the public link.
- Wrote the runbook: [docs/demo.md](demo.md).

**Broke / stuck:**
- **ngrok refused to connect:** the installed agent (3.3.1) was older than the account's minimum (3.30). `ngrok update` fixed it.
- **The release build couldn't open the key** ("failed to decrypt safe contents entry"). The password line in `keystore.properties` didn't match what keytool accepted. Checking the password with `keytool -list` showed the password itself was fine, and correcting that line fixed the build.

**Learned:**
- **keytool makes PKCS12 key stores,** which have one password for the store and its key; a separate key password is ignored when the key is made. The build now uses the store password for both.
- **`.properties` values are read literally:** quotes and trailing spaces become part of the value, and `\` is an escape character.
- **Android only updates an app with one signed by the same key,** so the debug build had to be uninstalled before the release build would install.

**Next:**
- The README: screenshots, an architecture diagram, matching results, and a demo video.
- Make the GHCR image packages public.

---

## 2026-12-06 · Phase 5: re-scoped to a showcase, and demo data

**Decided (by me):**
- **The goal for now is a complete, working showcase** that runs entirely on my side: my laptop, my accounts, nobody else's approval. It should show my idea as built and demonstrated for my college. The college-wide pilot and the Phase 1 interviews come later. The plan's Phase 5 is re-scoped to match.
- **The live app runs on my laptop for now** (with ngrok for a live link when demoing). The README and a demo video cover the times it's off. An always-on server waits for Azure.

**Did:**
- `scripts/demo-data.sql` and `demo-data.ps1` load:
  - 20 campus places (drafts until the real list);
  - 7 demo students and a security-desk staff member;
  - 12 found items and 10 lost reports, written the way students post;
  - 3 claims, one each approved, pending and rejected.
- Times are relative to now(), so the data always looks recent. Loading again replaces it, and `-Remove` deletes it. Demo users have `demo-` IDs, so they can't sign in and real data is never touched.
- **After loading, the app's own jobs did the rest:**
  - 21 vectors (the claimed ID card is excluded);
  - exactly the 3 planted matches alerted (earphones 1.087, keys 1.066, bottle 1.031);
  - no accidental matches among the other items;
  - none for the already-returned ID card.
- **Phone:**
  - the feed is full;
  - a claim on the demo bottle notified its finder;
  - I posted "Lost my Casio calculator", and the demo's found calculator matched at 0.959, with the push SENT and received.

**Found:**
- **The Android report form has no place picker.** Only the free-text place note goes to the server.
- The server has `GET /api/places`, and the hybrid score gives +0.1 for the same place. But items posted from the app never have a `place_id`, so that bonus never applies to them.
- The calculator matched on text and time alone. The evaluation assumed places are picked from a list, as the plan's design says.

**Learned:**
- **Seed data should go through the real pipeline,** not around it. The demo items got their vectors and alerts from the same jobs real posts use, so loading it also tested those jobs.
- **Demo data exposed a missing feature** that the unit tests couldn't: each side was tested on its own, but nothing checked that the app ever sends a place.

**Then, the place picker:**
- The report form now has a **"Where did you lose/find it?" dropdown** of campus places (`GET /api/places`), with "Not in the list" as the last option. The text note became "More detail (optional)", or the place itself when nothing in the list fits. This matches the server's rule: a place or a note.
- If the places can't load, the form falls back to the note alone, as before.
- **3 new view model tests:**
  - the picked place is sent, and a blank note isn't;
  - a place or a note is required, and "not in the list" clears the place;
  - the form still works when places fail to load.
- Android tests: 87 pass.
- **Material 3 1.5** made `ExposedDropdownMenu` a top-level extension, so it needs its own import. I found that by listing the library's classes with `javap`, not by guessing.
- **My first new test failed** because the view model is created lazily: I advanced the test dispatcher before the view model existed, so its loading never ran.
- **Phone:**
  - "Lost my boAt earphones", with **Main library** picked from the list;
  - it matched the demo's found earphones (also in the Main library) at **0.912**, and the push was SENT.
  - Without the +0.1 same-place bonus it would have been about 0.81, under the 0.85 cut-off, so **no alert**. The missing picker had been silently costing real matches.

**Next:**
- The ngrok live link and the APK.

---

## 2026-12-06 · Phase 5: backups and a practised restore

**Did:**
- **Azure for Students sign-up is on hold.** The verification form wouldn't submit. The server can wait; backups don't need it.
- `deploy/backup.sh`: `pg_dump -Fc` first, then a `tar` of the photos. Each file is written as `.part` and renamed when complete. Backups older than 7 days are deleted. Cron runs it at 02:30 India time.
- `deploy/restore.sh`: asks you to type `RESTORE`, stops the API, runs `pg_restore --clean --single-transaction`, replaces the photos, and starts the API again.
- **Practised a restore** on a throwaway copy of the production stack:
  - seeded 2 users, 200 items with 200 vectors, and a photo;
  - backed up (420 KB database, 296 KB photos);
  - deleted everything with `down -v`, and the new empty stack showed 0/0/0/0;
  - restored: 2/200/200, the photo's checksum matched, all 13 migrations recorded, and the API came back healthy.
- [0035](decisions/0035-backups.md); a runbook section; the plan item ticked.

**Decided (by me):** keep it simple. Standard tools, an `scp` pull to the laptop for the off-site copy, and no cloud upload or encryption for now. The trade-offs are written down in 0035.

**Broke / stuck:**
- **Git Bash on Windows rewrote `/data` into `C:/Program Files/Git/data`** inside `docker compose exec` arguments. `MSYS_NO_PATHCONV=1` fixed it for the local test; Linux doesn't do this.
- **That failed run left a half-written `.part` file.** The script now removes those on exit.
- **Claude Code's safety check blocked `rm -f "$VAR"/*`,** because an empty variable would make it `rm -f /*`. The script's cleanup now uses `"${dir:?}"`, which stops with an error if the variable is empty.

**Learned:**
- **An untested backup is only a hope.** The restore is what proves it works.
- **Order matters across two stores:** dump the database first, so every photo it refers to is still on disk when the folder is copied.
- **RPO and RTO:** how much data you can lose (here, up to a day), and how long recovery takes (here, about an hour).

**Next:**
- Retry Azure for Students when I can, or load-test with k6 in the meantime.

---

## 2026-12-06 · Phase 5: deployment setup

**Did:**
- New branch `phase-5/deploy`.
- **Measured the stack before choosing a host:** API 419 MiB at idle (no heap limit), ML 198 MiB, database 50 MiB. About 670 MB, with jobs that must never sleep.
- **Checked free tiers as they stand today:**
  - Oracle Always Free's Arm allowance was halved in mid-2026, to 2 OCPUs and 12 GB;
  - DigitalOcean's student credit ended in August 2026;
  - Render and Koyeb free services have 512 MB and sleep when idle.
- [0033](decisions/0033-hosting-oracle-vm-compose-caddy.md): one Oracle Always Free Arm VM, Docker Compose, Caddy for HTTPS, and a DuckDNS name (superseded the same day, see below).
- `deploy/compose.yml`, `deploy/Caddyfile`, `deploy/.env.example`, and the runbook [docs/deploy.md](deploy.md).
- **Smoke-tested the production stack on the laptop,** with `DOMAIN=localhost`, so Caddy used its own local certificate:
  - HTTPS health check UP, and HTTP redirects to HTTPS (308);
  - Swagger off;
  - only Caddy publishes ports;
  - heap capped at 616 MiB (60% of the 1 GB limit), and the API idles at 290 MiB.

**Decided (by me):**
- **Oracle Always Free** over Azure for Students (1 GB, 12 months), sleeping free tiers, and a paid VPS.
- **A free DuckDNS subdomain** over buying a domain.

**Learned:**
- **Measure before choosing a host.** The 670 MB figure ruled out every 512 MB free tier at once.
- **A container's memory limit is what Java should size its heap from.** Without a limit, the JVM sizes it from the whole machine.
- **Docker keeps container logs forever by default,** which can fill a small disk; the production file caps them.

**Then, Oracle fell through:**
- **DuckDNS:** got `lost-n-found.duckdns.org`. The release build and `deploy/.env.example` now use it.
- **Oracle sign-up needs a credit card,** and I can't add one. AWS needs a card too.
- [0034](decisions/0034-hosting-azure-students-vm.md) replaces 0033: **Azure for Students,** verified with the college email, no card. Its free VM has 1 GB.
- **Measured whether 1 GB is enough** before choosing it:
  - per-service limits (API 512 MiB with heap at 50%, ML 320, DB 256 with `shared_buffers` 64 MB, Caddy 64);
  - then 200 items inserted at once, all embedded and checked for alerts in about 15 s;
  - peak about 566 MiB in total, with no out-of-memory kills and no restarts.
- **The VM can't build the images,** because Gradle needs more than 1 GB. So `.github/workflows/images.yml` builds them after CI passes on `main` and pushes them to GHCR. The VM only pulls.
- Rewrote [docs/deploy.md](deploy.md) for Azure: swap file, pulling images, rolling back by commit tag.

**Learned (more):**
- **Check sign-up requirements before writing the plan around a provider.** "Free" can still mean "needs a card".
- **A smaller machine changes how you deploy, not only how you run.** At 1 GB, building moved to CI, and the VM became a place that only runs images.

**Next:**
- Sign up for Azure for Students and create the VM, then follow the runbook.
- Merge to `main` so the Images workflow publishes the images, then make the two packages public.
- Backups and one practised restore.

---

## 2026-12-06 · Phase 4: phone test of match alerts and "Not mine"

**Did:**
- Ran the stack from `main` (b7ef0f8) and installed the debug app on my phone over USB, with `adb reverse tcp:8080 tcp:8080`.
- **Lost report on the phone,** from my main account: "Pen", "I lost my gel pen", Other, place note "105 lab".
- **Before posting the found item,** I checked its text against the lost report with the ML service's `/embed`. Cosine 0.82, plus about 0.196 for being found 30 minutes later, so about 1.01: above the 0.85 cut-off.
- **Found item from a second account** through Swagger UI: "Pen", "Found a gel pen in 105 lab", 30 minutes after the lost time.
- **What happened:**
  - the alert job checked the found item's vector about 3 seconds after it was stored;
  - `match_alerts` got the pair with score 1.014, notified;
  - the push "Possible match" was sent 13 seconds after the post, and arrived on the phone;
  - the lost report showed the found Pen under "Possible matches";
  - **Not mine** hid it, and the row is in `not_mine`.

**Broke / stuck:**
- **My first token was for the phone's own account.** I checked before posting: an item matched against its own author's report isn't a real test of who gets alerted.
- **My first "Not mine" never reached the server,** yet everything looked right on screen. I had been on the *found* item's page, which has no "Not mine". The database showed no inserts in `not_mine`, which gave it away. Done again on the lost report, it worked.
- Swagger's request box didn't take a pasted JSON object from the browser tool; typing it in did.

**Learned:**
- **Check the database, not the screen.** The app hides a card before the server answers (an optimistic update), so the screen alone can't prove a write happened. `pg_stat_user_tables` (`n_tup_ins`, `n_tup_del`) shows whether a table was written at all, even without request logs.
- **Tapping a push opens the home feed,** not the item; only the in-app bell list opens the lost report. Taking the push straight to the report would be a small improvement.
- **Predict the score before the test.** Checking the cosine first meant a missing alert would have pointed to a bug, not to a weak pair.

**Not checked on the phone:**
- **Undo against the server:** I skipped it in the final run. The unit tests cover it, including the race with a slow "Not mine".
- The daily cap of 3 alerts per report.

**Next:**
- Phase 2's two-phone browse test and Phase 3's moderation test are still open.
- Phase 1 (interviews), then Phase 5 (deploy and pilot).

---

## 2026-12-06 · Phase 4 follow-up: MiniLM against jina in the ML service

**Did:**
- New branch `phase-4/model-cost`.
- **The Dockerfile's model is now a build argument,** so another model's image is one `--build-arg` away. The default is unchanged.
- Built MiniLM and jina images, and measured them with `ml/eval/bench_service.py` (new). Results are in [matching-results.md](matching-results.md#serving-cost-minilm-against-jina-in-the-ml-service).
- **The ML service takes `EMBEDDING_THREADS`** (unset by default), with a test. Documented in the README.

**Results** (one core, one thread, three runs):
- MiniLM: 24–26 ms for one text, 415–466 ms for 32, 244 MiB peak.
- jina: 33–40 ms for one text, 472–666 ms for 32, 327 MiB peak.
- So jina is 1.1–1.7 times slower and uses 83 MiB more memory, not the 5–10 times slower that 0025 measured.

**Decided:**
- **Nothing about the model yet.** The speed reason for MiniLM is gone; the costs of switching are not. They're listed in the results.

**Broke / stuck:**
- **My first 1-CPU numbers were wrong.** `--cpus 1` left 16 visible cores. ONNX Runtime started a thread per core, and one text took 205 ms on both models. Pinning with `--cpuset-cpus` still left Python's `os.cpu_count()` at 16 (the process had 13 threads). Only setting the thread count fixed it: 24 ms.
- **Batch times varied by up to 40% between runs** on the laptop, so I took three runs and report ranges.

**Learned:**
- **A container can see more cores than it may use.** Thread pools sized from the core count then fight over the CPU they're allowed. Set thread counts from the real limit.
- **Measure where it will run.** 0025's harness measurement (first run, uncached) turned a 1.4-times difference into a 5-to-10-times one.
- **Odd numbers are information.** Both models taking exactly the same slow time pointed at the setup, not the models.

**Then, the hybrid with jina on dev only:**
- `eval.tune` takes `--model`, and its worst case now also uses the model's own tuned weights. Before, it always used `CHOSEN`, which had been tuned for MiniLM; I caught that in jina's first run.
- **Ranking:**
  - both reach 0.993 on dev (67 of 68 first);
  - held-out halves: MiniLM 0.985 and 0.971, jina 0.985 and 0.980;
  - worst case: 0.971 against 0.978.
- **Alerts at matched recall:**
  - MiniLM at 0.85: precision 0.87, recall 0.88;
  - jina at 0.975: precision 0.91, recall 0.91.
  - That's 2 more right alerts out of about 68: noise-level.
- **jina's scores are bunched:** its cut-off sits between 0.95 and 1.00, where 0.01 moves precision by 3–10 points, so it's fragile.
- The full tables are in [matching-results.md](matching-results.md#the-hybrid-with-jina-on-the-dev-split-only).

**Learned (more):**
- **A better part doesn't always make a better whole.** jina's 0.026 text lead shrank to nothing in ranking once place and time were added. Those bonuses were already fixing what the text model got wrong.
- **Scores from different models aren't on one scale.** 0.85 means "strong" for MiniLM but lets through 602 pairs for jina. Compare at matched recall, never at the same number.

**Decided (by me, when asked):**
- **Keep MiniLM.** Recorded in [0032](decisions/0032-keep-minilm-after-measuring-jina.md), which replaces 0025's speed reason without changing its decision. Revisit on real pairs from the pilot.

**Next:**
- Commit this branch when asked. On the pilot, score both models' hybrids on the real pairs.

---

## 2026-12-06 · Phase 4: the phase review

**Did:**
- Merged the final table into `main` (cbf266f) after all three CI jobs passed.
- Wrote [the Phase 4 review](phase-reviews/phase-4.md) from this log, decision records 0023–0031 and the held-back results. Branch `phase-4/review`.

**Decided:**
- **Follow Phases 2 and 3:** the review's "Did the reasoning hold?" table carries the verdict on each record, and the records' own "What I learned" sections stay empty.
- **The model question goes into "Changes to the plan" as a measurement to make before Phase 5, not a switch.** Run jina in the ML service, compare memory, image size and speed, and only then re-tune and confirm on real pairs. The test split is spent.

**Learned:**
- **Writing the review is where the patterns show.**
  - Time leaked into the test set twice, in different forms.
  - The one real integration bug was invisible to every unit test.
  - The phone was skipped in every slice.
  - None of these stood out within a single day's entry.

**Next:**
- Decide the model question: measure jina in the ML service.
- The phone session for Phases 2–4.

---

## 2026-12-06 · Phase 4: the final held-back table

**Did:**
- Merged "Not mine" into `main` (06e258a) after all three CI jobs passed. Every Phase 4 step is in.
- New branch `phase-4/final-table`.
- Gave `eval.threshold` the same `--split test --final` guard as `eval.run`, with a test that the guard holds. I added it *before* running anything, so the test split was opened exactly once, for both tables.
- With my go-ahead, ran both on the test split, once. The results and what they mean are in [matching-results.md](matching-results.md). Plan checkboxes ticked.

**Results:**
- **The hybrid score holds:** MRR 0.978 on test against 0.993 on dev. It ranks the true item first for 33 of 34 lost reports.
- **Alerts at 0.85:** 31 of 35 right on test, so precision 0.89 and recall 0.91. The worst case is 0.84. On dev it was 0.87 and 0.88.
- **Text alone:**
  - MiniLM drops to 0.892;
  - jina (0.956) and the multilingual model (0.951) rise above it;
  - full-text search holds at 0.882.

**Decided:**
- **Nothing changes because of these numbers.** That's the rule of a held-back split. The model question goes to the Phase 4 review.

**Broke / stuck:**
- **Again, a Python heredoc edit turned `"\n"` into real line breaks.** The script stopped on its own check before writing anything, and I redid the edit with the Edit tool.
- **I first wrote that MiniLM had "beaten or tied" jina on dev.** It hadn't: jina was ahead on dev too (0.949 against 0.923), and 0025 called it a tie. Checking the decision record before publishing the claim caught it.

**Learned:**
- **A held-back split only helps if you look once.** Adding the guard to the second script *before* the run is what kept it honest.
- **A reason based on speed can go stale.** 0025 chose MiniLM partly for being 5 to 10 times faster (7 against 40 to 70 ms). In this run, with the models cached, all four take 9 to 17 ms. The earlier gap was probably partly first-run overhead. Measure in the real service before leaning on it.

**Next:**
- The Phase 4 review, including the model question.
- The phone test of matches, alerts and "Not mine".

---

## 2026-12-06 · Phase 4: "Not mine"

**Did:**
- Merged steps 6 and 7 into `main` (de4fbee) after all three CI jobs passed on the match-alerts PR. That PR held both commits, so one fast-forward took both.
- New branch `phase-4/not-mine` from `main`. Recorded [0031](decisions/0031-not-mine.md).
- **Backend:**
  - V13 `not_mine (lost_item_id, found_item_id, created_at)`;
  - `PUT` and `DELETE /api/items/{id}/matches/{matchId}/not-mine`, for the lost report's owner only;
  - the shared candidate rule leaves out ruled-out pairs. Owner suggestions, finder suggestions, the text fallback and the alert job all use that rule, so all four pick it up from one place.
- **Android:** a "Not mine" button on each card under "Possible matches", on your own lost report. The card goes at once, and a "Hidden … Undo" line appears below. If the request fails, the card comes back with the error.
- **Tests:**
  - backend: 4 new, 158 in all. They cover both sides, the fallback, who may say it, and "never alerted";
  - Android: 5 new, 84 in all.
- The plan's data-model table now shows `match_alerts` and `not_mine` in place of the sketched `match_suggestions`.

**Decided (small; the rest is in 0031):**
- **Hide the card before the server answers.** The tap should feel instant; a failure puts it back.
- **Undo is an inline line, not a snackbar.** The detail screen has no snackbar host, and the line also explains the effect ("You won't be alerted about it").
- **Staff get 403.** They can see an owner's matches, but whether something is yours isn't theirs to say.

**Review before committing, fixed:**
- **Undo could lose to the "Not mine" it undoes.** The two requests went out side by side, so a quick Undo could reach the server first, and the match would end up hidden for good while the screen showed it back. Undo now waits for the "Not mine" request (`notMineJob?.join()`). The new test fails without that line; I checked.
- **A failed "Not mine" cleared the undo line even when it showed a different match,** one hidden after it. It now clears it only if it's still about the failed one.
- **The precision query divided by zero before the first alert.** It now uses `NULLIF(count(*), 0)`. Checked on a throwaway Postgres: NULL when empty, 1/3 for 3 pushed alerts with one marked "Not mine", ignoring an unpushed pair.
- Indentation of the new `MatchSection(...)` call.

**Broke / stuck:**
- **Android test names with quote marks** (`` `"Not mine" hides ...` ``) failed to compile on Windows. Kotlin names the class for a lambda inside a test after the test, and Windows file names can't contain `"`. I took the quotes out of the test names on both sides.

**Learned:**
- **Put a rule in the one shared query, not in each caller.** Adding `NOT EXISTS (... not_mine ...)` to `candidates` covered four code paths at once, and a test for each confirms it.
- **Idempotent on the server doesn't mean order-free on the client.** PUT then DELETE is safe to repeat, but sent at the same time they can arrive in the wrong order. The client has to keep them in sequence.
- **PUT and DELETE on a "fact" path are idempotent by design.** A retried request can't double-count, and there's no id to keep track of.

**Next:**
- Push, PR, merge after CI.
- The final held-back test-split table: I'll ask before running `--final`.
- Phone test: post a lost report and a matching found item from another account; see the push; tap "Not mine"; undo.
- The Phase 4 review.

---

## 2026-12-06 · Phase 4: match alerts

**Did:**
- New branch `phase-4/match-alerts`, built on `phase-4/alert-threshold` (ebb0324, not merged yet: no PR). Recorded [0030](decisions/0030-match-alerts.md).
- **V12:**
  - `item_embeddings.alerts_checked_at`, with every existing vector marked checked;
  - the `match_alerts` table, one row per strong (lost, found) pair;
  - `MATCH_FOUND` allowed as a notification type.
- **`MatchAlertJob`,** every 5 s. Each newly embedded item is checked once, in its own transaction:
  1. mark it checked;
  2. score its top 20 candidates with the suggestions query;
  3. for each pair at 0.85 or more:
     - lock the lost report;
     - count its pushes in the last 24 h;
     - record the pair;
     - queue a push for the owner if under 3.
- 9 new tests in `MatchAlertTests`, against real PostgreSQL:
  - who is told;
  - either posting order;
  - once per pair, even when both items are checked in one run;
  - each vector checked once;
  - the cap, and the cap being per report;
  - the 24-hour window;
  - closed or hidden reports;
  - a found item no longer open;
  - a failure while queueing the push rolls back the whole check, and the next run alerts. A temporary CHECK constraint makes the insert really fail, with no mocks.
- **Review before committing, fixed:**
  - Lost reports are now locked in id order, so two concurrent checks can't deadlock.
  - The candidates checked get their own setting, `alert-candidates` (20), instead of borrowing the app's `max-limit`.
- **Review, left as is:** an item that always fails is retried every 5 s forever. Unlikely at this scale; the outbox's give-up-after-N pattern is the fix if it ever happens.
- Backend: 154 tests pass.

**Decided (small; the rest is in 0030):**
- **Only lost-report owners are alerted,** whichever item came second. Finders don't need a push about a stranger's loss.
- **Pairs over the cap are recorded but never pushed later.** A push about a two-day-old match would be stale, and it's in the app anyway.
- **No grouping as with claims ([0021](decisions/0021-grouped-claim-alerts.md)).** Each alert points at one found item. The cap already bounds the noise.
- **One batch per run.** A failing item stays unchecked and is retried next run. Looping would pick it straight back up.
- **The app needs no change.** It keeps notification types as text and opens `data.itemId`, which is the lost report with its "Possible matches".

**Broke / stuck:**
- **Docker Desktop had stopped,** so every API test failed with "Could not find a valid Docker environment". `docker desktop start` fixed it.
- **Kotlin's `query(UUID::class.java).list()` comes back as `List<UUID?>`,** which doesn't fit `List<UUID>`. Mapping the row by hand gives a non-null type.

**Learned:**
- **An `UPDATE ... WHERE alerts_checked_at IS NULL` can be a claim ticket.** Of two servers, only one changes the row. The other waits for its commit, then finds nothing to change. No separate lock table is needed.
- **A count-then-insert limit is a race.** Two transactions can both count 2 and both insert a 3rd. `SELECT ... FOR UPDATE` on the parent row makes them take turns.
- **A migration that adds a trigger condition must think about the rows already there.** Without marking old vectors checked, deploying would have alerted for every old pair at once.
- **Deadlocks come from taking the same locks in different orders.** Sorting before locking removes them, and costs nothing here.
- **A foreign key with `ON DELETE CASCADE` needs an index on the child column.** Without one, deleting a found item scans all of `match_alerts`.

**Next:**
- Open the PRs for `phase-4/alert-threshold`, then this branch, and merge after CI.
- Check alerts end to end on the phone: post a lost report, post a matching found item from another account, see the push.
- Step 8: "Not mine".

---

## 2026-12-05 · Phase 4: the alert cut-off

**Did:**
- New branch `phase-4/alert-threshold` from `main` (`d780a0e`). Recorded [0029](decisions/0029-alert-threshold.md).
- `ml/eval/threshold.py`: precision and recall of push alerts at each cut-off on the dev split, counting every pair above it, plus the worst case.
- The cut-off is 0.85, in `ALERT_THRESHOLD` and in `app.matching.alert-threshold`.
- 3 new tests:
  - the counting;
  - the choosing rule;
  - one that reads `application.yml` and fails if the backend's weights, time slack or cut-off differ from the tuned ones.

**Decided (product, by me when asked):**
- **0.85, not 0.80.** 0.80 just reaches the plan's 70% precision (0.74). 0.85 gives 0.87 precision and 0.88 recall, halves the owners who get a wrong alert (15 to 8), and holds 0.82 in the worst case.

**Decided (small):**
- **Count every pair above the cut-off as an alert,** not only each owner's top suggestion: the server alerts as found items arrive.
- **Choose on dev, not test** as the plan said: the test split stays untouched for the final table.

**Broke / stuck:**
- **My first range of cut-offs started at 0.80,** which already passed 70%, so the "lowest that passes" was the edge of the range. I widened it down to 0.70 to see where it really crosses (between 0.75 and 0.80).

**Verified:**
- 39 ML tests pass.
- 145 backend tests pass.

**Learned:**
- **Precision and recall trade off smoothly here;** the target picks a point on the curve, and judgement picks the margin. A number that just clears a target on a small synthetic set has no margin for real data.
- **A cross-language test** (Python reading the Kotlin app's YAML) is cheap, and stops two copies of tuned numbers drifting apart.

**Next:**
- Commit this slice when asked.
- Step 7: two tiers. Strong matches (≥ 0.85) send a push alert through the outbox, with a cap per lost report per day; possible matches stay in the app.

---

## 2026-12-05 · Phase 4: match suggestions in the app

**Did:**
- New branch `phase-4/match-suggestions` from `main` (`a871d43`). Recorded [0028](decisions/0028-match-suggestions.md).
- **Backend:** `GET /api/items/{id}/matches` lists the top 5 (up to 20) open items of the other type, for the item's poster and staff only.
  - With a vector, it ranks by the hybrid score: the same formula as `ml/eval/hybrid.py`, with the weights under `app.matching`.
  - Without one, it falls back to the full-text baseline and answers `method: TEXT`.
- **Android:** a "Possible matches" section on your own open item.
  - Tapping a card opens that item.
  - A note says when the list is matched by words only.
  - Loading errors stay in the section, with a retry.
- **Tests:**
  - 7 backend tests, with vectors written by hand:
    - ranking, and everything left out;
    - place and time deciding when the text ties;
    - matching from a found item;
    - the text fallback;
    - the limit;
    - access;
    - a closed item.
  - 4 Android view model tests.
  - The API-docs test now lists the new endpoint.

**Decided (small):**
- In hybrid mode, candidates without a vector are left out for their first few seconds, so one list never mixes two score scales.
- The score is sent to the app but not shown.
- Staff can call the endpoint, but the app shows the section only on your own item.

**Broke / stuck:**
- **The API-docs test failed,** as designed: it lists every endpoint, so a new one has to be added on purpose.
- **I started the Android build before writing the fake repository's new method.** It finished in time, but only by luck.

**Verified:**
- 145 backend and 79 Android tests pass.
- The API container was rebuilt with the new endpoint.
- Not yet tried on the phone.

**Learned:**
- **A fallback should announce itself.** The API says which method ran, so the app can be honest that a list is rougher.
- **Writing vectors by hand in tests** makes the expected order computable on paper (1.05 + 0.192 > 1.0 + 0.192 > 1.1 + 0.087), so a wrong weight fails loudly.

**Next:**
- A phone test: post a lost item from one account and a similar found item from another, then open the lost item.
- Step 6: choose the alert cut-off from precision and recall on the test set.

---

## 2026-12-05 · Phase 4: the hybrid score

**Did:**
- New branch `phase-4/hybrid-score` from `main` (`dcb1ab0`). Recorded [0027](decisions/0027-hybrid-score.md).
- `ml/eval/hybrid.py`: MiniLM cosine similarity plus bonuses for the same category, the same place or building, and a short time gap.
  - The same formula is written twice: in numpy for tuning, and as one pgvector SQL query for the harness and, later, the backend.
  - Single-signal variants (`hybrid_category_only`, `_place_only`, `_time_only`) show what each signal adds.
- `ml/eval/tune.py`:
  - a grid of 192 weight combinations on dev;
  - a 2-fold overfitting check;
  - a worst case with every decoy moved next to its look-alike.
- 5 new tests:
  - the formula;
  - the time filter;
  - the tuner's tie-break;
  - the worst case moving every decoy;
  - SQL and numpy agreeing exactly on dev.

**Decided (small):**
- Category bonus 0: it added nothing on top of the text.
- When combinations tie, keep the smallest weights.
- Don't edit the labelled set to make it harder. Measure a worst case in code instead, so earlier scores stay comparable.

**Broke / stuck:**
- **The gain looked too good** (MRR 0.923 to 0.993). Printing the place and time of each miss showed why: I drafted the decoys a day or more away from their look-alikes, so time separates them almost perfectly. The worst case still gives 0.971 against 0.920 for text alone, so the gain is partly real. How much is a question for real data.
- **The edit-script newline mistake happened a third time,** in `tune.py`. From now on, every string containing `\n` goes in with the Edit tool.
- **One of my tests assumed the wrong tie-break order** (F1 sorts before F2).

**Verified:**
- 36 ML tests pass.
- Dev split:

| Method | R@1 | MRR |
| :--- | :--- | :--- |
| emb_minilm | 0.87 | 0.923 |
| + category only | 0.87 | 0.923 |
| + place only | 0.91 | 0.953 |
| + time only | 0.93 | 0.961 |
| **hybrid (place + time)** | **0.99** | **0.993** |

- 2-fold held-out MRR: 0.985 and 0.971; text alone scored 0.931 and 0.914 on the same halves.
- Worst case: 0.971 against 0.920.

**Learned:**
- **When a score jumps, look at what separates the hits from the misses before believing it.** Here it was how I drafted the decoys, not campus behaviour.
- **An ablation (one signal at a time) shows what earns its place.** Category, which the plan assumed would help, added nothing.
- **Tuning many weights on 68 queries is easy to overdo.** A 2-fold check costs one loop and shows whether the gain holds on unseen pairs.

**Next:**
- Commit this slice when asked.
- Step 5: run this query in the backend, and show the top suggestions in the app.

---

## 2026-12-05 · Phase 4: storing embeddings in the app

**Did:**
- New branch `phase-4/embedding-pipeline` from `main` (`bb10760`). Recorded [0026](decisions/0026-embedding-pipeline.md).
- **ML service:**
  - `POST /embed` returns one vector per text, tagged with the model;
  - the model loads at start-up;
  - the Docker image downloads the model at build time;
  - fastembed moved into `requirements.txt`;
  - 8 new tests with the real model.
- **Backend:**
  - V11 adds `item_embeddings (item_id, model_name, embedding vector(384))`;
  - `EmbeddingJob` runs every 5 seconds and embeds open items that have no vector yet, 32 at a time;
  - `HttpEmbeddingClient` calls the service;
  - settings under `app.embeddings`; an empty `ML_BASE_URL` turns embeddings off.
- **Backend tests:** API tests use a fake ML service. 8 new tests cover:
  - one vector per item, made from the right text;
  - posting while the service is down, then catching up;
  - refusing another model or vector size;
  - batches of 32, and skipping closed and expired items;
  - deleting an item deletes its vector;
  - turned off means nothing is sent;
  - the HTTP request and how the answer is read.
- README: the `/embed` endpoint and how embeddings behave.

**Decided (small):**
- A job, not a call inside the post request, so a down service can never slow or fail a post.
- No queue table: "open item without a vector" already is the queue, and embedding twice is harmless.
- The model is baked into the image, so the service starts without the internet.

**Broke / stuck:**
- **Every request reached the ML service with an empty body,** but only when running the real stack; all unit tests passed. Java's HttpClient tries HTTP/2 first. Over plain `http` that sends an `Upgrade: h2c` request, and uvicorn drops the body of such a request. Pinning the client to HTTP/1.1 fixed it. The fake server in the unit test never made a real connection, so it couldn't catch this.
- `./gradlew` from Git Bash fails on this laptop ("JAVA_HOME is set to an invalid directory"); run it from PowerShell.
- **Two test mistakes:**
  - a helper named `post` hid MockMvc's `post` request builder;
  - setting only `expires_at` in the past broke the rule that an item must expire after it was created.

**Verified:**
- 138 backend tests and 31 ML tests pass.
- **Running stack:**
  - V11 applied;
  - the 3 open items in the dev database got vectors right after start-up;
  - with the ML service stopped, an item was saved with one warning in the log, then embedded 10 seconds after the service came back;
  - the test item was deleted afterwards.
- **ML container:** about 220 MiB of RAM, and about 96 ms for a batch of 32. The image has 92 MB of model and 276 MB of libraries.

**Learned:**
- **A fake server tests what you send, not whether two real programs agree on how to send it.** Run the real services together at least once.
- **Make the outage path and the normal path the same code.** "No vector yet" covers both new items and items posted during an outage, so there's no retry logic to get wrong.
- **Tag stored vectors with their model,** and refuse a mismatch: vectors from two models live in different spaces.

**Next:**
- Commit this slice when asked.
- Step 4: the hybrid score, combining text similarity, category, place and time, and scored against `emb_minilm` with the same harness.

---

## 2026-12-05 · Phase 4: choosing the embedding model

**Did:**
- New branch `phase-4/embeddings` from `main` (`a81158a`). Recorded [0025](decisions/0025-embedding-model.md).
- `ml/eval/embed.py`: embedding methods for the harness.
  - Found items are embedded in set-up and stored in a pgvector temp table.
  - Each lost report is embedded, then found items are ranked by cosine distance, with the same 3-hour time filter as the full-text baseline.
- Four small models scored through fastembed: all-MiniLM-L6-v2, bge-small-en-v1.5, paraphrase-multilingual-MiniLM-L12-v2 and jina-embeddings-v2-small-en.
- 2 new tests:
  - pgvector ranking with hand-made vectors;
  - a real model ranking "Phone" first for "Lost my iPhone".
- The eval-database check moved into a shared test helper, `tests/eval_db.py`.
- CI caches the downloaded model. `ml/.cache/` is git-ignored.
- fastembed 0.9.1 and pgvector 0.5.1 pinned in `requirements-dev.txt`.

**Decided (product, by me when asked):**
- fastembed (ONNX Runtime) instead of sentence-transformers (PyTorch), for a smaller image, less RAM and faster CI. plan.md's stack table now says so.

**Decided (small):**
- Embed `"{title}. {description}"`.
- Time the query's embedding along with the search, because the owner waits for both.
- Exact search with no vector index: hundreds of items don't need one, and an approximate index can miss.

**Broke / stuck:**
- Nothing broke. The Hugging Face download warns that Windows can't make symlinks without Developer Mode; it copies the files instead, which is harmless.

**Verified:**
- 23 ML tests pass with the eval database running.
- Dev split:

| Method | R@1 | R@5 | R@10 | MRR | ms/query |
| :--- | :--- | :--- | :--- | :--- | :--- |
| fts_english_time | 0.82 | 0.97 | 1.00 | 0.888 | 1.5 |
| emb_minilm (chosen) | 0.87 | 1.00 | 1.00 | 0.923 | 7 |
| emb_bge_small | 0.88 | 1.00 | 1.00 | 0.936 | 70 |
| emb_multilingual_minilm | 0.87 | 1.00 | 1.00 | 0.925 | 72 |
| emb_jina_small | 0.91 | 0.99 | 1.00 | 0.949 | 40 |

**Learned:**
- **Embeddings fixed what full text couldn't.** "iPhone" against "Phone" went from rank 9 to rank 1.
- **The four models are tied within noise.** When quality ties, choose on speed and size: MiniLM is 5 to 10 times faster here.
- **The quantized models were slower, not faster,** on this CPU. Quantized means smaller, not necessarily quicker.
- **What's left is look-alikes.** 7 of MiniLM's 9 misses lost to a designed distractor ("Black wallet" against another black wallet). Text can't separate them; time, place and category can. That's step 4.

**Next:**
- Commit this slice when asked.
- Finish step 3 in the app: a `/embed` endpoint in the ML service, a V11 migration for `item_embeddings`, and the backend storing a vector when an item is posted (and still working when the service is down).

---

## 2026-12-05 · Phase 4: full-text baseline

**Did:**
- New branch `phase-4/fts-baseline` from `main` (`e77d4e8`). Recorded [0024](decisions/0024-full-text-baseline.md).
- `ml/eval/fts.py`: four full-text methods that run real SQL in PostgreSQL 18.
  - The found items go into a temp table with a weighted `tsvector` (title A, description B) and a GIN index.
  - Each lost report becomes an OR query ranked by `ts_rank_cd`.
- `docker-compose.yml`: an `eval-db` service (profile `eval`, port 5435, data in tmpfs).
- CI: the ml job now has the same database as a service container.
- `psycopg[binary]` 3.3.9 pinned in `requirements-dev.txt`.
- The harness:
  - methods are now context managers, set up once (not timed) and then asked one lost report at a time (timed);
  - `--misses` lists each lost report whose match wasn't first, and what came first instead;
  - the list of methods moved to `run.py`.
- 7 new tests:
  - 6 for full-text search: stemming, OR, title weight, filters, place tie-break, and beating the rules on dev. They skip locally without the database and fail in CI.
  - 1 for the misses report.

**Decided (small):**
- Port 5435, because 5434 is taken by another project on this laptop.
- The eval password is `eval`, kept in the compose file, because the database holds only the synthetic set.

**Broke / stuck:**
- **psycopg refused two statements in one `execute`** ("cannot insert multiple commands into a prepared statement"). I split building the vectors and creating the index into separate calls.
- **A circular import.** `methods.py` built the method list by importing `fts.py`, which imports `methods.py`. The list moved to `run.py`.
- **A Python edit script turned `"\n"` into a real newline again**, the same mistake as last session. Strings with escapes now get the Edit tool.

**Verified:**
- 21 ML tests pass with the eval database running.
- Dev split:

| Method | R@1 | R@3 | R@5 | R@10 | MRR | ms/query |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| random | 0.03 | 0.04 | 0.06 | 0.07 | 0.062 | 0.03 |
| category_time | 0.50 | 0.88 | 0.93 | 0.93 | 0.690 | 0.01 |
| fts_simple | 0.63 | 0.87 | 0.90 | 0.99 | 0.757 | 3.29 |
| fts_english | 0.76 | 0.93 | 0.96 | 1.00 | 0.849 | 1.54 |
| fts_english_filtered (plan) | 0.81 | 0.90 | 0.93 | 0.93 | 0.855 | 1.05 |
| fts_english_time (chosen) | 0.82 | 0.94 | 0.97 | 1.00 | 0.888 | 1.27 |

**Learned:**
- **AND is the wrong default for matching two people's descriptions.** They share some words, never all of them.
- **Stemming was worth 9 points of MRR** on this set.
- **A hard filter costs exactly the pairs it excludes.** Reading the misses showed the category filter throwing away 5 dev pairs that text search alone had found. A rule I wrote into the plan turned out worse than leaving it out, and only the numbers showed it.
- **What text search can't do** is clear from the misses: "iPhone" against "Phone", and the look-alike distractors. That's the case for embeddings.

**Next:**
- Commit this slice when asked.
- Step 3: embeddings in pgvector, scored with the same harness against `fts_english_time`.

---

## 2026-12-05 · Phase 4: matching test set

**Did:**
- New branch `phase-4/test-set` from `main` (`a940371`). Recorded [0023](decisions/0023-matching-test-set.md).
- `ml/eval/`, the evaluation harness:
  - `dataset.py` loads and validates the set;
  - `metrics.py` computes recall@k and MRR;
  - `methods.py` holds two reference methods, `random` and `category_time`;
  - `run.py` prints a results table, and scores the test split only with `--final`;
  - `check.py` validates the set and prints its counts.
- `ml/eval/data/matching-set.yaml`:
  - 102 drafted pairs (68 dev, 34 test), 12 distractors and 12 never-found reports;
  - all marked synthetic;
  - written in a student mix: short posts, typos, some Tanglish.
- `ml/eval/data/places.yaml`: a draft list of 20 campus places.
- PyYAML 6.0.4 pinned in `requirements-dev.txt`. The service image doesn't include `eval/`.

**Decided (product, by me when asked):**
- Claude drafts the pairs and I edit them and add real ones.
- A realistic language mix.
- A generic places list until the Phase 1 walk.

**Decided (small):**
- One YAML entry per physical object, so a match can't point at the wrong item by a typo.
- Score by ranking the true match among every found item, the way the owner sees the feed.
- The split is a fixed field; `--final` guards the test split.
- Unmarked entries count as synthetic.

**Broke / stuck:**
- **Time leaked the answer.** With the drafts spread over 18 days, the rules alone (same category, closest in time) put the true match first 87% of the time; almost nothing else was posted near each item. I folded the dates into one week, keeping each pair's own gap, and the rules fell to R@1 0.50. The lesson: how busy the feed is changes every score, and the real number is a Phase 1 question.
- **A Python script I used to edit the loader** wrote a real newline into a string. Caught on the first run.

**Verified:**
- `python -m eval.check` passes.
- 14 ML tests pass (13 new): metrics; every validation rule; the real set's size and split; an always-right method scoring 1.0; reference methods repeatable; the `--final` guard.
- Dev split, first scores:

| Method | R@1 | R@5 | R@10 | MRR |
| :--- | :--- | :--- | :--- | :--- |
| random | 0.03 | 0.06 | 0.07 | 0.062 |
| category_time | 0.50 | 0.93 | 0.93 | 0.690 |

**Learned:**
- A baseline that's too good usually means the test set leaks the answer, not that the baseline is clever.
- A hard filter has a ceiling. In 9 pairs the owner and the finder picked different categories, so the category filter can never find them (R@10 stops at 0.93).

**Next:**
- Edit the drafts: fix anything unrealistic, and add real pairs (marked `synthetic: false`) when I have them.
- Baseline: PostgreSQL full-text search with the category, place and time filters, scored with the same harness.

---

## 2026-12-05 · Phase 3 review

**Did:**
- Merged the moderation slice (`a940371`); CI was green on the PR page (GitHub's anonymous API limit blocked my own check). Every Phase 3 checklist item is now merged.
- Wrote [the Phase 3 review](phase-reviews/phase-3.md) from this log and records 0018–0022.

**Decided:**
- Phase 3 counts as done. The phone tests for grouped alerts and moderation are follow-ups, not blockers.

**Learned:**
- In this phase, things went wrong in the test setup (one phone, a flaky cable), not in the code. The next phase should start with a second device or wireless debugging.

**Next:**
- Fill in "What I learned" in the review and in records 0018–0022.
- Phone tests: a real claim push, grouped alerts, a post hidden at 3 reports, blocks.
- Phase 4 preparation: start the labelled set of lost/found pairs.

---

## 2026-12-05 · Phase 3: rate limits, abuse reports and the staff screen

**Did:**
- Merged grouped alerts (`5212ba2`) after all three CI jobs passed. New branch `phase-3/moderation`. Recorded [0022](decisions/0022-abuse-controls.md).
- **Backend, `V10__moderation.sql`:**
  - `items.hidden_at`;
  - an `item_reports` table (one per person per item);
  - `users.blocked_until`, `blocked_reason` and `claims_reset_at`;
  - a `moderation_log` table;
  - the `ITEMS_HIDDEN` notification type.
- **Reports:** `POST /api/items/{id}/reports`. The third report from different people hides the item and notifies staff (grouped).
- **Staff endpoints:** `/api/admin/reports`, `/api/admin/items/{id}/restore`, `/api/admin/users` (flagged users, or one by email), and `block`/`unblock`. Unblocking also lifts the automatic claim pause. Staff deleting someone's post is now logged.
- **Blocks:** posting, claiming, uploading and reporting call `requireNotBlocked()`. `/api/me` returns the block, so the app can explain it.
- **Rate limits:** a hand-written token bucket per user and per kind (reads 300/min, writes 30/min, uploads 20/hour), applied by an MVC interceptor. Over the limit: `429` with `Retry-After`.
- **App:**
  - "Report this post" on the item page;
  - a hidden-post notice, and Restore for staff;
  - a blocked banner in the feed;
  - a shield icon for staff that opens the new staff screen (Reports and Users tabs: restore, remove, block, unblock, search by email).

**Decided (product rules):**
- Hide a post at 3 reports from different people, until staff restore or remove it.
- Staff and admins can block; nobody can block staff.
- A blocked user can still browse and follow their claims.

**Decided (small):**
- Reporters are never shown to staff or posters.
- One report per person per item, ever, so the same three can't hide a post again after it's restored.
- Rate limits per user, not per IP (campus Wi-Fi shares addresses). Turned off in the shared test app, and tested directly with a clock the test moves.
- No Bucket4j: about 60 lines of my own, so I can explain the algorithm.

**Broke / stuck:**
- **A circular bean:** `WebConfig` defined the `Clock` and now needed the rate limiter, which needs the `Clock`. I moved the clock into its own `ClockConfig`.
- **Retry-After was off by one:** a rate-limit test got 3601 seconds instead of 3600, because `1 / (1/3600000)` isn't exact in floating point. Fixed by subtracting a tiny margin before rounding up.
- **Jackson 3's `JsonNode.map`** isn't Kotlin's `Iterable.map` (the same trap as last session). The tests now turn arrays into lists by index first.
- **The multipart request builder** isn't a `MockHttpServletRequestBuilder` in Spring 7, so the sign-in helper didn't apply to it.

**Verified:**
- **Backend:** 130 tests pass, 19 of them new:
  - 12 in `ModerationApiTests`: hiding at 3, concurrent reports hide once, the queue order without reporter identity, restore and re-report, the removal log, what a block stops, unblock lifting the claim pause, block rules and the flagged-user list;
  - 7 in `RateLimitTest`: burst then wait, refill, capacity cap, separate buckets, request kinds, Retry-After, switched off.
- **Android:** 75 unit tests pass, 13 of them new (`AdminViewModelTest`, report and restore in `DetailViewModelTest`, profile in `FeedViewModelTest`). The debug app builds.
- Phone test skipped for now (my choice): it needs three accounts to report one post. The tests cover the rules; the screens are untested on a device.

**Learned:**
- A token bucket is two numbers per user (tokens and the time last updated), refilled lazily when a request arrives; no timer is needed.
- Spring runs interceptor exceptions through the same `@ExceptionHandler`s as controller exceptions, so a 429 from the interceptor gets the same problem-details body.
- Rate limits don't really stop scraping by a signed-in user. Having nothing personal to scrape does.

**Next:**
- Phone test: report a post from three accounts (or two plus Swagger), check it disappears, then restore it from the staff screen; block and unblock an account.
- Phase 3 review (`docs/phase-reviews/phase-3.md`).
- Fix USB, or use wireless debugging, for phone tests.

---

## 2026-12-05 · Phase 3: grouped claim alerts

**Did:**
- Merged the notification list (`dc8b143`) after all three CI jobs passed. New branch `phase-3/grouped-alerts`. Recorded [0021](decisions/0021-grouped-claim-alerts.md).
- `V9__notification_groups.sql`: `group_key` and `group_count` on `notifications`, and a partial unique index allowing one unread notification per user per group.
- `NotificationOutbox.enqueueGrouped`:
  - with no unread notification for the item, it inserts one, which is pushed;
  - with one, it adds to the count and rewrites the text ("3 people say … is theirs"), without a new push;
  - once it's read, the next claim starts a new one.
- New claims use it, grouped by item and per decider. The app needed no change.

**Decided:**
- Group by "unread", not by a time window: a push means "come and look", and another one before you've looked adds nothing.
- Each staff member has their own group.
- Decisions to the claimant stay ungrouped.

**Broke / stuck:**
- My test helper read the notification IDs from the API's JSON and got nulls (how Jackson 3's `JsonNode` iterates with Kotlin's `map`). It now reads them from the database and marks them read through the API. Worth checking properly before using `JsonNode` lists elsewhere.

**Verified:**
- 111 backend tests pass (6 new in `GroupedAlertTests`):
  - three claims before the push goes out: one push saying "3 people";
  - a claim after the first push: no second push, and the text updates;
  - after reading, the next claim pushes again;
  - separate items get separate pushes;
  - each staff member is grouped on their own;
  - four claims at the same moment make one notification with a count of 4.
- No Android change: the list shows the server's text.
- V9 applied to the dev database; the API restarted with push on.
- Phone test skipped. Seeing grouping needs the finder signed in on the phone while two other accounts claim through Swagger UI, and the phone kept dropping off USB. The tests above cover the behaviour.

**Learned:**
- `INSERT … ON CONFLICT` can target a partial unique index by repeating its `WHERE`. Under READ COMMITTED, "update, else insert" needs the conflict clause plus one retry, or two transactions can both decide to insert.

**Next:**
- Rate limits, abuse reporting and a minimal admin screen.
- Fix the flaky USB connection (cable or port) or switch to wireless debugging.

---

## 2026-12-05 · Phase 3: notification list

**Did:**
- Merged the claims slice (`66d34ac`) after all three CI jobs passed. New branch `phase-3/notifications`. Recorded [0020](decisions/0020-notification-list-and-dedup.md).
- `V8__notification_reads.sql`: `notifications.read_at`, an index of unread rows per user, and one on `created_at`.
- Server:
  - `GET /api/me/notifications` (newest 50, plus `unreadCount`);
  - `POST /api/me/notifications/read {ids}` (only your own, repeatable);
  - each push now carries `android.notification.tag` = the notification ID;
  - the nightly cleanup deletes notifications more than 30 days old.
- App:
  - a bell with an unread badge in the feed, refreshed whenever the app comes to the front and when a push arrives while it's open, and cleared at sign-out;
  - a Notifications screen that marks what it shows as read, and opens the item when a row is tapped;
  - foreground notifications use the same tag.

**Decided:**
- The outbox rows are the inbox: one table, so "sent" and "listed" can't disagree.
- De-duplicate with the Android notification tag. It works even when Android shows the push itself and our code doesn't run, which de-duplication in app code alone can't.
- Fetch on resume, not just at cold start.

**Broke / stuck:**
- Nothing.

**Verified:**
- 105 backend tests pass (6 new). They cover:
  - only your own notifications are listed, newest first, with the count;
  - mark read is repeatable and can't touch others' notifications;
  - bad limits and ID lists are refused;
  - 30-day retention;
  - the tag in the FCM request and from the outbox.
- 62 Android unit tests pass (6 new): marking shown notifications read, no duplicates, nothing to mark, a failed mark staying quiet, offline then retry, and the badge clearing.
- `assembleDebug` builds; V8 applied to the dev database.
- On the phone (A009P): this morning's two claim notifications, never pushed (`NO_DEVICE`), showed up in the list.
  - A saw "New claim" (marked read at 07:46:24); B saw "Claim approved" (marked read at 07:47:06).
  - The badge cleared after opening the list.
  - This closes the gap the claims phone test found.
- Not yet seen: a real duplicate push being replaced by its tag. It's covered by tests of the request shape; FCM rarely delivers twice on demand.

**Learned:**
- When the OS displays something on your behalf, de-duplication has to be in the message itself (the tag), not in your code.

**Next:**
- Grouped claim alerts for finders.

---

## 2026-12-05 · Phase 3: claims and the notification outbox

**Did:**
- Branch `phase-3/claims` from `main` (`2a69b0d`). Recorded [0018](decisions/0018-claim-state-machine.md) (claims) and [0019](decisions/0019-notification-outbox.md) (outbox).
- `V7__claims_and_notifications.sql`:
  - `items.claim_question`;
  - a `claims` table, with partial unique indexes allowing one active claim per user per item and one approved claim per item;
  - a `notifications` outbox table.
- Server:
  - `POST /api/items/{id}/claims`; `GET /api/items/{id}/claims` returns `canDecide` and the claims this user may see; `GET /api/me/claims`; `POST /api/claims/{id}/approve | reject | withdraw`.
  - `ClaimRules.canDecide` is the one place that says who decides.
  - Claim limits from 0006 return 429.
  - Approving a claim sets the item to `CLAIMED` and closes the other claims.
  - Emails are shared only after approval, and only between the two sides.
  - `NotificationOutbox.enqueue` (must run inside a transaction) and `NotificationOutboxJob` (every 10 s, with a lease, `SKIP LOCKED` and exponential backoff).
  - Renamed `app.cleanup.enabled` to `app.jobs.enabled`, since it switches on every scheduled job.
- App:
  - The report form has an optional "Question for the owner" for found items.
  - The item page has a claim section: "This is mine" with an answer dialog; your claim's status, with Withdraw; and, for whoever decides, the answers with Approve and Reject.
  - A new "My claims" screen, opened from the feed's top bar.

**Decided:**
- **Desk staff decide claims on items at the desk** (the owner's answer to the question left open in 0016). This is worked out at decision time, so handing an item in moves the decision to staff.
- The server tells the app `canDecide` instead of the app copying the rule, so changing the rule touches one function.
- No stored "right answer": a person judges the free-text answer.
- A claim closed because someone else won isn't counted as a rejection.
- Repeating an action that already happened returns 200, so retries are safe.

**Broke / stuck:**
- Test names with `:` (JVM) and `;` (Android DEX) don't compile. Renamed them.
- Docker Desktop 4.49 quits at start with "An unexpected error occurred". Its log says it can't remove a stale socket file, `%LOCALAPPDATA%\Docker\run\dockerInference`, left from the last run, and `del` and `fsutil` couldn't remove it either. I cleared it by hand, and Docker started. Lesson: when Testcontainers can't connect, read Docker's own log in `%LOCALAPPDATA%\Docker\log\host`.
- `OpenApiTests` pins the exact list of endpoints, so it failed until the five claim paths were added. That's on purpose: a new endpoint should be a deliberate change.

**Verified:**
- 99 backend tests pass; 27 are new: 19 in `ClaimApiTests` and 8 in `NotificationOutboxTests`. They cover:
  - who sees which answers, and the desk rule;
  - the decision moving to staff when the item is handed in;
  - every limit;
  - two simultaneous approvals: exactly one 200 and one 409;
  - the unique index refusing a second approval;
  - a crash after the lease losing nothing;
  - FCM being down;
  - retries, giving up, gone devices, and notifications off;
  - `enqueue` refusing to run outside a transaction.
- Docker: V7 applied to the dev database; the API started with push on.
- 56 Android unit tests pass (14 new): claiming, withdrawing and claiming again, no re-claim after rejection, decider approve and reject, server-driven `canDecide`, errors, "My claims" reload, and the report form's question.
- `assembleDebug` builds.
- On the phone (A009P), with two accounts on one phone, switching by signing out and in:
  - B claimed A's found item ("Book") by answering A's question.
  - A saw the answer, with Approve and Reject; the question on the claim matched the one A set.
  - A approved. In the database: claim `APPROVED`, decided by the finder; item `CLAIMED`.
  - Both notifications (`CLAIM_RECEIVED`, `CLAIM_APPROVED`) were written and handled by the job within about 7 seconds. Both ended `NO_DEVICE`, which is correct: on one phone the recipient was always signed out at that moment, and sign-out removes the device (0017). They wait in the table for the in-app list (next slice).
- Broke on the phone: "Can't reach the server". The `adb reverse` forward had silently dropped (the USB connection reset); re-adding it fixed it.
- Not yet: a real push for a claim. That needs the recipient signed in while the other account acts, e.g. a claim made through Swagger UI.

**Learned:**
- An outbox turns "notify" into data that commits with the event. The job then only has to be at least once, and the app de-duplicates.
- Lease, then send, then record: never hold a database lock across a network call.
- Lock rows in one fixed order (user, item, claim) everywhere, and deadlocks can't form.

**Next:**
- Two-account phone test.
- Next slice: in-app notification list with de-duplication by ID, and grouped claim alerts.

---

## 2026-12-04 · Phase 2: push notifications (FCM)

**Did:**
- Merged the staff role (CI passed first time).
- Branch `phase-2/fcm`. Recorded [0017](decisions/0017-push-notifications-fcm.md).
- Server:
  - `V6__devices.sql` holds each user's app installs, with one account per install.
  - `PUT` and `DELETE /api/me/devices`, plus `POST /api/me/devices/test`, which sends only to your own devices.
  - The sender calls FCM's HTTP v1 API directly, getting OAuth tokens from Google's auth library. It deletes a device only on `UNREGISTERED` or `SENDER_ID_MISMATCH`.
  - Without the key, notifications are off. A key for the wrong project is refused.
- `secrets/` folder: git-ignored except its README, and mounted read-only into the API container.
- App:
  - `PushService` receives notifications and FCM's registration callback.
  - It has an "Updates" channel and a status-bar icon, and asks for notification permission after sign-in on Android 13+.
  - At sign-in and each app start it registers with FCM and sends the installation ID to the server.
  - At sign-out it removes the device from the server, unregisters, and deletes the installation ID. Each step is limited to 3 seconds.

**Decided:**
- Firebase Installation IDs instead of registration tokens: the token API was deprecated in 2026 (see Broke).
- No Firebase Admin SDK: one HTTP POST per device, with a small auth library.
- Delete the installation ID at sign-out, not only unregister. Otherwise auto-init re-registers the same ID, and a server that missed the sign-out could still reach the next user's phone.

**Broke / stuck:**
- I first wrote the app with `getToken()` and `onNewToken()`. The build warned they were deprecated in firebase-messaging 26.
  - I inspected the library's classes and read Firebase's docs and release notes.
  - Replacement: `register()`, `unregister()` and `onRegistered(fid)`, plus a manifest flag. The server now sends with `message.fid`; `token` is deprecated.
  - Redid both sides before committing anything.
- A missing test folder meant one test file was never written. Spotted because the test count didn't go up.
- The PR's **ML** CI job failed, though this PR doesn't touch `ml/`.
  - Cause: `opentelemetry-api 1.46.0` was released at 17:20 UTC, and CI ran at 17:31. FastAPI 0.165 requires it only as `>=1.44`, so CI got the new version, which breaks FastAPI's telemetry ("get_logger() takes 1 positional argument").
  - My laptop still had 1.45.3, so it passed here.
  - Reproduced in a throwaway virtual environment and pinned `opentelemetry-api==1.45.3` in `ml/requirements.txt`, with a note to remove the pin later.
  - Lesson: pinning direct dependencies isn't enough; transitive ones can change under you. A full lock file would prevent this.

**Verified:**
- 72 backend tests pass (18 new).
  - Device rules: a shared phone moves to the new account; only the owner can remove a device; at most 10 devices per user; bad IDs rejected.
  - Sending: goes only to your own devices; gone installs are deleted, failed ones kept; 503 when notifications are off.
  - FCM over HTTP: exact request shape, and how each error is read.
  - Key safety: no key means off; a wrong-project key is refused (tested with a throwaway generated RSA key).
- 42 Android unit tests pass (7 new): registration, the signed-in check on FCM's callback, and sign-out still resetting when the server is offline or never answers.
- Docker: V6 applied; the API starts and logs "Push notifications are off" without a key.
- With the real key:
  - The API logged "Push notifications are on for Firebase project 'lostnfound-a1528'".
  - The key file first arrived as `fcm-service-account.json.json`, because Windows hides extensions. Renamed it; git ignores it.
- On the phone (A009P), through Swagger UI with a token from `get-firebase-token.ps1`:
  - The app asked for notification permission and registered one device.
  - Background: "LostnFound test" arrived, shown by Android (tag `FCM-Notification`).
  - App open: it arrived again, shown by our `PushService`.
  - After sign-out the `devices` table was empty and nothing more arrived.
  - No server warnings, and no push failures logged by the app.
- Not seen yet: FCM's answer for an FID after sign-out. Sign-out removed the row first, so no send went to it.

**Learned:**
- Read the deprecation warnings: building on an API that's being retired means a forced migration later.
- Push "tokens" are addresses, not secrets, but they are personal data: keep them out of URLs and logs.
- Fail-safe defaults: delete data only on errors that clearly mean "gone".

**Next:**
- Phase 2 review. The Room cache is deferred to Phase 5.

---

## 2026-12-04 · Phase 2: staff role

**Did:**
- Merged the OpenAPI PR after CI passed on the second attempt (see Broke below).
- Branch `phase-2/staff-role`. Recorded [0016](decisions/0016-staff-role-and-desk-custody.md).
- `V5__role_changes.sql`: a `role_changes` table, and a trigger that records every change to `users.role` with who, why and when.
- `scripts/set-role.ps1`: grants or removes a role in one transaction; `-List` shows roles and recent changes.
- Server:
  - `AppUser.requireStaff()`.
  - Members get 403 for posting an item as `AT_DESK`.
  - New `PUT /api/items/{id}/custody` for staff. It locks the item row, accepts only open found items (400 for lost, 409 for closed), and is idempotent.
- App:
  - Report and detail screens ask `/api/me` for the role.
  - Staff get the custody choice (defaulting to at the desk), a "Mark as handed in at the desk" button with an undo, and delete and photo controls on any item.
  - Members see a short note instead of the custody choice.

**Decided:**
- Only staff can say an item is at the desk, because people walk there on the strength of that label.
- The trigger, not the script, writes the audit, so even manual SQL is recorded.
- The app doesn't cache the role, so a granted or removed role shows the next time a screen opens.

**Broke / stuck:**
- The OpenAPI PR's backend CI failed: Maven Central answered **429 Too Many Requests** to GitHub's runner while downloading the new springdoc library. The same commit built from a fresh clone here. Logs need a GitHub sign-in; once signed in, I read the log and re-ran the job, which passed.
- New Android tests failed with nothing posted. The test class created the view model as a field, before `MainDispatcherRule` installed the test main dispatcher, and the view model now starts loading the role as soon as it's created. Fixed by creating it lazily.
- `FOR UPDATE` on a query with a `LEFT JOIN` needs `FOR UPDATE OF i`. PostgreSQL won't lock the nullable side of an outer join.

**Verified:**
- 54 backend tests pass; 10 are new in `StaffApiTests`. They cover:
  - members can't post or mark items as at the desk;
  - staff and admins can;
  - removing the role blocks the next request made with the same token;
  - role changes are recorded, and same-role updates are skipped;
  - a manual SQL change is still recorded.
- Mutation check: with the staff check removed from item creation, "members can't post an item as at the desk" fails.
- 35 Android unit tests pass (6 new), and the debug build works.
- Docker: V5 applied. The script made my account STAFF, recorded a reason containing `;` and `'` exactly as typed, listed the change, and refused an email that has never signed in.
- On the phone (A009P):
  - As staff, both found items posted as at the desk by default.
  - Marking as handed in and the undo both worked.
  - After switching back to MEMBER with the script, the custody choice and the Security desk buttons were gone.
  - Both role changes were in `role_changes`.
  - No crashes or server errors.
- The `adb reverse` tunnel dropped once after installing the app ("Can't reach the server"); running it again fixed it.

**Learned:**
- Authorization belongs on the server, checked per request against current data. App buttons are for clarity only.
- `set_config(name, value, true)` lasts only until the transaction ends. A plain `SET` would stay on a pooled connection and leak into the next user's requests.
- psql's `:'var'` quotes values safely. Passing them as environment variables avoids PowerShell's quoting rules altogether.
- CI can fail for reasons outside the code: read the log before changing anything.

**Next:**
- Optional: record who changed an item's custody and when, if Phase 3 handovers need it.
- Remaining Phase 2: FCM (needs Cloud Messaging switched on and a service-account key) and the optional Room cache.

---

## 2026-12-04 · Phase 2: OpenAPI docs

**Did:**
- Branch `phase-2/openapi`.
- Recorded [0015](decisions/0015-api-docs-springdoc.md): docs generated from the code with springdoc-openapi 3.2.1, off unless `API_DOCS_ENABLED=true` (on in `docker-compose.yml` only).
- Tags and one-line summaries on every endpoint; the Firebase bearer token declared for every endpoint; `AppUser` hidden from the docs because it comes from the token.
- `scripts/get-firebase-token.ps1`: signs in with my own email and password through Firebase's REST API and copies a token to the clipboard for Swagger UI's Authorize button.
- Test cleanup: one `@ApiTest` annotation holds the settings shared by all API test classes, so they always share one running app and one database container.

**Verified:**
- 44 backend tests pass. New: the spec lists exactly our 7 endpoints, requires the bearer token, hides `AppUser`, documents `photos` and `deletesAt` but never the reporter; with default settings the docs aren't served.
- Docker: `/v3/api-docs` returns 200, `/swagger-ui.html` redirects to the UI, `/api/items` without a token is still 401. Opened Swagger UI in the browser.
- Not yet tried: the token script and calling an endpoint from Swagger UI with a real token.

**Broke / stuck:**
- The first `docker compose up -d --build api` didn't replace the running container, so the new setting wasn't there (docs returned 401). Checking the container's environment and age showed it was 19 minutes old; running the command again rebuilt and replaced it. Lesson: after a rebuild, check the container was actually recreated.

**Learned:**
- Code-first docs can't drift from the code, and a test on the list of paths catches undocumented changes.
- Spring caches one test app per unique set of settings; one different property starts a whole new app and database container.
- Kotlin annotation classes can carry Spring annotations ("meta-annotations"), which is how `@ApiTest` works.

**Next:**
- Try a request from Swagger UI with a real token.
- Staff role (needs a decision on how staff are appointed), then FCM.

---

## 2026-12-04 · Phase 2: expired-item cleanup

**Did:**
- Branch `phase-2/expiry-cleanup`.
- Recorded [0014](decisions/0014-data-retention-and-cleanup-job.md): items and photos are deleted 7 days after they expire.
- `ExpiredItemCleanup` runs nightly at 03:30 India time (`@Scheduled`). It deletes in batches of 100, each in its own transaction, picking rows with `FOR UPDATE SKIP LOCKED`, and deletes photo files after each batch commits.
- Migration V4: index on `items.expires_at`.
- API responses include `deletesAt`; the app shows owners "Deleted from the server" on the detail page.
- Tests switch scheduling off (`app.cleanup.enabled=false`) and call the job directly.

**Verified:**
- 39 backend tests pass. New: deletes only items past the 7-day grace period, with their photo files; works through a backlog in batches; skips a row another transaction has locked without waiting; `deletesAt` is 7 days after `expiresAt`.
- Removed `SKIP LOCKED` on purpose and re-ran: the locking test failed (the job waited, then deleted both rows). Restored it. So the test really checks the behaviour.
- Android: 29 unit tests pass. Docker: V4 applied, index present, API healthy.
- Not yet tried: the scheduled run itself (it fires at 03:30); the new "Deleted from the server" line on my phone.

**Decided:**
- Hard delete, not a `deleted_at` flag: the data should really be gone.
- Delete regardless of status for now; Phase 3 claims may need records kept longer, which will supersede 0014.

**Broke / stuck:**
- Nothing new. `JdbcClient.query(UUID::class.java).list()` returns platform-typed nullable elements, so Kotlin needed `filterNotNull()`.

**Learned:**
- `@Transactional` on a method called from the same class does nothing: the call doesn't go through Spring's proxy. `TransactionTemplate` makes the transaction explicit.
- `FOR UPDATE SKIP LOCKED` lets several workers share a queue of rows using only the database.
- A test proves something only if it fails when the code is broken; breaking the code on purpose ("mutation") checks that.

**Next:**
- Staff role, FCM, OpenAPI docs. A sweep for photo files with no database row.

---

## 2026-12-04 · Phase 2: photos

**Did:**
- Branch `phase-2/photos`.
- Recorded [0012](decisions/0012-photo-processing-and-privacy.md) (shrink on the phone, re-encode on the server) and [0013](decisions/0013-photo-storage-and-access.md) (local disk behind an interface, served only to signed-in users).
- Backend: migration V3 `item_photos`; `PhotoProcessor` (checks the image size from the header, decodes, writes new 1600 px and 320 px JPEGs); `LocalDiskPhotoStorage`; endpoints to upload (`POST /api/items/{id}/photos`), view (`GET /api/photos/{id}?size=thumb|large`) and delete (`DELETE /api/photos/{id}`). Items now list their photos, loaded for a whole page in one query. Deleting an item deletes its photo files after the transaction commits.
- Docker: a `photos` volume for the API.
- Android: photo picker (no storage permission), shrink and rotate upright on the phone, upload after posting, thumbnails in the feed and My items, photos on the detail page with add and remove for your own items. Coil loads images through our OkHttp client, so photo requests carry the sign-in token.

**Verified:**
- Backend: 35 tests pass. New: EXIF and location removed, sizes, PNG to JPEG, non-images and a 900-megapixel "bomb" rejected, path escape refused, three-photo limit with slot reuse, permissions, files deleted with their item.
- Android: 29 unit tests pass, including upload limits, partial failure and removal.
- Docker: migration V3 applied; photo folder writable by the app user.
- On my phone: picked a photo, posted, saw the thumbnail in the feed and the photo upright on the detail page. The stored files (59 KB large, 12 KB thumbnail) have only a basic JPEG header: no EXIF, no GPS. Database rows and files matched, with no leftover files.

**Decided:**
- If a photo fails after the item is posted, the item stays and the app says how many failed; photos can be added from the item's page. Undoing the post would lose what the user typed.
- The three-photo limit is enforced by a unique `(item_id, position)` constraint, not only by code, so simultaneous uploads can't exceed it.
- The form warns: "Don't show ID numbers, names or faces." Re-encoding removes metadata, not what's in the picture.

**Broke / stuck:**
- In Spring 7 the multipart test request builder isn't a subclass of the normal one, so the sign-in test helper had to be generic over both.
- Java's JPEG decoder accepts a file cut off part-way and fills the rest with grey. Harmless here (only pixels are kept), so the test now checks a file cut off inside its header instead.
- `Modifier.weight` lives in Row's scope; importing it directly fails.

**Learned:**
- Re-encoding from pixels removes every kind of metadata at once; deleting tags one by one can miss some.
- Read an image's size from its header before decoding: a 100-byte file can claim to be 900 megapixels.
- Deciding the file type from its content (magic bytes), not its name or the Content-Type header.
- `TransactionSynchronization.afterCommit` runs code only once the database change is final.
- `BitmapFactory`'s `inSampleSize` decodes a big photo at 1/2, 1/4… scale, saving most of the memory.

**Next:**
- Expired-item cleanup job (must delete photo files too), staff role, FCM, OpenAPI docs.

---

## 2026-12-04 · Phase 2: first run on a real phone

**Did:**
- Ran the app on my own phone over USB debugging, with `adb reverse tcp:8080 tcp:8080` and the backend in Docker.
- Checked by hand: sign up with a campus email, verify, see the feed, report a lost and a found item, see them in My items, delete one, and the app refusing a gmail address.

**Verified:**
- All of the above worked. The API log showed no errors, and the server created my user on the first call. So a real Firebase token passed the server's checks: signature, project, verified email and campus domain.

**Broke / stuck:**
- My mistakes in setup, not bugs: Docker Desktop wasn't running, `adb` wasn't on PATH (it lives in the SDK's `platform-tools` folder), and no phone was connected yet.

**Learned:**
- `adb reverse` works over USB and over wireless debugging; on campus Wi-Fi, the phone's hotspot avoids blocked device-to-device traffic.
- The API doesn't log each request, so the database was the quickest way to confirm what the phone did.

**Next:**
- Phase 2 "done when" needs two phones posting and browsing each other's items; try with a friend's phone.
- Photo upload with EXIF stripping.

---

## 2026-12-03 · Phase 2: "My items" screen

**Did:**
- Backend: `GET /api/me/items` returns everything the signed-in user reported, in any status and including expired items, newest first, with the same keyset paging as the feed. Two new API tests (18 backend tests in total).
- Android: "My items" screen, opened from the person icon on the feed. Expired and closed items are labelled, also on the detail page.
- Moved paging, refresh and error handling out of the feed into a shared `PagedItemsViewModel` and `PagedItemList` composable, used by both lists. 23 Android unit tests pass, including the unchanged feed tests.

**Decided:**
- A separate endpoint, not a `mine=true` flag on the feed: the feed shows only open, unexpired items, while this shows all of yours. Two flags mixing in one query would be easy to get wrong.
- No new database index. The `reporter_id` index already exists and one person has only a few dozen items, so sorting them is cheap. Add a `(reporter_id, created_at, id)` index only if a query plan shows a problem.
- Expired items stay visible to their owner until the cleanup job deletes them, so people can see why an item left the feed.

**Broke / stuck:**
- Kotlin picked Jackson 3's own `JsonNode.map` instead of the list `map`, which turned a list of ids into a string. Fixed by indexing the JSON array explicitly in the test.

**Learned:**
- A base ViewModel must not call a subclass's method from its own `init`: the subclass's fields aren't set yet. On a phone, `viewModelScope` starts work immediately, so this would crash. Each subclass calls `refresh()` itself.
- A refactor is safest when existing tests keep passing without edits to what they check.

**Next:**
- Try the app on my phone with `adb reverse`, then open the pull request.
- Photo upload with EXIF stripping.

---

## 2026-12-03 · Phase 2, slice 1: Android app

**Did:**
- Firebase project `lostnfound-a1528` with email/password sign-in; campus domain `citchennai.net` set in `.env`.
- Branch `phase-2/android-slice-1`.
- Libraries: Hilt, Retrofit + OkHttp + kotlinx.serialization, Firebase Auth, Navigation 3, Material 3.
- Screens: sign in / create account, verify email, feed (Lost/Found filter, loads more on scroll, pull to refresh), report lost or found, item detail with "delete" for your own reports.
- Every API call carries the Firebase ID token, added by an OkHttp interceptor.
- Debug builds talk to `http://localhost:8080` on a real phone, tunnelled to the laptop with `adb reverse tcp:8080 tcp:8080`. Plain HTTP is allowed only to localhost, and only in debug builds.
- 18 unit tests for the ViewModels and email checks, using a fake repository.
- CI now runs the Android unit tests, building with a fake `google-services.json` from `android/ci/`.
- Recorded [0011](decisions/0011-android-app-architecture.md) (app architecture).

**Verified:**
- `./gradlew testDebugUnitTest assembleDebug` passes: 18 tests.
- The Google Services plugin accepts the CI placeholder file.
- Not yet verified: the app on a phone, and a real sign-in against the backend.

**Decided:**
- Report form asks for a day, not a time. "Today" is sent as the current time; an earlier day as midday local time, which is never in the future.
- Sign-up requires 8+ character passwords in the app (Firebase's own minimum is 6).
- The app checks the email domain before contacting Firebase, so wrong-domain accounts aren't created. The server still checks it.
- No emulator: the laptop has 16 GB RAM, and the emulator plus Docker doesn't fit (it failed to start: Windows couldn't reserve its memory). Manual testing happens on my own phone over USB or wireless debugging. Chose `adb reverse` over the laptop's Wi-Fi IP: Docker only listens on 127.0.0.1, the IP changes between networks, and campus Wi-Fi often blocks devices from reaching each other.
- Places list not used yet (the table is empty until Phase 1 interviews); the form uses the free-text place note.

**Broke / stuck:**
- Hilt 2.61 failed with "Provided Metadata instance has version 2.5.0, while maximum supported version is 2.4.0". It bundles a Kotlin metadata reader older than Kotlin 2.5. Fix: add `kotlin-metadata-jvm` 2.5.0 to `annotationProcessor`. Only that line was needed (tested by removing the others). Remove it when Hilt supports Kotlin 2.5.
- `FirebaseTooManyRequestsException` is in `com.google.firebase`, not `com.google.firebase.auth`.
- Emulator out of memory (above), so I dropped it.

**Learned:**
- An ID token is a snapshot of the user. After email verification the old token still says unverified until it is refreshed.
- `viewModelScope` runs on `Dispatchers.Main`, which doesn't exist in plain JVM tests; a test rule swaps in a test dispatcher that the test advances by hand.
- Assisted injection: Hilt supplies the dependencies it knows, and the caller supplies runtime values like an item id.
- `adb reverse` makes a port on the phone forward to the same port on the computer, over the debugging connection. `10.0.2.2` only works inside the emulator.

**Next:**
- Run the app on my phone with `adb reverse`, sign up with a campus email and check the whole flow against the local backend.
- "My items" screen; photo upload with EXIF stripping; expired-item cleanup job; OpenAPI docs.

---

## 2026-12-03 · Phase 2, slice 1: sign-in and items API (backend)

**Did:**
- Branch `phase-2/items-api`.
- Migration V2: `users`, `places`, `items` tables with constraints and a partial index for the feed.
- Firebase token verification with Spring Security, plus server-side checks for verified email and campus domain. Users are created on first sign-in.
- Endpoints: `GET /api/me`, `GET /api/places`, `POST /api/items`, `GET /api/items` (feed with filters and pages), `GET /api/items/{id}`, `DELETE /api/items/{id}`.
- Errors returned as standard "problem details" JSON.
- Recorded [0008](decisions/0008-data-access-jdbcclient.md) (JdbcClient, not JPA), [0009](decisions/0009-verify-firebase-tokens-in-spring-security.md) (token verification), [0010](decisions/0010-api-and-schema-conventions.md) (UUIDs, keyset pagination, constraints, error format).

**Verified:**
- 16 backend tests pass: 11 API tests against real PostgreSQL (sign-in rules, validation, ownership, feed paging and filters), 4 token-rule tests, 1 migration test.
- Docker stack: migration V2 applied; health `UP`; requests without a token or with a fake token get 401.
- Not yet verified: a real Firebase sign-in (no Firebase project yet).

**Decided:**
- Left branch protection for later: not needed while solo.
- Items expire after 30 days; the feed hides expired items. Event time can't be in the future or more than 90 days ago.
- Places table starts empty; the real list comes from Phase 1 interviews. Items can use a free-text place note meanwhile.

**Broke / stuck:**
- Spring Security 7 marks a token's subject as nullable, so Kotlin refused to compile `token.subject` as a `String`. Handled it explicitly.

**Learned:**
- A JWT is checked locally with the issuer's public keys; the server doesn't call Firebase per request. Issuer and audience stop tokens from other projects being accepted.
- Keyset pagination compares `(created_at, id)` with the last row seen. PostgreSQL can compare two-column rows directly.
- The PostgreSQL driver accepts `OffsetDateTime` but not `Instant` for `timestamptz` parameters.

**Next:**
- Create a Firebase project (needed for real sign-in); set `FIREBASE_PROJECT_ID` and `ALLOWED_EMAIL_DOMAINS` in `.env`.
- Android: sign-in screen, feed, report lost/found, connected to this API.
- Backend: photo upload with EXIF stripping, expired-item cleanup job, OpenAPI docs.

## 2026-12-03 · Phase 0

**Did:**
- Created the Git repository (branch `main`) with `android/`, `backend/`, `ml/`, `docs/`.
- Backend: Spring Boot 4.2 + Kotlin skeleton, Flyway migration V1 enabling pgvector, a Testcontainers test checking the migration, Dockerfile.
- ML: FastAPI service with `/health`, a pytest test, Dockerfile.
- Android: Compose app with one screen, Gradle version catalog.
- `docker-compose.yml` for PostgreSQL 18 + pgvector, the API and the ML service; `.env.example` for the database password.
- GitHub Actions workflow with a job per part.
- Recorded [0007](decisions/0007-repository-layout-and-toolchain.md): one repo, three builds, pinned versions.

**Verified:**
- Backend test passes against a real PostgreSQL 18 + pgvector (Testcontainers).
- ML test passes.
- Android debug APK builds.
- `docker compose up --build`: API health `UP`, ML health `ok`, database has pgvector 0.8.7 and Flyway migration V1 applied.
- Pushed to GitHub (`harish-ram247/Lost-n-Found`). First CI run passed: backend, ml and android jobs all green.
- Not yet verified: the app on a phone or emulator.

**Decided:**
- JDK 21 everywhere, PostgreSQL 18 rather than 19 (hosting support), minSdk 26. Reasons in 0007.
- Switched the ML test client from `httpx` to `httpx2`, because Starlette marks `httpx` as deprecated for its test client.

**Broke / stuck:**
- Android build failed: Compose 1.13 needs compileSdk 37.1+, only 37.0 was installed. Fixed with `compileSdk { version = release(37) { minorApiLevel = 2 } }`; the build installed SDK Platform 37.2.
- Docker Desktop didn't start from the command line; started it by hand.
- Backend Docker image build kept timing out downloading Gradle through the wrapper, although plain connections worked. Switched the build stage to the official `gradle:9.9.3-jdk21` image, which has Gradle preinstalled. Its version must stay in step with the wrapper.
- Port 5432 was taken by a PostgreSQL 18 installed on Windows. Mapped the project database to host port 5433 instead of stopping that service.
- `JAVA_HOME` on this machine has a stray quote character in it, so builds were run with JDK 21 set explicitly.

**Learned:**
- Android API levels now have minor versions (37.0, 37.1, 37.2), and libraries can require a minimum minor version.
- Spring Boot 4 splits starters by module: `spring-boot-starter-webmvc` and `spring-boot-starter-flyway` instead of the old `-web` and plain `flyway-core`.
- Inside Docker, services talk to each other by service name (`db:5432`); the host port mapping (`5433`) only matters from my own machine.

- Added the MIT licence: anyone may reuse the code if they keep the copyright notice. Common for portfolio projects.

- GitHub had created the repository with its own MIT `LICENSE` commit, identical to mine. Put my commit on top of it (rebase) instead of force-pushing over it.

**Next:**
- Protect `main` on GitHub so changes go through pull requests with passing CI.
- Run the app once on an emulator or phone.
- Phase 1: student and security-desk interviews.

## 2026-12-03 · Planning

**Did:**
- Decided to build LostnFound as a new project, alone, not on the earlier course-project code.
- Set up this log, decision records and phase reviews.
- Walked through the app's workflow for owners, finders and staff, and asked whether it would really solve the problem.

**Decided:**
- Solo project, about 20 weeks.
- Recorded decisions 0001–0003 and proposed 0004 (Android or web).
- Recorded [0005](decisions/0005-notifications-and-staff-role.md): match notifications and a staff role move into the core build.

- Chose Android as the client ([0004](decisions/0004-client-platform.md)). My first leaning was web; notifications becoming core tipped it to Android.
- Recorded [0006](decisions/0006-notification-reliability-and-claim-abuse.md): alert cut-off chosen from precision and recall with two tiers, a transactional outbox for notifications, and layered claim limits.

**Learned:**
- The app's biggest risk is people, not code: it only works if owners and finders both use it. Matching is useless if owners never see the result, and students alone may not post enough found items.
- One decision can change another: making notifications core (0005) changed the platform choice (0004).
- A push notification is a nudge, not the record. The database is the source of truth, so a missed push is never a lost notification.

**Next:**
- Start Phase 0 (repository, empty apps, Docker Compose, CI).
- Start Phase 1 interviews, including the security desk and which phones students use.

## 2026-12-02 · Planning

**Did:**
- Compared project ideas and chose a campus lost-and-found system with AI matching.
- Drafted plan.md.

**Decided:**
- PostgreSQL with pgvector ([0001](decisions/0001-database-postgresql.md)).
