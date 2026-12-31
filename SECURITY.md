# Security Policy

## Reporting a Vulnerability

Please **do not** open a public GitHub issue for security vulnerabilities, especially issues affecting Relay's local encryption, pairing handshake, Firestore security rules, or release signing pipeline.

Instead, report suspected vulnerabilities privately using **GitHub Security Advisories** (**Security → Advisories → Report a vulnerability**) once enabled on the repository.

Please include:
- A clear description of the issue and potential impact.
- Affected Relay version / commit / feature area.
- Minimal steps to reproduce (proof of concept without real user data).

## Public Repository Security Practices

- **Never commit secrets:** API keys, signing keystores (`.jks`, `.keystore`, `debug.keystore.base64`), `.env` files, passwords, and tokens are blocked by `.gitignore`.
- **Production signing:** Official releases are signed exclusively inside GitHub Actions using repository secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_STORE_PASSWORD`, `ANDROID_KEY_PASSWORD`) and verified with `apksigner`.
- **Pull request isolation:** CI builds triggered by pull requests never receive release signing secrets and run with read-only permissions.
- **Firebase client config note:** `app/google-services.json` and `app/src/main/res/values/firebase_applet_config.xml` contain client-side Firebase project identifiers (not admin credentials). If you publish this repository publicly with Firebase enabled, restrict the Android API key in Google Cloud Console to package name `com.aistudio.relaymesh.vqkxzm` and your app's SHA-1 certificate fingerprint(s).
- **Least-privilege permissions:** Relay uses Android Photo Picker and Storage Access Framework (`OpenDocument`) rather than broad storage permissions, and gates offline Quick Share and pairing behind explicit user approval.
- **Local cryptography:** Offline peer sessions use ECDH P-256 key agreement, SHA-256 derivation, AES-256-GCM authenticated encryption, and sliding-window replay protection (documented in [PROTOCOL.md](PROTOCOL.md)).

## Supported Versions

| Version | Supported |
| --- | --- |
| Latest release (`1.0`) | Yes |
| Older builds | No |
