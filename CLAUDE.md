# Project guide (read by the hub and by every spoke)

This Android app is built in hub-and-spoke mode. The hub (Claude Fable 5.1) plans the work, owns the
contracts and build files, writes tickets and reviews. Spokes (DeepSeek) each implement one ticket in
their own git worktree. Tickets live in `hub/tickets/`; the hub's playbook is `.claude/skills/hub/SKILL.md`.

> Edit "Stack" and "Layout" to match your project before the first real ticket.

## Stack
- Kotlin, Jetpack Compose with Material 3, single Activity, Navigation Compose
- MVVM with unidirectional data flow: composable → ViewModel (`StateFlow<UiState>`) → repository interface → data source
- Hilt for dependency injection; coroutines and Flow; Room for structured data; DataStore for preferences
- Every dependency version lives in `gradle/libs.versions.toml`

## Layout
- `app/src/main/java/<base-package>/core/`: shared models, repository interfaces, design system, utilities
- `app/src/main/java/<base-package>/feature/<feature>/`: one package per feature, split into `ui/` and `data/` as needed
- Unit tests mirror the main tree under `app/src/test/java/`

## Code rules
- UI state is an immutable `data class` or `sealed interface`. ViewModels expose `StateFlow`; screens collect it with `collectAsStateWithLifecycle()`.
- Composables are stateless where possible (hoist state); every screen-level composable has a `@Preview`.
- Handle loading, empty and error states explicitly.
- No blocking work on the main thread. Inject `CoroutineDispatcher`s instead of hard-coding `Dispatchers.IO`.
- User-facing text goes in `res/values/strings.xml`.
- Unit tests use JUnit 4 and `kotlinx-coroutines-test`; prefer hand-written fakes to mocking libraries.
- Only the hub edits Gradle files, `gradle/libs.versions.toml` and `AndroidManifest.xml`, or adds dependencies.

## Verify
`hub/gate.sh .` runs `./gradlew assembleDebug testDebugUnitTest lintDebug`. Nothing is merged unless it passes.
