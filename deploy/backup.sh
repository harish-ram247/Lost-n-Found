#!/usr/bin/env bash
# Backs up the database and the photos (decision 0035). Cron runs it every night; see docs/deploy.md.
# Keeps 7 days of backups in BACKUP_DIR (default ~/backups). Run from anywhere: ./backup.sh
set -euo pipefail
cd "$(dirname "$0")"

dir="${BACKUP_DIR:-$HOME/backups}"
keep_days="${BACKUP_KEEP_DAYS:-7}"
mkdir -p "$dir"
stamp="$(date -u +%Y-%m-%d_%H%M)"
# If a step fails, remove its half-written file
trap 'rm -f "${dir:?}"/*.part' EXIT

# 1. The database first. Photos are only deleted after their rows are, so every photo this dump
#    mentions is still on disk when step 2 copies the folder.
#    -Fc is pg_dump's compressed custom format, which pg_restore reads.
#    Written to .part and renamed when complete, so a failed run never leaves a file that looks good.
docker compose exec -T db pg_dump -U lostnfound -d lostnfound -Fc > "$dir/db_$stamp.dump.part"
mv "$dir/db_$stamp.dump.part" "$dir/db_$stamp.dump"

# 2. The photos folder, read through the API container that owns it
docker compose exec -T api tar -C /data -czf - photos > "$dir/photos_$stamp.tar.gz.part"
mv "$dir/photos_$stamp.tar.gz.part" "$dir/photos_$stamp.tar.gz"

# 3. Delete backups older than keep_days
find "$dir" -maxdepth 1 \( -name 'db_*.dump' -o -name 'photos_*.tar.gz' \) -mtime +"$keep_days" -delete

echo "$(date -u +%FT%TZ) backup ok: db_$stamp.dump ($(du -h "$dir/db_$stamp.dump" | cut -f1)), photos_$stamp.tar.gz ($(du -h "$dir/photos_$stamp.tar.gz" | cut -f1))"
