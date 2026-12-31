# Google AI Studio + GitHub CI/CD & Release Workflow

This document explains how to develop **Relay** in Google AI Studio, sync updates to GitHub, run automated CI builds, and publish signed downloadable APK releases automatically.

---

## End-to-End Pipeline

```text
Google AI Studio (edit & preview app)
        ↓
GitHub Panel / Export ZIP -> git push to main
        ↓
GitHub Actions: CI (.github/workflows/ci.yml)
  • Validates Gradle Wrapper & project metadata
  • Runs Android Lint, unit/Robolectric tests & release Kotlin compile check
  • Builds & uploads relay-<version>-debug-<sha>.apk artifact
        ↓
GitHub Actions: Security (.github/workflows/security.yml)
  • Scans tracked files for secrets, runs PR dependency review, submits dependency graph & CodeQL
        ↓
Push to main (new versionName) or version tag (v1.0.0)
        ↓
GitHub Actions: Release (.github/workflows/release.yml)
  • Validates version & tag, skips/refuses duplicate releases
  • Runs tests, decodes release keystore from GitHub Secrets
  • Builds signed APK (R8 + resource shrinking), verifies signature via apksigner
  • Extracts CHANGELOG.md highlights, generates SHA256SUMS.txt & publishes GitHub Release
```

---

## 1. Connecting Google AI Studio to GitHub

Google AI Studio does **not** automatically perform silent two-way background sync with GitHub; instead, you push/sync updates explicitly:

### Option A — Built-in GitHub Panel (Recommended)
1. Open the **GitHub** panel in Google AI Studio (or use the inline GitHub action button in chat).
2. Authorize your GitHub account and connect or create your repository (for example, `relay-mesh-messenger`).
3. Commit and push changes to the `main` branch whenever you finish a set of edits.

### Option B — Export ZIP Fallback
If direct GitHub integration is unavailable or you prefer manual control:
1. Export the project ZIP from AI Studio.
2. Copy the updated source/resource files into your local clone — **preserve `.github/`, `.gitignore`, and documentation files** when merging.
3. Review changes with `git status` and `git diff` to ensure no keystore, `.env`, or debug logs are staged.
4. Commit and push to `main`:
   ```bash
   git add -A
   git commit -m "feat: update Relay from AI Studio"
   git push origin main
   ```

> **Tip for AI coding agents:** Never delete `.github/`, `.gitignore`, `signingConfigs` in `app/build.gradle.kts`, or `metadata.json`.

---

## 2. Automated CI Builds (`ci.yml`)

Triggered on:
- Every `push` to `main` (skips docs-only edits)
- Every `pull_request` targeting `main`
- Manual run via **Actions → CI → Run workflow**

What it does:
1. **`validate` job:** Checks out the repository (`persist-credentials: false`), verifies/pins the Gradle version (running `wrapper-validation` when `gradle-wrapper.jar` is present), and validates `metadata.json` and `app/build.gradle.kts` version fields.
2. **`build-and-test` job:** Sets up Temurin JDK 21, installs Android SDK `platforms;android-37.0` and `build-tools;37.0.0`, configures cached Gradle (read-only on non-`main`), provisions an ephemeral debug keystore, and runs `:app:lintDebug`, `:app:testDebugUnitTest`, `:app:compileReleaseKotlin`, and `:app:assembleDebug` in a single daemon pass.
3. Uploads standardized artifact `relay-<version>-debug-<sha>.apk` with `SHA256SUMS.txt` (14-day retention) plus lint/test reports (7-day retention).

### Downloading a CI Debug APK
1. Open your repository on GitHub → **Actions**.
2. Click the latest green **CI** run.
3. Under **Artifacts**, download `relay-<version>-debug-<sha>` and unzip to get the `.apk`.

Artifacts are retained for **14 days** (lint/test reports for **7 days**).

---

## 3. Configuring GitHub Secrets (Required for Releases)

Official GitHub Releases require a **production signing keystore**. The release workflow intentionally refuses to publish an unsigned APK.

### Automated Setup (Recommended)
If you have the [GitHub CLI](https://cli.github.com/) (`gh auth login`) and JDK installed, run the helper script — it verifies/generates your upload keystore outside the repository, confirms alias `upload`, and pipes all four secrets directly to GitHub via stdin:

- **Linux / macOS:**
  ```bash
  chmod +x scripts/setup-github-secrets.sh
  ./scripts/setup-github-secrets.sh <owner>/relay-mesh-messenger
  ```
- **Windows (PowerShell):**
  ```powershell
  .\scripts\setup-github-secrets.ps1 -Repo "<owner>/relay-mesh-messenger"
  ```

### Manual Setup — Step 1: Base64-encode your upload keystore
On Linux / macOS:
```bash
base64 -w 0 my-upload-key.jks > keystore.b64
# macOS alternative: base64 -i my-upload-key.jks | tr -d '\n' > keystore.b64
```

On Windows (PowerShell):
```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("my-upload-key.jks")) | Set-Content -NoNewline keystore.b64
```

Delete `keystore.b64` right after pasting it into GitHub Secrets.

### Step 2: Add Secrets in GitHub
Go to **Settings → Secrets and variables → Actions → New repository secret** and add:

| Secret Name | Required | Value |
| --- | --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Yes | Single-line Base64 output of `my-upload-key.jks` |
| `ANDROID_STORE_PASSWORD` | Yes | Keystore password |
| `ANDROID_KEY_PASSWORD` | Yes | Key password |
| `ANDROID_KEY_ALIAS` | Optional | Must be `upload` (matches `app/build.gradle.kts`) |

| `GOOGLE_SERVICES_JSON_BASE64` | Optional | Base64-encoded `app/google-services.json` (if omitted, builds remain offline-capable) |

> **Security:** Never paste secrets into code, issues, PRs, or `.github/workflows/*.yml`. Signing secrets are only exposed to the `build-and-verify` job in `release.yml` — never to pull request CI runs.

### Step 3: Repository Permissions Check
Go to **Settings → Actions → General → Workflow permissions** and confirm workflows can request `contents: write` (or keep default read and let the `publish-release` job's explicit `permissions: contents: write` grant it).

---

## 4. Publishing a Versioned Release

### Step 1: Keep `app/build.gradle.kts` version in sync
Before tagging, update `versionCode` (must strictly increase for every installable release) and `versionName` in `app/build.gradle.kts`:

```kotlin
defaultConfig {
  versionCode = 2
  versionName = "1.1.0"
}
```

Update `CHANGELOG.md` and commit to `main`.

### Step 2: Create and push the matching Git tag

**Initial release (matches current `versionName = "1.0"`):**
```bash
git tag v1.0.0
git push origin v1.0.0
```
*(Both `v1.0` and `v1.0.0` are accepted for `versionName = "1.0"`.)*

**Future stable release:**
```bash
git tag v1.1.0
git push origin v1.1.0
```

**Pre-release examples (automatically marked as GitHub Pre-releases):**
```bash
git tag v1.1.0-alpha.1
git push origin v1.1.0-alpha.1

git tag v1.1.0-beta.1
git push origin v1.1.0-beta.1

git tag v1.1.0-rc.1
git push origin v1.1.0-rc.1
```

### Step 3: What happens automatically
1. `check-release` resolves the target tag (from `app/build.gradle.kts` on `main` push or the explicit tag) and skips/refuses duplicate releases.
2. `build-and-verify` checks out the exact commit, verifies signing secrets, runs tests, builds the R8-minified signed APK (`.aab` omitted for now), verifies the APK signature via `apksigner`, extracts `CHANGELOG.md` highlights, generates `SHA256SUMS.txt`, and wipes temporary keystores/configs.
3. `publish-release` confirms no release exists for that tag and publishes the GitHub Release (supporting prereleases and optional `draft` via manual dispatch) with:
   - `relay-<version>-release-<sha>.apk`
   - `SHA256SUMS.txt`

### Manual Release Re-run
Go to **Actions → Release → Run workflow**, optionally enter an existing tag and/or enable **Publish as a draft release**, and run. It refuses to overwrite an already-published release.

---

## 5. Supply-Chain Pinning Note

All third-party GitHub Actions in `ci.yml`, `release.yml`, and `security.yml` are pinned to verified full 40-character commit SHAs with version comments and kept current by Dependabot (`.github/dependabot.yml`).
