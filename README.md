# Relay

Universal Android messenger combining **optional online cloud messaging** with **first-class, zero-internet offline communication** over Wi-Fi Direct, local Wi-Fi LAN, and hotspot connections.

Designed for classrooms, transit, remote areas, and internet/power outages — offline messaging works with **no internet connection, no mobile data, and no account registration**.

> **Download latest APK:** Once published, visit the [GitHub Releases](../../releases) page to download the signed APK and `SHA256SUMS.txt`.

---

## Features

### Offline Nearby Communication (Zero Internet, No Account)
- **Nearby Device Discovery:** Automatic discovery over mDNS/DNS-SD (`_relaymesh._tcp.`) + UDP LAN beacon fallback (port `45678`) and Android Wi-Fi Direct.
- **Encrypted Peer-to-Peer Chat:** ECDH (P-256) key exchange with SHA-256 key derivation, AES-256-GCM encrypted framing, and sliding-window replay protection.
- **Offline Message Queue:** Messages sent while disconnected are stored locally in Room/SQLite and automatically flushed when peers reconnect, with manual retry controls.
- **Walkie-Talkie Mode:** Push-to-talk (PTT) voice notes and live UDP PCM audio streaming (port `45680`) with mute, speaker, and audio quality settings.
- **Local Rooms:** Temporary 6-character code group rooms shareable via QR code (`relay://room?...`) with room announcements.
- **Emergency Broadcast:** High-priority alert broadcast to all connected nearby devices.
- **AirDrop-Style Quick Share:** Explicit user-approved text, link, code, photo, and file transfers over local Wi-Fi (zero broad storage permissions).
- **Local LAN Calling:** Voice/video call signaling over local Wi-Fi between paired peers.
- **Auto-Reconnect & Local Notifications:** Trusted peer reconnection and Android 13+ permission-aware notification channels (messages, Quick Share, emergency alerts).

### Messaging Experience
- Private and group conversations with replies, forwarding, editing, soft-deletion, pinning, starring (dedicated **Starred Messages** screen), emoji reactions, search, drafts, unread badges, and disappearing messages.
- Read receipts (`SENT` / `DELIVERED` / `READ`) and inline image previews via Coil.
- Zero-permission media selection using Android Photo Picker and Storage Access Framework (`OpenDocument`).

### Optional Online Cloud Messaging
- Opt-in Google Sign-In via Jetpack Credential Manager + Cloud Firestore synchronization.
- All offline features continue to work independently if you stay signed out.

See [PROTOCOL.md](PROTOCOL.md) for the interoperable local network protocol specification (v1).

---

## Technology Stack

| Layer | Technology |
| --- | --- |
| Language | Kotlin (`2.4.21`) |
| UI | Jetpack Compose, Material Design 3, adaptive Navigation Bar / Rail |
| Local Persistence | Room (`2.7.0`) + DataStore Preferences (`1.1.7`) |
| Networking & Audio | Android NSD, Wi-Fi Direct (`WifiP2pManager`), TCP JSON framing, UDP beacons & PCM audio |
| Security | ECDH P-256, AES-256-GCM, SHA-256 integrity checks |
| Media & QR | Coil (`2.7.0`), ZXing Core (`3.5.3`) |
| Optional Cloud | Firebase Auth + Cloud Firestore, Jetpack Credential Manager |
| Testing | JUnit 4, Robolectric (`4.16.1`), Firestore Security Rules tests |
| Build | Gradle `9.3.1`, AGP `9.1.1`, KSP `2.3.14` |

---

## Compatibility

- **Application ID:** `com.aistudio.relaymesh.vqkxzm`
- **Minimum Android Version:** Android 7.0 (API `24`)
- **Compile / Target SDK:** API `37`
- **Current Version:** `1.0` (`versionCode = 1`)

---

## Repository Structure

```text
.
├── .github/
│   ├── ISSUE_TEMPLATE/         # Bug report & feature request forms
│   ├── workflows/
│   │   ├── android-ci.yml      # Automated test, compile & debug APK CI
│   │   └── android-release.yml # Tagged signed APK/AAB & GitHub Release publishing
│   ├── PULL_REQUEST_TEMPLATE.md
│   ├── dependabot.yml          # Weekly Gradle & GitHub Actions updates
│   └── release.yml             # Release note PR categorization
├── app/
│   ├── build.gradle.kts        # App module build, SDK & signing config
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/               # Kotlin source, Compose UI, resources & manifest
│       ├── test/               # Unit & Robolectric tests
│       └── androidTest/        # Template test directory
├── gradle/
│   ├── libs.versions.toml      # Centralized dependency version catalog
│   └── wrapper/                # Gradle Wrapper (9.3.1)
├── BUILDING.md                 # Local build, signing & troubleshooting guide
├── CHANGELOG.md                # Release history
├── CODE_OF_CONDUCT.md
├── CONTRIBUTING.md
├── GITHUB_WORKFLOW.md          # Google AI Studio + GitHub + Release workflow
├── PROTOCOL.md                 # Relay local protocol specification (v1)
├── SECURITY.md                 # Vulnerability reporting & public repo security
├── build.gradle.kts
├── firebase.json               # Local Firestore emulator config
├── firestore.rules             # Firestore security rules
├── firestore.test.js           # Firestore security rules test suite
├── gradle.properties
├── metadata.json               # Google AI Studio platform metadata
└── settings.gradle.kts
```

---

## Quick Start

1. Download the latest APK from [GitHub Releases](../../releases), or build locally following [BUILDING.md](BUILDING.md).
2. For Google AI Studio editing, GitHub Actions CI, signing secrets, and automated release publishing, see [GITHUB_WORKFLOW.md](GITHUB_WORKFLOW.md).

---

## Contributing

Contributions are welcome! Please review [CONTRIBUTING.md](CONTRIBUTING.md) and [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) before opening a pull request.

## Security

Please report security issues privately following [SECURITY.md](SECURITY.md).

## License

**Pending selection.** No open-source license has been added yet. Until the repository owner chooses a license (for example MIT, Apache-2.0, or GPL-3.0) and adds a `LICENSE` file, all rights are reserved.
