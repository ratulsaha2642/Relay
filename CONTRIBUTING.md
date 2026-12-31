# Contributing to Relay

Thank you for helping improve **Relay**!

## Development Workflow

1. Fork the repository and create a branch from `main`:
   - Features: `feat/short-description`
   - Fixes: `fix/short-description`
   - Docs / CI: `docs/short-description` or `ci/short-description`
2. Follow [BUILDING.md](BUILDING.md) to set up JDK 21 and Android SDK 37.0.
3. Keep offline, zero-internet communication working independently of Firebase and user accounts.
4. Keep changes minimal, readable, and aligned with the existing MVVM + Compose + Material 3 architecture.

## Commit Conventions

Use [Conventional Commits](https://www.conventionalcommits.org/) where helpful:
- `feat:` — new user-facing capability
- `fix:` — bug fix
- `perf:` — performance improvement
- `security:` — security fix or hardening
- `docs:` — documentation update
- `ci:` — GitHub Actions or build workflow change
- `test:` — tests

## Before Opening a Pull Request

- Run `./gradlew :app:testDebugUnitTest` and verify all tests pass.
- Run `./gradlew :app:assembleDebug` and verify the app builds cleanly.
- Do **not** commit API keys, signing keystores, `local.properties`, generated APKs/AABs, or debug logs.
- Use the PR template checklist and label your PR so `.github/release.yml` can categorize it in release notes.

## Code of Conduct

By participating, you agree to abide by our [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
