# Architecture

Multi is a single-module Android app written in **Kotlin** with a **Jetpack
Compose** UI and **Room** persistence. It is migrating, feature by feature, from
"logic-in-the-Activity" toward a testable **MVVM + repository** architecture.

## Layers

```mermaid
flowchart TD
    subgraph UI["UI layer (Compose)"]
        A["NotesActivity\n(thin renderer)"]
    end
    subgraph VM["Presentation layer"]
        B["NotesViewModel\nStateFlow&lt;NotesUiState&gt;"]
    end
    subgraph DATA["Data layer"]
        C["NotesRepository\n(interface)"]
        D["RoomNotesRepository"]
        E["Room: NoteDao / TrashedNoteDao"]
        F[("events.db\n(SQLite)")]
    end
    subgraph DI["Wiring"]
        G["ServiceLocator"]
    end

    A -- "collectAsStateWithLifecycle()" --> B
    A -- "user intents\n(moveToTrash, importNote)" --> B
    B --> C
    C -.implemented by.-> D
    D --> E --> F
    G -- "provides" --> C
    A -- "asks for repo" --> G

    subgraph TEST["Unit tests (JVM, no device)"]
        H["FakeNotesRepository"]
    end
    H -.implements.-> C
    B -. "tested against" .-> H
```

### UI layer — `NotesActivity`

Holds **no business logic and no data**. It collects an immutable
`NotesUiState` from the ViewModel with `collectAsStateWithLifecycle()` and
forwards user actions (delete selection, import file) as function calls. Purely
visual state — selection mode, which rows are checked, whether the share menu is
open — stays local to the composable via `remember`.

### Presentation layer — `NotesViewModel`

* Exposes a single `StateFlow<NotesUiState>` built by `combine`-ing the notes
  stream with a transient error channel, then `stateIn(WhileSubscribed(5s))` so
  collection stops shortly after the screen goes to the background and resumes
  on return.
* The list is **reactive**: it is derived from a Room `Flow`, so edits made by
  the note editor, the home-screen widget or the trash bin appear automatically.
  This removed the old `onResume { reload() }` workaround.
* All mutations (`moveToTrash`, `importNote`) run in `viewModelScope` and route
  failures into `errorMessage` instead of crashing.

### Data layer — `NotesRepository`

An interface with two implementations:

| Implementation | Used by | Backed by |
| --- | --- | --- |
| `RoomNotesRepository` | production | Room DAOs + SQLite |
| `FakeNotesRepository` | unit tests | in-memory `MutableStateFlow` |

`RoomNotesRepository` injects its `CoroutineDispatcher` and a `now: () -> Long`
clock so trash-retention logic is deterministic under test.

### Events

Events follow the same pattern. `EventsRepository` (`RoomEventsRepository`
in the app, `FakeEventsRepository` in tests) owns the events and the events
trash. Three ViewModels use it:

| ViewModel | Used by | Owns |
| --- | --- | --- |
| `EventsViewModel` | `EventsActivity` | the list, editing, moving to the trash, reminder times, attached notes |
| `EventTrashViewModel` | `EventTrashActivity` | the trash: restore, delete forever, empty, and the 30-day purge before the list shows |
| `CreateEventViewModel` | `CreateEventDialog`, which the Events list and the calendar screens share | saving a new event and its reminder; the event is kept only if its reminder can be scheduled |

Reminders go through `EventReminders`, an interface over AlarmManager
(`AlarmEventReminders`, which calls `NotificationScheduler.kt`), so the
ViewModels are tested with `FakeEventReminders`. `BootReceiver` reschedules
every reminder after a reboot with `EventReminders.rescheduleAll()`.

### Wiring — `ServiceLocator`

A hand-rolled DI container. The app is small enough that Hilt/Dagger would add
more build cost than value; the service locator still gives a single wiring
point, and `setNotesRepository()`, `setEventsRepository()` and
`setEventReminders()` seams for instrumentation tests.

## Testing strategy

| Test | Type | What it proves |
| --- | --- | --- |
| `NotesViewModelTest` | pure JVM + `kotlinx-coroutines-test` | state transitions, trash/import intents, error handling, one-shot trash purge |
| `RoomNotesRepositoryTest` | Robolectric + in-memory Room | SQL ordering, trash copy + timestamp, 30-day retention purge |
| `EventsViewModelTest`, `EventTrashViewModelTest`, `CreateEventViewModelTest` | pure JVM + `kotlinx-coroutines-test` | editing, reminders, attached notes, the trash and its purge, saving new events, error messages |
| `RoomEventsRepositoryTest` | Robolectric + in-memory Room | every event field, trash copy + timestamp, restore, 30-day retention purge |
| `EventRemindersTest` | pure JVM | a reboot reschedules every event that has a reminder |
| `AlarmEventRemindersTest` | Robolectric | reminders become alarms on the event's day and time, weekly events repeat, cancelling removes them |
| `TextMetricsTest`, `TextUtilsTest`, `DateUtilsTest`, `EventUtilsTest`, `WeeklyGoalUtilsTest` | pure JVM | date/word/recurrence utilities |
| `TrashedNoteDaoTest` | Robolectric + Room | DAO queries |
| `EventDatabaseMigrationTest` | Robolectric + Room `MigrationTestHelper` | every migration keeps every row, the app registers every migration, databases from before version 15 start over, and a newer database is never erased |
| `AppLaunchTest` | instrumented, on an Android 15 emulator in CI | a fresh install opens on the home screen without crashing |

All of the above run in CI on every push and pull request (`.github/workflows/ci.yml`).

## Legacy areas (not yet migrated)

`WeeklyGoalsActivity`, `KizCalendarActivity` and `NoteEditorActivity` still talk
to `EventDatabase` directly. Notes and Events show the pattern the rest of the
app is moving to: extract a `*Repository` interface, put state + logic in a
`*ViewModel`, leave the Activity as a renderer.
