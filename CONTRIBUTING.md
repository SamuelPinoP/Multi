# Contributing to Multi

The rules for people and AI agents (issues, pull requests, and what needs the
owner's OK) are in [AGENTS.md](AGENTS.md).

## Prerequisites

* Android Studio Ladybug or newer
* JDK 21 (bundled with recent Android Studio as the JBR)
* Android SDK with API 35 installed

## Building & testing from the command line

On Windows, run `.\gradlew.bat` in place of `./gradlew`.

```bash
# Unit tests (fast, no device needed)
./gradlew testDebugUnitTest

# Static analysis
./gradlew lintDebug

# Debug APK -> app/build/outputs/apk/debug/
./gradlew assembleDebug
```

CI (`.github/workflows/ci.yml`) runs all three on every push and pull request.

### Lint baseline

Pre-existing lint findings (deprecated APIs, etc.) are recorded in
`app/lint-baseline.xml`. Lint fails the build only on **new** issues. When you
knowingly clear an existing one, regenerate the baseline:

```bash
./gradlew updateLintBaseline
```

Do not add new entries to the baseline to silence your own code.

## Room schema changes

`EventDatabase` (`events.db`) holds everyone's notes, events and goals, so a
schema change must never lose a row:

1. Bump `EventDatabase.LATEST_VERSION`.
2. Write a `Migration(old, new)` in `EventDatabase` and add it to
   `ALL_MIGRATIONS`.
3. Build once. Room exports the new schema to
   `app/schemas/com.example.multi.data.EventDatabase/<version>.json`. Commit it,
   and never edit an exported schema: the migration tests check against it.
4. Add a test to `EventDatabaseMigrationTest` that fills the old version with
   data, migrates it and checks every row.

There is no destructive fallback: a missing migration stops the app at start
instead of deleting data. Only databases older than version 15, from before
migrations were written, still start over. Installing an older build over a
newer database also stops at start; uninstall the app first if you mean to
start fresh.

## Branching & PRs

* Branch off `master`, e.g. `feature/…`, `fix/…`, `chore/…`.
* Keep `master` deployable; open a pull request rather than pushing to it.
* A PR should build green in CI before review.

## Code conventions

* Kotlin official style (`kotlin.code.style=official`), 4-space indent.
* **New features follow MVVM**: `Activity` renders, `ViewModel` holds state and
  logic, a `Repository` interface owns data access. See [ARCHITECTURE.md](ARCHITECTURE.md).
* No data access from composables or `Activity` bodies — go through a repository.
* Every new piece of non-UI logic ships with a unit test. Prefer pure-JVM tests
  with a fake over Robolectric where possible.
* Room schema changes follow [Room schema changes](#room-schema-changes) above.

## Commit messages

Short imperative subject line ("Add notes repository", not "Added"/"Adds").
Reference the area touched when useful ("notes:", "calendar:", "ci:").
