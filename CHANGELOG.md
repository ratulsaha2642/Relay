# Changelog

All notable changes to **Relay** are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and release tags follow Semantic Versioning (`vMAJOR.MINOR.PATCH`, with optional `-alpha.N`, `-beta.N`, `-rc.N` pre-release suffixes).

## [Unreleased]

### Added
- Automated GitHub Actions CI workflow (`.github/workflows/android-ci.yml`) running unit/Robolectric tests, release Kotlin compile checks, debug APK verification, and artifact uploads.
- Automated GitHub Actions Release workflow (`.github/workflows/android-release.yml`) triggered by version tags with signature verification, SHA-256 checksums, pre-release detection, and overwrite protection.
- Public repository setup: hardened `.gitignore`, `.github/dependabot.yml`, `.github/release.yml`, issue/PR templates, and documentation (`README.md`, `BUILDING.md`, `GITHUB_WORKFLOW.md`, `CONTRIBUTING.md`, `SECURITY.md`, `CODE_OF_CONDUCT.md`).
- Local notification helper with Android 13+ runtime permission handling and per-conversation mute support.
- Trusted-device auto-reconnect, offline queue retry controls, read receipts, disappearing-message cleanup, inline Coil image previews, message forwarding, room announcements, and Starred Messages screen.
- Zero-permission photo/file sending and live transfer cancellation in Quick Share and Nearby Hub.
- Expanded Robolectric unit tests for QR URI codec and Room database DAOs.

### Security
- Excluded keystores, `debug.keystore.base64`, `.env`, APKs/AABs, and debug logs from version control.
- Removed stale local emulator debug logs (`firebase-debug.log`, `firestore-debug.log`).

## [1.0] — Initial Release (versionCode 1)

### Added
- Universal Material 3 Jetpack Compose Android messenger combining optional Google Sign-In / Cloud Firestore chats with zero-internet offline communication.
- Local discovery via NSD (`_relaymesh._tcp.`), UDP LAN beacon (port `45678`), and Wi-Fi Direct.
- ECDH P-256 key exchange, AES-256-GCM encrypted framing, and replay protection window.
- Walkie-Talkie push-to-talk voice notes and live UDP audio streaming (port `45680`).
- Local Rooms with 6-character codes and QR pairing, Emergency Broadcast, AirDrop-style Quick Share, and local LAN call signaling.
- Room/SQLite local storage and DataStore preferences.
