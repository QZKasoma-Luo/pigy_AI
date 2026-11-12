# pigy

An offline-first Android app for three everyday jobs: scanning documents to PDF, reminders and
notes. Everything stays on the device.

> **Status: milestone M1 done.** The app shell, build, CI and the whole security core are in
> place: a hardware-held key protects everything stored on the device, and the app locks itself
> with the system biometric or screen-lock verification. The features themselves (notes, scanner,
> reminders) are being built milestone by milestone. The roadmap and current progress are in
> [docs/PLAN.md](docs/PLAN.md) (written in Chinese), the security design in
> [docs/SECURITY_DESIGN.md](docs/SECURITY_DESIGN.md).

## Principles

- **Offline first, no backend.** No account, no analytics, no server.
- **Key-store-enforced app lock.** Content is readable only after the system has verified the
  user for that one unlock; the lock is enforced by the Android Keystore, not by a screen that
  could be skipped. See [docs/SECURITY_DESIGN.md](docs/SECURITY_DESIGN.md).
- **Least privilege.** Every permission in the merged manifest, including those brought in by
  libraries, must be listed in [app/permissions-allowlist.txt](app/permissions-allowlist.txt).
  The build fails on any difference.
- **No silent copies.** System backup and device-to-device transfer are switched off for app data.

## Tech stack

Kotlin, Jetpack Compose (Material 3), MVVM with unidirectional data flow, Hilt, Navigation Compose,
coroutines and Flow, SQLCipher, Tink. Conventions are in [CLAUDE.md](CLAUDE.md), the structure in
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Build and verify

Requirements: JDK 17 or newer and the Android SDK (platform 37).

```bash
./gradlew assembleDebug        # APK in app/build/outputs/apk/debug/
./gradlew testDebugUnitTest lintDebug verifyDebugPermissions verifyReleasePermissions
```

The same commands run in GitHub Actions on every push ([workflow](.github/workflows/ci.yml)).

On a local emulator, additionally:

```bash
./gradlew connectedDebugAndroidTest   # instrumented tests: Keystore + SQLCipher on the device
bash scripts/e2e-applock.sh           # 13-step walkthrough of the whole lock lifecycle
bash scripts/e2e-settings.sh          # 10-step walkthrough of the settings screen
```

Both walkthrough scripts need a booted emulator with the screen lock PIN set to `1234`; they
reinstall the debug build themselves and restore the PIN on exit.
