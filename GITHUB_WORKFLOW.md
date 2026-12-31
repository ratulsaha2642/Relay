# Google AI Studio + GitHub CI/CD & Release Workflow

This document explains how to develop **Relay** in Google AI Studio, sync updates to GitHub, run automated CI builds, and publish signed downloadable APK releases automatically.

---

## End-to-End Pipeline

```text
Google AI Studio (edit & preview app)
        ↓
GitHub Panel / Export ZIP -> git push to main
        ↓
GitHub Actions: Android CI (.github/workflows/android-ci.yml)
  • Validates Gradle Wrapper & runs unit/Robolectric tests
  • Checks release Kotlin compilation
  • Builds & uploads Relay-debug-v<version>.apk artifact
        ↓
Push version tag (e.g., git tag v1.0.0 && git push origin v1.0.0)
        ↓
GitHub Actions: Android Release (.github/workflows/android-release.yml)
  • Verifies tag matches app/build.gradle.kts versionName
  • Runs tests, decodes release keystore from GitHub Secrets
  • Builds signed APK + AAB, verifies signature via apksigner
  • Generates SHA256SUMS.txt & publishes GitHub Release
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

## 2. Automated CI Builds (`android-ci.yml`)

Triggered on:
- Every `push` to `main`
- Every `pull_request` targeting `main`
- Manual run via **Actions → Android CI → Run workflow**

What it does:
1. Checks out the repository and sets up Temurin JDK 21.
2. Validates the Gradle Wrapper (`gradle/actions/wrapper-validation`).
3. Installs Android SDK `platforms;android-37.0` and `build-tools;37.0.0`.
4. Provisions an ephemeral debug keystore (deleted when the job finishes).
5. Runs `./gradlew :app:testDebugUnitTest`.
6. Compiles release Kotlin sources (`:app:compileReleaseKotlin`) without exposing release signing secrets.
7. Builds `:app:assembleDebug`, verifies `app-debug.apk` is non-empty, computes `SHA256SUMS-debug.txt`, and uploads the artifact (`Relay-debug-v<version>-code<code>`).

### Downloading a CI Debug APK
1. Open your repository on GitHub → **Actions**.
2. Click the latest green **Android CI** run.
3. Under **Artifacts**, download `Relay-debug-v...` and unzip to get the `.apk`.

Artifacts are retained for **14 days** (test reports for **7 days**).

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

> **Security:** Never paste secrets into code, issues, PRs, or `.github/workflows/*.yml`. Signing secrets are only exposed to the `build-and-verify` job in `android-release.yml` — never to pull request CI runs.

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
1. `build-and-verify` checks out the exact tagged commit, validates the tag matches `versionName`, verifies signing secrets exist, runs tests, builds the signed APK & AAB, verifies the APK signature via `apksigner`, generates `SHA256SUMS.txt`, and wipes the temporary keystore.
2. `publish-release` confirms no release already exists for that tag (refuses to overwrite), composes release notes (including GitHub's categorized PR summary from `.github/release.yml`), and publishes the GitHub Release with:
   - `Relay-v<tag>.apk`
   - `Relay-v<tag>.aab`
   - `SHA256SUMS.txt`

### Manual Release Re-run
If needed, go to **Actions → Android Release → Run workflow**, enter an existing tag (for example `v1.0.0`), and run. It will refuse to overwrite an already-published release.

---

## 5. Supply-Chain Pinning Note

Workflows currently use maintained major version tags (`@v4`, `@v3`, `@v2`) kept current by Dependabot (`.github/dependabot.yml`). After pushing to GitHub, you can optionally pin third-party actions to verified full commit SHAs (for example with `pinact run`) for stricter supply-chain hardening.
