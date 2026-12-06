<#
.SYNOPSIS
  Loads demo data (campus places, demo students, lost and found items, claims) into the local
  Docker database, or removes it.

.DESCRIPTION
  Runs scripts/demo-data.sql. Loading again replaces the previous demo data. Demo users can't
  sign in, and real accounts and their items are never touched. A few seconds after loading,
  the app's own jobs store each item's vector and record the planted matches.
  Needs the Docker stack running (docker compose up).

.EXAMPLE
  .\scripts\demo-data.ps1
.EXAMPLE
  .\scripts\demo-data.ps1 -Remove
#>
param([switch]$Remove)
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')

if ($Remove) {
    $sql = @"
BEGIN;
DELETE FROM items WHERE reporter_id IN (SELECT id FROM users WHERE firebase_uid LIKE 'demo-%');
DELETE FROM users WHERE firebase_uid LIKE 'demo-%';
COMMIT;
"@
} else {
    $sql = Get-Content (Join-Path $PSScriptRoot 'demo-data.sql') -Raw
}

$sql | docker compose exec -T db psql -U lostnfound -d lostnfound -v ON_ERROR_STOP=1 -q -X
if ($LASTEXITCODE -ne 0) { throw "psql failed (exit code $LASTEXITCODE)." }
if ($Remove) { 'Demo data removed. Places are kept.' } else { 'Demo data loaded. Matches appear within about 10 seconds.' }
