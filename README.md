# pigy

An offline-first Android app for three everyday jobs: scanning documents to PDF, reminders and
notes. Everything stays on the device.

> **Status: work in progress.** The app shell, build and CI are in place; the features are being
> built milestone by milestone. The roadmap and current progress are in
> [docs/PLAN.md](docs/PLAN.md) (written in Chinese).

## Principles

- **Offline first, no backend.** No account, no analytics, no server.
- **Least privilege.** Every permission in the merged manifest, including those brought in by
  libraries, must be listed in [app/permissions-allowlist.txt](app/permissions-allowlist.txt).
  The build fails on any difference.
- **No silent copies.** System backup and device-to-device transfer are switched off for app data.

## Tech stack

Kotlin, Jetpack Compose (Material 3), MVVM with unidirectional data flow, Hilt, Navigation Compose,
coroutines and Flow. Conventions are in [CLAUDE.md](CLAUDE.md), the structure in
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Build and verify

Requirements: JDK 17 or newer and the Android SDK (platform 37).

```bash
./gradlew assembleDebug        # APK in app/build/outputs/apk/debug/
./gradlew testDebugUnitTest lintDebug verifyDebugPermissions verifyReleasePermissions
```

The same commands run in GitHub Actions on every push ([workflow](.github/workflows/ci.yml)).
