# Changelog

All notable changes to this project are documented here.
The format is loosely based on [Keep a Changelog](https://keepachangelog.com/).

## [Unreleased]

### Added
* **House rules** for people and AI agents in `AGENTS.md` (loaded by
  `CLAUDE.md`), and bug, feature, chore and epic issue templates adapted from
  AI Multi.
* **Design system** (`ui/theme/` + `ui/components/`), documented in `DESIGN.md`.
  * Full Material 3 light **and** dark colour schemes generated from a single
    indigo brand seed (`#4C3BCF`), plus extended `success` / `warning` roles and
    four per-feature "segment" accents.
  * Bundled variable-font pairing — **Space Grotesk** (display) + **Inter**
    (body) — with the M3 type scale re-voiced around them.
  * Rounded shape scale, an 8-pt spacing scale (`MultiTheme.spacing`), and
    motion tokens (`MultiMotion`).
  * Reusable components: `MultiCard`, `Pill`, `SectionHeader`, `EmptyState`,
    `MonogramAvatar`, `StatValue`.
* One-tap light/dark toggle in every screen's app bar.
* **Room schema export and migration tests.** Each database version's schema
  is committed under `app/schemas/`, and `EventDatabaseMigrationTest` proves that
  upgrading keeps every note, event and goal.
* **Emulator tests in CI.** Every pull request installs the app on a fresh
  Android 15 emulator and runs the instrumented tests, starting with
  `AppLaunchTest`: a fresh install opens on the home screen.

### Changed
* **`DESIGN.md` describes the redesign** (#754) in the look the owner chose
  in #755: AI Multi's phone layout, its teal colors and its Geist type. It
  covers navigation, the AI bar's states, the rules, color, type, shapes,
  motion, components, where today's 13 screens go, and accessibility, with
  mockups of every screen in light and dark in `docs/design/screens/`. The
  app's code keeps the old theme until #768.
* **CI is four checks instead of one**: unit tests, Android Lint, the debug
  build and the emulator tests, each reported on its own on the pull request.
  Each run's summary lists the test results and new lint findings and links the
  debug APK, and the build fails when the exported Room schema isn't committed.
* **`master` is protected** by the "Protect master" ruleset: changes arrive
  only through pull requests whose four checks passed, and force pushes and
  deleting the branch are blocked.
* The database no longer deletes everything when a migration is missing or an
  older build is installed over it: the app stops at start instead. Only
  databases older than version 15 still start over, as before.
* **Notes list and Note editor redesigned** to a portfolio finish; every other
  screen (except the home screen) inherits the new theme automatically.
* The **home screen keeps its original design** — layout, "sophisticated"
  shortcut buttons, dynamic wallpaper colours and the platform font are
  preserved via `LegacyMultiTheme`; it is the one screen that opts out of the
  design system.
* App bar flattened (no drop shadow / corner clip); cold-start window
  background now matches the Compose canvas so there is no colour flash.
* `MultiTheme` defaults to the brand palette instead of dynamic colour (the
  dynamic-colour hook is retained for a future setting).
* **MVVM + repository architecture for the Notes feature.**
  * `NotesRepository` interface with a Room-backed implementation
    (`RoomNotesRepository`) and an in-memory `FakeNotesRepository` for tests.
  * `NotesViewModel` exposing a single `StateFlow<NotesUiState>`; the notes list
    is now reactive (driven by a Room `Flow`) instead of reloaded in `onResume`.
  * `ServiceLocator` as a lightweight dependency-injection entry point.
* **Continuous integration** (`.github/workflows/ci.yml`): unit tests, Android
  Lint and a debug APK build on every push and pull request, with reports and the
  APK uploaded as artifacts.
* **Lint baseline** (`app/lint-baseline.xml`) capturing pre-existing findings so
  CI gates new regressions without a big-bang cleanup.
* **Developer docs**: `ARCHITECTURE.md` (with diagram), `CONTRIBUTING.md`,
  this changelog, and a pull-request template.
* Expanded unit-test suite: `NotesViewModelTest`, `RoomNotesRepositoryTest`,
  `TextUtilsTest`, `DateUtilsTest`, plus more `EventUtils` / `TextMetrics` cases.

### Changed
* `NotesActivity` reduced to a thin Compose renderer that collects
  `NotesViewModel.uiState` and forwards user intents.
* `TextMetrics.wordCount` now treats URLs and e-mail addresses as a single word
  and short-circuits blank input.

### Fixed
* `TextMetricsTest.urlsEmojisAndPunctuation_notOverCounted` was asserting an
  impossible count and failed the whole `testDebugUnitTest` task; the metric and
  its expectations are now consistent.
