# pigy

An offline-first Android app for scanning documents to encrypted PDFs, reminders and notes — built around a hardware-backed vault and the system biometric prompt.

**Status (December 2026): the plan is complete and the project setup is nearly finished; the security foundation is implemented, but the three everyday features are not built yet.**

The app currently opens to a working shell with three empty tabs, first-run onboarding, biometric or device-credential unlock, auto-lock, an invalidated-key screen and settings. The vault, key hierarchy, encrypted file store and SQLCipher driver are real code with tests. Document scanning, notes and reminders are placeholders; they are the next milestones.

| Area | State |
|---|---|
| Plan | Complete — [`docs/PLAN.md`](docs/PLAN.md) defines M0–M5, acceptance criteria and estimates |
| Build, unit tests, lint, permission allowlist, CI (M0) | Complete and passing |
| Vault, keys, app lock, settings (M1) | Implemented and verified on the emulator; four demo-device checks are still pending |
| Notes (M2) | Planned — the next milestone |
| Document scanning to PDF (M3) | Planned |
| Reminders (M4) | Planned |
| Polish, demo and final documentation (M5) | Planned |

## What works today

- A single-activity Compose app with three bottom tabs (Documents, Reminders, Notes) and a dark theme.
- First-run onboarding; app-lock setup; unlock through the platform `BiometricPrompt` with a fingerprint or the device credential.
- Auto-lock after a configurable timeout, a manual "Lock now" action, and a screen for the case where the screen lock was removed and the key is permanently invalidated.
- The security core: a Keystore-held key that requires user authentication for every use, envelope encryption of a random master key, HKDF-derived database and file keys, a Tink streaming file store, a SQLCipher database driver and session cleanup that wipes keys.
- 154 JVM unit tests and 9 instrumented tests; two emulator walkthrough scripts (13 steps for the lock lifecycle, 10 for settings).

Not built yet: saving a note, scanning a document, scheduling a reminder. The three feature packages are deliberately empty placeholders.

## How this project is built with AI coding agents

pigy is also an experiment in running a real Android project with a small AI agent team. The owner is the engineer and reviewer; **most of the code was written by AI coding agents under his direction.**

### The owner's role

The owner designed the plan, wrote and approved the task cards, directed the agents, reviewed their diffs, and made every decision that needed a human: new permissions, deletions, pushes, signing and the release scope. The git history is authored under his name; he is accountable for what lands.

### The setup: one hub, several spokes

- **Hub — Claude Code.** The main agent sees the whole project and the conversation. It owns architecture and module boundaries, writes interface contracts first, turns the plan into task cards, reviews every diff, runs the gate, integrates and merges. It does not spend its context typing boilerplate.
- **Spokes — DeepSeek models.** Each spoke implements exactly one task card in its own git worktree and branch. A card lists the files the spoke may edit; everything else is blocked by permissions and checked again after the run. Spokes are good at well-scoped implementation and weak at ambiguity and cross-cutting design, which is why the hub keeps the contracts and the review.
- **Why this split.** The hub's context is the expensive resource; it should buy design and review quality. DeepSeek models are cheaper for the bulk implementation, and the worktree plus allowed-paths boundary keeps their changes small and reviewable. The repo's early dispatcher, `hub/spoke.sh`, was built on this idea and is preserved in git history.

The first iteration ran the spokes headlessly through Claude Code's `--bare` mode pointed at DeepSeek's Anthropic-compatible endpoint; the same split now runs through the open-source DeepSeek harness. In both cases the spoke sees only its task card, the repo and the rules — never the hub's conversation.

The hub keeps Gradle files, `gradle/libs.versions.toml`, `AndroidManifest.xml`, the navigation graph, DI modules and dependency changes for itself. A spoke that needs a new interface gets it from the hub as a committed contract first.

### The loop

1. **Plan.** Start from [`docs/PLAN.md`](docs/PLAN.md). The hub splits a milestone into cards that each touch one feature or layer, stay small, and can be checked by the gate.
2. **Contract first.** If a card needs a model, interface or dependency that does not exist, the hub commits it to the base branch and makes sure it compiles before dispatching.
3. **Write the task card.** Every card has the same shape: goal, read-first files, exact contract, allowed paths, acceptance criteria and out-of-scope notes. See the template and examples below.
4. **Implement.** A DeepSeek spoke works in an isolated worktree, stays inside its allowed paths, and runs the build itself. The dispatcher commits the work, re-checks the scope, reruns the gate and writes a report.
5. **Review.** The hub reads the report, then the diff — not the whole files. It checks contract adherence, loading/empty/error states, lifecycle-aware collection, threading, whether the tests assert real behaviour, and whether anything was weakened to get green. The owner reviews the decisions that matter.
6. **Gate and merge.** The gate is build + unit tests + lint + permission allowlist. CI repeats the gate on every push and pull request. The rule is that nothing merges while it is red.
7. **Report.** At the end of a milestone the owner gets a short report, tries the build on the demo device and reads the explainer.

```mermaid
flowchart LR
    O["Owner<br/>plan · approve · review"] --> H["Claude Code hub<br/>design · contracts · review · merge"]
    H --> C["Task card<br/>goal · contract · allowed paths · acceptance"]
    C --> S1["DeepSeek spoke<br/>isolated worktree"]
    C --> S2["DeepSeek spoke<br/>isolated worktree"]
    S1 --> R["Hub review<br/>diff · scope · report"]
    S2 --> R
    R --> D{"Owner decision"}
    D -- "rework" --> C
    D -- "land" --> G["Gate + CI<br/>build · tests · lint · permissions"]
    G --> M["Merge to main"]
```

### Real examples in the repository

| Artefact | Link |
|---|---|
| The plan | [`docs/PLAN.md`](docs/PLAN.md) |
| Agent conventions | [`CLAUDE.md`](CLAUDE.md) |
| Full workflow guide (English translation) | [`docs/agent-workflow/hub-and-spoke.md`](docs/agent-workflow/hub-and-spoke.md) |
| Task-card template | [`hub/tickets/_TEMPLATE.md`](https://github.com/QZKasoma-Luo/pigy_AI/blob/41cd67dbae6ff4deb1580af80bc71c25a1e9d272/hub/tickets/_TEMPLATE.md) |
| Small task card (smoke test) | [`hub/tickets/000-smoke-test.md`](https://github.com/QZKasoma-Luo/pigy_AI/blob/41cd67dbae6ff4deb1580af80bc71c25a1e9d272/hub/tickets/000-smoke-test.md) |
| Well-scoped task card (notes ViewModel) | [`hub/tickets/_example-notes-list-viewmodel.md`](https://github.com/QZKasoma-Luo/pigy_AI/blob/41cd67dbae6ff4deb1580af80bc71c25a1e9d272/hub/tickets/_example-notes-list-viewmodel.md) |
| Spoke rules | [`hub/spoke-rules.md`](https://github.com/QZKasoma-Luo/pigy_AI/blob/41cd67dbae6ff4deb1580af80bc71c25a1e9d272/hub/spoke-rules.md) |
| Hub skill | [`.claude/skills/hub/SKILL.md`](https://github.com/QZKasoma-Luo/pigy_AI/blob/41cd67dbae6ff4deb1580af80bc71c25a1e9d272/.claude/skills/hub/SKILL.md) |
| Dispatcher | [`hub/spoke.sh`](https://github.com/QZKasoma-Luo/pigy_AI/blob/41cd67dbae6ff4deb1580af80bc71c25a1e9d272/hub/spoke.sh) |
| Deterministic gate | [`hub/gate.sh`](https://github.com/QZKasoma-Luo/pigy_AI/blob/41cd67dbae6ff4deb1580af80bc71c25a1e9d272/hub/gate.sh) |
| CI workflow | [`.github/workflows/ci.yml`](.github/workflows/ci.yml) |
| Permission allowlist | [`app/permissions-allowlist.txt`](app/permissions-allowlist.txt) |
| Permission check implementation | [`app/build.gradle.kts`](app/build.gradle.kts) (`VerifyPermissionsTask`) |

The hub-and-spoke starter kit was removed from `main` in commit [`38aebbe`](https://github.com/QZKasoma-Luo/pigy_AI/commit/38aebbec30ce5fd351334cce9bc7198c1e3caf31) once direct development became simpler. The role split, the gate and the conventions stayed; the task-card examples are preserved in history. That is why the task-card, rule and dispatcher links point at commit [`41cd67d`](https://github.com/QZKasoma-Luo/pigy_AI/commit/41cd67dbae6ff4deb1580af80bc71c25a1e9d272), where those files exist. The original Chinese guide was translated into English at [`docs/agent-workflow/hub-and-spoke.md`](docs/agent-workflow/hub-and-spoke.md); the history is intentionally not rewritten.

### Guardrails

| Guardrail | What it enforces | Where |
|---|---|---|
| Permission allowlist test | The merged manifest must match the allowlist exactly. One extra or missing permission fails the build. This caught the scanner library bringing `INTERNET` and `ACCESS_NETWORK_STATE` in through a transitive telemetry uploader. | [`app/build.gradle.kts`](app/build.gradle.kts), [`app/permissions-allowlist.txt`](app/permissions-allowlist.txt), [`docs/explainers/00-project-foundation.md`](docs/explainers/00-project-foundation.md) |
| CI | Build, unit tests, lint and both permission checks on every push and pull request. Read-only repository access; third-party actions pinned to commit SHAs. | [`.github/workflows/ci.yml`](.github/workflows/ci.yml) |
| Unit tests | Crypto round trips and tamper detection, the vault state machine, app-lock and timeout logic, settings, ViewModels. 154 tests at M1, zero failures. | `app/src/test/java/` |
| Instrumented tests | A real Android Keystore key cannot be used without verification; a SQLCipher database cannot be opened with another key and its files contain no plaintext marker. 9 tests at M1. | `app/src/androidTest/java/` |
| Emulator walkthroughs | The 13-step lock lifecycle and the 10-step settings flow, including rotation, reboot, cancellation, invalidation and reset. | [`scripts/e2e-applock.sh`](scripts/e2e-applock.sh), [`scripts/e2e-settings.sh`](scripts/e2e-settings.sh) |
| Security design rules | Key material lives in `SecretBytes`, plaintext is written only for a user-requested export, anything opened with session keys is registered with the session, and a new primitive or parameter needs a line in the design document. | [`docs/SECURITY_DESIGN.md`](docs/SECURITY_DESIGN.md), [`CLAUDE.md`](CLAUDE.md) |
| Backup off | `allowBackup="false"` plus data-extraction rules that exclude every domain, including Android 12+ device-to-device transfer. | [`AndroidManifest.xml`](app/src/main/AndroidManifest.xml), [`data_extraction_rules.xml`](app/src/main/res/xml/data_extraction_rules.xml) |
| Review discipline | The hub reviews every diff and reruns the gate; the owner approves permissions, deletions, pushes and signing. The early dispatcher also re-checked allowed paths and reran the gate instead of trusting the spoke's report. | Historical `hub/spoke.sh`, [`CLAUDE.md`](CLAUDE.md) |

CI does **not** run the instrumented tests or the walkthrough scripts; those need an emulator and run locally. Secret scanning in CI is planned for M5, not present today. The app currently requests no network permission; when the ML Kit scanner lands in M3, the manifest merger will strip its transitive `INTERNET` and `ACCESS_NETWORK_STATE` permissions, as validated in the scanner spike.

## Architecture

pigy is a single-module, single-Activity Android app. It uses Kotlin, Jetpack Compose with Material 3, Navigation Compose, MVVM with unidirectional data flow, Hilt and coroutines/Flow. State moves up as an immutable `UiState`; events move down as function calls.

```
app/src/main/java/io/github/qzkasomaluo/pigyai/
├── ui/                  # app shell, bottom bar, root gate
├── core/
│   ├── security/        # keys, vault, app lock, encrypted storage
│   ├── settings/        # non-sensitive app-lock settings (DataStore)
│   ├── navigation/      # route keys and tab list
│   ├── designsystem/    # Compose theme
│   ├── di/              # shared dispatchers and qualifiers
│   └── appinfo/         # installed-app facts
└── feature/
    ├── applock/         # onboarding, unlock, invalidated screen
    ├── settings/
    ├── documents/       # placeholder until M3
    ├── notes/           # placeholder until M2
    └── reminders/       # placeholder until M4
```

Features never depend on each other; shared code moves to `core/`. The full package table, the dependency rules and the navigation gate are in [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

The security core is layered:

1. A **KEK** in the Android Keystore (StrongBox when available, otherwise TEE) requires user authentication for every use.
2. The KEK wraps a random **master key** stored as a small encrypted file.
3. HKDF-SHA256 derives a **database key** and a **file key** from the master key.
4. SQLCipher encrypts the database; Tink streaming AEAD encrypts files in 4 KiB chunks with the file name as associated data.
5. Locking flips the vault state synchronously, pops the content destination off the back stack (destroying its ViewModels), closes the session resources and zeroes the keys.

Room is not wired yet; it arrives with M2. The SQLCipher `SQLiteDriver` is already in place so the first note table can use it directly. The non-sensitive auto-lock and screenshot settings live in a plaintext DataStore outside the vault because they must be readable while locked. The full rationale, threat model and rejected alternatives are in [`docs/SECURITY_DESIGN.md`](docs/SECURITY_DESIGN.md) and the [M1 explainer](docs/explainers/01-security-design.md).

## Build and test

Requirements: JDK 17 or newer (CI uses 21) and the Android SDK with platform 37.1.

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest lintDebug verifyDebugPermissions verifyReleasePermissions
```

That second command is the full gate: build, unit tests, lint and both permission checks. `./gradlew build` also runs the standard assemble/test/lint lifecycle; the permission checks are separate custom tasks, so use the longer command for the complete gate. CI runs the same gate on every push and pull request.

On a local emulator or a real device, additionally:

```bash
./gradlew connectedDebugAndroidTest
bash scripts/e2e-applock.sh
bash scripts/e2e-settings.sh
```

The two walkthrough scripts pick their target with `ANDROID_SERIAL`, so set it when more than one
device is connected. On an emulator they need the screen-lock PIN `1234`: they set it when it is
missing, type it into the system PIN pad and restore it on exit. On a real device they only run
with `PIGY_E2E_REAL_DEVICE=1`: they never read or change the screen lock, and they wait at every
system verification prompt until you authenticate on the device (fingerprint or screen lock). The
phone vibrates when it is time to authenticate, so wait for the cue before touching the sensor;
`PIGY_E2E_AUTH_CUE` is an optional local command such as `say authenticate` for an extra cue. The
two steps that remove the screen lock are skipped. Both modes reinstall the debug build, restore
the screen and rotation settings they change, and are not part of CI.

The safety behaviour of the two scripts is covered without a device:

```bash
bash scripts/tests/e2e-safety-test.sh
```

It runs both scripts against a fake adb and checks which commands they send.

At the end of M1 the suite was 154 unit tests and 9 instrumented tests, and both walkthrough scripts passed on the emulator. The unit-test suite currently reports 154 tests with zero failures.

## Roadmap

All items below are **planned**, not implemented.

- **M2 — Notes.** List, create, edit with autosave, search, pinning, undoable delete, and a Room database behind the SQLCipher driver. Unit tests for the repository and ViewModel.
- **M3 — Document scanning to PDF.** ML Kit Document Scanner, multi-page capture, edge detection, cropping and filters; encrypt on import and delete the scanner's plaintext cache files; a document library with thumbnails, rename, delete and search; in-app preview; share or save as PDF. No network permission; the scanner's transitive permissions and telemetry uploader are removed at manifest merge.
- **M4 — Reminders.** One-off, daily and weekly reminders; alarms and notifications with Complete and Snooze; re-registration after reboot; notification content hidden while the app is locked; the exact-alarm permission flow.
- **M5 — Polish.** The remaining M1 polish items, coverage reporting, secret scanning in CI, a release-build walkthrough, screenshots, a demo script and a final README pass.

Not planned for v1: OCR, cloud sync, accounts, analytics, location reminders, rich text, attachments, tags and folders.

## Repository map

| Path | What it is |
|---|---|
| [`docs/PLAN.md`](docs/PLAN.md) | The living plan: milestones, acceptance criteria, estimates, actual results and risks |
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | Layers, package responsibilities, navigation gate and technical decisions |
| [`docs/SECURITY_DESIGN.md`](docs/SECURITY_DESIGN.md) | Key hierarchy, threat model, code rules and rejected alternatives |
| [`docs/explainers/`](docs/explainers/) | Interview-style explainers for M0 and M1: 30-second version, design, trade-offs, likely questions, code map |
| [`docs/agent-workflow/`](docs/agent-workflow/) | English translation of the historical hub-and-spoke guide |
| [`HANDOVER.md`](HANDOVER.md) | Current state, decisions, remaining work and the English-commit rule |
| `app/src/main/java/.../core/security/` | The vault, keys, app lock and encrypted storage |
| `app/src/main/java/.../feature/` | App-lock and settings screens today; placeholders for notes, documents and reminders |
| `app/permissions-allowlist.txt` | The only permissions the merged manifest may request |
| `app/build.gradle.kts` | Includes `VerifyPermissionsTask`, the allowlist check |
| `.github/workflows/ci.yml` | The CI gate |
| `scripts/` | Emulator walkthrough scripts and the adb UI helper |

## Author and license

Qingze Luo — [@QZKasoma-Luo](https://github.com/QZKasoma-Luo).

Released under the [MIT License](LICENSE).

This is a personal portfolio project. It is not a finished product: the security foundation is built and tested, while the document scanner, notes and reminders are still the design being built toward.
