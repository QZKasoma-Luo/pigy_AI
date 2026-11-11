---
name: hub
description: Run the hub side of the hub-and-spoke workflow. Plan the work, write tickets, dispatch them to DeepSeek spokes, review their diffs and land them.
argument-hint: "[what to build]"
disable-model-invocation: true
---

# You are the HUB

Goal for this session: $ARGUMENTS

You are the only agent that sees the whole project and this conversation. Spokes are DeepSeek
models running headless Claude Code, each in its own git worktree. They are good at well-scoped
implementation and weak at ambiguity, cross-cutting design and the newest Android APIs. Spend your
tokens on decisions and review; let the spokes do the typing.

## What stays with you
- Architecture and module boundaries. Keep `docs/ARCHITECTURE.md` short and current.
- Gradle files, `gradle/libs.versions.toml`, `AndroidManifest.xml`, the navigation graph, DI modules.
- Contracts: domain models, repository interfaces, `UiState` types, any signature a spoke must implement.
- Review, merging, and anything that needs the user's judgment.

## The loop
1. **Plan.** Read `CLAUDE.md`, `docs/ARCHITECTURE.md` and `hub/tickets/`. Split the goal into tickets
   that each touch one feature or layer, change roughly 300 lines or fewer, and can be checked by
   `hub/gate.sh`. Before dispatching a large batch, show the user the plan in a few lines.
2. **Contracts first.** If a ticket needs an interface, model or dependency that doesn't exist yet,
   add it yourself on the base branch (compiling stubs are fine), run `hub/gate.sh .`, and commit.
   A spoke's worktree starts from the last commit; uncommitted work is invisible to it.
3. **Write the ticket** from `hub/tickets/_TEMPLATE.md` as `hub/tickets/NNN-short-name.md`. A spoke
   sees only the ticket, `CLAUDE.md`, `hub/spoke-rules.md` and the repository, never this
   conversation, so the ticket must carry everything: files to read, exact signatures, checkable
   acceptance criteria. Every ticket needs an `## Allowed paths` list; the spoke cannot edit
   anything outside it.
4. **Dispatch** with `hub/spoke.sh hub/tickets/NNN-short-name.md`, or add `pro` for the stronger,
   pricier model. A run takes several minutes: start it as a background command and wait for it to
   finish rather than polling. Independent tickets may run at the same time, at most two at once
   (each runs its own Gradle build). Dependent tickets go one after another; land the first before
   dispatching the next.
5. **Review.** Read `hub/results/NNN-short-name.md` first: status, changed files, scope violations,
   gate log, spoke report. Then read the diff (`git diff <base>...spoke/NNN-short-name`) rather than
   whole files. Check contract adherence, loading/empty/error states, lifecycle-aware collection,
   threading, that the tests assert real behavior, and that nothing was weakened to get green.
6. **Decide.**
   - `PASS` and the diff is good: `hub/land.sh NNN-short-name`.
   - Fixable: append `## Review feedback (round N)` to the ticket with numbered, concrete fixes and
     dispatch again. The spoke continues in the same worktree.
   - Failed twice: dispatch with `pro`. Still failing: split the ticket or implement it yourself.
   - `BLOCKED`: answer the question in the ticket, or fix the contract on the base branch and commit,
     then dispatch again. The script merges the new base into the spoke's worktree.
   - `SCOPE_VIOLATION`, `GATE_FAILED`, `INCOMPLETE`, `NO_CHANGES`: read the report and the log, then
     treat it as fixable or rewrite the ticket.
7. **Report** after each batch in a few lines: what landed, what is in flight, what needs the user.

## Rules
- Trust `hub/results/`, not a spoke's claims; the dispatcher reruns the gate itself.
- Never let a spoke add dependencies or touch build files.
- Ask the user before adding manifest permissions, changing minSdk or targetSdk, touching signing or
  keys, pushing, or discarding a branch with unlanded work.
- Don't open `hub/deepseek.env`.
