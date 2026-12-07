# M0 explainer: project foundation

This step shipped no features. It built the gate that every later line of code has to pass: a compiling app shell, a permission allowlist check, and CI. In an interview it answers a class of questions: **How do you make security and quality a property of the build rather than of discipline?**

## 30-second version

> I built the foundation before writing features. The app is a single-module Compose project with three bottom tabs. I wrote a Gradle task that compares the permissions in the final merged manifest against an allowlist and fails the build on any difference. It paid off when I added Google's scanner library: that library quietly pulled in a network permission through a transitive dependency, and the check caught it. CI runs the build, unit tests, lint and this check on every push.

Short English version:

> Before any feature, I built the guard rails. A Gradle task compares the permissions in the merged manifest against an allowlist and fails the build on any difference. It paid off immediately: when I added Google's document scanner, a transitive telemetry library tried to bring in `INTERNET`, and the build caught it. CI runs build, unit tests, lint and this check on every push.

## What was built

- **App shell.** Single activity, Compose and Material 3, three bottom tabs with an empty state on each; light and dark themes.
- **Permission allowlist check.** Two Gradle tasks, `verifyDebugPermissions` and `verifyReleasePermissions`.
- **Backup off.** App data does not go into cloud backup and is excluded from device-to-device transfer.
- **CI.** GitHub Actions runs the build, unit tests, lint and the permission check on every push.
- **Two supply-chain pins.** The Gradle distribution is verified by SHA-256; the actions used by CI are pinned to specific commits.

## Why it is built this way

### Permission allowlist: the target is dependencies, not your own code

When Android packages an app, it merges the manifests of every dependency into the app's manifest. If a library declares a permission in its own manifest, the app gets that permission even though the app's own `AndroidManifest.xml` does not change by a single character. Reviewing only the manifest you wrote is therefore not enough.

This check reads the **merged** manifest and compares it with `app/permissions-allowlist.txt`:

- A permission in the manifest but not in the allowlist: the build fails and names the permission.
- A permission in the allowlist but no longer in the manifest: also fails. This keeps the allowlist from becoming a stale list.
- Every new line must carry a reason in the same commit.

**One real catch.** When I tried the ML Kit document scanner, the build reported two permissions outside the allowlist: `INTERNET` and `ACCESS_NETWORK_STATE`. The merged report traced them to `com.google.android.datatransport:transport-backend-cct`, a Google component for uploading usage telemetry that the scanner pulled in indirectly.

The fix (validated on a spike branch; production integration is in M3):

1. Remove both permissions with `tools:node="remove"`. With no network permission, no code in the process can make a network request, including third-party libraries.
2. Remove the telemetry transport registration as well, so events are dropped at the entry point instead of queueing in the app's database.

On an Android 17 emulator: the app holds no network permission and still completed a full scan, returning a one-page PDF and one JPEG; the log shows `Transport backend 'cct' is not registered`; the telemetry event database has zero rows. The scanner UI is unaffected because it runs in the Google Play services process, not in our app.

**One thing this also uncovered.** Scan results are plaintext files in the app's own cache directory, `cache/mlkit_docscan_ui_client/`. So when M3 integrates the scanner, the import must encrypt the files into the vault and delete these plaintext copies immediately.

### Backup off: `allowBackup="false"` is not enough

Since Android 12, device-to-device transfer during phone setup is no longer controlled by `allowBackup`. So in addition to `allowBackup="false"`, the app has data-extraction rules that exclude every directory from cloud backup and device-to-device transfer. Android 11 does not understand the new rules, so `fullBackupContent="false"` covers it there. Lint checks this.

### CI: least privilege, pinned to commits

- The workflow declares only `contents: read`. It needs to read the code, not write to the repository.
- Third-party actions are referenced by commit hash, not by a tag such as `v7`. A tag can be moved to point at different code; a hash cannot.
- `setup-gradle` verifies `gradle-wrapper.jar`; `gradle-wrapper.properties` records the distribution's SHA-256, so a swapped download fails immediately.

### A few version choices

- **AGP 9.5 compiles Kotlin itself.** The `kotlin-android` plugin is not applied.
- **KSP 2.3.15.** 2.3.14 fixed the concurrency regression that 2.3.13 introduced (upstream issue 3286), so the pin to 2.3.12 is gone.
- **Navigation Compose, not Navigation 3.** Three tabs and a few detail screens do not need a hand-managed back stack.
- **minSdk 30.** The reason is in the M1 explainer: the security-related key features are complete only from Android 11.

## Likely follow-up questions

**"Why not just trust dependencies?"**
It is not about trust; it is about visibility. A library can add a permission in a patch release, and without the check you only find out on a user's phone.

**"Won't third-party libraries crash without network permission?"**
That is exactly why it was tested on a device. Removing only the permissions still schedules the upload task, which then fails. So the telemetry transport registration is removed too, and events are dropped at the entry point. The test showed no crash and no security exception.

**"What does this check miss?"**
It only checks permissions. It does not check exported components, and it cannot control what happens inside the Google Play services process. The first gap can be closed later with a similar check; the second is documented in the threat model as an explicit trust assumption.

**"The scanner depends on Google Play services. Is the app still offline?"**
The scan module downloads once through Google Play services on first use; that is the cost of this approach. After the download, scanning runs locally, and the app itself never has a network permission.

**"Isn't `allowBackup="false"` enough?"**
See above: since Android 12, device-to-device transfer ignores that switch.

## Where the key code lives

| What | Where |
|---|---|
| Permission check task | `VerifyPermissionsTask` in `app/build.gradle.kts` |
| Allowlist | `app/permissions-allowlist.txt` |
| Backup settings | `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/data_extraction_rules.xml` |
| CI | `.github/workflows/ci.yml` |
| Gradle checksum | `gradle/wrapper/gradle-wrapper.properties` |
| App shell and tabs | `ui/PigyApp.kt`, `core/navigation/TopLevelDestination.kt` |
| Spike branch | `spike/mlkit-scanner` (not merged; kept as a record) |

## Key terms

merged manifest, manifest merger, transitive dependency, least privilege, permission allowlist, device-to-device transfer, supply chain, pin by commit SHA, telemetry.
