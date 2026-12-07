# Project guide

pigy is an offline-first Android app: document scanning to PDF, reminders and notes, all stored
encrypted on the device. This file holds the conventions for every change. The roadmap is in
`docs/PLAN.md` and the architecture in `docs/ARCHITECTURE.md`.

## Stack
- Kotlin, Jetpack Compose with Material 3, single Activity, Navigation Compose
- MVVM with unidirectional data flow: composable → ViewModel (`StateFlow<UiState>`) → repository interface → data source
- Hilt for dependency injection; coroutines and Flow; Room for structured data; DataStore for preferences
- Every dependency version lives in `gradle/libs.versions.toml`

## Layout
- `app/src/main/java/io/github/qzkasomaluo/pigyai/core/`: shared models, repository interfaces, design system, utilities, and the whole security core (`security/`, `settings/`, `appinfo/`, `di/`)
- `app/src/main/java/io/github/qzkasomaluo/pigyai/feature/<feature>/`: one package per feature, split into `ui/` and `data/` as needed
- Unit tests mirror the main tree under `app/src/test/java/`; instrumented tests under `app/src/androidTest/java/`

## Security

The vault, the key hierarchy and the app lock follow [docs/SECURITY_DESIGN.md](docs/SECURITY_DESIGN.md).
Its "Rules for code" section is binding: key material lives in `SecretBytes` (or a `ByteArray`
overwritten in `finally`), plaintext is written to disk only for an export the user asked for,
anything opened with session keys is registered with the session, and a new primitive, parameter
or key needs a line in that document in the same change.

## Code rules
- UI state is an immutable `data class` or `sealed interface`. ViewModels expose `StateFlow`; screens collect it with `collectAsStateWithLifecycle()`.
- Composables are stateless where possible (hoist state); every screen-level composable has a `@Preview`.
- Handle loading, empty and error states explicitly.
- No blocking work on the main thread. Inject `CoroutineDispatcher`s instead of hard-coding `Dispatchers.IO`.
- User-facing text goes in `res/values/strings.xml`.
- Unit tests use JUnit 4 and `kotlinx-coroutines-test`; prefer hand-written fakes to mocking libraries.
- Gradle files, `gradle/libs.versions.toml` and `AndroidManifest.xml` change only in dedicated, reviewed commits. A new dependency or permission needs a stated reason, and a new permission must also be added to `app/permissions-allowlist.txt`.

## Language and commits
- Documentation, code comments and commit messages are in English. The only Chinese text in the tree is `app/src/main/res/values-zh-rCN/strings.xml`.
- Commit subjects use conventional prefixes (`feat:`, `fix:`, `docs:`, `chore:`); commit messages contain no CJK characters.
- Refer to people and agents by role (`the owner`, `the hub`, `the implementation agent`). Do not commit personal nicknames, persona prompts, roleplay text or interjections.
- The Simplified Chinese localization in `app/src/main/res/values-zh-rCN/strings.xml` uses professional Chinese and keeps every key and meaning aligned with the English default.

## Verify
`./gradlew assembleDebug testDebugUnitTest lintDebug verifyDebugPermissions verifyReleasePermissions`
must pass before anything is merged.

Changes that touch the vault, the keys, the app lock or the settings screen also run
`./gradlew connectedDebugAndroidTest`, then `bash scripts/e2e-applock.sh` and
`bash scripts/e2e-settings.sh` on a local emulator or a real device. The emulator needs the screen
lock PIN `1234`; the scripts type it and restore it. A real device only runs with
`PIGY_E2E_REAL_DEVICE=1`: the scripts never read or change its screen lock, wait for a manual
authentication at every system verification prompt, and skip the two steps that remove the screen
lock. Set `ANDROID_SERIAL` when more than one device is connected.
`bash scripts/tests/e2e-safety-test.sh` checks both scripts offline against a fake adb.
