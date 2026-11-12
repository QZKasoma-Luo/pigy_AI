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
- `app/src/main/java/io/github/qzkasomaluo/pigyai/core/`: shared models, repository interfaces, design system, utilities
- `app/src/main/java/io/github/qzkasomaluo/pigyai/feature/<feature>/`: one package per feature, split into `ui/` and `data/` as needed
- Unit tests mirror the main tree under `app/src/test/java/`

## Code rules
- UI state is an immutable `data class` or `sealed interface`. ViewModels expose `StateFlow`; screens collect it with `collectAsStateWithLifecycle()`.
- Composables are stateless where possible (hoist state); every screen-level composable has a `@Preview`.
- Handle loading, empty and error states explicitly.
- No blocking work on the main thread. Inject `CoroutineDispatcher`s instead of hard-coding `Dispatchers.IO`.
- User-facing text goes in `res/values/strings.xml`.
- Unit tests use JUnit 4 and `kotlinx-coroutines-test`; prefer hand-written fakes to mocking libraries.
- Gradle files, `gradle/libs.versions.toml` and `AndroidManifest.xml` change only in dedicated, reviewed commits. A new dependency or permission needs a stated reason, and a new permission must also be added to `app/permissions-allowlist.txt`.

## Verify
`./gradlew assembleDebug testDebugUnitTest lintDebug verifyDebugPermissions verifyReleasePermissions`
must pass before anything is merged.
