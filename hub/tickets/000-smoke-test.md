# 000: Smoke test for the hub-and-spoke pipeline

## Goal
Prove the pipeline works end to end by adding a tiny pure-Kotlin helper and its unit test.

## Read first
- `app/src/main/java/`: find the app's base package (the package of `MainActivity`)

## Contract
Add this top-level function in package `<base-package>.smoke`:

```kotlin
fun greeting(name: String): String
```

It returns `"Hello, <trimmed name>!"`, or `"Hello, stranger!"` when the name is blank.

## Allowed paths
- `app/src/main/java/**/smoke/**`
- `app/src/test/java/**/smoke/**`

## Acceptance criteria
1. `greeting("Ada")` is `"Hello, Ada!"`, `greeting("  Linus ")` is `"Hello, Linus!"`, `greeting("   ")` is `"Hello, stranger!"`.
2. A JUnit 4 test in the same package under `app/src/test/java/` covers those three cases.
3. `hub/gate.sh .` passes.

## Out of scope
- Any UI or any other file.

## Notes
- If the project has no JUnit 4 test dependency, stop with `BLOCKED:` instead of adding one.
