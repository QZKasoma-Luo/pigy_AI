# pigy v1 plan

Work started after this plan was approved on 2026-11-11. The progress table below is updated at the end of every milestone.

## Progress

| Milestone | Status |
|---|---|
| M0 Foundation | Done (2026-11-11; CI passed after the first push) |
| M1 Security foundation | Code complete (2026-11-12) and verified on the emulator; the owner still needs to test it on the demo device |
| M2 Notes | Not started |
| M3 Document scanning to PDF | Not started |
| M4 Reminders | Not started |
| M5 Polish and presentation | Not started |

## Agreed decisions

- **Demo device:** Samsung S25 Edge with Google Play services.
- **Scanner:** ML Kit Document Scanner. Devices without Google Play services are left for a later version; the scanner sits behind a replaceable interface for that reason.
- **App and package name:** the app is pigy, package `io.github.qzkasomaluo.pigyai`.
- **Local first:** anything that can be done with a command or script runs on the local machine; when a screenshot needs reviewing, the implementation agent looks at it with deepseek-flash.
- **Languages:** the UI is primarily English with Simplified Chinese; the README is English; the explainers were written in Chinese and translated to English.
- **Cadence:** if the owner can reply once a day, the work takes about two weeks. The recommendation is to freeze features on 6 December, then only fix bugs and rehearse, leaving a month before January interviews.
- **Ask before acting:** pushing, deleting, new permissions outside the allowlist, changing minSdk, and touching the signing key.
- **Division of work (adjusted 2026-11-11):** the hub produces the design, architecture and task cards, and owns acceptance; the implementation agent writes all the code, including build configuration and the manifest. Acceptance uses the local gate and the emulator. The "Who" column in the steps below follows this rule.

## Plan overview

pigy_AI v1 is a fully offline Android app: scan documents into encrypted PDFs, reminders, and notes. All three features share one foundation — fingerprint unlock plus local encryption — built with Kotlin, Jetpack Compose and MVVM, with no backend.

- **Effort:** six milestones, about 37–53 hours for the planning and implementation agents combined. This was a task-based estimate, recalibrated after M0 against actual speed.
- **Cadence:** if the owner can reply once a day, the work takes about two weeks. Freeze features on 6 December, then only fix bugs and rehearse, leaving a month before January interviews.
- **Order:** build the encryption foundation first, because all three features store data in it and adding encryption later would mean a rewrite. Notes are the simplest feature, so they come first and establish the MVVM pattern and testing approach.

## What v1 includes

| Feature | In v1 | Not in v1 |
|---|---|---|
| Document scanning to PDF | Multi-page scanning with automatic edge detection, cropping and filters; encrypted storage; a document library (thumbnails, rename, delete, search); in-app preview; share or save as PDF | OCR, editing pages after import, cloud sync |
| Reminders | Create, edit and delete; one-off, daily and weekly; a notification at the scheduled time with Complete and Snooze actions; restored after a reboot; notifications hide their content by default | Location reminders, calendar sync, subtasks |
| Notes | List, create, autosave while editing, undoable delete, search, pinning | Rich text, attachments, tags and folders |
| Shared | First-run onboarding, fingerprint or device-credential unlock, auto-lock after a timeout in the background, settings, dark mode; every screen handles empty, loading and error states | Accounts, networking, analytics |

## Technology choices

- **Architecture:** single activity, Compose (Material 3), Navigation Compose; ViewModels expose immutable UI state through `StateFlow`; Hilt for dependency injection; packages split into `core/` and `feature/<feature>/`. These follow the conventions already in [CLAUDE.md](../CLAUDE.md).
- **Versions:** current stable versions: AGP 9.5, Kotlin 2.4, compileSdk and targetSdk 37 (Android 17). Exact versions were pinned in the version catalog during M0.
- **minSdk 30 (Android 11):** keys that require authentication on every use and accept either a fingerprint or the device credential are fully supported only from this version, so pinning minSdk here avoids a set of compatibility branches.

## How security and privacy work

- **Unlock bound to a key.** All data is encrypted with a random master key, which is itself wrapped by a key in the Android Keystore; on a physical device that key is held by the secure hardware. The wrapping key requires fingerprint or device-credential verification before every use. The fingerprint is therefore not a UI switch: without verification the Keystore refuses the operation and the data cannot be decrypted.
- **Storage.** Notes and reminders live in a Room database encrypted as a whole by SQLCipher; scanned files are encrypted with Tink streaming AEAD and stored in the app's private directory. The deprecated EncryptedSharedPreferences is not used.
- **Reminders must still fire while locked.** So only the reminder id and trigger time go into a small store that does not need a fingerprint but is still encrypted by the Keystore; titles and bodies stay in the main database.
- **Least privilege.** The target manifest has four permissions: notifications, exact alarms, re-registering alarms after boot, and biometrics.
  - No camera, storage or location; the goal is also no network permission, verified in M0.
  - The user must enable exact alarms in system settings; reminders still work without it, but may arrive a few minutes late.
  - A CI allowlist test locks this down: one extra permission fails the build.
- **Other hardening.** System backup is off; sensitive screens block screenshots by default, with a setting to turn this off for casting demos; plaintext leaves the app only when the user explicitly shares or exports it, and is deleted afterwards.
- **Threat model document.** It states what is defended against (a lost phone, someone holding the locked app, backup extraction, a malicious app on the same device) and what is not (a rooted device, memory forensics while unlocked).

## Milestones and estimates

Estimates are actual working time for the planning and implementation agents. At the end of each milestone the owner gets a report, needs to try the build once and read the explainer — about 20–30 minutes; extra requests are called out separately.

### M0 Foundation (4.5–7 hours)

Done when: compilation, unit tests and lint pass locally and in CI; the app opens on the emulator with three empty tabs.
Owner action: approve the cleanup and the first push.

| Step | Who | Estimate |
|---|---|---|
| 0.1 Install the development environment and generate the Gradle wrapper | Hub, using a local script | 0.5–1 hour |
| 0.2 Clean up old files, rewrite [CLAUDE.md](../CLAUDE.md), add `.gitignore` | Hub | 0.5 hour |
| 0.3 Project skeleton: build configuration, Hilt, navigation, three empty tabs, theme | Hub: build and navigation; Implementation agent: screens | 1.5–2.5 hours |
| 0.4 Validate the scanner: does it run, and which permissions the merged manifest gains | Hub | 0.5–1 hour |
| 0.5 Quality guardrails: test framework, permission allowlist test, GitHub Actions | Hub: CI; Implementation agent: tests | 1–1.5 hours |
| 0.6 First push; confirm CI passes | Hub | 0.5 hour |

Step 0.1 installs the following, all from Homebrew, the official Gradle site or Google's official SDK repository:

- JDK 21, which the test libraries need on newer system versions.
- Gradle, used only to generate the wrapper.
- Android SDK platform 37, build-tools, an emulator and a system image.

Expect a few GB; the exact size goes into the report after installation.

### M1 Security foundation (8–11 hours)

Done when: the database cannot be opened without unlocking, proven by tests; the database file pulled from the device is ciphertext; fingerprint unlock and timeout auto-lock work on the emulator.
Owner action: try fingerprint unlock once on the demo device.

Key points from the design (step 1.1); the full document is [SECURITY_DESIGN.md](SECURITY_DESIGN.md):

- **Two-level keys.** The Keystore key requires user verification for every use and only unwraps a random master key; the database and file keys are derived from the master key with HKDF and live in memory only while unlocked.
- **The system prompt is the platform `BiometricPrompt`.** With minSdk 30, the compatibility code in AndroidX Biometric is unnecessary; its stable release also requires `FragmentActivity` and brings the deprecated `USE_FINGERPRINT` permission into the manifest.
- **The database goes through the `SQLiteDriver` interface.** Room 3 supports only this interface, and SQLCipher 4.20 ships a matching driver. Room itself arrives with the first table in M2.
- **How the done criterion is met.** M1 has no business tables yet, so "the database is ciphertext" is proven with an instrumented test on the emulator: create a database with a key derived from the vault, fail to open it with another key, and find no plaintext in the database file. After M2 has real note data, check again against real data.

Actual result (2026-11-12):

- About 4.5 hours (planned 8–11). Later milestones are estimated at half the planned value.
- Step 1.4 was split into two task cards, logic and UI, for five cards in total; each was accepted after one review round.
- 154 unit tests, 9 instrumented tests; both emulator walkthrough scripts, `scripts/e2e-applock.sh` (13 steps) and `scripts/e2e-settings.sh` (10 steps), pass.
- Two permissions: `USE_BIOMETRIC` and the in-app broadcast permission bundled with AndroidX.
- Explainer: [explainers/01-security-design.md](explainers/01-security-design.md).

Pending the owner's checks on the demo device (S25 Edge):

1. First-time setup and unlock: both fingerprint and screen-lock credential work.
2. The value shown for "Key protection" in Settings (expected: StrongBox).
3. With auto-lock set to "Immediately", backgrounding and returning should unlock normally, without locking again right after unlocking.
4. With the app unlocked, switch to Recents: pigy's preview is blank.

| Step | Who | Estimate |
|---|---|---|
| 1.1 Design: key hierarchy, data classification, interface contracts, first threat model | Hub | 1–1.5 hours |
| 1.2 Key hierarchy and vault state machine (pure JVM), with unit tests (round trip, tampering, wrong key) | Implementation agent writes; Hub reviews line by line | 2–3 hours |
| 1.3 Keystore implementation, encrypted database driver and encrypted file store | Implementation agent writes; Hub reviews and verifies on the emulator | 2–2.5 hours |
| 1.4 App lock: onboarding, unlock, timeout auto-lock, handling key invalidation | Implementation agent writes; Hub reviews and tests on the emulator | 2–3 hours |
| 1.5 Settings screen; "Security design" explainer | Implementation agent writes and drafts; Hub finalizes | 1 hour |

### M2 Notes (4.5–6.5 hours)

Done when: create, edit, search, pin, delete and undo all work; data survives a restart and is stored as ciphertext; the ViewModel and repository have unit tests.

| Step | Who | Estimate |
|---|---|---|
| 2.1 Data layer: entities, DAO, repository, with tests | Implementation agent | 1–1.5 hours |
| 2.2 List, search, pinning | Implementation agent | 1.5–2 hours |
| 2.3 Editing, autosave, undoable delete | Implementation agent | 1.5–2 hours |
| 2.4 Walkthrough, screenshots, "Notes" explainer | Hub: walkthrough; Implementation agent: draft | 0.5–1 hour |

### M3 Document scanning to PDF (7–10 hours)

Done when: a multi-page document can be scanned, appears in the library, opens in preview and is shared as a PDF; no plaintext scan can be found in the app's private directory.
Owner action: scan a real document on the demo device.

| Step | Who | Estimate |
|---|---|---|
| 3.1 Integrate the scanner; encrypt on import and delete plaintext temporary files, with tests | Implementation agent writes; Hub reviews | 2.5–3.5 hours |
| 3.2 Document library: list, thumbnails, rename, delete, search | Implementation agent | 2–2.5 hours |
| 3.3 Preview and export: share or save as PDF, cleaning up plaintext copies afterwards | Implementation agent writes; Hub reviews | 2–3 hours |
| 3.4 Walkthrough, screenshots, "Document scanning" explainer | Hub: walkthrough; Implementation agent: draft | 0.5–1 hour |

### M4 Reminders (6.5–9 hours)

Done when: a notification arrives at the scheduled time and can be completed or snoozed; reminders still fire after a device reboot; notifications hide their content while the app is locked.

| Step | Who | Estimate |
|---|---|---|
| 4.1 Data layer and next-trigger calculation (recurrence rules, time zones, daylight saving), with tests | Implementation agent | 1.5–2 hours |
| 4.2 Scheduling and delivery: alarms, notifications, complete/snooze, re-registration after boot, permission guidance | Implementation agent writes; Hub edits the manifest and reviews | 2.5–4 hours |
| 4.3 UI: list, create and edit | Implementation agent | 2–2.5 hours |
| 4.4 Walkthrough, screenshots, "Reminders" explainer | Hub: walkthrough; Implementation agent: draft | 0.5 hour |

### M5 Polish and presentation (6–9.5 hours)

Done when: the README is complete and the CI badge is green; the owner can walk through the whole flow in five minutes with the demo script.
Owner action: read the README and rehearse with the script, about 1–2 hours.

| Step | Who | Estimate |
|---|---|---|
| 5.1 End-to-end walkthrough and bug fixing: all states, dark mode, rotation, recovery after process death; M1 polish items (below) | Hub lists issues; Implementation agent fixes | 2–3 hours |
| 5.2 Strengthen tests and add a coverage report; add secret scanning to CI | Implementation agent writes; Hub reviews | 1–2 hours |
| 5.3 Finalize the README, architecture and security documents | Hub leads; screenshots via adb scripts, with the implementation agent (flash) reviewing images when needed | 2–3 hours |
| 5.4 Demo script, demo data, backup demo video, rehearsal | Hub | 1–1.5 hours |

M1 polish items:

- Return to the tab the user left after unlocking (currently it always returns to Documents).
- A settings switch can drop the second tap when tapped twice very quickly.
- An automated walkthrough for fingerprint unlock (currently manual only).
- Run the walkthrough scripts against a release build (after R8).
- Two visual issues on Settings: the value to the right of "Key protection" sits lower than the title and does not align with the "Auto-lock" row; in the auto-lock dialog, the radio button and its label are too tight.

## Division of work

| Role | Responsibility |
|---|---|
| Hub (planning agent) | Design, architecture and interface contracts; writes task cards; reviews every diff; reruns the gate and emulator checks locally; merges; milestone reports; finalizes documents |
| Implementation agent (spoke) | Writes all the code on its own branch from the task cards: features, tests, build configuration, dependencies, manifest, navigation, dependency injection; drafts explainers. Uses deepseek-v4-pro with max effort by default, and deepseek-flash for small jobs and reviewing screenshots |
| Owner | Approves the plan and decisions; authorizes deletions, pushes and new permissions; tries each milestone once and reads the explainer; provides the demo device |

- Every task card states its goal, the files it may change and its acceptance criteria. Only one person changes code at a time.
- The gate is `./gradlew assembleDebug testDebugUnitTest lintDebug verifyDebugPermissions verifyReleasePermissions`; nothing merges unless all of it passes.
- The hub reviews every line of encryption and key code. A card gets at most two review rounds; after that the hub stops and asks the owner.

## Quality, presentation and explainers

- **Tests:** unit tests cover the critical logic: encryption round trips and tamper detection, the lock state machine, reminder time calculation, the scan import flow, and the ViewModel and repository for each of the three features.
- **CI:** every push builds, runs unit tests and lint, and checks the permission allowlist and accidental committed secrets. Secret scanning is planned for M5.
- **README:** written in English, with screenshots, an architecture diagram, feature descriptions, a permission table, a security design summary, build instructions and a CI badge.
- **Explainers:** one per milestone in `docs/explainers/`. Five fixed parts: 30-second version, design and data flow, why this design and what was rejected, likely follow-up questions, and where the key code lives. Written in English (translated from the original Chinese), with key terms and a short English walkthrough.

## Main risks

- **The scanner depends on Google Play services.** The module downloads once on first use, which may not work on the emulator. This was validated in M0; if it had not worked, a fallback would have been used.
- **The toolchain is new.** Hilt's compatibility with Kotlin 2.4 is not officially documented; M0 smoke-tested it, and a one-version rollback was the fallback.
- **Keys that accept a fingerprint or the device credential may have compatibility issues on some devices.** M1 checks this on the owner's demo device.
- **Removing the phone's screen lock permanently invalidates the key.** This is by system design and the data cannot be recovered. The app shows a clear message instead of crashing, and the threat model documents it.
