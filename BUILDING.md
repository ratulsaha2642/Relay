# Building Relay

This guide explains how to set up a local development environment, run tests, and build debug or signed release APKs for **Relay**.

---

## Prerequisites

- **JDK:** OpenJDK **21** (Temurin recommended; `compileOptions` targets Java 11 bytecode).
- **Android SDK:**
  - Platform: `platforms;android-37.0` (API 37)
  - Build-Tools: `build-tools;37.0.0`
- **Gradle:** Use the included Gradle Wrapper (`./gradlew`, pinned to Gradle `9.3.1`).
- **Environment Variable:** Set `ANDROID_SDK_ROOT` (or `ANDROID_HOME`) to your Android SDK installation directory.

> Do **not** commit `local.properties` or API keys to Git.

---

## Project Configuration Summary

- **Root project name:** `Relay`
- **Application ID:** `com.aistudio.relaymesh.vqkxzm`
- **Namespace:** `com.example`
- **SDK levels:** `minSdk = 24`, `compileSdk = 37`, `targetSdk = 37`
- **Version:** `versionName = "1.0"`, `versionCode = 1` (defined in `app/build.gradle.kts`)

---

## Optional Firebase Setup

Relay's offline messaging, Walkie-Talkie, Quick Share, and Local Rooms work with **zero Firebase configuration**.

If you want optional Online Cloud Messaging to connect to your own Firebase project:
1. Create a Firebase project and register Android app package `com.aistudio.relaymesh.vqkxzm` with your SHA-1 / SHA-256 fingerprints.
2. Place your generated `google-services.json` in `app/` (do **not** commit sensitive credentials; restrict API keys in Google Cloud Console to your package name and SHA-1).
3. If `google-services.json` is missing, Gradle still builds because `gradle.properties` sets `googleServices.missing.passthrough=true` and `app/build.gradle.kts` sets `missingGoogleServicesStrategy = WARN`.

---

## Run Tests

Run local JVM and Robolectric unit tests (no emulator required):

```bash
./gradlew :app:testDebugUnitTest
```

Run Firestore security rules tests (optional, requires Node.js and Firebase CLI):

```bash
firebase emulators:exec --only firestore --project demo-no-project "node --test firestore.test.js"
```

---

## Build Debug APK

`app/build.gradle.kts` configures `debugConfig` to read `${rootDir}/debug.keystore` with alias `androiddebugkey` and password `android`.

If `debug.keystore` does not already exist locally (it is gitignored):

```bash
keytool -genkeypair -v \
  -keystore debug.keystore \
  -storepass android \
  -alias androiddebugkey \
  -keypass android \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=Android Debug,O=Android,C=US"
```

Then assemble the debug APK:

```bash
./gradlew :app:assembleDebug
```

Output path:

```text
app/build/outputs/apk/debug/app-debug.apk
```

---

## Build Signed Release APK & AAB

`app/build.gradle.kts` reads signing credentials from environment variables (`signingConfigs.release`):

- `KEYSTORE_PATH` — path to your `.jks` keystore (defaults to `./my-upload-key.jks`)
- `STORE_PASSWORD` — keystore password
- `KEY_PASSWORD` — key password
- `keyAlias` — must be `upload` (configured in `app/build.gradle.kts`)

### 1. Generate an upload keystore (once, keep offline and backed up!)

```bash
keytool -genkeypair -v \
  -keystore my-upload-key.jks \
  -alias upload \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000
```

> **Never commit `my-upload-key.jks` or passwords to Git.** Store it safely outside the repository and encode it for GitHub Actions Secrets (see [GITHUB_WORKFLOW.md](GITHUB_WORKFLOW.md)).

### 2. Build locally

```bash
export KEYSTORE_PATH="$PWD/my-upload-key.jks"
export STORE_PASSWORD="your-store-password"
export KEY_PASSWORD="your-key-password"

./gradlew :app:assembleRelease :app:bundleRelease
```

Outputs:
- APK: `app/build/outputs/apk/release/app-release.apk`
- AAB: `app/build/outputs/bundle/release/app-release.aab`

### 3. Verify APK signature and checksum

```bash
"$ANDROID_SDK_ROOT/build-tools/37.0.0/apksigner" verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
sha256sum app/build/outputs/apk/release/app-release.apk
```

---

## Troubleshooting

| Issue | Fix |
| --- | --- |
| `debug.keystore` not found | Generate a local debug keystore using the `keytool` command above. |
| `SDK location not found` | Export `ANDROID_SDK_ROOT` pointing to your Android SDK directory. |
| `Permission denied: ./gradlew` | Run `chmod +x gradlew`. |
| `platforms;android-37.0` missing | Run `sdkmanager "platforms;android-37.0" "build-tools;37.0.0"`. |
| Release build fails on signing | Verify `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD` are set and key alias is `upload`. |
