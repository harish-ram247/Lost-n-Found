<#
.SYNOPSIS
  Signs in to Firebase with your email and password and copies a Firebase ID token to the
  clipboard, for trying the API in Swagger UI (http://localhost:8080/swagger-ui.html, "Authorize").

.DESCRIPTION
  Uses Firebase Auth's REST API with the project's web API key, read from
  android/app/google-services.json (git-ignored). Your password is read as a secure string,
  sent only to Google, and never printed or saved. The token lasts about an hour.

.EXAMPLE
  .\scripts\get-firebase-token.ps1
#>
$ErrorActionPreference = 'Stop'

$configPath = Join-Path $PSScriptRoot '..\android\app\google-services.json'
if (-not (Test-Path $configPath)) {
    throw "Missing $configPath. Download it from the Firebase console (Project settings, Your apps)."
}
$apiKey = (Get-Content $configPath -Raw | ConvertFrom-Json).client[0].api_key[0].current_key

$email = Read-Host 'Campus email'
$secure = Read-Host 'Password' -AsSecureString
$bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
    $password = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
    $body = @{ email = $email; password = $password; returnSecureToken = $true } | ConvertTo-Json
    $response = Invoke-RestMethod -Method Post -ContentType 'application/json' -Body $body `
        -Uri "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=$apiKey"
} catch {
    $detail = $_.ErrorDetails.Message
    if (-not $detail) { $detail = $_.Exception.Message }
    throw "Sign-in failed: $detail"
} finally {
    # Wipe the plain-text password from memory
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    $password = $null
    $body = $null
}

Set-Clipboard -Value $response.idToken
Write-Host "Token copied to the clipboard. It expires in about $([int]$response.expiresIn / 60) minutes."
Write-Host 'In Swagger UI: click Authorize, paste it, then Authorize and Close.'
