#!/usr/bin/env bash
# Puts a backup back (decision 0035): replaces ALL current data with the backup's.
#   ./restore.sh ~/backups/db_2026-12-06_2100.dump ~/backups/photos_2026-12-06_2100.tar.gz
set -euo pipefail
cd "$(dirname "$0")"

db_file="${1:?Usage: ./restore.sh <db_….dump> <photos_….tar.gz>}"
photos_file="${2:?Usage: ./restore.sh <db_….dump> <photos_….tar.gz>}"
[ -f "$db_file" ] && [ -f "$photos_file" ] || { echo "Backup file not found." >&2; exit 1; }

if [ "${RESTORE_YES:-}" != "1" ]; then
  read -r -p "This replaces every item, user and photo on this server. Type RESTORE to go on: " answer
  [ "$answer" = "RESTORE" ] || { echo "Cancelled."; exit 1; }
fi

# Stop the API so nothing writes while the data is replaced. The database keeps running.
docker compose stop api

# --clean --if-exists drops each table before recreating it, so the result is exactly the backup.
# --single-transaction: if anything fails, the database is left as it was.
docker compose exec -T db pg_restore -U lostnfound -d lostnfound --clean --if-exists --no-owner --single-transaction < "$db_file"

# Replace the photos folder, through a one-off API container that mounts the same volume
docker compose run --rm -T --no-deps --entrypoint sh api -c 'rm -rf /data/photos/* && tar -C /data -xzf -' < "$photos_file"

docker compose start api
echo "Restored. Check: docker compose logs --tail 50 api"
