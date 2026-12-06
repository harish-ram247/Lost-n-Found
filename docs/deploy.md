# Deploying the pilot server

One **Azure for Students** VM with 1 GB of RAM runs the whole stack with Docker Compose. Caddy provides HTTPS for `lost-n-found.duckdns.org`. GitHub Actions builds the images, because the VM is too small to build them. See [0034](decisions/0034-hosting-azure-students-vm.md); the files are in [`deploy/`](../deploy/).

```text
git push to main -> CI passes -> images.yml -> ghcr.io/harish-ram247/lostnfound-{api,ml}
                                                         | docker compose pull
phone --HTTPS--> caddy :443 --> api :8080 --> db :5432   v
                                    \-------> ml :8000   (the VM)
```

Only Caddy has open ports. Secrets exist only on the VM.

## 1. Accounts (once)

**DuckDNS:** done. `lost-n-found.duckdns.org`, managed at <https://www.duckdns.org>.

**Azure for Students:**
1. Go to <https://azure.microsoft.com/free/students> and click **Start free**.
2. Sign in with a Microsoft account; your college email (`@citchennai.net`) is easiest.
3. Verify student status with the college email: Microsoft sends a code there. No card is asked for.
4. Once it's active, <https://portal.azure.com> shows the **Azure for Students** subscription with its $100 credit.

## 2. Create the VM

In the portal, go to **Virtual machines → Create → Azure virtual machine**.

**Basics:**
- **Subscription:** Azure for Students.
- **Resource group:** new, `lostnfound`.
- **VM name:** `lostnfound`.
- **Region:** (Asia Pacific) Central India. If the size below isn't offered there, try South India.
- **Image:** Ubuntu Server 24.04 LTS, x64 Gen2.
- **Size:** **Standard_B2ats_v2** (2 vCPUs, 1 GiB). Look for the "free services eligible" label. Standard_B1s is the fallback, but it has only 1 vCPU; then set `EMBEDDING_THREADS=1`.
- **Authentication:** SSH public key, username `azureuser`. For "SSH public key source", choose **Use existing public key** and paste your key. If you don't have one, make it on the laptop:
  ```powershell
  ssh-keygen -t ed25519 -f $HOME\.ssh\lostnfound
  ```
  Then paste the contents of `$HOME\.ssh\lostnfound.pub`. The file without `.pub` is the private key: it never leaves the laptop.
- **Inbound ports:** allow **SSH (22), HTTP (80) and HTTPS (443)**.

**Disks:** the OS disk type can be Standard SSD. The default 30 GB is enough.

**Review + create,** then **Create**. When it's done, open the VM and copy its **Public IP address**.

**Point the name at it:** on DuckDNS, put that IP in `lost-n-found`'s "current ip" box and click **update ip**.

**Check the cost:**
- After a day, and again after a week, open **Cost Management** for the subscription.
- The VM size is free for 12 months, but extras such as the public IP may come out of the $100 credit.
- If the cost looks wrong, find out why before spending more.

## 3. Prepare the VM

**Connect from the laptop:**
```powershell
ssh -i $HOME\.ssh\lostnfound azureuser@<public-ip>
```

**On the VM, add a 2 GB swap file.** It's a safety net for short memory spikes, not for running on:
```bash
sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile
sudo mkswap /swapfile && sudo swapon /swapfile
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
# Only swap when RAM is really short
echo 'vm.swappiness=10' | sudo tee /etc/sysctl.d/99-swappiness.conf && sudo sysctl --system
free -h                            # Swap should show 2.0Gi
```

**Install Docker:**
```bash
curl -fsSL https://get.docker.com -o get-docker.sh
less get-docker.sh                 # read it before running it
sudo sh get-docker.sh
sudo usermod -aG docker azureuser  # then log out and back in
docker compose version
```

## 4. Get the files and the secrets

**On the VM.** Only `deploy/` is used; the images come from GHCR:
```bash
git clone https://github.com/harish-ram247/Lost-n-Found.git lostnfound
cd lostnfound/deploy
cp .env.example .env
chmod 600 .env
openssl rand -base64 32            # a new database password: copy it
nano .env                          # fill in POSTGRES_PASSWORD and FIREBASE_PROJECT_ID
mkdir -p ../secrets && chmod 700 ../secrets
```

**On the laptop,** copy the Firebase service-account key across. It's never committed:
```powershell
scp -i $HOME\.ssh\lostnfound secrets\fcm-service-account.json azureuser@<public-ip>:lostnfound/secrets/
```

## 5. Publish the images (once, on GitHub)

1. **Merge this work into `main`.** CI runs; when it passes, the **Images** workflow publishes `lostnfound-api` and `lostnfound-ml` to GHCR.
2. **Make both packages public** (they contain only code that's already public):
   - on GitHub, open your profile, then **Packages**, then `lostnfound-api`;
   - **Package settings → Change visibility → Public**;
   - do the same for `lostnfound-ml`.

## 6. Start it (on the VM)

```bash
cd ~/lostnfound/deploy
docker compose pull                # downloads the four images
docker compose up -d
docker compose ps                  # all four should be "Up"
docker compose logs -f caddy       # watch for "certificate obtained successfully", then Ctrl-C
free -h && docker stats --no-stream
```

**Check from the laptop:**
```powershell
curl.exe https://lost-n-found.duckdns.org/actuator/health
```
It should answer `{"status":"UP",...}`, with a valid certificate and no `-k` needed.

**Making someone staff on the server:** not covered yet. `scripts/set-role.ps1` is PowerShell and talks to the development stack. Don't change roles with raw SQL instead: the script also records who changed what and why. A server version comes with the pilot setup.

## 7. The app

The release build's `API_BASE_URL` in `android/app/build.gradle.kts` is `https://lost-n-found.duckdns.org/`. If the name ever changes, change it there and build a new release. Signing and delivery to pilot users are a later Phase 5 step.

## Updating

**Merge to `main` and wait for CI and Images to pass. Then, on the VM:**
```bash
cd ~/lostnfound && git pull --ff-only   # only needed if deploy/ changed
cd deploy && docker compose pull && docker compose up -d
```
- Flyway applies new migrations when the API starts.
- Only containers whose image changed are recreated.

**Roll back to an earlier build:**
- in `.env`, set `IMAGE_TAG` to that commit's full SHA (every published image is also tagged with its commit);
- then run `docker compose up -d`.
- A rollback across a database migration needs more care: Flyway doesn't undo migrations.

## Day to day

| Task | Command (in `~/lostnfound/deploy`) |
| :--- | :--- |
| Status and memory | `docker compose ps`, `docker stats --no-stream`, `free -h` |
| API logs | `docker compose logs --tail 100 api` |
| Restart one service | `docker compose restart api` |
| Database shell | `docker compose exec db psql -U lostnfound -d lostnfound` |
| Stop everything | `docker compose down` (keeps data; `-v` would delete it, so never use it here) |

**Watch memory:** if `free -h` shows swap in steady use, the VM is too small for the load. See 0034's "Revisit if".

## Backups

See [0035](decisions/0035-backups.md). `deploy/backup.sh` dumps the database, then archives the photos, and keeps 7 days of backups in `~/backups`.

**Schedule it (once, on the VM).** Run `crontab -e` and add this line. The VM's clock is UTC, so 21:00 UTC is 02:30 India time, an hour before the app's nightly cleanup:
```cron
0 21 * * * bash /home/azureuser/lostnfound/deploy/backup.sh >> /home/azureuser/backups/backup.log 2>&1
```

**Check it ran:** `tail ~/backups/backup.log` should show `backup ok` with today's date.

**Copy them off the VM (at least weekly, on the laptop):**
```powershell
scp -i $HOME\.ssh\lostnfound -r azureuser@<public-ip>:backups $HOME\lostnfound-backups
```
They contain student emails and photos: keep them only on your own (encrypted) disk.

**Restore** (replaces everything on the server; it asks you to type `RESTORE`):
```bash
cd ~/lostnfound/deploy
bash restore.sh ~/backups/db_<stamp>.dump ~/backups/photos_<stamp>.tar.gz
```
On a new VM: follow sections 2–6 first, copy the two backup files over with `scp`, then restore.

## Not done yet (Phase 5 continues)

- A signed release build, delivered to pilot users.
- A load test with k6.
