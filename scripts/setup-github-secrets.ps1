<#
.SYNOPSIS
  Generates (if needed) an Android upload keystore outside the repository and
  securely uploads the required signing secrets to GitHub Actions via `gh`.

.EXAMPLE
  .\scripts\setup-github-secrets.ps1
  .\scripts\setup-github-secrets.ps1 -Repo "owner/relay-mesh-messenger" -KeystorePath "$HOME\.android-signing\relay-upload-key.jks"
#>
param(
  [string]$Repo = "",
  [string]$KeystorePath = "$HOME\.android-signing\relay-upload-key.jks"
)

$ErrorActionPreference = "Stop"
$KeyAlias = "upload"

function Convert-SecureStringToPlainText([Security.SecureString]$Secure) {
  $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Secure)
  try {
    return [Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)
  } finally {
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
  }
}

if (-not (Get-Command keytool -ErrorAction SilentlyContinue)) {
  throw "'keytool' not found. Install JDK 21 and ensure keytool is on PATH."
}
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
  throw "'gh' (GitHub CLI) not found. Install from https://cli.github.com/."
}
gh auth status *> $null
if ($LASTEXITCODE -ne 0) {
  throw "GitHub CLI is not authenticated. Run 'gh auth login' first."
}

$RepoArgs = @()
if (-not $Repo) {
  $Repo = (gh repo view --json nameWithOwner -q .nameWithOwner 2>$null)
  if (-not $Repo) {
    $Repo = Read-Host "Enter target GitHub repository (owner/repo)"
  }
}
if (-not $Repo) { throw "Repository name is required." }
$RepoArgs = @("--repo", $Repo)

Write-Host "Target repository: $Repo"
Write-Host "Keystore path:     $KeystorePath"
Write-Host "Key alias:         $KeyAlias (required by app/build.gradle.kts)"
Write-Host ""

$ksDir = Split-Path -Parent $KeystorePath
if ($ksDir -and -not (Test-Path $ksDir)) {
  New-Item -ItemType Directory -Path $ksDir -Force | Out-Null
}

if (-not (Test-Path $KeystorePath)) {
  $create = Read-Host "Keystore not found. Generate a new RSA-2048 upload keystore with alias '$KeyAlias'? (y/N)"
  if ($create -notin @("y", "Y")) {
    throw "Aborted. Re-run with -KeystorePath pointing to an existing keystore."
  }
  $storeSec = Read-Host "Enter new keystore password (min 6 chars)" -AsSecureString
  $confirmSec = Read-Host "Confirm keystore password" -AsSecureString
  $StorePassword = Convert-SecureStringToPlainText $storeSec
  $ConfirmPassword = Convert-SecureStringToPlainText $confirmSec
  if ($StorePassword.Length -lt 6 -or $StorePassword -ne $ConfirmPassword) {
    throw "Passwords do not match or are shorter than 6 characters."
  }
  $keySec = Read-Host "Enter new key password (press Enter to reuse keystore password)" -AsSecureString
  $KeyPassword = Convert-SecureStringToPlainText $keySec
  if (-not $KeyPassword) { $KeyPassword = $StorePassword }

  $cn = Read-Host "Certificate Common Name (CN) [Relay]"
  if (-not $cn) { $cn = "Relay" }

  & keytool -genkeypair -v `
    -keystore $KeystorePath `
    -alias $KeyAlias `
    -keyalg RSA `
    -keysize 2048 `
    -validity 10000 `
    -storepass $StorePassword `
    -keypass $KeyPassword `
    -dname "CN=$cn"
  if ($LASTEXITCODE -ne 0) { throw "keytool failed to create keystore." }
  Write-Host "IMPORTANT: Back up $KeystorePath and both passwords offline!" -ForegroundColor Yellow
} else {
  $storeSec = Read-Host "Enter keystore password for $KeystorePath" -AsSecureString
  $StorePassword = Convert-SecureStringToPlainText $storeSec
  $keySec = Read-Host "Enter key password for alias '$KeyAlias' (press Enter if same as keystore)" -AsSecureString
  $KeyPassword = Convert-SecureStringToPlainText $keySec
  if (-not $KeyPassword) { $KeyPassword = $StorePassword }
}

& keytool -list -keystore $KeystorePath -alias $KeyAlias -storepass $StorePassword *> $null
if ($LASTEXITCODE -ne 0) {
  throw "Failed to verify alias '$KeyAlias' in $KeystorePath. Check password and alias."
}

$KeystoreB64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path $KeystorePath)))

Write-Host "Uploading secrets to $Repo via stdin..."
$KeystoreB64   | & gh secret set ANDROID_KEYSTORE_BASE64 @RepoArgs
$StorePassword | & gh secret set ANDROID_STORE_PASSWORD  @RepoArgs
$KeyPassword   | & gh secret set ANDROID_KEY_PASSWORD    @RepoArgs
$KeyAlias      | & gh secret set ANDROID_KEY_ALIAS       @RepoArgs

Remove-Variable KeystoreB64, StorePassword, KeyPassword, ConfirmPassword -ErrorAction SilentlyContinue

Write-Host ""
Write-Host "Done! Configured GitHub Actions secrets for ${Repo}:" -ForegroundColor Green
& gh secret list @RepoArgs
