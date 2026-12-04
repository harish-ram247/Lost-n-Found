<#
.SYNOPSIS
    Makes a user staff (or admin, or back to member) in the local Docker database,
    and lists who has which role. Decision 0016.

.EXAMPLE
    .\scripts\set-role.ps1 -Email desk@citchennai.net -Role STAFF -Reason "Main gate security desk"
.EXAMPLE
    .\scripts\set-role.ps1 -List

.NOTES
    The user must have signed in to the app once, so their row exists.
    Every change is recorded in the role_changes table by a database trigger.
    Needs the Docker stack running (docker compose up).
#>
[CmdletBinding(DefaultParameterSetName = 'Set')]
param(
    [Parameter(Mandatory, ParameterSetName = 'Set')]
    [string]$Email,

    [Parameter(Mandatory, ParameterSetName = 'Set')]
    [ValidateSet('MEMBER', 'STAFF', 'ADMIN')]
    [string]$Role,

    [Parameter(Mandatory, ParameterSetName = 'Set')]
    [ValidateLength(3, 200)]
    [string]$Reason,

    # Who is making the change; recorded with it.
    [Parameter(ParameterSetName = 'Set')]
    [string]$ChangedBy = $env:USERNAME,

    [Parameter(Mandatory, ParameterSetName = 'List')]
    [switch]$List
)

$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)

function Invoke-Psql([string]$Sql, [string[]]$EnvNames = @()) {
    # Values travel as environment variables, never pasted into the SQL text,
    # and psql quotes them itself with :'name'. A quote mark in a reason can't become SQL.
    $envArgs = foreach ($name in $EnvNames) { '-e'; $name }
    $out = $Sql | docker compose exec -T @envArgs db psql -U lostnfound -d lostnfound -v ON_ERROR_STOP=1 -q -X
    if ($LASTEXITCODE -ne 0) { throw "psql failed (exit $LASTEXITCODE). Is the stack running? docker compose up -d" }
    $out
}

if ($List) {
    Invoke-Psql @'
SELECT email, role, created_at::date AS joined FROM users WHERE role <> 'MEMBER' ORDER BY role, email;
SELECT c.changed_at::timestamp(0) AS "when", u.email, c.old_role || ' -> ' || c.new_role AS change, c.changed_by AS "by", c.reason
FROM role_changes c JOIN users u ON u.id = c.user_id
ORDER BY c.changed_at DESC LIMIT 20;
'@
    return
}

$env:LNF_EMAIL = $Email.Trim().ToLowerInvariant()
$env:LNF_ROLE = $Role
$env:LNF_REASON = $Reason.Trim()
$env:LNF_BY = $ChangedBy
try {
    $result = Invoke-Psql -EnvNames 'LNF_EMAIL', 'LNF_ROLE', 'LNF_REASON', 'LNF_BY' -Sql @'
\getenv email LNF_EMAIL
\getenv role LNF_ROLE
\getenv reason LNF_REASON
\getenv by LNF_BY
\pset tuples_only on
\pset format unaligned
BEGIN;
-- SET LOCAL equivalents: they last only until COMMIT. The trigger reads them.
SELECT set_config('app.changed_by', :'by', true) \g /dev/null
SELECT set_config('app.reason', :'reason', true) \g /dev/null
UPDATE users SET role = :'role' WHERE email = :'email' RETURNING email || ' is now ' || role;
COMMIT;
'@
} finally {
    Remove-Item Env:LNF_EMAIL, Env:LNF_ROLE, Env:LNF_REASON, Env:LNF_BY -ErrorAction SilentlyContinue
}

if ([string]::IsNullOrWhiteSpace(($result | Out-String))) {
    Write-Error "No user with email $Email. They must sign in to the app once first."
}
$result
