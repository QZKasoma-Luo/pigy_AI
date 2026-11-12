# Architecture

Kept short and current. It describes what exists today; planned work is in [PLAN.md](PLAN.md).

## App

pigy is a single-module, single-Activity Android app for scanning documents to PDF, reminders and
notes. It has no backend: all data stays on the device.

## Layers

Every feature follows the same one-way flow. State moves up as an immutable `UiState`, events move
down as function calls.

```mermaid
flowchart LR
    UI["Composable screen"] -- "events" --> VM["ViewModel"]
    VM -- "StateFlow of UiState" --> UI
    VM --> Repo["Repository interface (core)"]
    Repo --> Data["Data source (Room, files, system services)"]
```

## Packages

Base package: `io.github.qzkasomaluo.pigyai`

| Package | Owns | Depends on |
|---|---|---|
| `ui/` | App shell: bottom bar and navigation graph | `core/`, `feature/*` |
| `core/navigation/` | Route keys and the list of top-level tabs | nothing app-specific |
| `core/designsystem/` | Compose theme | nothing app-specific |
| `feature/documents/` | Scanned documents (placeholder until M3) | `core/` |
| `feature/reminders/` | Reminders (placeholder until M4) | `core/` |
| `feature/notes/` | Notes (placeholder until M2) | `core/` |

Features never depend on each other; anything shared moves to `core/`.

## Build and verification

- Versions live in `gradle/libs.versions.toml`. The Gradle distribution and the wrapper are pinned
  by SHA-256.
- `verifyDebugPermissions` / `verifyReleasePermissions` compare the merged manifest with
  `app/permissions-allowlist.txt`, so a library cannot add a permission unnoticed.
- CI (`.github/workflows/ci.yml`) runs build, unit tests, lint and the permission check on every
  push, with read-only repository access and actions pinned to commits.

## Decisions

- 2026-11-11: **minSdk 30.** Keys that require authentication on every use and accept either a
  biometric or the device credential are fully supported from Android 11, which removes a set of
  compatibility branches.
- 2026-11-11: **Navigation Compose with type-safe routes** rather than Navigation 3. Three tabs and
  a few detail screens do not need a hand-managed back stack, and the library is the better-known one.
- 2026-11-11: **AGP built-in Kotlin.** The `kotlin-android` plugin is not applied; AGP 9 compiles
  Kotlin itself.
- 2026-11-11: **Platform window theme.** The XML theme only styles the window before Compose draws,
  so the app does not depend on AppCompat or Material Components.
- 2026-11-11: **Backup off.** `allowBackup="false"` plus data-extraction rules that exclude every
  domain, because device-to-device transfer ignores `allowBackup` on Android 12+.
- 2026-11-11: **No network permission, even with the ML Kit scanner.** A spike showed that the
  scanner library brings in `INTERNET` through a transitive telemetry uploader. The permissions and
  the upload backend are removed in the manifest merge; a full scan still works (verified on the
  Android 17 emulator) because the scanner runs inside Google Play services. Results arrive as
  plaintext files in the app's cache directory, so M3 must encrypt them on import and delete the
  originals. The manifest rules are applied when the scanner lands in M3. Details:
  [explainers/00-project-foundation.md](explainers/00-project-foundation.md).
