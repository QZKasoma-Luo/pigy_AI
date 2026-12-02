# Handover

Last updated: 2026-12-02
Author: Qingze Luo

This is the handoff for the next maintainer or coding agent. The README is the public entry point; this file records the current state, the decisions already made and the work that remains.

## Current state

| Area | State |
|---|---|
| Plan | Complete — `docs/PLAN.md` covers M0–M5, acceptance criteria and estimates |
| M0: build, unit tests, lint, permission allowlist, CI | Complete and passing |
| M1: vault, key hierarchy, app lock, settings | Implemented and verified on the emulator; four demo-device checks remain |
| M2: Notes | Planned — the next milestone |
| M3: document scanning to PDF | Planned |
| M4: Reminders | Planned |
| M5: polish and presentation | Planned |

- The app shell, onboarding, unlock, auto-lock, settings and invalidated-key screen work.
- The three user-facing features (notes, scanner, reminders) are placeholders and are not implemented.
- The last verification on 2026-12-02: `./gradlew build` passed; the gate passed; 154 unit tests, 0 failures; lint and both permission checks passed. The 9 instrumented tests and the two emulator walkthrough scripts were not rerun in that session because no emulator was running; the M1 record says they passed.
- `main` is the publishable branch. Publish it with a normal fast-forward push, never with force.

## Decisions

1. **No history rewrite.** The historical `HUB-SPOKE.md` in commit `41cd67d` contains Chinese. It was deleted from `main` in `38aebbe` and is intentionally left in git history. An English translation is in [`docs/agent-workflow/hub-and-spoke.md`](docs/agent-workflow/hub-and-spoke.md). The current tree has no Chinese outside `app/src/main/res/values-zh-rCN/strings.xml`.
2. **All future commits are written in English.** This covers the subject and the body. Use conventional prefixes (`feat:`, `fix:`, `docs:`, `chore:`) and keep the message concise. Do not add CJK characters to commit messages.
3. **All documentation and code comments are in English.** The only Chinese text in the tree is the Simplified Chinese string resource, which must stay for the bilingual UI.
4. **MIT License.** See [`LICENSE`](LICENSE).
5. **Publish `main` only.** The local `feat/*` branches are merged and are not needed on the remote. The local `spike/mlkit-scanner` branch is referenced by the M0 explainer; push it only if the owner wants that experiment visible.
6. **No real secrets in the repository.** The only credential-shaped string in history is the placeholder `sk-your-key-here` in `hub/deepseek.env.example` (commit `41cd67d`, deleted in `38aebbe`). Never commit `.env` files, `local.properties`, keystores, signing material or API keys.
7. **Professional tone only.** Files and commit messages refer to people and agents by role (`the owner`, `the hub`, `the implementation agent`). Personal nicknames, persona prompts, roleplay text and interjections are not part of this repository.

## Publishing

- Push: `git push origin main`. The branch is a normal fast-forward; do not use `--force`.
- Then the owner makes the repository public in GitHub settings. CI runs on every push to `main` and every pull request.
- The repository has no tags at handover time.
- If history is ever rewritten, do it before publishing, not after. All commit SHAs change, old commit and blob links break, the README links to `41cd67d` and `38aebbe` must be updated, and existing GitHub issues and pull requests are not changed by the rewrite. The owner must approve any rewrite and run the force-push.

## Remaining work

1. **Demo-device checks (M1).** On the S25 Edge: fingerprint and screen-lock unlock; the "Key protection" value (expected StrongBox); auto-lock set to "Immediately" across backgrounding; blank Recents preview while unlocked.
2. **M2 — Notes.** List, create, edit with autosave, search, pinning, undoable delete, Room behind the SQLCipher driver, repository and ViewModel tests.
3. **M3 — Document scanning to PDF.** ML Kit Document Scanner, multi-page capture, edge detection, cropping, filters, encrypted import, deletion of the scanner's plaintext cache files, document library, preview and export. Remove the scanner's transitive network permissions and telemetry uploader at manifest merge.
4. **M4 — Reminders.** One-off, daily and weekly reminders; alarms and notifications; Complete and Snooze; reboot recovery; hidden notification content while locked; exact-alarm permission guidance.
5. **M5 — Polish.** The remaining M1 polish items, coverage reporting, secret scanning in CI, a release-build walkthrough, screenshots, a demo script, and a final README pass.

## Guardrails

- Full gate: `./gradlew assembleDebug testDebugUnitTest lintDebug verifyDebugPermissions verifyReleasePermissions`.
- Standard lifecycle: `./gradlew build`.
- Emulator: `./gradlew connectedDebugAndroidTest`, then `bash scripts/e2e-applock.sh` and `bash scripts/e2e-settings.sh` (screen-lock PIN `1234`).
- The permission allowlist is exact. A new permission needs a stated reason in the same commit and a line in `app/permissions-allowlist.txt`.
- CI does not run instrumented tests or the emulator walkthroughs; run them locally before merging changes that touch the vault, keys, app lock or settings.
- Keep `docs/SECURITY_DESIGN.md` current when a primitive, parameter or key changes.
- Before committing, check that the tree has no CJK outside `app/src/main/res/values-zh-rCN/` and that every new commit message is English.

## AI workflow

The project was built with a hub-and-spoke agent workflow: Claude Code as the main agent for design, task cards, review and integration, and DeepSeek models as spokes implementing one task card at a time in isolated worktrees. The owner designed the plan, wrote and approved the task cards, directed the agents, and reviewed their work; most of the code was written by AI agents under his direction.

The README explains the loop and links to real examples. The full English translation of the original guide is [`docs/agent-workflow/hub-and-spoke.md`](docs/agent-workflow/hub-and-spoke.md); the starter kit itself was removed from `main` in `38aebbe`.

## Owner actions

1. Review this handover and the README.
2. Run the four M1 checks on the demo device.
3. Push `main` and make the repository public on GitHub.
4. Decide whether the local `spike/mlkit-scanner` branch should be published as a record.
5. Approve any future history rewrite explicitly; none is planned.

## Contact

Qingze Luo — [@QZKasoma-Luo](https://github.com/QZKasoma-Luo).
