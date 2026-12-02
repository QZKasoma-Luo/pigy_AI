# Hub-and-spoke: Fable 5.1 as the hub, DeepSeek as the spokes

> English translation of the guide added in commit [`41cd67d`](https://github.com/QZKasoma-Luo/pigy_AI/commit/41cd67dbae6ff4deb1580af80bc71c25a1e9d272) and removed from `main` in commit [`38aebbe`](https://github.com/QZKasoma-Luo/pigy_AI/commit/38aebbec30ce5fd351334cce9bc7198c1e3caf31). The original Chinese file remains in git history; this is a current-tree translation, not a history rewrite.

## How it works

```
You ── /hub <goal> ──▶ HUB: Claude Code + Fable 5.1
                       │ commit the contract first (interfaces/data classes), then write ticket hub/tickets/NNN.md
                       ▼
              hub/spoke.sh NNN.md ──▶ isolated worktree, branch spoke/NNN
                                       SPOKE: claude --bare -p, backend is DeepSeek
                                       may edit only files in the ticket's "Allowed paths"
                       ◀── hub/results/NNN.md: status, changed files, scope check, gate log
                       │ hub reviews the diff
         ┌─────────────┼──────────────────────┐
    PASS → land.sh   changes → append Review feedback and dispatch again   BLOCKED → fix contract and dispatch again
```

- **Hub.** This is the Claude Code session you normally use (`.claude/settings.json` sets the project's default model to Fable 5.1). It splits tasks, defines interfaces, writes tickets, reviews diffs and merges. Gradle files, `libs.versions.toml`, `AndroidManifest.xml`, DI and navigation are changed only by the hub.
- **Spoke.** Launched by `hub/spoke.sh`: a headless Claude Code pointed at DeepSeek's Anthropic-compatible endpoint. Each ticket gets its own git worktree (by default `../<project>-spokes/<ticket>`) and its own branch, `spoke/<ticket>`.
- **Gate.** `hub/gate.sh` runs `./gradlew assembleDebug testDebugUnitTest lintDebug`. After a spoke finishes, the script reruns the gate itself; the hub reads only the results in `hub/results/` and does not trust the spoke's self-report.
- **Permissions.** A spoke may edit only the paths listed under the ticket's `## Allowed paths` (Claude Code permission rules block out-of-scope edits, shell writes and version-directory changes on the spot); commands are limited to `./gradlew` and read-only commands. The script checks the allowed paths again after the run.

## Preparation

1. The Android project is already a git repository, and `./gradlew assembleDebug` passes in a terminal (JDK 17, Android SDK installed, `sdk.dir` present in `local.properties`).
2. Use a recent Claude Code (`claude update`; these scripts were tested on 2.1.307). The hub can log in with a Claude subscription or an API key; it only needs Fable 5.1.
3. A DeepSeek API key with credit on the account.

## Installation (once)

1. Copy the contents of this folder to the Android project root (next to `settings.gradle.kts`): `CLAUDE.md`, `.claude/`, `hub/`, `docs/` and this file. If the project already has a `CLAUDE.md`, merge it by hand.
2. `chmod +x hub/*.sh`
3. `cp hub/deepseek.env.example hub/deepseek.env` and put the key in it. `hub/.gitignore` already ignores this file and `hub/results/`.
4. Adjust the Stack and Layout sections of `CLAUDE.md` for the project (for example, remove the Hilt line if Hilt is not wired yet).
5. `git add -A && git commit -m "Add hub-and-spoke tooling"`
6. Run `claude` interactively once in the project and accept the trust prompt; otherwise the permissions in `.claude/settings.json` do not take effect.

## Smoke test (costs a few cents)

```bash
hub/gate.sh .                                # confirm the base itself passes the gate
hub/spoke.sh hub/tickets/000-smoke-test.md   # dispatch a tiny ticket
cat hub/results/000-smoke-test.md            # should be PASS
git diff main...spoke/000-smoke-test         # see what it wrote
hub/land.sh 000-smoke-test                   # merge, rerun the gate, clean up the worktree
```

## Daily use

At the project root:

```
claude
> /hub build the notes module: list, edit, local Room storage
```

The hub reads `CLAUDE.md` and `docs/ARCHITECTURE.md`, gives a few lines of plan, commits the contract, writes tickets, dispatches spokes in the background (at most two at a time), reads the results and diffs, and merges or sends work back. It asks first about new permissions, minSdk changes, signing and pushes.

You can also work manually: write a ticket from `hub/tickets/_TEMPLATE.md`, run `hub/spoke.sh` yourself, then have the hub review it. `hub/tickets/_example-notes-list-viewmodel.md` is a well-scoped example ticket to compare granularity against.

## Result statuses

| Status | Meaning | Next step |
|---|---|---|
| `PASS` | Changes were made, all in scope, gate passed | Review the diff; if it is good, `hub/land.sh <ticket>` |
| `GATE_FAILED` | Build, tests or lint failed | Read the log, append `## Review feedback (round N)` to the ticket and dispatch again |
| `SCOPE_VIOLATION` | Files outside Allowed paths (permissions already block this; it is the second check) | Usually the ticket's scope is wrong; fix the ticket |
| `BLOCKED` | The spoke stopped and said what it is missing | Answer in the ticket, or add the contract on the base and commit, then dispatch again; the script merges the new base into the worktree |
| `NO_CHANGES` | The branch has no changes relative to the base | Usually a wrong path or a stuck spoke; read the report |
| `INCOMPLETE` | The gate passed but the spoke did not finish normally (for example, it ran out of turns) | Read the report and decide whether to merge or dispatch again |

If the same ticket fails review twice, run `hub/spoke.sh <ticket> pro` to switch to deepseek-v4-pro. If it still fails, split the ticket or implement it in the hub.

## Tunable parameters

| Variable / argument | Default | Purpose |
|---|---|---|
| Second argument | `flash` | `pro` switches to deepseek-v4-pro |
| `SPOKE_MAX_TURNS` | `60` | Maximum turns per dispatch |
| `SPOKE_EFFORT` | `max` | Thinking effort for the spoke (low / medium / high / xhigh / max) |
| `SPOKE_WARMUP` | `1` | Run `./gradlew help` once in the worktree before dispatch |
| `SPOKE_WORKTREES` | `../<project>-spokes` | Where worktrees live |
| `SPOKE_CONFIG_DIR` | `~/.claude-spoke` | Dedicated Claude Code config directory for spokes |
| `GATE_TASKS` | `assembleDebug testDebugUnitTest lintDebug` | Gradle tasks the gate runs |

## Cost (official prices, October 2026, per million tokens)

| Model | Input (cache miss) | Input (cache hit) | Output |
|---|---|---|---|
| Claude Fable 5.1 (hub) | $10 | $0.25 | $50 |
| deepseek-flash (default spoke), peak / off-peak | $0.30 / $0.15 | $0.006 / $0.003 | $1.20 / $0.60 |
| deepseek-v4-pro, peak / off-peak | $1.32 / $0.66 | $0.044 / $0.022 | $3.96 / $1.98 |

DeepSeek's peak hours are 09:00–12:00 and 14:00–18:00 Beijing time on weekdays; everything else (including weekends and Chinese public holidays) is half price, so large batches can be dispatched off-peak. The hub usually costs more than all the spokes combined. The way to save money is to make the hub read whole files less and `hub/results` and diffs more, write clear tickets to reduce rework, and use `/compact` in long sessions.

## Notes

- On Windows, run this under WSL; macOS's stock bash 3.2 can run these scripts directly.
- Each parallel spoke has its own Gradle build; a 16 GB machine should run at most two in parallel.
- The first build in a new worktree is slow. The script warms Gradle first and raises the spoke's single-command timeout to 10 minutes.
- The spoke runs in `--bare` mode with its own config directory: it does not read your Claude login or keychain, does not load your hooks or MCP, and does not inherit the hub's project permissions. Its permissions come only from the script's flags.
- The hub's settings forbid reading `hub/deepseek.env`, so the key never enters the hub's context. Temporary general-purpose sub-agents in the hub use Sonnet, avoiding Fable prices for chores.
- Code is sent to DeepSeek's servers. This is fine for your own project; do not use this pipeline for an employer's or internship's code.
- DeepSeek may not know the newest Compose and AGP APIs. Dependency versions are managed only by the hub in `libs.versions.toml`; when a new API is needed, write its usage in the ticket's Notes.
- Full spoke output: `hub/results/<ticket>.attempt-N.txt` and the matching `.stderr`.

## File list

| File | Purpose |
|---|---|
| `CLAUDE.md` | Project conventions, read by both hub and spoke |
| `.claude/settings.json` | Hub session: default Fable, common commands pre-approved, key read forbidden |
| `.claude/skills/hub/SKILL.md` | `/hub` command: the hub's workflow |
| `hub/spoke.sh` | Dispatch: create worktree, run DeepSeek, commit, check scope, run gate, write report |
| `hub/gate.sh` | Gate: build + unit tests + lint |
| `hub/land.sh` | Merge a reviewed branch, rerun the gate, clean up |
| `hub/spoke-rules.md` | System prompt appended to the spoke |
| `hub/tickets/` | Ticket template, smoke test, example ticket |
| `docs/ARCHITECTURE.md` | Architecture notes, maintained by the hub |
