# Architecture

Kept short and current. It describes what exists today; planned work is in [PLAN.md](PLAN.md).

## App

pigy is a single-module, single-Activity Android app for scanning documents to PDF, reminders and
notes. It has no backend: all data stays on the device. Everything the user stores is encrypted;
see [SECURITY_DESIGN.md](SECURITY_DESIGN.md).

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
| `ui/` | App shell: bottom bar, session navigation graph, root gate | `core/`, `feature/*` |
| `core/navigation/` | Route keys, the list of top-level tabs, gate routes | nothing app-specific |
| `core/designsystem/` | Compose theme | nothing app-specific |
| `core/di/` | Qualifiers and dispatchers shared by every module | coroutines |
| `core/appinfo/` | Installed-app facts (version name) | Android framework |
| `core/settings/` | Plaintext, non-sensitive app-lock settings (DataStore) | DataStore |
| `core/security/keystore/` | The hardware-held key-encryption key | Android Keystore |
| `core/security/crypto/` | Key derivation, secret byte buffers, wrapped-key format | Tink, JCE |
| `core/security/storage/` | SQLCipher driver and encrypted file store | SQLCipher, Tink |
| `core/security/vault/` | The vault state machine and sessions | `core/security/*` |
| `core/security/applock/` | Lock orchestration and the auto-lock timer | `core/security/*`, `core/settings` |
| `core/security/auth/` | The system verification prompt | Android framework |
| `core/security/di/` | Security Hilt bindings | `core/security/*` |
| `feature/applock/` | Onboarding, unlock and invalidated screens | `core/security/*`, `core/settings` |
| `feature/settings/` | The settings screen | `core/settings`, `core/security/*` |
| `feature/documents/` | Scanned documents (placeholder until M3) | `core/` |
| `feature/reminders/` | Reminders (placeholder until M4) | `core/` |
| `feature/notes/` | Notes (placeholder until M2) | `core/` |

Features never depend on each other; anything shared moves to `core/`.

## Gate navigation and the session

The root `NavHost` (`ui/PigyRoot.kt`) has one destination per vault state. A `LaunchedEffect`
keeps the graph in sync: whenever the vault state changes, the graph navigates to the matching
gate route and pops everything else. Content lives only inside the `SessionRoute` destination,
which composes the shell (`ui/PigyApp.kt` with the bottom bar and its own `NavHost`) and is
guarded by `vaultState is VaultState.Unlocked`.

```mermaid
flowchart TD
    L["Loading"] --> O["Onboarding (Uninitialized)"]
    L --> U["Unlock (Locked)"]
    L --> I["Invalidated"]
    O -- "setup" --> S["Session (Unlocked)"]
    U -- "unlock" --> S
    S -- "lock" --> U
    U -- "key gone or wrapped key corrupt" --> I
    I -- "reset" --> O
```

This structure buys one property: when the vault locks, the session destination is popped, so
every ViewModel and decrypted state inside it is cleared; content cannot draw while locked. The
settings screen is a destination of the session's own graph, so it is inside the session and
vanishes with it. The bottom bar shows only on the three top-level tabs.

## Build and verification

- Versions live in `gradle/libs.versions.toml`. The Gradle distribution and the wrapper are pinned
  by SHA-256.
- `verifyDebugPermissions` / `verifyReleasePermissions` compare the merged manifest with
  `app/permissions-allowlist.txt`, so a library cannot add a permission unnoticed.
- CI (`.github/workflows/ci.yml`) runs build, unit tests, lint and the permission check on every
  push, with read-only repository access and actions pinned to commits.
- Instrumented tests and the two walkthrough scripts (`scripts/e2e-applock.sh`,
  `scripts/e2e-settings.sh`) run locally on the emulator; see [CLAUDE.md](CLAUDE.md).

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
- 2026-11-12: **Two-layer keys (envelope encryption).** A hardware-held key that requires user
  verification for every use wraps a random master key; the database and file keys are derived from
  the master key. Rationale: a Keystore key cannot encrypt a database page by page, and one
  authorised operation per unlock keeps the user out of the loop afterwards.
- 2026-11-12: **The platform `BiometricPrompt`, not AndroidX Biometric.** With minSdk 30 none of
  the AndroidX compatibility code applies; the stable AndroidX release also requires a
  `FragmentActivity` and adds the deprecated `USE_FINGERPRINT` permission.
- 2026-11-12: **SQLCipher through the `SQLiteDriver` API.** Room 3 only supports `SQLiteDriver`,
  and SQLCipher 4.20 ships one; the raw-key form skips the passphrase KDF for an already-random
  derived key.
- 2026-11-12: **Synchronous lock.** `Vault.lock()` flips the state before it returns and tears the
  session down afterwards on the IO dispatcher, so content can never draw for one frame while the
  vault is locked.
- 2026-11-12: **The session is a navigation scope.** Content lives inside one `SessionRoute`
  destination; locking pops it, which clears the decrypted ViewModels along with the keys.
