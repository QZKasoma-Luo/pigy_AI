# NNN: <short title>

## Goal
<One or two sentences: what works after this ticket that didn't before.>

## Read first
- `<path>`: <why it matters>

## Contract
<Signatures and types the spoke must implement or use exactly. Anything it uses already exists
on the base branch.>

```kotlin
// interface NoteRepository { fun observeNotes(): Flow<List<Note>> }
```

## Allowed paths
<!-- The spoke can edit only files matching these globs (gitignore style, ** = any depth). -->
- `app/src/main/java/**/feature/<name>/**`
- `app/src/test/java/**/feature/<name>/**`

## Acceptance criteria
1. <observable behavior>
2. Unit tests cover: <cases>
3. `hub/gate.sh .` passes

## Out of scope
- <what not to touch or build yet>

## Notes
- <patterns to copy, pitfalls, API hints>
