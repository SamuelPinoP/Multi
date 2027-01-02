# Architecture

Multi is a single-module Android app written in **Kotlin** with a **Jetpack
Compose** UI and **Room** persistence, in a testable **MVVM + repository**
architecture: composable screens render state from ViewModels, and only
repositories touch the database. One activity hosts every screen.

## Layers

```mermaid
flowchart TD
    subgraph UI["UI layer (Compose)"]
        A["NotesDestination\n(thin renderer)"]
    end
    subgraph VM["Presentation layer"]
        B["NotesViewModel\nStateFlow&lt;NotesUiState&gt;"]
    end
    subgraph DATA["Data layer"]
        C["NotesRepository\n(interface)"]
        D["RoomNotesRepository"]
        E["Room: NoteDao"]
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

### UI layer — `NotesDestination`

Holds **no business logic and no data**. It collects an immutable
`NotesUiState` from the ViewModel with `collectAsStateWithLifecycle()` and
forwards user actions (delete selection, import file) as function calls. Purely
visual state — selection mode, which rows are checked, whether the share menu is
open — stays local to the composable via `remember`.

### Navigation

`MainActivity` is the app's only activity (#739). It hosts `MultiApp`
(`ui/navigation/`): one Compose Navigation graph that starts on Home, inside
the shell that every screen shares, with the tabs, the + and the menu (#758).

* **`Screen`** names every screen with its typed arguments, such as
  `Screen.Note(id)`, and turns them into the route the graph uses. An argument
  is an ID, or the few words a new item starts with, never a saved item's
  contents: the screen reads those from its repository.
* **A destination** is a composable named after its screen, such as
  `NotesDestination`. Its ViewModels are scoped to its place in the back
  stack: they outlive a covered screen and are cleared when it closes. A
  covered screen leaves the composition, and Android makes every screen again
  when the phone turns dark or light (#979). So what must still be there after
  that goes in the ViewModel or `rememberSaveable`, an open dialog included.
* **What opens over a page** is a `MultiSheet`, one of the dialogs in
  `ui/components/MultiDialogs.kt` or a `MultiMenu`, in place of Material's and
  Compose's own, which `DialogsTest` keeps out: they look as the web's do
  (#915). Sheets and dialogs also blur and shade what is behind them (#972).
  Each one is a window of its own, and Android can't blur behind a window on
  every phone, so the windows below blur and shade themselves
  (`ui/theme/PageBehind.kt`).
* **A short message**, such as "Task completed" with Undo, goes to the `Messages`
  (`ui/components/Messages.kt`) that the shell gives each destination. `say()`
  shows it also after the person has gone to another page, and does its action
  there, as on the web. So an Undo must work once the page's ViewModel is gone:
  it's a `suspend` function that asks a repository, not a coroutine of
  `viewModelScope`. `show()` waits for the answer and goes with the page, for
  what only makes sense there. The shell draws the messages over the tabs, the AI
  bar and the keyboard. A page with a box of its own at the bottom puts
  `FloatingMessages` over it. So does a sheet, whose window covers the shell's:
  with the shell's messages if it may close meanwhile, and otherwise with its own
  (`rememberMessages()`). `DialogsTest` keeps Material's snackbar and Android's
  toasts out.
* **`Navigator`** is how a screen opens another or goes back. It only acts
  while its screen is the one in front, so a double tap opens one screen.
* **Sections.** `Section` names the parts of the app: the four tabs (Home,
  Tasks, Calendar and Projects), Notes, AI, Chats, Weekly Goals and Trash, which
  the menu opens, and Settings, which the account sheet opens (#901). Home is
  always at the bottom of the back stack; a
  section's first screen sits right over it, and the screens opened from
  there over that. `Sections` switches between them with the navigation
  library's saved back stacks (`saveState` and `restoreState`), so each one
  keeps its screens, what they show and where their lists were scrolled.
  Tapping the section in front again closes its screens down to its first
  one, and there scrolls its list to the top (`ScrollsToTopOnReselect`). Back
  on a section's first screen goes Home, and Back on Home leaves the app.
  Home keeps no screens of its own: what it opens goes in the section it
  belongs to (`Screen.section()`). [Search](#search) is the exception: it
  opens over the screen in front, Home too, in the same section, and over
  Home it closes when another section opens. The section in front is kept
  apart from the back stack, which the library doesn't let the app read. The
  Calendar tab is one page (#761): a link to a day, or a new event to fill
  in, takes its place instead of opening over it.
* **The shell** (`MultiApp`) holds what the sections share: the tab bar, the
  menu, the messages, the theme and where the AI bar rests
  (`ShellViewModel`), the task sheet that the + opens over any screen
  (`TaskSheetHost`), and the [AI bar](#ai-bar) above the tabs, with the chat
  it shares with the AI page (`AssistantViewModel`). One
  `TasksViewModel` serves the sheet and the Tasks tab, so the sheet keeps its
  text while the person moves around, and one `ProjectsViewModel` the Projects
  page and the menu's +. A screen learns from `LocalPageChrome` whether it is a
  section's first screen, which has the `TopBar` with ☰, or one opened over
  it, which shows ←.
* **From one section to another** (#959), `PageSwitch` keeps the page before on
  the screen until the new one has all that it shows, and then shows that one
  from one frame to the next. The navigation library takes the page before away
  as soon as the new one is there, so what stays is a picture of it, drawn over
  the pages. A page says whether it's still loading with `isLoading` of
  `SegmentPage`, or with `PageChrome.isWhole`. After a second, it shows as it
  is. Without a picture, as on Android 9, it does so at once. The AI bar and the
  tabs, which some pages don't have, go by `PageSwitch.shown`, read while they're
  drawn and laid out, so they change in the same frame. Inside a section,
  `PageSwitch.slides` says which screens slide over each other.
* **The menu** (`AppMenu`, #901) lists what `ShellViewModel.menu` has, a
  `MenuState`: the open tasks, the chats with news, the trash and the person's
  projects, each with its color, its open tasks and its chat. `menuState` puts
  them together as AI Multi's `workspace-nav.ts` does. The shell keeps it up to
  date while the menu is closed too, so it opens with its numbers. They count
  what the phone has: opening the menu asks AI Multi for nothing. A project
  there opens its own tasks, `Screen.Tasks` with the project's ID, over the
  Tasks tab: the same page without its Project and Labels filters.
  `MenuPreferences` keeps which projects show their pages.
* **Who is signed in** (#895) is in that `TopBar`: `ShellViewModel.signedIn` is
  the account's status, with the account's ID from `AiMultiSync.accountId`,
  which their picture's color comes from. The picture, Sign in and the menu's
  last row open the [account sheet](#ai-multi-account) over the screen in front
  (#900), and so does a screen's own Sign in, through
  `LocalPageChrome.openAccount`. The shell has the sheet
  (`AccountSheetHost`), and keeps whether it's open over a restart, because
  Android may end the app while AI Multi's sign-in page is over it. Signing in
  closes it, so the person is back on the screen they came from (#902).
* **Back** goes to whoever listened for it last: the menu, then the screen itself,
  such as the notes list while notes are selected, and then the navigation
  library's controller, which goes back a screen. A sheet or a dialog has a window
  of its own, which hears Back first. `NavHost` listens too, but it learns only in
  the next frame that Home is the last screen: two quick presses took Home away
  and left an empty page (#976). So it gets a Back that never comes (`NoBack`), and
  the screens in it get the phone's again. A `BackHandler` in a screen works as
  always.
* **`LeaveEffect`** runs when the person leaves a screen for another one or
  leaves the app. The editors save there.
* **The focus goes with its screen.** As soon as another screen comes in front,
  the shell clears the focus, which also closes the keyboard (#765). The shell
  hides the tabs while a field of the screen in front has the focus and the
  keyboard is up, and Compose doesn't tell it when a screen takes its focus away
  with it.
* **Links into the app:** the widget and the notifications open
  `linkIntent(context, screen)`, an intent to `MainActivity` with the screen in
  its data (`multi://open/note/7`). The screen opens in its own section, over
  that section's first screen, so Back goes there and then Home, and the
  other sections keep their screens. An event's or the daily reminder closes
  every screen that was open first, and an event's opens the calendar on its
  day (`multi://open/calendar/2026-12-07`). A new message's opens its
  [chat](#project-chats) (`multi://open/chat/<project ID>`), over Chats. Other
  apps can send `MainActivity` an intent too, so `linkedScreen()` accepts only
  the screens that the app itself links to, and `MainActivity` drops everything
  else before the navigation library reads it.
* **The app reopens on the screen the person left** (#756), in the same
  section (#758). `LastVisitedPreferences` keeps the route of the screen in
  front and its section, and
  `MainViewModel` chooses the first screen: the one a link asks for, or else
  the kept one. When that one has nothing to show any more, as a deleted note
  or a form for something new, its list opens instead, and a route that no
  screen has opens Home. An app that Android brings back keeps its own back
  stack. After a crash the app opens on Home, so a screen that crashes can't
  lock the person out. Once the screen is chosen, `MainViewModel` drops what
  has been in the notes, events and tasks trash for over 30 days. The screen
  then opens the box that was open on it again, with what was typed there
  ([Drafts](#drafts)). The task sheet comes back over any screen, but not over
  a link's, which has the person's attention, nor after a crash, which it may
  have caused: `FirstScreen.isReopened` is false for both.
* **The first start offers to sign in** to [AI Multi](#ai-multi-account)
  (#850), before the first screen and without the tabs: `SignInOffer` takes the
  shell's place while `FirstScreen.offersSignIn` is true. `MainViewModel` makes
  the offer only in a build with AI Multi's address, on a phone that is signed
  out and whose person hasn't answered yet, and never over a link's screen: the
  next start makes it then. Signing in, Use it without an account and Back are
  answers; closing the app isn't. `SignInOfferPreferences` keeps them until the
  person [logs out](#logging-out), after which the app opens as a new one. Its
  file stays out of backups, because a new phone isn't signed in. It also keeps
  that the person put away [Home's card](#home-screen) (#902). After signing
  in there, the app opens on its first screen, and what
  [signing in leads to](#ai-multi-account) shows there.

To add a screen, add it to `Screen` and `ScreenTypes`, and its destination to
`MultiApp`. `ScreenTest` fails while one is missing.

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
* A list that can't be read comes as `loadFailed`, so the page says that and not
  "No notes yet." (#915), and its Try again (`retry()`) reads it once more. Every
  ViewModel with a list does this with `Reading` (`ui/Reading.kt`), and the pages
  show it, as they show what loads and what is empty, with the parts in
  `ui/components/PageStates.kt` ([DESIGN.md](DESIGN.md#what-every-page-shares)).
  The app has one `Reading` (`ServiceLocator.reading`), so Try again on any page
  also brings back what the other pages and the menu show. What a page can do
  without goes through it too, with `orElse`: a flow with a `catch` of its own
  would end, and stay empty (#1018).
* An imported file becomes a note with [the file on it](#files-on-tasks-and-notes)
  (#865). One that can't be on a note stays where it is, and the note opens it
  there (`Note.attachmentUri`), as notes imported before do.
* Each note comes as a `NoteItem` (`ui/notes/NoteItem.kt`, #762): its title, or
  else its first line; the start of its text; its words; when its title or text
  last changed (`Note.updatedAt`); how many files are on it; and the event it
  belongs to, with that event's title as it is now, from `EventsRepository`.
  They are worked out off the main thread (`flowOn` an injected dispatcher), so
  a long note doesn't slow the list. Events that can't be read leave the notes
  as they are, without the event's title.

### Data layer — `NotesRepository`

An interface with two implementations:

| Implementation | Used by | Backed by |
| --- | --- | --- |
| `RoomNotesRepository` | production | Room DAOs + SQLite |
| `FakeNotesRepository` | unit tests | in-memory `MutableStateFlow` |

`RoomNotesRepository` injects its `CoroutineDispatcher` and a `now: () -> Long`
clock so trash retention and `updatedAt` are deterministic under test.

### Note editor

The rest of Notes goes through the same repository:

| ViewModel | Used by | Owns |
| --- | --- | --- |
| `NoteEditorViewModel` | `NoteEditorDestination` | opening a note, saving it as you type and when you leave, deleting a note whose title and text were emptied, unless it has files, saving a new one for the files that are picked for it, moving it to the trash, the event it's for as it is now (`event`), the cursor and scroll positions it reopens at, when the note was last edited (`edited`) and whether the last save failed (`saveFailed`) |

The editor's text fields hold what you type and hand each change to
`NoteEditorViewModel`, which saves the note one save at a time, so a new note
is inserted once however fast you type. Each save runs in `NonCancellable`, so
it finishes even if the screen closes meanwhile. A note opened from the
[Trash](#trash) is read-only, and nothing about it is saved. Its ⋯ restores it
or deletes it forever; the editor then closes and says which.

Sentences start with a capital, whatever the keyboard types, but the editor
never changes a letter in the box for it (#863): Android would then connect the
keyboard to the box again, and what a fast one types meanwhile is lost. So the
text fields and `NoteEditorViewModel` keep each letter as typed. `NoteTextField`
puts the capitals in what it draws and in what is copied, and `currentNote()` in
what is saved and shared.

`capitalizeSentences()` knows where a sentence starts: at the start of the text,
on a new line, and after `.`, `!`, `?` or `;` with a space after it. One that
starts with a number, a link, an email address or a file name keeps its small
letters, so a link still leads where it did (#1004). The words of a voice note
get their capitals from it too.

The page scrolls as a whole (#906). `NotePageLayout` puts the title, the event,
the files and the player over the text, which takes at least the rest of the
page, so that a tap under its last line goes on writing. `LineInView` keeps the
line with the cursor on the page as the text grows, as the cursor moves and as
the keyboard comes up; where the person scrolls to meanwhile, the page stays.
A note opens where it was left, and one with a recording at its top, where its
players are. What the page remembers anew for each `revision` of the note goes by
`remember(revision)`, never by a `key(revision) { … }` of its own: once the key
of one changed, Compose 1.7 drew what comes after it with the files that the note
had before (#907).
`NoteTools` is under the page, right above the keyboard. The shell shows neither
the tabs nor the AI bar on a note (`hasTabs` in `MultiApp.kt`), and puts its
messages above the tools.

⋯ says when the note was last edited (#762). `edited` is the note's
`updatedAt` as it was read, the time of a save that changed its title or text,
or what sync brought. Moving the cursor and the capitals the editor adds are
not edits, by the same rule as `syncsAs`. It is null while a new note isn't
saved yet, once an emptied note is deleted, and for a note in the trash.
`saveFailed` is true from a save that fails until one works again, and the top
bar says "Not saved" meanwhile.

The editor gets only a note's ID. `NoteEditorViewModel` reads the note from
`NotesRepository`, which has every edit, and the editor shows it once it has
it. When Android ends the app's process while the editor is in the background,
the ID is in the destination's saved state, also for a note that was new, so
the same note is read again when the user comes back. If the note is gone by
then, the notes list opens instead.

The files on the note have a ViewModel of their own, `AttachmentsViewModel`: see
[Files on tasks and notes](#files-on-tasks-and-notes). They go by the note's
uuid, which `NoteEditorViewModel.filesOf` has once the note is saved, so a new
note is saved as soon as files are picked for it (`saveForFiles()`). A note with
files and nothing typed in it stays, and when the person leaves it's called
after the first one, "Photo" or a file's name without its ending, or "Voice note"
when one is a recording: AI Multi only takes notes with a title or a text.

A note can be open in two editors at once: the widget opens it over the screen
in front, also when an editor that has the note already is there or below
(#799). So an editor that the user comes back to reads its note again before it
shows it. If the other editor changed the note, this one goes on from what was
saved there, with its cursor and scroll position; if not, it goes on as it was;
and if the note is gone, it closes. The editors share one queue for their reads
and writes, so the note is read after the other editor's last save.

The keyboard can still report to an editor that the user left, for example which
word it underlines. A report that changes neither the text nor the cursor isn't
saved. And from when the user leaves until the editor has read its note again,
each save looks at the saved note first, and never replaces a newer one.

### Events

Events follow the same pattern. `EventsRepository` (`RoomEventsRepository`
in the app, `FakeEventsRepository` in tests) owns the events and their trash,
which the [Trash](#trash) shows. Two ViewModels have the rest:

| ViewModel | Used by | Owns |
| --- | --- | --- |
| `CalendarViewModel` | `CalendarDestination`, the Calendar tab | the view and the day in front, and what is on each day ([Calendar](#calendar)) |
| `EventEditorViewModel` | `EventEditorHost`, the event sheet on the Calendar tab | creating and editing an event, its reminder and its note, moving it to the trash, Undo, and the text kept until it's saved ([Drafts](#drafts)) |

An event can have a start time (`Event.startTime`, #769), and lasts all day
without one. It has no end time, and its reminder has a time of its own.

Saving is plain code in `ui/events/SaveEvent.kt`. `createEvent()` keeps a new
event only if its reminder can be set. `updateEvent()` sets the reminder again
when its time, the event's date or its words changed (#771), and keeps the
change only if that works. `restoreEvent()` brings an event back from the
trash with its reminder.

Reminders go through `EventReminders`, an interface over AlarmManager
(`AlarmEventReminders`, which calls `NotificationScheduler.kt`), so the
ViewModels are tested with `FakeEventReminders`. `BootReceiver` reschedules
every reminder after a reboot with `EventReminders.rescheduleAll()`, except those
of days that are over. `DueReminders` keeps that they're due until that is done:
when the events can't be read then, `MainActivity` reschedules them the next time
the app opens, or with Try again (#1018).

### Weekly Goals

Weekly Goals follow the same pattern. `WeeklyGoalsRepository`
(`RoomWeeklyGoalsRepository` in the app, `FakeWeeklyGoalsRepository` in tests)
owns the goals, the past weeks they were closed into (`weekly_goal_records`)
and the days they were done on (`daily_completions`). What the screen keeps in
SharedPreferences (the mindset cards, each goal's description, the cards'
order and the week whose goals were all done) goes through
`WeeklyGoalsPreferences` (`SharedWeeklyGoalsPreferences` in the app,
`FakeWeeklyGoalsPreferences` in tests). Three ViewModels share the work:

| ViewModel | Used by | Owns |
| --- | --- | --- |
| `WeeklyGoalsViewModel` | `WeeklyGoalsDestination` | the goals and the new week, marking days done or missed, the confetti and the "Week Completed!" dialog, the mindset cards, the descriptions and the cards' order |
| `GoalEditorViewModel` | `GoalEditorHost`, the goal and mindset sheets over Weekly Goals | which sheet is open, and what is typed in it until it's saved ([Drafts](#drafts)); `WeeklyGoalsViewModel` then saves or deletes what the sheet was for |
| `RecordViewModel` | `RecordDestination`, the Past weeks page | the new week, the past weeks, newest first, and deleting them |

The screens are drawn in `ui/goals` (#763): the page in `WeeklyGoalsScreen.kt`,
its cards, which Past weeks shows too, in `GoalCards.kt`, the sheets in
`GoalSheets.kt`, and the confetti, the dialog and the glow of a finished week in
`WeekCelebration.kt`. What they say, on screen and to TalkBack, is plain code in
`GoalTexts.kt`.

The new week is plain code: `rollOverWeek()` in `data/WeekRollover.kt` takes the
goals and today's date and returns the past weeks to save and the goals to
start over. `closeFinishedWeeks()` runs it in one transaction before the list
shows, on Weekly Goals and on Past weeks, as the app can open on either. Both
ViewModels take a `Clock`, so tests choose the day. The midnight "Daily
Activities" reminder in `NotificationReceiver` reads the goals through the
repository too.

### Calendar

The Calendar tab (#761) is one page, `CalendarDestination`, with three views
(`CalendarView`): Agenda, Month and Goals. It opens on the one used last
(`LastCalendarPreferences`), and a link to a day opens Agenda on it.

| ViewModel | Owns |
| --- | --- |
| `CalendarViewModel` | the view and the day selected, kept in its `SavedStateHandle`, and what is on each day: the events, the tasks due while Settings shows them (`CalendarPreferences`), and the titles of events' notes |
| `GoalsCalendarViewModel`, while Goals shows | the days goals were done, as far as the calendar goes |

Which days things fall on is plain code. `EventDate` in `util/EventUtils.kt`
reads an event's saved date, one day or a weekly repeat, and `EventDays` finds
a day's events: the ones that last all day first, then the others by when they
start (`BY_START_TIME`). `CalendarDays` in `ui/calendar` adds the tasks and makes the
agenda: the day selected, then the next ones with something on them. Events
without a date are listed last, under "No date".

When Goals opens, `GoalsCalendarViewModel` starts the new week, as Weekly
Goals does, then marks this week's earlier days that were never marked as
missed (`markEarlierDaysMissed()`), as the calendar always has. The page
follows the database through Room `Flow`s, so a change made on another screen
shows when you come back.

### Tasks

Tasks are shaped like AI Multi's: a title, a description, a status (`TODO`,
`IN_PROGRESS`, `DONE`), a priority (`NONE` to `URGENT`), an optional due date
with no time, when each was created and completed, an optional project and
labels, the task it's a subtask of, and who it's assigned to. `TasksRepository`
(`RoomTasksRepository` in the app, `FakeTasksRepository` in tests) owns them,
their trash, and the labels and projects, and two ViewModels use it:

| ViewModel | Used by | Owns |
| --- | --- | --- |
| `TasksViewModel` | `TasksDestination`, the Tasks tab and a project's own tasks from the menu (#901), and the task sheet that the + opens over any screen (#758) | the list in its groups, the Project and Labels filters, the sheet that creates and edits a task with its project and labels, and keeps what is typed in it ([Drafts](#drafts)), checking a task off or opening it again, moving it to the trash, and Undo; through `SubtaskActions`, adding a subtask, checking it off and opening it from its task's sheet; and, through `TaskOrganizer`, creating, renaming, recoloring and deleting labels and creating projects from the sheet's pickers |
| `ProjectsViewModel` | `ProjectsDestination`, the Projects tab, and the menu's + (#901) | the projects by status with their open tasks, and the sheet that creates, renames, recolors, completes and archives a project, and keeps what is typed in it ([Drafts](#drafts)) |

Labels and projects follow AI Multi's rules (#735). A `Label` has a name, a
color from AI Multi's palette (`LabelColor`, stored as the hex value AI Multi
stores) and a scope: personal, or one project's. A task carries only labels of
its own scope, 20 at most, so moving it to another project drops the old
project's labels; names are unique in a scope ignoring case, and a scope has at
most 100 labels. A `Project` has a name, a color and a status, `ACTIVE`,
`COMPLETED` or `ARCHIVED`; an archived project takes no new tasks, and projects
have no trash. Tasks refer to their project and labels by uuid
(`Task.projectUuid`, `Task.labelUuids`), so `Label` and `Project` carry their
uuids, which only the repository makes. `task_labels` (`taskUuid`,
`labelUuid`) is part of its task: it has no uuid or `updatedAt` of its own, and
changing a task's labels, or deleting a label it has, sets the task's
`updatedAt`. Deleting a label takes it off every task and leaves a tombstone.
The sheet's pickers create labels and projects through the `TaskOrganizer`
interface, so they are previewed without a ViewModel.

Subtasks and assignees follow AI Multi's rules too (#855):

* **A subtask is a task** whose `Task.parentUuid` is the uuid of another one,
  which can't be a subtask itself. It's always in its parent's project: a task
  that moves takes its subtasks with it, and they lose their labels and their
  assignee. The person never changes what a task is a subtask of.
* **It shows inside its parent,** in that one's sheet, and not in the list.
  Where the parent doesn't show, as when the filters hide it or it's in the
  trash, the subtask shows by itself (`withoutShownSubtasks()`), so nothing
  disappears. Home's numbers, its Focus, the Calendar and Search count and show
  every subtask, and Tasks shows all that a number on Home counts.
* **Deleting a task deletes only that one.** Its subtasks stay, and are its
  subtasks again if it's restored. Once it's gone for good they are tasks of
  their own, except those that AI Multi has: it deletes them with their task,
  so the next sync moves them to the phone's trash.
* **An assignee is one of the project's members,** `Project.members`, by their
  ID on AI Multi (`Task.assigneeId`). Only sync knows and writes who they are,
  in `project_members`, which is part of its project as `task_labels` is of its
  task. A project that nobody shares has none, and its tasks no assignee.
* **What a row says about other rows,** such as "2/5", "Subtask of Plan the
  trip" or the assignee's name, comes from `TaskFamily`, built from every task
  and project in use.
* **A subtask's sheet is a sheet of its own.** Closing it, whichever way, goes
  back to its task's if it was opened from there, with what was typed in both.
  What is done to subtasks in their task's sheet is saved at once; only the one
  being typed waits for Add, Done on the keyboard, or Save.

How the list groups and describes tasks is plain code in
`ui/tasks/TaskSections.kt`: `taskSections()` puts the open tasks in Overdue,
Today, Upcoming and No due date, each by due date, then priority, Urgent first,
then oldest first, and the done ones last, most recently done first;
`dueLabel()` gives "3 days late", "Yesterday", "Today", "Tomorrow" or the date
and what it means, and `rowDueLabel()` only the day once a task is done;
`taskDescription()` is what TalkBack reads for a row; and `TaskListFilter`
shows the tasks in any chosen project, where null stands for no project, with
any chosen label, and drops the projects and labels that are gone. The
repository decides `completedAt` as AI Multi does: now when a task becomes done,
unchanged while it stays done, and cleared when it is open again. The sheet
keeps what is typed in it until it's saved or discarded, the new task's and
each task's apart, also when the app closes ([Drafts](#drafts)). A deleted task
stays in the [Trash](#trash) for 30 days, and the message's Undo brings it back.

### Trash

The deleted notes, events and tasks show in one list (#764). Each kind still
belongs to its own repository, and one ViewModel puts them together:

| ViewModel | Used by | Owns |
| --- | --- | --- |
| `TrashViewModel` | `TrashDestination`, which the menu opens, and the notes list's ⋯ | the 30-day purge before the list shows, the list, restoring an item (an event with its reminder), deleting one forever, and emptying the trash, or only one kind of it |

What is the same for every kind is plain code in `ui/trash/TrashItem.kt`.
`trashItems()` makes one list of `TrashItem`s, the last one deleted first, and
gives each task its project and labels. `ofKind()` is the filter, `counted()`
says how many of each kind there are ("2 notes and 1 task"), and `daysLeft()`
counts the days until the purge, from 30 down to 1. When one kind can't be
read, the person is told, and the others still show.

The screen remembers which kind shows and which item is open.
`Screen.Trash(kind)` only says what shows at first, such as the notes when it
opens from Notes. A tap opens a note in the [editor](#note-editor), and an event or a
task in `TrashItemSheet`, which shows what it had. Deleting forever is there,
not on the rows, and always asks first. The button at the top deletes what the
filter shows and nothing else.

### Speech to text

The note editor and the task sheet turn speech into text with the recognizer
Android already has, with no library, no server and no key (#736).
`SpeechToText` (`AndroidSpeechToText` in the app, `FakeSpeechToText` in tests)
listens once and reports, as a `Flow`, the microphone turning on, the words so
far, and then what was said or why it failed. It tries the on-device
recognizer first, from Android 12, then the phone's regular recognizer
offline, then online, and moves on only when one can't take the phone's
language or reach its service before it heard a word. It destroys the
recognizers it tried only when listening ends: destroying one while the next
connects to the same recognition service can disconnect the next one too.

| ViewModel | Used by | Owns |
| --- | --- | --- |
| `DictationViewModel` | `NoteEditorDestination`, `TasksDestination` and the shell, for [the AI bar's microphone](#the-ai-bars-microphone), one each | whether the phone can turn speech into text; the listening state: idle, listening with the words so far, the text waiting for the editor, or what went wrong; and how loud the person speaks |

The editors reach it through the `Dictation` interface, so the task sheet is
tested without a ViewModel. What is said goes in at the cursor of the field
last typed in, and how is plain code in `ui/voice/Dictation.kt`: `dictate()`
puts the words in place of the selection, with spaces on either side and a
capital where a sentence starts, and `microphoneStep()` decides whether a tap
on the microphone listens, says why Multi wants it, or points to Settings.
When the editor goes to the background, listening stops and what was heard
goes in when it is back; closing the task sheet drops it.

How loud the person speaks (`SpeechEvent.Level`, from 0 to 1) comes many times a
second, so it's a flow of its own, `DictationViewModel.level`: only what shows it
is drawn again. The recognizer's events wait in a queue without a limit, so that
a burst of sounds never costs a word.

### The AI bar's microphone

While the [AI bar](#ai-bar) is empty, its round button is a microphone (#899), on
every page, in the open bar and on the AI page. What is said goes in the bar's
box, to read and correct, and from there it's what a typed request is: the
arrow sends it, to AI Multi's assistant or to the phone's own rules, and nothing
is sent or saved without a tap. It took the place of Home's microphone (#738),
which did what was said right away.

* **One for all of them.** The shell has a `DictationViewModel` of its own for
  it, with the key `aiBar`, so that it never mixes with a note's or a task's,
  and `rememberAiBarMicrophone()` asks for Android's permission with the same
  words as the editors. It's null on a phone that can't turn speech into text,
  where the bar keeps its gray arrow.
* **The panel is a window over the others.** `AiBarListening` shows it in a
  see-through `FullScreen`, because the open bar is a window too. It covers the
  bar or the box that was tapped: `Modifier.keepsPlace()` follows where that is
  on the screen, also while the keyboard closes under it. Back cancels, and a
  tap beside the panel does nothing, so no words are lost by accident.
* **What was heard** goes to `AiBarViewModel.hear()`, which puts it in the box
  with the editors' `dictate()`. When nothing was, `notHeard()` has the page's or
  the open bar's messages say why. No sound goes to AI Multi: only Android's
  recognizer hears it, as in the editors.
* **Words that may still change are gray.** `settled()` counts the whole words
  that came the same twice in a row, and the panel shows the rest `muted`.
* **TalkBack says each thing once.** The panel's `paneTitle` is what it's doing,
  so TalkBack says "Listening" when that begins, and then goes to Stop, which
  comes first (`traversalIndex`). A double tap anywhere then stops.
* **Leaving stops it.** When the person leaves the app, or Android makes the
  activity again, as when the phone goes dark, the microphone goes off, and what
  was heard is in the box.
* **Voice note goes on with it** (#905). The panel's button drops the dictation,
  hands what was said to the [recorder](#voice-notes) and opens the recording
  page (`Screen.AudioNote(said)`). It isn't there while a voice note is made
  already, or on a phone without a microphone.

### Requests understood on the phone

Say or type "Create an event on Saturday the 12th, camping trip" in the AI bar,
and it makes an event with the title "Camping trip" on that date (#738). The
sentence is understood on the phone, with rules and no AI, so it's free and
works offline. On a phone connected to AI Multi, a request goes to
[its assistant](#ai-multis-assistant) instead, and this is the way to add
something without it.

How a sentence is understood is plain code in `ui/voice/VoiceCommand.kt`:
`parseVoiceCommand()` finds what to make (an event, a task or a note), the
first day said, an event's time, and the title and the description, and says
when the day is a guess. Its words are all in `ui/voice/VoiceWords.kt`, one
`VoiceWords` per language, matched without case or accents: English and
Spanish so far, so another language is another `VoiceWords`.
`voiceWordsFor()` picks the phone's language, the one the recognizer listens
in, and any other language is understood as English.
The bar shows the result on a card, and `AiBarItem.editor()` turns it into the
`Screen` that opens its editor: the Calendar tab opens the event sheet with an
`EventPrefill`, where the time said is both when it starts (#769) and when its
reminder goes off; the task list opens the new-task sheet with a `TaskDraft`
through `TasksViewModel.newTask(draft)`; and a note opens in the note editor.
A guessed day shows on the card, in the form or in the sheet as a line saying
what to check (`TaskDraft.dateNote`, never saved), until a date is picked.

### AI bar

The AI bar (#759, `ui/aibar`) adds a task, an event or a note from any
screen. What is typed in it, or said into [its
microphone](#the-ai-bars-microphone), is [understood on the
phone](#requests-understood-on-the-phone), and the text never leaves it. A
sentence that doesn't say what to make is a task, as the bar's placeholder, "Add
a task…", says. Once the phone is connected to AI Multi, the bar writes to
[its assistant](#ai-multis-assistant) instead (#766), and the rest stays as
the way to add something without it: "Add it on this phone instead".

* **One text for the whole app.** `AiBarViewModel` belongs to the shell, so
  every screen shows the same text, and it keeps the text, whether the bar is
  open, and what Send made in the `DraftStore` as each changes, in the box
  `ai-bar` ([Drafts](#drafts)). Closing Multi or restarting the phone loses
  nothing: the bar opens again as it was, over the screen the app reopens on.
  A link closes the bar, so its screen shows.
* **Send, Save and Edit.** Send turns the text into an `AiBarItem` and shows
  it on a card, where a task's date and priority, or an event's date, can be
  set. Save saves it as a task, a note, or an event that starts and has its
  reminder at the time said (`createEvent()`, which the event sheet uses too), and only then
  drops the text; if it can't be saved, the bar opens again with everything
  and says why. Edit opens the item's editor filled in (`AiBarItem.editor()`),
  and the bar is empty again: the editor keeps the text from there.
* **Where it rests.** `AiBarPlace` is the bar, the ✦ button or hidden, kept in
  `AiBarPreferences` and read and changed through `ShellViewModel.aiBar`: the
  bar's ⋯ menu and Settings change it. `AiBarDock` draws the bar or the ✦
  over the bottom of the page, above the tabs, and `LocalAiBarSpace` says how
  much room it takes: 72 dp for the bar, 76 dp for the ✦, none while hidden.
  `SegmentPage` ends every page that much higher, and the past weeks' list
  ends with that much space, so the bar never covers a page's last row, a
  field or a button. While the page's keyboard is all the way up, the bar
  steps aside with the tabs, and the space with it. While it comes or goes,
  both are there behind it and nothing moves (#1005): the page adds only what
  the bar needs above the keyboard. Messages show above the bar.
* **Open,** it is a sheet over the page (`AiBarSheetHost`, `AiBarSheet`),
  which ⌄, Back and a swipe down close, keeping the text. What went wrong
  while saving shows in the sheet's own messages, since the sheet covers the
  page's.
* **The box shows each letter at once.** Its text goes to the ViewModel and
  comes back from its state. Collected with `collectAsStateWithLifecycle()`
  alone, it comes back a moment late, and someone who types fast lost letters,
  as the box took the older text for a change from outside. A box like this,
  and Home's quick add line, uses `collectTyped()` and `rememberTyped()`
  (`ui/components/TypedText.kt`).

### Voice notes

A voice note keeps its recording, with what was said as its text (#737, #905).
The recording is one of its note's [files](#files-on-tasks-and-notes) (#907), so
it goes to the person's other devices, is kept, deleted and brought back as those
are, and plays on all of them. The app makes AAC in an `.m4a` file, and a browser
makes WebM. What makes a file a recording is in its row in `attachments`: when it
was started (`recordedAt`), how long it is (`recordingSeconds`) and what became
of its words (`recordingWords`). In the code, the classes keep the name they were
made with, "audio note".

Migration 28 → 29 added those columns, with a row for the recording of each note
that had one. Only the file says how long a recording is, so the next start of the
app fills in the rest (`finishRecordings()`), and the first look at the storage
brings the files from `files/audio/`, where they were before. Nothing reads the
`audioFile` column of `notes` any more.

`AudioNoteRecorder`, one for the app, makes a note in a way that depends on
the phone:

* From Android 13 it keeps the sound and types what is said while it records.
  `AndroidAudioRecorder` reads the microphone at 16 kHz, encodes AAC with
  `MediaCodec` into the file with `MediaMuxer`, and hands the same audio to
  `PipedTranscriber`, which a recognizer reads through a pipe
  (`RecognizerIntent.EXTRA_AUDIO_SOURCE`) in one segmented session. It tries
  the recognizers speech to text tries, in the same order, and the next one
  gets the audio from the start, kept until the first words. A recognizer
  that reports nothing for 5 seconds, as Google's online recognizer does after
  a pause, is cancelled, and listens again once it reports that session's end,
  so the late report isn't taken for the new session's. A problem with the
  words never stops the recording.
* Before Android 13 the recording page offers a switch, which
  `AudioNotePreferences` remembers: Sound keeps the recording without words,
  and Words types what is said with `SpeechToText` and keeps no sound. Nothing
  records before Record is tapped.
* Without a microphone, there's no button for it.

A Voice note button is in the AI bar's listening panel, in the Notes header and
among the tools of a note. On a phone with one way to make a note,
`startAtOnce()` starts it with that tap. The page only shows the recording,
which belongs to the app: opening the page never starts one, not even from a
link, a widget or a restart.

* **The sound is saved first.** `stop()` finishes the file, and
  `RecordingEvent.Finished` comes as soon as it can be played. The note is
  saved right then, with the words so far, and opens. The recognizer's last
  words come after it: `finishWords()` puts them in place of the ones the note
  was saved with, or at the end if those were changed meanwhile, and until then
  the editor doesn't take typing and the recording stays on the phone: its row has
  no `checksum` yet. If the app ends in between, the note has its sound and the
  first words, and the next start of the app finishes the row.
* **What became of the words** is AI Multi's `PENDING`, `NONE_HEARD` or `WRITTEN`,
  which only goes on in that order, so a device that says it late undoes nothing.
  `WordsHere` is what only this phone knows, such as that it couldn't write them.
  `Recording.news` is what the note says about it under the player.
* **In a note that is there already,** `addVoiceNote()` gives it the recording,
  and its words go in a paragraph of their own at the end of the text. The note
  is saved before the recording page opens. If it's gone by the time the
  recording stops, or has 20 files by then, the voice note is a new note.
* **A note can have several,** each with a number that it keeps when another one is
  deleted. It's in the file's name, "Recording 2.m4a", and from the second one on
  over its words: "Recording 2, 3:15 PM". `Recordings.kt` has AI Multi's own rules
  for both (its `src/lib/voice-notes/core.ts`), so a note is the same wherever
  it's opened.
* **Pause and a call.** The person can pause it. While a call or another app
  has the microphone, Android gives silence
  (`AudioRecordingConfiguration.isClientSilenced`, from Android 10), so nothing
  is recorded and the time stands still until it's free again.
* **With the screen off** it goes on: `AudioNoteService` is a foreground
  service of type `microphone`, whose notification counts the time and can stop
  it. It stays until the last words are in.

Discard, a problem, or a note that can't be saved deletes the file. What was
recorded when the app's end interrupted it can't be played: it's in a `.part` file,
which the next run of the app deletes.

**Write the words** is for a recording that came without them, such as one made in
a phone's browser (#907). `RecordedWords`, one for the app, has a
`RecordingListener` listen to the file, and puts the words at the end of the note's
text, all at once.

* **It needs Android 13,** as typing while recording does. `AndroidRecordingListener`
  decodes the file (`readSound()`) and hands the sound to the same
  `PipedTranscriber`. An older phone says where the words can be written instead.
* **The recognizer gets the sound at most twice as fast as it was said**
  (`FILE_SPEED`), so a minute takes half a minute. A file can be read far faster,
  but recognizers leave out what they can't listen to in time, whole sentences at
  once, and don't say so.
* **Nothing is written twice.** The phone asks AI Multi for what changed before it
  saves the words, and `writeWords()` keeps the first ones: if another device wrote
  them meanwhile, that one's stay. Then AI Multi gets the text, and after it that the
  words are written.
* **Only the phone's memory knows that it's writing.** If the app ends, the
  recording is as it was, and the person can ask again.

| ViewModel | Used by | Owns |
| --- | --- | --- |
| `AudioNoteViewModel` | `AudioNoteDestination` | the ways this phone can make a note and the one chosen, the recorder's state (idle, recording with its words, saving, or what went wrong), how loud the voice is, and the time it shows, once a second |
| `NotePlayerViewModel` | `NoteEditorDestination`, for each recording of the note that is on the phone | the player: opening the recording, or saying that it can't be played; play, which pauses the one that plays, pause, the position while it plays, seeking and the speed; and saving a copy of the sound where the person picks |

The recording stays through edits, the trash and back, and goes once the note is
deleted for good: Delete forever, Empty trash, the 30-day purge, or deleting
without the trash. Delete the sound deletes only the recording, for everyone who
has the note, and the text stays. A voice note whose title and text were emptied
stays, with its recording, as "Voice note". Share the sound hands other apps the
file through the app's `FileProvider`, for that share only.

### AI Multi account

Signing in to AI Multi (#740) uses its OAuth 2.1 server, so the app gets tokens
and never sees the password. `AiMultiAccount` (`OAuthAiMultiAccount` in the
app, `FakeAiMultiAccount` in tests) owns the connection. Three places show it,
all with an `AccountViewModel`:

| Place | What it does |
|---|---|
| The account sheet, `AccountSheetHost` (#900) | Signs in and [logs out](#logging-out), and says who is signed in and how sync is going, in the one line that `syncLine()` picks. It shows what the phone knows, so opening it asks AI Multi for nothing, unless someone who isn't signed in may continue with Google. |
| The offer on the [first start](#navigation), `SignInOfferDestination` (#850) | Signs in, with the same buttons. It shares the sheet's view model, the activity's. |
| The AI Multi page, `AccountDestination`, from Settings (#758) and from the sheet's line | Says everything about [sync](#sync-with-ai-multi): what waits, what AI Multi didn't accept and why, how far an upload is, and how much is [only on this phone](#what-is-only-on-the-phone). Its Sign in opens the sheet. When it opens, it asks AI Multi whether the phone is still connected. |

Closing the sheet ends a sign-in that waited for the person
(`AccountViewModel.closed()`). One that AI Multi has all it takes for goes on.

Signing in on the sheet closes it (#902), also when Android ended the app while
AI Multi's page was open.

**What signing in leads to** shows on whatever page the person is on (#908).
`ShellViewModel.arrival` has it, which `arrivalOf()` works out from the account
and the sync:

* **Their work is on its way:** a thin line under the top bar, `ComingWorkLine`,
  from the sign-in until the first sync is done (`SyncStatus.isArriving`). If it
  can't come, the line says so, with Try again.
* **The question** about what is [only on the phone](#the-first-upload),
  `AddWorkSheet`, once the account's work is all here. It waits while another
  sheet or the menu is open, and while the person types on the page, which it
  knows as the tabs do: a field there has the focus and the keyboard is up.
  Closing it is no answer: it comes back the next time the person opens the app.
* **What became of their yes:** "Added 7 items. This phone and the web now
  match.", once, in a message. The sync keeps the number until that was told
  (`onAddedTold()`), also over a restart.

**A page that needs an account** shows `NeedsAccount` to someone without one
(#902): Chats, a project's chat and the AI page say what they have, and then the
same as Home's card, `OnlyOnThisPhone`, with the same Sign in. A new page of
that kind uses it too.

**Sign in with email** opens AI Multi's own page. **Create an account** opens
the same page with `prompt=create`, which starts it on signing up:

```mermaid
sequenceDiagram
    participant P as Person
    participant M as Multi
    participant B as Custom Tab
    participant A as AI Multi
    P->>M: Sign in with email
    M->>A: read its metadata, register the app
    M->>B: open the sign-in page (PKCE challenge, state)
    P->>B: log in, Allow
    B->>M: <app ID>:/oauth2redirect?code&state
    M->>A: trade the code and the PKCE secret
    A->>M: access token (an hour) and refresh token
```

**Continue with Google** (#850) needs no browser and no Allow:

```mermaid
sequenceDiagram
    participant P as Person
    participant M as Multi
    participant G as Google Play services
    participant A as AI Multi
    M->>A: read its metadata: is Google sign-in on?
    P->>M: Continue with Google
    M->>A: ask for a nonce
    M->>G: open the list of accounts (AI Multi's client ID, the nonce)
    P->>G: pick an account
    G->>M: ID token
    M->>A: register the app, send the ID token
    A->>M: access token (an hour) and refresh token
```

* **AppAuth** (`net.openid:appauth`) makes the PKCE secret and the `state`,
  opens the page in a Custom Tab through `SignInPage`, and checks the `state`
  of the answer. The answer has everything the next step needs, so it works
  even if Android ended the app while the page was open. Its activities are
  AppCompat ones, and crash without an AppCompat theme in the manifest.
* **`GoogleAccounts`** (`CredentialManagerGoogleAccounts` in the app,
  `FakeGoogleAccounts` in tests) has Android's Credential Manager show Google's
  list, and says how it ended: an account, closed, none on the phone, no Google
  Play services, or failed. The ID token it brings is Google's word for who the
  person is. Only AI Multi checks it, with a nonce that works once, so every
  try starts with a new one.
* **Google's button shows only where AI Multi offers it:** its metadata has
  `google_sign_in`, with its client ID at Google, while that's on
  (SamuelPinoP/AI-Multi-Task-Management#725). The app keeps the metadata for an
  hour, as AI Multi lets it, so looking for Google and then signing in asks
  once. Google gives the ID token only to a build whose app ID and signing key
  have a client in AI Multi's Google Cloud project.
* **What goes wrong has its own words:** AI Multi's error codes become an
  `AuthProblem`, and `AccountNotice` says what happened and what to do, in the
  words of the web's log-in page where it has some (#910). After too many tries,
  AI Multi's `Retry-After` says how long to wait. Nothing that goes wrong with
  Google stops the email buttons.
* **Who is signed in** (the `name` and `email` in `AccountStatus.Connected`) is
  what AI Multi's token answers say (SamuelPinoP/AI-Multi-Task-Management#760),
  or else the address in Google's ID token. The app asks for neither: on a phone
  that signed in before it kept them, they come when its access token is renewed.
  Without an address, the page says "Signed in to AI Multi", and so does the
  sheet with neither.
* **`AuthServer`** makes the other requests itself. It takes addresses from AI
  Multi's metadata only if they are at the address the build names, and it
  never sends a request twice. `askAiMulti()` is the plain HTTP under it and
  under sync.
* **A refresh token works once.** AI Multi ends the connection when one comes
  back a second time, so `OAuthAiMultiAccount` is one per app, makes one change
  at a time, and finishes it even if its screen closes.
* **When it talks to AI Multi:** when the person signs in or out, opens the AI
  Multi page, or opens the sheet or the offer signed out, and when the app opens
  with an expired token. Never on a timer, and never with a token that still
  works, but for that page. If AI Multi says the connection has
  ended, the tokens are deleted and the page says so; any other failure leaves
  the connection as it was. [Sync](#sync-with-ai-multi) has its own moments.
* **An ending is told once** (#895), on whatever page is in front: `endToTell`
  is true from then until the shell says it in a message and calls
  `endTold()`, also over a restart, since a sync that nobody sees can be what
  finds out.
* **`EncryptedAccountStore`** keeps the tokens in SharedPreferences, encrypted
  with an AES-256 key that Android Keystore makes and never gives out
  (`KeystoreTokenCipher`). The file stays out of backups, and nothing about a
  token is ever logged.
* **The address is the build's** (`AI_MULTI_URL` in `app/build.gradle.kts`):
  release builds use the real AI Multi,
  `https://ai-multi-task-management-vercel.vercel.app` (#846). Debug builds use
  a local one, and may use http only with it. The one CI publishes for the
  owner's phone uses the real one too: the publish job passes its address as the
  Gradle property `multiAiMultiUrl` (#854). The build stops if either isn't an
  https address with nothing after the host, the shape of AI Multi's `issuer`,
  so no build can ship unable to sign in.
* The redirect's scheme is the app's ID, from the manifest and
  `Context.packageName`: `io.github.samuelpinop.aimulti`, and
  `com.example.multi` in debug builds until the app is on Google Play (#745).
  AI Multi lets only the app's IDs sign in as the app (`MOBILE_APP_IDS` in its
  `src/lib/mobile/app.ts`).

### Sync with AI Multi

`AiMultiSync` (`RoomAiMultiSync` in the app, `FakeAiMultiSync` in tests) keeps
the phone's notes, tasks, labels, projects and one-day events the same as AI
Multi's while the phone is connected (#741). One sync runs at a time, outside
the screens, and only at these moments:

* **The app opens:** once per visit, from `MainActivity.onStart()`, unless a
  sync finished in the last three seconds and there is nothing to send.
* **Something changes while it is open:** three seconds after the last change,
  so what changes close together goes in one request, and never less than ten
  seconds after the request before it ([below](#changes-while-the-app-is-open),
  #856).
* **The person leaves it:** from `onStop()`, and only if the phone has
  something that AI Multi doesn't. When that ended the app, as swiping it away
  in Recents does, Android sees to it a little later
  ([below](#changes-without-a-connection), #1002).
* **The person signs in,** or adds what is
  [only on the phone](#what-is-only-on-the-phone) to their account (#743).
* **AI Multi says something changed there,** in a
  [push message](#push-messages) (#742).
* **The phone is online again with something that couldn't go,** also while the
  app is closed ([below](#changes-without-a-connection), #998).

It never runs on a timer. After a sync that fails, Android calls the app again
only if something here still has to go. Anything else waits for the next of
these moments.

```mermaid
sequenceDiagram
    participant D as events.db
    participant M as Multi
    participant A as AI Multi
    M->>D: what changed since the last sync? Mark it as sent
    M->>A: those changes and the cursor
    A->>M: what became of each change, what changed there, the next cursor
    M->>D: save it all and the cursor in one transaction
    Note over M,A: again only while either side has more
```

When nothing changed, a sync is this one request.

* **The repositories don't know about sync.** What it knows is in tables of its
  own, two of which migration 21 → 22 added. `sync_items` has AI Multi's version
  of each item, a copy of the item as AI Multi last had it, what the phone sent
  and hasn't heard back about, and the item's `updatedAt` when there was
  nothing to send: a row with another `updatedAt` may have something.
  `sync_state` has the account, the cursor, when a sync last finished, and
  what AI Multi [knows](#what-each-side-knows). `apart_items` lists what is
  [only on the phone](#what-is-only-on-the-phone). The
  [files on tasks and notes](#files-on-tasks-and-notes) have two more.
* **Only changes move.** `SyncKind.changes()` compares the item with its copy
  and sends the fields that differ. A note that was only opened has none. Until
  #1004, opening one also put capitals in its links, which AI Multi never got.
  Migration 27 → 28 took them out again, with the copies (#1010), and
  `isUnchanged()` passes over them in a note that had no copy then, such as
  another account's.
* **Nothing is lost if the app ends at any moment.** An item counts as sent
  once AI Multi says that it has it, and the cursor moves in the transaction
  that saves what came before it. A change that was never answered goes out
  again just as it was, before anything newer, so AI Multi's answer tells the
  phone's own change from someone else's.
* **A tombstone goes** once AI Multi has the delete, or if it never had the
  item. Every other tombstone stays until then.
* **The first answer comes before the first change.** It says which account
  this is. What is on the phone at that moment isn't sent: the person is
  [asked about it](#the-first-upload), except a project or a label that a task
  of the account has. The same happens each time they sign in, with what AI
  Multi doesn't have. When AI Multi ended the sign-in by itself, signing in to
  the same account goes on from where sync was.
* **Reminders follow.** An event that AI Multi changed has its reminder set
  again, and one that it deleted has its reminder cancelled.

#### Changes while the app is open

A task that is marked done on the phone is on AI Multi a few seconds later
(#856). In a project that others are in too, AI Multi's live updates then show
it as done on the open pages of everyone in it. What only the person can see
shows on their own open pages with SamuelPinoP/AI-Multi-Task-Management#744, and
without it once they come back to the page.

Each request uses up some of AI Multi's free plan, so `ChangeBundles` decides
when one goes out, and nothing but a change leads to one.

* **The database says what changed.** `SyncDao.observeChangesSince()` has the
  rows that may have something to send and changed since the app was opened. An
  item that wasn't there before, or that has a new `updatedAt`, is a change.
  Reading an item, scrolling a note and setting a reminder leave its
  `updatedAt` alone, a sync writes it together with the one in `sync_items`,
  and after a request that failed the row is the same as before, so none of
  these leads to a request.
* **One request for each bundle.** Someone who writes on while a request is
  under way has more to send as soon as it is over. While the app is open, that
  goes with the next bundle instead of in this sync. When the app isn't open, a
  sync goes on until nothing is left to send.
* **Leaving the app sends the rest at once**, and ends the waiting. A request
  that is under way goes on. In case Android stops the app before the answer is
  there, it's [left to Android](#changes-without-a-connection) as well.
* **It costs little.** Someone who changes a few things and leaves makes one
  request, as before: it goes out while the app is open, and there is nothing
  left to send on leaving. Someone who keeps changing things makes one for each
  bundle, at most six a minute.

#### Changes without a connection

What the person changes offline goes by itself once the phone is online again
(#998), also when the app is closed by then or the phone was restarted. Android
sees to that: `SyncSendService` is a job that needs a connection and is kept
while the phone is off. `RoomAiMultiSync` asks for it through `SyncOutbox`
(`SyncSendService.Outbox` in the app, `FakeSyncOutbox` in tests). With a
connection, the same job sends what the app didn't live to send (#1002).

* **There's a job only while something isn't there yet.** Each sync says so at
  its end: if it failed, or the phone is offline by now, and `findChanges()`
  still has something, it asks for the job. Otherwise it cancels it, but for what
  has changed meanwhile and waits for its bundle. So with nothing waiting there's
  no job and no request, and one sync takes along all that waits.
* **Only what may go counts.** `findChanges()` leaves out what the person hasn't
  agreed to and what is [only on the phone](#what-is-only-on-the-phone), and
  nothing may go on a connection that only reads. After logging out, or once AI
  Multi ended the sign-in, nothing may either, so that ends the job too.
* **Two moments don't wait for a sync to fail,** as the app may not live to see
  it. When something changes, the job is asked for at once: an app that is swiped
  away in Recents ends within milliseconds. When the person leaves with something
  to send, a request can take longer than Android lets the app run.
* **While the app is open, the job adds no request.** With a connection it waits
  30 seconds, and the app's own request goes out after three and cancels it. If it
  comes all the same, because someone writes for longer without a pause or AI
  Multi takes its time, `sendWaiting()` leaves the change to the app
  (`ChangeBundles.isWaiting`) and Android comes back later. The app asks once and
  not for each change: Android stops listening to one that asks more than about
  250 times a minute.
* **Offline, a sync ends at once** (`SyncServer.isOnline`), with
  `SyncProblem.Unreachable`, instead of waiting for its time limit.
* **A job asked for offline goes as soon as there's a connection,** within
  seconds. From Android 12 it's an expedited one, so that a closed app doesn't
  wait for others to go with. An app gets only so many of those in a day, and
  after that it's a plain job, for which Android picks the moment.
* **When AI Multi doesn't answer, it's left alone for a while.** The job comes 30
  seconds after it was asked for, then after a minute, then after twice as long
  each time, up to 5 hours. A sync that fails meanwhile doesn't start that over,
  unless the phone is offline: then there's nothing to spare AI Multi.

#### The first upload

What was on the phone before the person signed in goes to AI Multi once, and
only after they say yes (#743). They are asked right after the first sync, on
the page they are on (#908).

* **Until the first sync is done, nothing changes on the phone.** Its lists have
  its own items and, page by page, the account's. A sync that stops there goes
  on with the next one.
* **The question says what would go.** `SyncStatus.firstUpload` counts the
  notes, events, tasks, projects and labels, and how many more are in the
  phone's trash. What [can't go](#what-maps-to-what), such as an event without a
  day, isn't counted and stays in the lists. With nothing to count but the
  trash, nobody is asked, and the trash stays the phone's.
* **A new account isn't asked.** If the first answer has nothing at all, in use
  or in the trash, the phone's work goes there right away, as a guest's does on
  the web. AI Multi doesn't say whether an account is new, so an old one that is
  empty gets it too.
* **An upload is an ordinary sync.** `sync_items.waiting` is 1 for an item that
  waits for the question, 2 once the person said yes, and 0 again once AI Multi
  has the item or refuses it. Sync passes over the items that wait and sends the
  others as new ones, 100 at a time. So an upload that stops goes on with the
  next sync, also in another run of the app, and one that runs twice adds
  nothing. `sync_state.added` counts what arrived.
* **Nothing on AI Multi is written over.** New items go beside what is there.
  An item that AI Multi has already, or a label with a name that it has, is
  merged like in any other sync.
* **The trash goes to AI Multi's trash,** each item with the time it was
  deleted, so it can come back on either side. After the first upload, what is
  deleted before AI Multi has it isn't sent.
* **The yes counts for one account.** With another one, the person is asked
  again about what the first one didn't get.

#### What is only on the phone

`apart_items` (#908, migration 26 → 27) lists what is on the phone but not in
the account it is signed in to, with the reason: the person hasn't answered yet,
they left it out, or it's in the account that the phone synced with before.

* **Its own row stays as it was,** and what lists, counts or searches the rows
  passes over it (`IN_USE` in `EventDatabase.kt`). So it's in no list and no
  calendar, sync never sends it, and it's back once its row in `apart_items` is
  gone. A new query that lists notes, events, tasks, labels or projects uses
  `IN_USE` too. One that reads or changes a row by its ID uses `NOT_DELETED`, as
  a page may still be open on it.
* **`AiMultiSync.apart` has it for the "Only on this phone" page,**
  `OnlyHereDestination`, from Settings and from the AI Multi page. There the
  person reads an item, adds it (`onUpload(uuid)`) or deletes it for good
  (`ApartWork.delete()`). Adding a task takes along its project, its labels, the
  task it's in and its subtasks. Nothing is deleted by itself.
* **The reminders of what they left out are off,** and on again once it's added.
* **[Logging out](#logging-out) brings back what they left out:** without an
  account, there's nothing to keep it apart from. The next sign-in asks about it
  again.
* **Another account gets nothing of the first one's.** What AI Multi had goes
  apart, with its files, when the next answer comes from another account, and
  can be read and deleted there, but not added. Once the first account is back,
  its first sync finds each item again by its ID, and nothing is there twice.
  This is for a sign-in that AI Multi ended: whoever logs out themselves leaves
  nothing of the account on the phone.

#### Logging out

Logging out (#909) takes the account's work off the phone, as on the web, and
what was only ever on the phone stays. `LogOut` (`AiMultiLogOut` in the app,
`FakeLogOut` in tests) is one for the whole app, so it goes on when the account
sheet closes or the person leaves the app.

1. **What waits goes first:** changes, files, chat messages, and what the person
   made and deleted since they signed in, which goes to AI Multi's trash.
2. **Then the work leaves the phone** (`SyncedWork.remove()`), all of it or
   nothing: every item that AI Multi has, what sync knows, and the files and
   reminders of those items. The chats, the assistant's chat, the
   drafts, the notifications and the last screen go right after (`forgetUse()`).
   The widget has no note of its own: a tap opens the list once there is none. It
   holds the lock that a sync holds, so none brings anything back meanwhile.
3. **Then the phone signs out,** and `MainActivity` starts over, with nothing of
   the screens there were: the app opens on the offer to sign in, as a new one.
   No [job](#changes-without-a-connection) is left that would send anything.
   It keeps its window, in which Android 15 would lay out the screens as in an old
   app, between its bars (`keepReachingUnderTheBars()`).
   Until then, what the screens say about the account stays (`heldDuring()`): a
   phone without its work looks as if the person had just signed in.

* **Nothing leaves that AI Multi doesn't have,** unless the person says so. If
  something would be lost, everything stays, and `LogOutDialog` says what
  (`LostWork`): changes that couldn't go or that AI Multi refused, files that no
  other device has, a voice note's recording among them, or that AI Multi can't say
  it about, and reminders to come, which are never on AI Multi. After 20 seconds of
  sending, it asks too, and the sending goes on unless they log out.
* **What isn't in the account stays:** what they left out of it, which is back in
  the lists, another account's, which stays apart, what [can't
  go](#what-maps-to-what), such as weekly goals and an event that repeats, what
  was made on a connection that only reads, and the phone's trash from before they
  signed in (`AiMultiAccount.signedInAt()`).
* **If the app ends partway, or something fails,** such as on a full phone, the
  phone is still signed in, and the next sync brings back what had left.
* **When AI Multi ends the sign-in, that isn't logging out:** nothing leaves, also
  not the chats and what waits in them. The app says "Sign in again to keep
  syncing", and signing in to the same account goes on from where sync was. If
  someone else signs in, the chats go before their first token is kept.
* **A new table for the account's work** is cleared in `SyncedWork.remove()` or
  with what else logging out forgets. `LogOutTest` looks at every table, once it
  puts something in the new one.

#### What maps to what

An item has the same ID on both sides: the phone's `uuid` is AI Multi's `id`,
whichever side made it.

| AI Multi | Multi |
| --- | --- |
| Project: name, description, color, status, priority | The same |
| Project: its members, by ID and name | `project_members`, which the phone only reads |
| Label: name, color, project | The same, with the project's uuid |
| Task: title, description, status, done at, priority, due date, project, labels | The same |
| Task: its parent, by ID | `parentUuid` |
| Task: its assignee, by ID | `assigneeId` |
| Note: title, text | `header`, `content` |
| Task and note: their files, in order | `attachments`, which a sync only reads. A file that is added or deleted on the phone has a request of its own: see [Files on tasks and notes](#files-on-tasks-and-notes). A note's recordings are among them, with their length, their time and what became of their words |
| Event: title, description, location | `title`, `description`, `address` |
| Event: the day of `startTime` | `date` |
| Event: its time, with `hasStartTime` | `startTime`, which AI Multi [takes from the phone](#what-each-side-knows) only with `startTimes` |

Some things have no match, so they stay where they were made, and sync never
clears them:

* **On the phone:** weekly goals, reminders, the file an old note was imported
  from (`attachmentUri`), where a note was read to, events without a day, and
  events that repeat ("Every Monday").
* **On AI Multi:** events that last for days or repeat, and what else its tasks,
  notes and events have, such as a task's section or an event's end time.

An event that is already on both sides stays on both when one of them makes it
repeat, and keeps its day on the other. Deleting an item for good on the phone
leaves it in AI Multi's trash, for as long as AI Multi keeps it there.

An item over 1 MB, such as a note with a whole book in it, also stays where it
was made: Android reads at most 2 MB of a row, and `sync_items` can have the
item twice. The AI Multi page says so. The files on an item don't count: they
come only from AI Multi, and aren't in `sync_items`.

#### When both sides changed

`SyncKind.merge()` compares both sides with the copy they last had in common,
field by field, so two changes only meet when they are about the same thing:

| What happened | What both sides get |
| --- | --- |
| Different fields changed | Both changes |
| The same field changed | The later change |
| A note's text changed on both | The later text, and the other one as a new note, "<title> (conflict copy)", unless the later text has all of it |
| A task's labels changed on both | What either side added, without what either took away |
| One side deleted it, the other changed it | The item, with its changes |
| One side deleted a label or a project | The delete: they have no trash to come back from |
| Both made a label with the same name | AI Multi's label, on the phone's tasks too |
| A task moved to another project, a subtask of it was added on the other side | The subtask, in the project its parent is in now |
| A task moved to a project that AI Multi has deleted | The task and its subtasks, in no project |
| A task was assigned to someone who left the project meanwhile | The task, assigned to nobody |
| AI Multi deleted a task for good, a subtask of it was added on the phone | That subtask, as a task of its own, also once the task is restored |

Later means by AI Multi's clock: each answer says what time it is there, so a
phone whose clock is wrong doesn't win or lose because of it.

#### What each side knows

The first version of sync had no subtasks and no assignees (#855), and an AI
Multi from then would take a subtask for a task of its own. Files came later
still (#864), and so did the start times of the phone's events (#769) and voice
notes' recordings (#907). So each side says what it knows, by the names
`subtasks`, `assignees`, `attachments`, `startTimes` and `recordings`:

* **The phone says it in every request,** and AI Multi answers with the ones it
  knows too. An app that says nothing gets the answers of the first version.
* **What AI Multi doesn't know stays on the phone:** a subtask doesn't go
  there, and isn't counted in the [first upload](#the-first-upload); `parentId`
  and `assigneeId` aren't sent, and count as unchanged. If AI Multi goes back
  to an older version, the phone hears of it in the answer to what it sent, and
  sends that part again once AI Multi knows it. A subtask that went by then is a
  task of its own. Without `attachments`, the phone makes no request about
  files, and a file added on the phone stays on it.
* **Without `recordings`, voice notes' recordings stay on the phone,** and only
  their text goes: that AI Multi would take a recording for any other file.
* **Without `startTimes`, start times go one way.** AI Multi says when its
  events start, and the phone takes that. A time set on the phone stays on it
  until the time changes on AI Multi: it isn't sent, and doesn't count as a
  change to the event (`Side.notTaken`), so an event deleted on AI Multi goes
  here too.
* **When AI Multi learns something new, the phone reads everything again,**
  once: subtasks and files that haven't changed since are behind its cursor.
  Then it sends its own, also the start times that were set before.

A subtask goes to AI Multi with its parent or after it, never before. If the
parent is only on the phone, it goes along, as a project does. If AI Multi
won't ever have it, because it was deleted on the phone first, the subtask goes
as a task of its own, and stays one if the parent is restored: AI Multi never
puts a task that it has inside another one. So once AI Multi has a task, what it
says about the task's parent counts, and the phone never sends one again. After
each answer the phone also puts every subtask in its parent's project
(`gatherSubtasks()`), as the person can move a task while its new subtask
arrives (#861).

#### The API

`SyncServer` is the phone's side of `POST /api/mobile/sync`, with the access
token as a bearer token. AI Multi's side is
SamuelPinoP/AI-Multi-Task-Management#688, with subtasks and assignees in
SamuelPinoP/AI-Multi-Task-Management#742, files in
SamuelPinoP/AI-Multi-Task-Management#748 and recordings in
SamuelPinoP/AI-Multi-Task-Management#783, and `FakeSyncServer` stands in for it
in tests. It's in `app/src/sharedTest`, with the other fakes that both the unit
tests and the emulator tests use. AI Multi doesn't take the phone's start times
yet: that waits on SamuelPinoP/AI-Multi-Task-Management#722, which has to answer
`startTimes` in `knows` from then on. The request:

```json
{
  "account": "the account ID of the last answer, or null",
  "cursor": "the cursor of the last answer, or null to read everything",
  "changes": [
    {"kind": "task", "id": "…", "version": "7", "deletedAt": null, "fields": {"title": "Call Ana"}}
  ],
  "knows": ["subtasks", "assignees", "attachments", "startTimes", "recordings"],
  "push": "the phone's address for push messages, left out if it has none"
}
```

`version` is the one the change was made to, or null for a new item. `fields`
has what changed, or everything for a new item. A new task, note or event with
a `deletedAt` was in the phone's trash: AI Multi makes it in its own trash,
deleted at that time. A request has at most 100 changes and about 1 MB. The
answer:

```json
{
  "account": "…",
  "time": "2026-12-13T18:00:00.000Z",
  "results": [{"kind": "task", "id": "…", "status": "saved", "version": "8"}],
  "items": [
    {"kind": "note", "id": "…", "version": "3", "updatedAt": "…", "deletedAt": null, "fields": {"title": "…", "content": "…"}}
  ],
  "cursor": "…",
  "more": false,
  "knows": ["subtasks", "assignees", "attachments", "startTimes", "recordings"],
  "files": "the version of all the files, for the phone to compare",
  "push": true
}
```

* **Fields by kind.** Times are UTC, days are `yyyy-MM-dd`, and an empty field
  is null.
  * `project`: `name`, `description`, `color`, `status`, `priority`,
    `createdAt`, and one that the phone only reads: `members`, everyone in the
    project, the person included, as `[{"id": "…", "name": "Ana"}]`, or `[]`
    when nobody shares it
  * `label`: `name`, `color`, `projectId`, `createdAt`
  * `task`: `title`, `description`, `status`, `completedAt`, `priority`,
    `dueDate`, `projectId`, `labelIds`, `parentId`, `assigneeId`, `createdAt`
  * `note`: `title`, `content`, `createdAt`
  * `event`: `title`, `description`, `location`, `date`, `startTime` (`HH:mm`, or
    null when it lasts all day), and two that the phone only reads: `endDate`
    (its last day, when that is another one) and `repeats` (`NONE` when it
    doesn't)
  * `task` and `note` also have `attachments`, which the phone only reads: their
    files in order, or `[]`, each with `id`, `name`, `type`, `size`, `checksum`,
    `previewType` and `preview` (at most 8 KB, in base64). An answer that gets
    too long leaves out some of the previews. A voice note's recording also has
    `createdAt`, when it was started, `recordingSeconds`, which is null for any
    other file, and `recordingWords`: `PENDING`, `NONE_HEARD` or `WRITTEN`
* **`knows`** is what this app syncs besides what the first version did, and the
  answer has the ones AI Multi knows too: see
  [What each side knows](#what-each-side-knows). `parentId` needs `subtasks`,
  `members` and `assigneeId` need `assignees`, the items' `attachments` and the
  answer's `files` need `attachments`, and what makes one of those a recording
  needs `recordings`. AI Multi says `startTime` to every
  app, but takes it only with `startTimes`. To an app that doesn't say
  `subtasks`, a subtask is a task that is gone (`fields` null). An item's
  `version` covers all that this app gets of it, so a task and a project have
  another one once this app gets more.
* **A subtask is in its parent's project,** whatever the change says: the phone
  leaves out its `projectId`, or gives the one it knows for a new one, and takes
  AI Multi's. The parent can be in the trash. When a task moves, its
  subtasks changed too, and so did every task whose assignee left the project.
  A change to one of those subtasks in the same request, made to its version
  from before the move, is saved too.
* **`parentId` is for new tasks only,** and never changes afterwards.
* **A task for a project that AI Multi doesn't have** stays where it was, and a
  new one is in no project. A label for one is refused.
* **Deleting a task for good deletes its subtasks,** each with an item of its own
  whose `fields` are null.
* **A change is saved only if its `version` is the item's current one.** Its
  `status` is one of these:

  | `status` | When | What comes with it |
  | --- | --- | --- |
  | `saved` | AI Multi has the change now | The new `version`, and in `fields` only what it saved differently, such as a task without a label that it doesn't have |
  | `conflict` | The item has another version | The `item` as it is there |
  | `gone` | AI Multi doesn't have the item, and the change doesn't make it: it has a `version`, or it deletes a project or a label | |
  | `refused` | AI Multi can't have the item like this, such as a subtask of a subtask or an assignee who isn't in the project | A `reason` for the person to read, and the `item` that has the name when a label's is taken |

* **`items` is what changed there after `cursor`**, in pages while `more` is
  true. An item may come twice but is never left out, and what the phone just
  sent needn't come back. `fields` is null when the item is gone for good, when
  the person can't see it any more.
* **An item changed when anything here about it did**, also because its label
  or project was deleted, or because someone joined or left the project.
* **`push` goes with every request**, so telling AI Multi the phone's address
  takes none of its own. AI Multi keeps the address with the connection, in
  place of the one before, and takes it away from any other connection, since
  the person may have signed in with another account. A request without one
  changes nothing. The answer says true if AI Multi sends
  [push messages](#push-messages) there, and the AI Multi page then says that
  the phone also syncs when something changes on AI Multi.
* **Other answers:** 401 gets a new access token once, 404 means that this AI
  Multi doesn't sync, 409 that the token is another account's, and 410 that the
  cursor is too old, so the phone reads everything again and drops what AI
  Multi no longer has. A cursor's age counts from the answer that gave it.
  After any other failure everything waits for the next sync.

#### Files on tasks and notes

Photos, videos and other files on a task or a note are on every device of
everyone who can see it, and stay there (#864). AI Multi's cloud, Cloudflare R2,
only passes them on: a file is deleted from it once every device has it, or
after 7 days, and a device that still needs it then gets it from another one.
This phone is one of those devices, while it's connected.

```mermaid
sequenceDiagram
    participant M as Multi
    participant A as AI Multi
    participant R as Cloudflare R2
    A->>M: a sync: which files there are, and their version
    M->>A: check-in: the files that are here
    A->>M: what to download, send and delete, with links
    M->>R: download, or upload
    M->>A: check-in: the files that are here now
    Note over M,A: nothing more until a sync brings another version
```

* **The sync brings what there is to know** about each file: its name, type,
  size, SHA-256 and a small preview, which `PhoneItems.saveAttachments()` puts in
  the table `attachments` (migration 23 → 24).
* **`AiMultiFiles` keeps the files themselves in step** (`RoomAiMultiFiles` in
  the app, `FakeAiMultiFiles` in tests). It checks in once after the first
  sync, and then only when a sync's `files` isn't the version of the last
  check-in, after downloads and uploads, when the person asks for a file or
  removes one, and when AI Multi or something that failed says to ask again. It
  never asks on a timer. `attachment_state` has how far it has come.
* **While the app is closed, Android's `JobScheduler` starts it** for what's
  left (`FileJobs`, `AttachmentJobService`): a file that was on its way when the
  app ended, another try after 30 seconds, 2 minutes, 10 minutes and then an
  hour, the moment AI Multi named, or Wi-Fi for videos.
* **A file is in `files/attachments/`,** under its ID (`AttachedFiles`), in the
  app's private storage and out of Android's backups. It's there only once all
  of it is and its SHA-256 matches. Until then its bytes are in a file ending in
  `.part`, which the next run of the app deletes.
* **Videos wait for a connection without a data limit,** unless the person opens
  one. With less than 500 MB left after a file, the phone doesn't download it,
  and the AI Multi page says that the phone is almost full.
* **AI Multi says when a file can go.** The app deletes one only when a check-in
  says so, or when AI Multi never had it. When AI Multi deletes a task or a note
  for good, its files go with it there; if the item goes back from the phone,
  they are attached again as new ones, so each gets a new ID, and `formerUuid`
  has the old one until the file has its new name.
* **Changes to files take turns with the sync,** in one `Mutex`: an answer of
  the sync from before a file was attached would take it away again.
* **A [voice note](#voice-notes)'s recording is one of its note's files** (#907),
  and goes once its last words are in, after the text that has them. It's the only
  kind of file of which something changes later: what became of its words.
* **[Logging out](#logging-out) takes the files off the phone,** with their tasks
  and notes. It first asks AI Multi which of them no other device has, and names
  those.

**On the pages** (#865), `AttachmentsRepository` (`RoomAttachmentsRepository` in
the app, `FakeAttachmentsRepository` in tests) puts the database, the storage
and what `AiMultiFiles` is doing together, so each file comes as an `Attachment`
with its `FileState`: here, being added, coming, missing with why, or removed
from this phone. `AttachmentsViewModel` has the files of one task or note at a
time for `AttachmentsSection`, in the task sheet, and for the note editor.

* **Files work without AI Multi too.** They stay on the phone, and go with their
  task or note once that goes up.
* **The person picks them with Android's pickers,** `PickMultipleVisualMedia` and
  `OpenMultipleDocuments`, which need no permission. `ContentPickedFiles` reads
  what they gave.
* **`FileRules.kt` has AI Multi's rules and words:** the types it takes by the
  name's extension, 10 MB for a file and 100 MB for a video, and 20 files on a
  task or a note. What it wouldn't take is refused before anything is copied.
* **A file that's being added is in `attachments` from the start,** with an empty
  `checksum`, so the page has one source and shows it at once. It isn't sent
  before all of it is here. If the app ends meanwhile, nothing shows what is
  left, and it's deleted.
* **`SmallPreviews` makes the preview** of a photo or a video that other devices
  show until they have the file: a JPEG of at most 8 KB.
* **The app shows photos and videos itself,** with Android's `ImageDecoder` and
  `VideoView`, over the whole screen (`AttachmentViewer`, in a window of its own:
  `FullScreen`). Other files open in the app that the phone has for them, through
  the `FileProvider`, which lets that one read only that file.
* **Remove from this phone asks AI Multi first,** as only it knows whether another
  device has the file. Delete is for every device of everyone, and for this phone
  alone when AI Multi doesn't have the file.

The requests of `AiMultiFiles`, all but those to a link with the access token
(`AttachmentServer`):

| Request | What it does |
| --- | --- |
| `POST /api/mobile/attachments/device` | The check-in. It says `held`, every file that is here, and what happened since the last one: `sent`, `wanted`, `removed` and `damaged`. The answer has the new `version`, and what to do: `get` and `send` with links, `drop`, `noRoom`, `gone` (of the wanted ones, those that no device has any more), `last` (of the removed ones, those that stay because no other device has them) and `again`, in how many seconds to check in anyway |
| `GET /api/mobile/attachments/device` | The files that only this phone has, before logging out |
| `POST /api/mobile/attachments` | Attaches a file to a task or a note that AI Multi has. A recording says when it was started, how long it is and what became of its words. The answer can have a link to send it to |
| `PATCH /api/mobile/attachments/{id}` | Says what became of a recording's words, when this phone wrote them later |
| `DELETE /api/mobile/attachments/{id}` | Deletes a file for everyone |
| `GET` and `PUT` on a link | The file itself, straight from or to R2. A link works for about 10 minutes and says all there is to say, so these never have the token |

A 404 without words for the person means that this AI Multi has no files for the
app. What AI Multi refuses, such as a file that is too big, comes with words for
the person, which the file keeps in `problem`.

#### Push messages

When something changes on AI Multi, it tells the person's other phones through
Firebase Cloud Messaging, and they sync (#742). AI Multi's side is
SamuelPinoP/AI-Multi-Task-Management#689.

```mermaid
sequenceDiagram
    participant M as Multi
    participant F as Firebase
    participant A as AI Multi
    M->>F: register this phone
    F->>M: its address
    M->>A: the address, in each sync
    Note over A: something changes on the web or another phone
    A->>F: "changed", to that address
    F->>M: PushMessageService.onMessageReceived()
    M->>A: sync
```

* **A message says that something changed, never what**, so nothing that the
  person wrote goes through Google, and it never becomes a notification: only
  one about a [project's chat](#project-chats) does, which has a `type` of its
  own. The phone does nothing with a `type` it doesn't know. To Firebase, it is:

  ```json
  {"message": {"fid": "<the address>", "data": {"type": "changed"}}}
  ```
* **The address is the phone's Firebase installation ID**, which replaced
  Firebase's registration tokens in 2026. `PushMessages` (`FirebasePushMessages`
  in the app, `FakePushMessages` in tests) keeps it between runs of the app, so
  every request has it and sync never waits for Firebase. The first sync of each
  run asks Firebase again, and one more request tells AI Multi when the address
  is new. Until a phone is connected, Firebase isn't asked anything.
* **A message starts its sync at once** (#1006). AI Multi has already bundled
  what changed close together: it tells a phone of a change right away, and of
  later ones only once in a while (`PHONE_PUSH_WINDOW_MS` in its `push-core.ts`).
* **Several messages in a row lead to one sync,** as when a phone was off and
  gets all that it missed. A message from before the last sync has nothing new,
  also when the person opened the app before it came: `AiMultiSync.onChanged()`
  compares when Firebase got it with the `time` of AI Multi's answer.
* **Logging out ends the messages.** AI Multi forgets the address together with
  the connection, and the phone tells Firebase. If it was offline, it does that
  when the app opens next, or when the next message comes.
* **Push is optional.** A phone without Google Play services, and a build
  without Firebase's settings ([how to get
  them](CONTRIBUTING.md#push-messages)), sync at the other moments.

### AI Multi's assistant

On a phone that is connected to AI Multi, the AI bar and the AI page are a
chat with AI Multi's assistant (#766). It answers questions about the person's
work and proposes tasks, events and notes, which AI Multi only makes once the
person confirms them. `Assistant` (`data/assistant`) is the one chat that both
show. There is no AI in the app and no key for one: AI Multi has both.

* **A tap for each request.** Send asks, Apply and Cancel decide, and Chat
  history loads the list. Nothing is asked when the app or the page opens, on a
  timer, in the background or a second time by itself, as every message costs
  AI Multi some of its free plan. The phone also stops at `MESSAGES_A_DAY` (15)
  in a day of its own, below AI Multi's own limit. A message counts once its
  answer has begun.
* **The text stays until the AI has answered.** `Assistant.send()` says how it
  went (`Sent`), and `AiBarViewModel` drops its text only on `ANSWERED`. No
  connection, a limit, an answer that stops partway or the planner answering
  for the AI bring it back to the box, and a question without a whole answer
  leaves the chat with the next one.
* **The phone's way is always there.** "Add it on this phone instead" makes the
  task, the event or the note as the [AI bar](#ai-bar) does without AI Multi.
  An AI Multi without an assistant for the app is asked once: until the app
  starts again, the bar then works as if the phone weren't connected.
* **Chats live on AI Multi.** The phone keeps only the open one, in
  `ai_multi_chat`, so that it's there when the app opens again without asking
  for it. It isn't in Android's backups, and [logging out](#logging-out) drops it.
* **Sync does the rest.** The assistant reads what AI Multi has, so a change
  that the phone hasn't sent goes first (`AiMultiSync.sendChanges()`, no request
  without one). What Apply made comes with one sync right after it.
* **What a change needs** is plain code in `Proposal.kt`: leaving a new project
  out leaves out what goes in it, and picking it again brings that back
  (`choices()`). A kind of change this app doesn't know is never picked, and
  says to update the app.

`AssistantViewModel` belongs to the shell, as the bar's does. The assistant's
words show as they are, with their paragraphs, lists and bold
(`answerBlocks()`), and a link in them isn't one to tap. Not here yet: opening
what an answer used, and changing a proposal's words before Apply.

#### The assistant's API

`AssistantServer` is the phone's side of `/api/mobile/agent`, with the access
token as a bearer token. It's what AI Multi's web chat uses, with the token in
place of the browser's session and the time zone in the request in place of its
cookie. AI Multi's side is SamuelPinoP/AI-Multi-Task-Management#715, and
`FakeAssistantServer` stands in for it in tests.

| Request | Body | Answer |
| --- | --- | --- |
| `POST /chat` | `message`, `chatId` (none for a new chat) and `timeZone` ("America/New_York") | The answer, line by line (below) |
| `GET /chats` | | `chats`: the `id`, `title` and `updatedAt` of each, the latest first |
| `GET /chats/{id}` | | `id`, `title`, `updatedAt` and `messages`, each with its `role` (`USER`, `ASSISTANT` or `PLANNER`), `content`, `sources`, and `proposal` or null |
| `POST /chats/{id}` | `title` | The chat has another name |
| `DELETE /chats/{id}` | | The chat is gone for good |
| `POST /notice` | `version` | The person agreed to the notice of this version |
| `POST /proposals/{id}/apply` | `steps`, the indexes of the ones picked: `[0, 2]` | `proposal`, as it is now |
| `POST /proposals/{id}/cancel` | | `proposal`, as it is now |

An answer is `application/x-ndjson`: one JSON event a line, as soon as AI Multi
has it. The phone reads these, by their `type`, and skips any other:

| `type` | With | What it is |
| --- | --- | --- |
| `start` | `mode` (`agent` or `planner`), `message` | Who answers, and why when it's the planner |
| `tool` | `label` | What the assistant looks at: "Checking your open tasks" |
| `sources` | `items`, each with its `kind`, `id` and `title` | What it used |
| `text` | `text` | More of the answer |
| `notice` | `message` | Why the planner answers from here on, in place of the AI |
| `proposal` | `proposal` | The changes to confirm |
| `error` | `message` | What failed on AI Multi |
| `done` | `chat` (`id`, `title`, `updatedAt`), or null | The last line. An answer that ends without it stopped partway |

A `proposal` has its `id`, its `state` (`pending`, `applied`, `cancelled`,
`expired` or `failed`), its `steps`, the indexes of the ones `applied`, and an
`error`. A step has a `kind` and what it makes or changes: `create_project`,
`create_task`, `update_task`, `complete_task`, `trash_task`, `create_event` and
`create_note`, with AI Multi's fields for each. A step that goes in another
one's item names it by its `ref`, and comes after it.

A request that fails answers with `error`, words for the person, which the app
shows as they are. These mean something more:

* **401** gets a new access token once.
* **An answer with a `notice`** (its `version`, `title`, `paragraphs` and
  `privacyUrl`) wants the person to agree to it first. The app shows it, and
  "Agree and send" sends `POST /notice` and then the question.
* **404** without an `error` means that this AI Multi has no assistant for the
  app. With one, the chat or the changes are gone.
* **502, 503 and 504** are AI Multi out of reach.
* **Apply and Cancel** that come too late answer with the `proposal` too, which
  says what became of it.

### Project chats

Each project on AI Multi has a chat for the people in it. On a phone that is
connected to AI Multi, the person reads and writes in them (#858), from Chats
and the project in the menu, from the project's row on the Projects page and
from a notification. `ProjectChats` (`data/chats`) is one for the whole app:
`RoomProjectChats`, with `ChatServer` for AI Multi's API. The Chats page
(`ChatsViewModel`) and a chat (`ChatViewModel`) show what it has.

```mermaid
sequenceDiagram
    participant A as Someone on AI Multi
    participant M as AI Multi
    participant P as PushMessageService
    participant C as ProjectChats
    A->>M: a message
    M->>P: "chat", with the project's ID, through Firebase
    P->>C: onMessage()
    alt that chat is on the screen
        C->>M: what changed since the last answer?
        M->>C: the new message, and the chat is read
    else
        C->>C: one more unread message, and the chat's notification
    end
```

* **AI Multi has the chats, and the phone keeps a copy** of the ones the person
  opened, in `chats` and `chat_messages`, so that a chat opens right away, also
  offline. They don't go through [sync](#sync-with-ai-multi). The first time, a
  chat comes with its newest 50 messages and a `cursor`; after that, the phone
  asks for what changed since the cursor. Older messages come a page at a time
  while the person scrolls up.
* **The phone asks only when there's a reason**: the person opens Chats or a
  chat, signs in over one of them (#902), scrolls up or sends something, or a
  push message says that there's news in the chat on the screen. It never asks on
  a timer, and it asks nothing for a message in another chat, or while the phone
  has no network. The one on the screen is `shown`: its page says so with
  `show()` and `hide()`, also when the app goes to the background.
* **Several messages at once lead to two requests at most**: the one that is
  running, and one after it for all that came meanwhile.
* **A notification for each chat**, "New message in Website redesign", with how
  many there are once there's more than one. It never says who wrote or what,
  since the push message doesn't either. Its Android channel, `project_chats`, is
  apart from the reminders', so each has its own switch. It goes when the chat
  opens, here or, once the phone asks for the list, on another device.
* **A push message can come late**, after the phone has the message already.
  `upToDateAt` is up to when, by AI Multi's clock, the phone knows of every
  message in a chat, and one from before that is no news.
* **Android may have started the app just for that message**, or to send what
  waits, with no screen. So `ProjectChats` has the phone's connection read
  first (`AiMultiAccount.currentStatus()`), which asks AI Multi nothing.
* **A message goes out once.** The phone gives it its ID and keeps it before
  sending it, so it's there when the app closes, and AI Multi takes an ID once,
  so the phone sends it again after an answer that never came. It is in one of
  these states (`MessageState`): being sent, waiting for a connection, refused
  with AI Multi's reason and "Try again", or sent. The messages of a chat go one
  after another, in the order they were written. `ChatSendService`, a job that
  Android runs once there's a connection, sends what waits, also when the app is
  closed. One that is edited or deleted while nobody knows whether AI Multi has
  it is first deleted there, and the new text goes as a new message.
* **What the person does while the phone asks stays.** They can send, edit and
  delete messages while an answer about the chat is on its way, and AI Multi may
  have made it before that. So `RoomProjectChats` notes each message that it has
  sent, edited or deleted there (`changedThere`), and an answer leaves alone the
  ones noted since the phone asked for it. After an answer that had one of them,
  the phone asks from the same cursor again, in case another device changed that
  message too. A chat that starts over keeps them as well, but for those from
  before its newest messages, which come with their page.
* **Text that isn't sent stays** in the box ([Drafts](#drafts)), also while the
  person edits another message, whose own text comes in its place until then.
* **What the person can't see any more goes from the phone**: a chat with its
  messages, what waits in it, its draft and its notification, once AI Multi
  says that the person isn't in the project, or once the project leaves with a
  sync. [Logging out](#logging-out) takes all of them. When AI Multi ends the
  sign-in, they stay, and what waits goes once the person is back.

An AI Multi from before the chats answers 404 without an `error`. The app then
has no Chats until it starts again, or until a push message about a chat comes.

#### Files in the chats

Messages can have photos, videos and files (#859). They look and open as the
ones on [tasks and notes](#files-on-tasks-and-notes) do, but nothing passes them on
between devices: AI Multi keeps them with their message, in Cloudflare R2, and
the phone gets what the person looks at.

```mermaid
sequenceDiagram
    participant U as The person
    participant C as ProjectChats
    participant M as AI Multi
    participant R as Cloudflare R2
    U->>C: picks photos
    C->>C: copies them to the app, into the chat's box
    U->>C: Send
    C->>C: keeps the message with its files
    C->>M: where do these files go?
    M->>C: a link for each, for 10 minutes
    C->>R: the files
    C->>M: the message, with what M calls the files
    Note over C: later, for someone else's photo
    C->>M: where are the photos on the screen?
    M->>C: a link for each
    C->>R: the photos
```

* **The app's token never goes to R2**, whose links say by themselves who may
  use them. `AttachmentServer` moves the bytes, as it does for tasks and notes.
* **`ChatFiles` keeps them in the app's private storage**, one folder for each
  chat. The ones that the person adds are in `files/chat-files/`, which no backup
  takes, until AI Multi has their message. The ones from AI Multi are in
  `cache/chat-files/`: up to 200 MB, and the ones that weren't opened for longest
  go first. Android may empty that folder too, and the files come again when
  they're needed. What the person sent moves there, so it doesn't come back as a
  download.
* **The box** (`ChatBoxFiles`) takes up to 5 files. A picked file is copied to the
  app at once, since Android lets the app read it only for a while. The same
  rules as for tasks and notes (`FileRules`) refuse one that's too big or of
  another kind. The files in a box are in its [draft](#drafts), so they're there
  again after the app closes, and only the person's Send or × takes them out.
* **The files go first, then their message** (`RoomProjectChats.deliver()`). The
  phone notes each one that's there, so after a lost connection only the others go
  again. AI Multi keeps a file without a message for an hour; when it says 422,
  the phone sends the files once more. The chats don't wait for one another, so a
  big video in one doesn't hold a message in the next. While the app is closed,
  Android gives `ChatSendService` some minutes at a time, so a big video on a slow
  connection may only get there once the app is open again.
* **Taking a message back stops its files**, and editing its text doesn't.
* **`ChatDownloads` gets them**, three at a time. A photo comes when it shows on
  the screen, and not if the person has scrolled past it before its turn. A video
  or any other file comes when the person taps it, and then opens if they're still
  in the chat. The photos on the screen ask for their links in one request.
* **A deleted message takes its files along**, as do leaving the project and
  logging out. When the app starts connected, it deletes the files that no chat,
  message or box has any more.

#### The chats' API

`ChatServer` is the phone's side of `/api/mobile/chats`, with the access token
as a bearer token. AI Multi's side is SamuelPinoP/AI-Multi-Task-Management#746,
and `FakeChatServer` stands in for it in tests. Times are UTC, such as
`2026-12-22T21:05:11.123Z`.

| Request | Body | Answer |
| --- | --- | --- |
| `GET /` | | `chats`, the latest first: `projectId`, `name`, `color`, `unread`, and `lastMessage` or null, with its text on one line |
| `GET /{projectId}?read=1` | | The newest 50 messages |
| `GET /{projectId}?read=1&since={cursor}` | | What changed since that answer |
| `GET /{projectId}?before={older}` | | The 50 messages before those |
| `POST /{projectId}/uploads` | `files`, each with a `name` and a `size` | `uploads`, in the same order: `id`, `url`, `headers` and `expiresAt` |
| `POST /{projectId}/messages` | `id`, `text`, `uploads` and `read` | `message`: 201, or 200 if it was there already |
| `POST /{projectId}/messages/{id}` | `text` | `message`, edited |
| `DELETE /{projectId}/messages/{id}` | | The message is gone, also if it was already |
| `GET /{projectId}/files?ids={id},{id}` | | `files`, up to 50: `id`, `url` and `expiresAt`. One that's gone is left out |

* **A message** has an `id`, its `author` (`id` and `name`), whether it's `mine`,
  its `text`, `createdAt`, `editedAt` or null, and its `files`, each with an
  `id`, a `name`, a `type` and a `size`. Their order is `createdAt`, then `id`.
* **An open chat** answers with `messages`, the oldest first, the IDs of the
  `deleted` ones, the `cursor` for the next time, `newSince`, up to when the
  person had read the chat before, and `reset`: true means that the phone drops
  its copy and starts from these messages, as when too much has changed. Then
  `older` is where the ones before them are, or null. `read=1` marks the chat as
  read.
* **A file goes** with a `PUT` to its `url`, with exactly its `headers`, before
  `expiresAt`, 10 minutes later. Its message has the IDs from `uploads`, within an
  hour, and answers with new ones, which are the files' for good. A `GET` of a
  link from `files` gets one. Neither has the access token.
* **`read`** in a message says whether sending it marks the chat as read. A
  message that waited for a connection doesn't: the person hasn't seen what came
  meanwhile.
* **What an error means:** 404 with an `error` is a chat the person isn't in any
  more, 404 without one an AI Multi without chats, and 410 a message that was
  deleted. 422 is a file that isn't there, or not all of it, so the files go
  again. 429 and 5xx are for later. Any other `error` is the reason, which the
  person reads; "Try again" then sends the message with a new `id`, as 409, an ID
  that another message has, asks for.
* **The push message** is `{"type": "chat", "projectId": "…"}`, one for each new
  message, to the phones of the project's other people. Its priority is high, so
  it also reaches a phone that sleeps.

### Saving what is open on screen

Sync can change an item while the person has it open. So an edit is what the
person changed since the item was opened, and `update(item, from)` puts that on
top of the item as it is saved now, as a rebase does (`data/Edits.kt`). A field
they didn't touch keeps what sync brought. The note editor also watches its
note: it shows what sync brings at once, and when both wrote in the text, the
one on screen stays and the other becomes a conflict copy.

### Drafts

A box that doesn't save as the person types keeps what they typed until it's
saved or discarded (#757), as on AI Multi: through another app, Multi being
swiped away and a restart of the phone. `DraftStore` (`SharedDraftStore` in
the app, `FakeDraftStore` in tests) keeps each box's fields under the box's
name: `task:new`, `task:<id>`, `project:new`, `project:<uuid>`, `event:new`,
`event:<id>`, `goal:new`, `goal:<id>`, `mindset:new` and
`mindset:edit:<text>`, as mindsets have no lasting ID, `ai-bar` for the
[AI bar](#ai-bar), whose text the AI page's box shows too, `chat:<project ID>`
and `chat-files:<project ID>` for the text and the files in the box of a
[project's chat](#project-chats), `quick-add` for
Home's quick add line ([Home screen](#home-screen)), and `search` for the words
in [Search](#search). It also keeps which box each screen had open, by the
screen's route, or by a name of its own for the task sheet, which opens over
any screen. Each change is written at once, with SharedPreferences'
`apply()`. A draft or an open box untouched for 7 days is dropped, as on AI
Multi: the old ones all together the first time the store is read.

`TasksViewModel`, `ProjectsViewModel` (#816), `EventEditorViewModel` and
`GoalEditorViewModel` keep their sheets' text in it. A sheet opens with what its
box kept on top of what is saved, and hands its ViewModel every change. Only the
fields that differ from what is saved are kept, so what sync changes meanwhile
shows under them, as in [Saving what is open on
screen](#saving-what-is-open-on-screen); of a task's labels, those added and
those taken off. Closing a sheet with ×, Back or a swipe keeps the draft, and
the footer says so. Saving, once what was typed is in the database, Discard and
deleting the item drop it, and Discard offers Undo. If saving fails, the sheet
opens again with it. When the app reopens on a screen (#756), the screen opens
the box it had open once what the box edits has loaded, or forgets it if that
is gone. Edit in the AI bar starts a new event over with what was asked for, while
"+ Event", which says nothing, opens the draft. A goal's description had a box
of its own until #763, `goal-description:<id>`; what it kept joins the goal's.

A new task's box also keeps the project and the label it started in, and a new
project's the color it started with, under `start.` names: the list may be
filtered to others by the time the sheet opens again, and another project may
have the color. A subtask's sheet opened from its task's keeps that one's box
too, so closing it goes back there also after the app closed.

### Home screen

`HomeDestination` is the Home tab: today at a glance (#760). `HomeViewModel`
reads the Events, Tasks and Weekly Goals repositories, and Weekly Goals' card
order, and `HomeScreen` draws what it makes:

* The day, and under it what is due, as AI Multi words it (`taskSummary()`,
  #898). An injected ticker reads the clock again at the start of each minute,
  and `shown()` each time Home shows, so the day and what is now and next follow
  the clock while Home is open.
* For someone who isn't signed in to [AI Multi](#ai-multi-account), that their
  work is only on this phone (`isOnlyHere`, `OnlyOnThisPhone`, #902), until they
  tap Not now, which `SignInOfferPreferences` keeps until they
  [log out](#logging-out). Home waits up to a second for the phone to know
  whether they are, so that the card comes with the others and doesn't push them
  down.
* "Now and next", AI Multi's band (`nowAndNext()`, `NowAndNextCard`, #904):
  * Now: the event that's on, with the time left and how much of it is over, or
    else the first task of Focus. The phone doesn't know yet when an event ends,
    so until #929 it's always the task.
  * Next: the next event today that hasn't started yet, with the time until it
    starts, and the one after it: events with a start time, on each day they
    repeat. A tap opens the event on the Calendar tab, with
    `Screen.Calendar(eventId = …)`, and Back goes to Home. With none left, a tap
    opens the calendar.
  * Suggested next: the first of `plannerSuggestions()` that isn't the task Now
    shows. Those are the rules of AI Multi's planner, its `smart-planner.ts`, as
    plain code in `ui/planner/PlannerSuggestions.kt`: the open tasks by date and
    priority, the notes edited in the last week
    (`NotesRepository.observeLastEdited()`), the projects with overdue tasks or
    that nobody changed for days, and the chats with a message in the last week.
    The phone works them out from what it has, so the band sends no request.
    `TasksViewModel.start()` sets a task to In progress and opens its sheet.

  What blocks a task (#922) and the events of a project (#929) aren't on the
  phone yet, so its planner can't weigh them.
* Due today, Overdue and Done this week (`TaskStat`), each with a bar for every
  one of the last seven days, today's last (`dailyCounts()`, `overdueCounts()`).
  Done this week counts those same seven days, not Weekly Goals' week, which
  starts on Sunday. A number opens `Screen.Tasks(stat = …)`: the task list with
  only the tasks it counts, all of them, whatever the list's filters
  (`statSections()`), over the Tasks tab's list.
* The quick add line, which reads a day in what is typed with the AI bar's
  rules (`parseVoiceCommand()`, #738); a day or priority picked with
  its buttons wins. What is typed and picked is kept in the `quick-add` box
  ([Drafts](#drafts)) until the task is added. Like the AI bar, it ignores the
  keyboard sending the words just added once more (#818).
* Focus: up to six open tasks (`focusTasks()`, `FOCUS_LIMIT`): the overdue ones
  first, then today's, the later ones and those without a date, each by date and
  then priority. It says "Nothing to focus on yet." only when no task is open, and
  leads to the quick add line, in the web's words (#915). Its rows are the
  task list's `TaskRow`, and the app's one `TasksViewModel` opens a task in its
  sheet and checks one off, with Undo.
* This week's goals, in Weekly Goals' order, with the days done this week
  capped at each goal's target. A goal whose week is over shows none done until
  Weekly Goals starts its new week.

The rules of the numbers and of Focus are AI Multi's own, from its
`home-summary.ts` and `home-data.ts`, as plain code in `HomeSummary.kt`: the
same tasks show the same on both (#903).

A new person, with no task and no goal, has the same Home as everyone, as on the
web. When the tasks can't be read, which most of it is made of, Home says that it
couldn't be loaded (#915). Anything else that can't be read shows its empty value.
`LastNoteWidget` opens the last opened note through `NotesRepository`, or all the
notes when it can't be read: that page says so.

### Search

`SearchDestination` is Search (#765), which the top bar's button opens over the
screen in front. `SearchViewModel` asks each repository for the items that have
the words typed, `ui/search/SearchResults.kt` puts them in order as plain code,
and `SearchScreen` draws them. All of it runs on the phone: no network, and
nothing on AI Multi's server.

* **What is found:** an item with every word in its title or its text, in any
  order, whatever their case, and inside longer words too (`SearchWords`).
  Events are found by their address as well, and goals by why they matter. What
  is in the trash is never found.
* **The queries:** `SearchWords.query()` writes one for each table, for Room's
  `@RawQuery`. They are plain `LIKE`s, which read every row: an index can't
  find a part of a word, and a full-text one would need a migration, while
  5,000 notes take a few hundredths of a second (`RoomSearchTest` has a limit).
  SQLite's `LIKE` only knows the case of A to Z, so a word with other letters,
  such as "café", also gets a `GLOB` with both cases of those. The notes come as
  IDs, in order, and only the ones that are listed are read. There are few
  goals, and why they matter is in preferences, so `goalGroup()` filters them.
* **While typing:** the queries wait for 120 ms without a new letter, and the
  results before stay until the new ones of every kind are here. They are
  flows, so what sync or a sheet changes shows at once. When a kind can't be
  read, the page says which, and the others still show. Each kind lists five
  until "Show all", which lasts until other words are typed.
* **Opening a result:** a task opens in the shell's sheet, and an event or a
  goal in the Calendar's and Weekly Goals' own sheets, over the results. Those
  two keep which sheet was left open under `search-event` and `search-goal`.
  A note opens as its page, and Back returns to the same words and place.
* **Keeping the words:** `SavedStateHandle` has them for when Android ends the
  process, and the [drafts](#drafts) for when the app reopens on Search. The
  button starts over with `startNewSearch()`.
* **TalkBack** says how many results there are once the typing stops.
  [DESIGN.md](DESIGN.md#accessibility) has the words, and why that text and the
  list are made as they are.

### IDs that sync: `uuid` and `updatedAt`

Every row in the database also has a `uuid` and an `updatedAt` time, so that
sync with AI Multi can match items across devices and ask only for what
changed:

* `uuid` is a random UUID v4 (`newUuid()`, from `java.util.UUID`) that the row
  keeps for good. The `Long` `id` stays the local primary key, which routes,
  reminder request codes and the widget use; `uuid` is the ID that syncs. A
  note or an event keeps its uuid in the trash and when it comes back, and each
  day a goal was done keeps its goal's uuid in `daily_completions.goalUuid`.
* `updatedAt` is when the row last changed, in UTC epoch milliseconds. Of two
  changes to the same thing, sync keeps the later.

Only the Room repositories write them, with their injected clock, and sync with
AI Multi's uuid and time: a new row gets a new uuid, every change sets
`updatedAt`, and a row's uuid is read back from the database, never taken from a
model. What stays on the phone is no change: where a note was read to, when it
was opened, and an event's reminder. Only labels, projects and tasks carry
their uuid in their models, because tasks refer to them by it.
Migration 16 → 17 gave every existing row a uuid, and an `updatedAt` from the
best time it had: when a note was last opened, when a trashed note or event was
deleted, and otherwise the time of the migration. The [project
chats](#project-chats) have neither: AI Multi has them, and the phone only keeps
a copy.

### Deletes that sync: `deletedAt` and `purged`

Notes, events, tasks, labels, weekly goals and past weeks are never removed from the
database, so that a delete made on the phone can sync too: a removed row can't tell the
server it is gone, and the next sync would bring it back. Two columns say what
was deleted:

* `deletedAt` is null while the row is in use, and when it was deleted once it
  is. The trash is the notes, events and tasks with a `deletedAt`, kept for 30
  days, so an item keeps its `id` and `uuid` in the trash and when it comes
  back. A
  trashed event keeps its start and reminder times too, and `restoreEvent()` sets the
  reminder again when the event is restored.
* `purged` becomes true when a row is deleted for good: "Delete forever",
  "Empty trash", the 30-day purge, and deleting without the trash (a note whose
  title and text were emptied, a new event whose reminder couldn't be set, a
  label, a goal or a past week, which have no trash). The row is then a tombstone: it
  keeps its `uuid` and `deletedAt`, its `updatedAt` is when it became one, and
  its text and its attachment link are cleared.

Every list, count, calendar and reminder reads only the rows in use, the
[Trash](#trash) reads the deleted ones, and nothing shows a tombstone. Each
write checks where the row is in the same statement or transaction, so a note
moved to the trash while its editor saves stays in the trash. Migration 17 → 18 moved
`trashed_notes` and `trashed_events` into `notes` and `events`, with their
uuids and the time each was deleted, and dropped them. Migration 18 → 19 added
the `tasks` table, which has these columns from the start, and 19 → 20 the
`labels` and `projects` tables, which have them too, and `tasks.projectUuid`.
[Sync](#sync-with-ai-multi) removes a tombstone once AI Multi has the delete. On
a phone that isn't connected they stay. What is
[only on the phone](#what-is-only-on-the-phone) while someone is signed in is in
no list either, though it isn't deleted.

### Wiring — `ServiceLocator`

A hand-rolled DI container. The app is small enough that Hilt/Dagger would add
more build cost than value; the service locator still gives a single wiring
point, and `setNotesRepository()`, `setEventsRepository()`,
`setEventReminders()`, `setWeeklyGoalsRepository()`,
`setWeeklyGoalsPreferences()`, `setTasksRepository()`, `setSpeechToText()`,
`setAttachedFiles()`, `setAttachmentsRepository()`, `setAudioRecorder()`,
`setRecordingListener()`, `setAudioPlayer()`, `setAiMultiAccount()`,
`setGoogleAccounts()`, `setAiMultiSync()`, `setApartWork()`,
`setAiMultiFiles()`, `setAssistant()`, `setProjectChats()`, `setLogOut()` and
`setDraftStore()` seams for
instrumentation tests. Those share one process, so `setAiMultiAccount()` also
drops what the app made with the account before, such as the chats. It
is the only code that opens the database (`EventDatabase.getInstance()`):
screens, receivers and the widget all go through a repository.

A database that can't be opened must not end the app (#1018). An exception that
nobody catches in a coroutine does that, so whatever reads on its own, and not
for a page, catches it: `DueReminders`, `RoomAiMultiSync` and `RoomProjectChats`,
where `attempt()` lets the work wait, and `orProblem()` has an open chat say that
it couldn't load. `OpenTogether` lets the reads that wait for the database fail
together with the one try that failed. Each try takes half a second, and the app
starts with more than 30 reads, one after the other, so a page said only after 15
seconds that it couldn't load.

## Testing strategy

| Test | Type | What it proves |
| --- | --- | --- |
| `NotesViewModelTest` | pure JVM + `kotlinx-coroutines-test` | state transitions, trash/import intents, an imported file on its note or left where it is, how many files each note has, error handling, one-shot trash purge, each note's title, preview, words and when it was edited, its event's title as it is now, and events that can't be read |
| `FailedLoadTest` | pure JVM + `kotlinx-coroutines-test` | notes, tasks, projects, goals and past weeks that can't be read said as that and not as none, until trying again reads them (#915), and with them what the other pages show (#1018) |
| `OpenTogetherTest` | pure JVM | reads that wait for a database that can't be opened fail with the one try that failed, and a later one tries again (#1018) |
| `DashesTest` | pure JVM | whole dashes with even gaps around the card of an empty page, whatever its size (#915) |
| `NoteItemTest` | pure JVM, on a fixed clock | a note's title, preview and words in the list, untitled notes, a voice note with how long all its recordings are and while its words are written, a long note's preview, events and files, and "Edited just now", "today", "yesterday", the day and the year |
| `NoteEditorViewModelTest` | pure JVM + `kotlinx-coroutines-test` | opening marks the note opened and saves it, a new note inserted once however fast you type, cursor and scroll positions, a voice note opened from its top, emptied notes deleted, the note's event as it is now, until it's gone, moving to the trash, a note in the trash restored or deleted forever, saving on leaving even as the screen closes, error messages, an editor brought back after the process ends, also to a note that is gone by then, an editor come back to after another one changed, emptied or deleted its note, a voice note emptied of its title and text kept with its recording and one with files with those, small letters kept as typed, and saved and shared with a capital where a sentence starts, a new note saved for its files, gone when none was taken and called after them, and what sync changes or deletes while the note is open, when the note was last edited and whether its last save failed, and a recording added to the note, its last words while it's open, words that come in while the person types, and one of its sounds deleted |
| `NoteEventChipTest` | pure JVM | the day of a note's event under its title: yesterday, today, tomorrow, the weekday for the rest of the week, then the date, with the year when it's another one, and the next day of one that repeats |
| `RoomNotesRepositoryTest` | Robolectric + in-memory Room | SQL ordering, the notes edited last (#904), the trash as `deletedAt` + timestamp, 30-day retention purge, marking a note opened, the count, deleting without the trash, restore with the note's ID, delete forever, empty, tombstones that nothing shows, a deleted note left as it is by later writes, a new uuid for each note that it keeps through the trash and back, `updatedAt` on every write, moving to the trash all or nothing, a voice note's recording kept through edits, the trash and back, gone with the note for good, one added to a note with its words at the end, under its name from the second one on, or to a new note when that one is gone or full, the last words in place of the first ones, a note with nothing else called "Voice note", what became of a recording's words, those written later, and only once, and a recording that the app's end left unfinished (#907), the files on a note staying while it can come back, how many there are and whether a note has any, and an edit put on top of what sync saved meanwhile |
| `HomeViewModelTest` | pure JVM + `kotlinx-coroutines-test` | the next event today and the one after it (#826), as the clock and the events change, the first task of Focus as what to do now and what the planner suggests after it, a task, then a note, a project or a chat, and the band empty only with no event today and no open task (#904), Home's numbers and each day's bar, what was done on Saturday still counted on Sunday (#903), Focus's open tasks and empty only once none is open, no sorting again while typing on the quick add line, a subtask in Focus by itself with what it's part of, this week's goals capped at their target in Weekly Goals' order, last week's goals at none, everything following changes elsewhere and the clock, the welcome for a new person, that the work is only on this phone for someone who isn't signed in, until Not now, for good (#902), a slice that can't be read, the quick add line reading a day, picks winning over it, what it keeps, a task it can't save, the keyboard's late words (#818), and the words Home and TalkBack say |
| `HomeSummaryTest` | pure JVM | the rules of Focus and Home's numbers with AI Multi's own examples (#903): the order by date, priority and age, six at most, each of the last seven days' count, the tasks overdue at the end of each in the phone's time zone, how tall the bars are, and the words TalkBack reads |
| `NowAndNextTest` | pure JVM | Home's Now, Next and Suggested next with AI Multi's own examples (#904): the event that's on and the one that starts next, the first task of Focus when none is on, the first suggestion that Now doesn't show, and when the band is empty; the event after the next one, the time left to the nearest minute, in hours and minutes and right on a day when the clocks change, and the words Home and TalkBack say |
| `PlannerSuggestionsTest` | pure JVM | what the planner suggests, in AI Multi's order and with its words (#904): late tasks, today's, this week's and then the others by how much they matter, the 80 due first, notes edited in the last week, projects with late tasks or that nobody changed for days, and chats with a message in the last week |
| `EventEditorViewModelTest`, `SaveEventTest` | pure JVM + `kotlinx-coroutines-test` | creating and editing events, what a closed sheet keeps, Discard and the trash with their Undo, an event's note, a reminder that follows the event's date, weekdays, time and words (#771) or can't be set, an edit that keeps what sync changed meanwhile, error messages |
| `CalendarDaysTest`, `CalendarViewModelTest`, `EventPickersTest` | pure JVM + `kotlinx-coroutines-test` | what is on each day, the agenda and its later days, the dots, the weeks and months, the words the page and TalkBack say, with a start time in the phone's format, the view and the day kept after Android ends the app, a new day after midnight, tasks shown or hidden, what can't be read, and the sheet's date and reminder rows |
| `EventFormTest`, `GoalBoxesTest` | pure JVM | every field of the event and goal sheets back from what their box keeps, what can't be read left empty, the date that weekdays make, the sheet as its event is saved, a spoken request filling it in, and which item each box edits |
| `RoomEventsRepositoryTest` | Robolectric + in-memory Room | every event field, the trash as `deletedAt` + timestamp, restore with the event's ID and reminder, 30-day retention purge, tombstones that nothing shows, a deleted event left as it is by later writes, a new uuid for each event that it keeps through the trash and back, `updatedAt` on every write, and an edit put on top of what sync saved meanwhile |
| `EventRemindersTest` | pure JVM | a reboot reschedules every event that has a reminder, but for those of days that are over |
| `BootReceiverTest` | Robolectric | a reboot while the database can't be read doesn't end the app, and the next time it opens sets the reminders, once (#1018) |
| `LastNoteWidgetTest` | Robolectric | a tap opens the last note, or all of them when they can't be read |
| `AlarmEventRemindersTest` | Robolectric | reminders become alarms on the event's day and time, weekly events repeat, cancelling removes them |
| `WeeklyGoalsViewModelTest`, `RecordViewModelTest` | pure JVM + `kotlinx-coroutines-test` | the new week before the list shows, marking days, quick taps, celebrations, mindsets, descriptions, what the goal and mindset sheets save and delete, the cards' order, past weeks, error messages |
| `GoalEditorViewModelTest` | pure JVM | the goal and mindset sheets: a name or words needed to save, only what the person changed kept, on top of what is saved; the sheet that was open coming back after the app closes, unless its goal is gone; closing keeping what was typed, Save and Delete dropping it, and Discard with its Undo, also while another sheet is open; what a closed sheet still sends changing nothing (#818); and a description typed before #763 joining its goal's sheet |
| `GoalTextsTest` | pure JVM | the words of Weekly Goals and Past weeks: a week's dates in one month, in two and in another year, how much of the week is left, how often a goal is, and what TalkBack reads for a day and for the days done, over the target too |
| `WeekRolloverTest` | pure JVM | the new week mid-week, on the Sunday boundary, after skipped weeks and across the new year |
| `GoalsCalendarViewModelTest` | pure JVM + `kotlinx-coroutines-test` | opening the Goals view starts the new week and marks earlier days missed, once; the days goals were done grouped by date across week, month and year boundaries, as far as the calendar goes; the goals done on a day, with how far each is that week; error messages |
| `TasksViewModelTest` | pure JVM + `kotlinx-coroutines-test` | the groups and counts, creating and editing a task, a title needed to save, what a closed sheet keeps, Discard and its Undo, a failed save keeping the text, what is typed there after the app closes (the open sheet back with its text, a closed one left closed, only what changed kept, the draft dropped only once it's saved, and no sheet for a task that's gone or over a link), checking off and Undo back to the old status, starting a task, which opens it in progress (#904), opening a done task again, the trash and Undo, error messages, the labels and projects, the Project and Labels filters and what they drop, a new task starting in the project and label the list shows, a spoken task opening its sheet filled in and saved only on Create task, a task's project and labels kept on save and through a move to another project, creating, renaming, recoloring and deleting labels and creating projects, with AI Multi's words when a name is rejected, an open sheet that keeps what sync changed, and subtasks: inside their task or by themselves when that one doesn't show, added at once or with Save, checked off without an Undo, opened in a sheet that goes back to their task's however it closes, and the assignee kept on save and dropped by a move |
| `TaskSheetTest` | pure JVM | what the task sheet's box keeps: every field back as it was left, only what changed, labels added and taken off on both sides, and what can't be read left as the task has it |
| `ProjectsViewModelTest` | pure JVM + `kotlinx-coroutines-test` | the projects by status with their open tasks, creating a project in the next palette color, a name needed to save, renaming, recoloring, completing and archiving, what a closed sheet keeps, Discard and its Undo, a failed save keeping the text, what is typed there after the app closes, as with tasks, a save that writes only what was edited, error messages |
| `SearchWordsTest`, `SearchResultsTest` | pure JVM | the words typed and where a text has them, whatever their case; each kind's order, its first few and how many there are; the part of a long text that shows; what each result says on the page and to TalkBack |
| `RoomSearchTest` | Robolectric + in-memory Room | tasks, events and notes found by words in their title or text, in any order and case, accented letters too, and by `%` and `_` as plain characters; nothing in the trash; title matches first; results that follow every change; and a word deep in 5,000 notes in under 2 seconds |
| `SearchViewModelTest` | pure JVM + `kotlinx-coroutines-test` | every kind found while typing, one search for letters typed fast, the results before staying until the new ones are here, "Show all" until other words, a kind that can't be read, the day changing, the words back after Android ends the app or it opens again and a new search empty, and goals saved and deleted from their sheet |
| `TaskSectionsTest` | pure JVM | the groups and their order by due date, priority and age, the done tasks most recently done first, All, Active and Done, due dates on either side of today and in another year, only the day for a done task, what TalkBack reads for a row with its project and labels, what the filters match and say, the label groups and the projects by status, which subtasks show by themselves, what a row says about a task's subtasks, parent and assignee, and the tasks each of Home's numbers counts, the last seven days in the phone's time zone |
| `LabelsAndProjectsTest` | pure JVM | AI Multi's rules for label and project names, which names are the same label, and which palette color comes next |
| `RoomTasksRepositoryTest` | Robolectric + in-memory Room | every field, with AI Multi's names for status and priority, a new uuid and creation time from the repository, `completedAt` set, kept and cleared as AI Multi does, `updatedAt` on every write, the trash as `deletedAt` and back with the task's ID and uuid, a task in the trash left as it is by later writes, the list of what is in it, deleting one forever or all of them, and the 30-day purge, into tombstones that nothing shows or brings back, the files on a task staying while it can come back, and an edit put on top of what sync saved meanwhile |
| `RoomTaskLabelsAndProjectsTest` | Robolectric + in-memory Room | labels in their scope with a uuid and the next palette color, names cleaned, unique in a scope ignoring case and free again once deleted, at most 100 per scope, a task given only the labels in use in its scope and at most one project in use, project and labels kept through the trash, and gone with a task deleted forever, deleting a label taking it off every task and marking them changed, projects saved, renamed, recolored, completed and archived |
| `RoomSubtasksTest` | Robolectric + in-memory Room | a subtask in its parent's project and staying there, none of a subtask, a task moving with its subtasks and what they lose, only someone in the project as assignee, and subtasks through their parent's trash, its way back and its end |
| `TrashItemTest` | pure JVM | the three kinds in one list, the last one deleted first, the filter by kind, how many of each kind in words, a task's project and labels, also when they are gone, and the days left, from 30 down to 1 |
| `TrashViewModelTest` | pure JVM + `kotlinx-coroutines-test` | the 30-day purge of every kind before the list shows, restoring each kind, an event with its reminder, deleting one forever, emptying everything or one kind, what each says, and one kind that can't be read while the others still show |
| `RoomWeeklyGoalsRepositoryTest` | Robolectric + in-memory Room | every goal field, the new week saved once, past weeks newest first, completions by date, uuids and `updatedAt` for goals, past weeks and days done, each day done keeping its goal's uuid, and deleted goals and past weeks as tombstones that nothing shows, changes or closes into a past week |
| `SharedWeeklyGoalsPreferencesTest` | Robolectric | the screen's preferences stay in the files and keys it has always used |
| `SharedDraftStoreTest` | Robolectric, on a fixed clock | a draft kept for its box until it's dropped, also for the app started again; new fields in place of the old ones, a deleted text kept as empty, and nothing kept as no draft; a draft and an open box kept for 7 days from their last change, reading not counting as one, then dropped; the box open on each screen; the first use dropping every old or unreadable entry and leaving the rest; and dropping all but some boxes, which logging out does. `ForgetUseTest` covers what else it forgets, such as the last screen, and what stays, such as the theme |
| `NotificationReceiverTest` | Robolectric | the daily reminder shows while a goal has days left, and not once every goal is done or when they can't be read; and reminders at the same moment all show |
| `TextMetricsTest`, `TextUtilsTest`, `DateUtilsTest`, `EventUtilsTest`, `WeeklyGoalUtilsTest` | pure JVM | date/word/recurrence utilities, where a sentence starts, with links, addresses, file names and numbers left as they are, and which events fall on a day, across month and year boundaries, in the order they start |
| `DictationViewModelTest` | pure JVM + `kotlinx-coroutines-test` | the listening states with a fake recognizer: idle, listening once the microphone is on, the words so far, the text until the editor puts it in, a second tap or the editor leaving keeping what was heard, dropping it before the microphone is on or when the editor closes, a message for every problem, listening again after one, how loud the person speaks only while it listens, and the words that came the same twice |
| `VoiceCommandTest`, `SpanishVoiceCommandTest` | pure JVM, table-driven, on a fixed day | more than 100 sentences, in English and in Spanish: what to make, days said every way, times, titles and descriptions, a weekday that doesn't match its day of the month and the note in each language, words that look like dates or times but aren't, and sentences it can't understand; and `VoiceWordsForTest`, Spanish for a Spanish phone and English for any other |
| `ScreenTest` | Robolectric | every screen has a destination, and its route gives back the same arguments, text with slashes, accents and question marks included, and each of Home's numbers its list; a kept route gives back its screen, and anything else gives none |
| `NavigatorTest` | Robolectric | a double tap opens one screen and goes back once, opening in place of a screen, what the app reopens on once a new note is saved, and a link to the screen in front opens nothing more |
| `SectionsTest` | Robolectric | the app starting on Home, each tab and menu section keeping its own screens, tapping the section in front going to its first screen, Back going Home, a link opening in its own section, the Calendar tab's one page, which a link to a day or a new event opens in place, the section each screen belongs to, which screens are a section's first, and the AI Multi page opened over Home |
| `PageSwitchTest` | Robolectric | which page is on the screen: between sections, the one before until the new one is whole, or right away without a picture of it; a page left before it was whole never showing; Back to one that is still there; which screens slide over each other, and which take another one's place |
| `ShellViewModelTest`, `ThemePreferencesTest` | Robolectric | the theme following the phone until the person picks one, the menu's numbers as things change, without Chats where AI Multi has none, which projects show their pages, and where the AI bar rests, shown at once and kept; and a database that can't be read counting nothing until a page's Try again (#1018) |
| `MenuStateTest`, `ProjectColorTest` | pure JVM | what the menu counts: open tasks with their subtasks, chats with news, the active projects with the last changed first, eight at most; and the color of a project that has none, against what AI Multi's own code gives |
| `AiBarViewModelTest` | pure JVM + `kotlinx-coroutines-test` | the AI bar's text kept at once, open or closed, for a bar made again as after a restart; the keyboard's late text ignored; empty text not sent; Send showing what it makes, kept with its date on another day; the date and priority picked on the card; Save making a task, a note or an event with its reminder and only then dropping the text, once; an event waiting for "Alarms & reminders"; a failed save or reminder keeping everything; Edit handing the item to its editor, which keeps it from there; and, with AI Multi's assistant, the text kept until it has answered, and what the phone adds by itself; and what is said into its microphone (#899): waiting in the box for a tap on Send, after what is there, left out once Send showed a card, and why nothing was heard |
| `AiBarItemTest`, `AiBarEditorTest`, `AiBarPreferencesTest` | pure JVM; Robolectric | what Send makes of a sentence, in English and Spanish, a task when it doesn't say, with a guessed day's note; the item kept field by field and read back, an unreadable one left empty; what can be saved, and as what; the editor Edit opens, filled in; and where the bar rests, kept on the phone |
| `AiMultiAssistantTest`, `ProposalTest` | Robolectric + a stand-in for AI Multi over real HTTP | a question and its answer as it arrives, in the same chat until a new one; the phone's changes sent first, and a sync after Apply; no connection, an answer that stops partway, the planner answering, a full chat and a limit all leaving the person their text; the notice agreed to before the first question; the messages a day, counted across starts; an AI Multi without an assistant asked once; a renewed token; the open chat there after the app starts again, without a request, and gone with the sign-out; a new chat stopping an answer; past chats opened, renamed and deleted; and every kind of change, what each needs, and one this app doesn't know |
| `AssistantViewModelTest`, `ChatWordsTest` | pure JVM + `kotlinx-coroutines-test` | nothing asked when the chat opens; what is picked to apply; the list of chats, also when it can't load; and the words: each change under what it goes in, when an event is, what a task was before, an answer's paragraphs and lists, and what TalkBack says once an answer is over |
| `MainViewModelTest` | Robolectric | the screen and section the app opens on, and whether it's a link or where the person left off: Home with nothing kept or an unknown route, the screen the person left in the section it was in, a link before it, a deleted note's list, a form's list, the recording page only while it records, and Home when the notes can't be read; the offer to sign in before it on the first start only, until it's answered, and what opens after it; that the app starts over once the person has logged out (#909); then the 30-day purge of every trash |
| `AppLinksTest` | Robolectric | each link leads back to its screen, two links are never the same pending intent, and only the screens the app links to are accepted |
| `LastScreenPreferencesTest` | Robolectric | the last route and its section are kept without what was typed, and forgotten when the app crashes, the calendar's last view, and the calendar a phone kept before #761 opening on its view |
| `DictationTest` | pure JVM | where spoken words go: at the cursor or in place of the selection, with spaces and a capital where a sentence starts; the latest words in the panel; which words came the same twice; whether a tap listens, says why or points to Settings |
| `AndroidSpeechToTextTest` | Robolectric | the on-device recognizer first, in the phone's language, with the words so far and offline preferred; the regular recognizer offline, then online, when one can't serve, keeping the ones tried until listening ends; nothing said, a problem after words and a problem after stopping ending there; how loud the person speaks, which never costs a word; Android's error codes |
| `AudioNoteRecorderTest` | pure JVM + `kotlinx-coroutines-test` | the ways to make a note on each kind of phone, and starting at once where there is one; a recording's time, level and words; the note saved as soon as its file can be played, and its last words after it; a recording added to a note, also one with a recording, or a new note when that one is gone; what was said before; pause, and a microphone that another app takes; words that stop, or never come, while the recording goes on, and the note that says so; Discard, a problem, a recording too short and a note that can't be saved leaving no file; words only listening again after each pause; whether a note is being made; and what the last run of the app left unfinished, finished before anything records, and only then free to go to the other devices |
| `AudioNoteViewModelTest` | pure JVM + `kotlinx-coroutines-test` | the choice on older phones, remembered; recording the chosen way; the time each second while recording, and standing still while paused; what was said before and the note it's for; a note saved with no page open not shown again, a recording still going shown by a new page; what each problem says |
| `PipedTranscriberTest` | Robolectric | the recording through a pipe to the on-device recognizer first; segments and the words still being recognized; the next recognizer getting the audio from the start; listening again after a session ends or goes quiet, without taking a late report for the new session's; a problem after words stopping only the words; the last words once the recording ends; nothing heard while paused; a file's sound (#907) no more than twice as fast as it was said, and only while a recognizer listens; letting every recognizer go |
| `RecordedWordsTest` | pure JVM + `kotlinx-coroutines-test` | Write the words (#907): the words in the note after a look at what other devices did, and not when one of them wrote them meanwhile; nothing heard; what goes wrong said, and another try; one recording after the other; and a phone that can't |
| `SpeechSoundTest` | pure JVM | the sound of any recording as a recognizer takes it: 16,000 samples a second from more or fewer, one channel from several, and whole numbers from decimal ones, with a second staying a second from one piece to the next |
| `RecordingsTest` and `VoiceNoteWordsTest` | pure JVM | AI Multi's rules for recordings (#907): a number that each one keeps and no other one gets, what its file is called and its type, and its words at the end of the text, under its name from the second one on |
| `NotePlayerViewModelTest` | pure JVM + `kotlinx-coroutines-test` | opening the recording, or saying that it can't be played; play, pause and the position while playing; one recording pausing the other; seeking within the recording; back to the start at the end; the speed, kept from one play to the next; a copy of the sound saved, or why not, and its name; letting the player go when the editor closes |
| `DurationsTest` | pure JVM | times as the timer and the player show them, and as TalkBack reads them |
| `EventDatabaseMigrationTest` | Robolectric + Room `MigrationTestHelper` | every migration keeps every row, version 17 gives every row a unique, well-formed uuid and the right `updatedAt`, version 18 moves the trash into notes and events with the time each was deleted, version 19 adds an empty tasks table, version 20 adds empty labels and projects and puts every task in no project, version 21 gives every note no recording, version 22 adds empty sync tables, version 23 makes every task a task of its own for nobody and keeps what sync knew, version 24 adds empty tables for files, version 25 adds empty chat tables, version 26 gives no event a start time but the ones that have it on AI Multi, version 28 gives the notes that were only opened before #1004 their links back, version 29 puts every recording among its note's files, and the app started after it still has all of them and sends them, the app registers every migration, databases from before version 15 start over, and a newer database is never erased |
| `SyncMergeTest` | pure JVM | each case of [When both sides changed](#when-both-sides-changed), and what counts as a change |
| `AiMultiSyncTest` | Robolectric + in-memory Room + a stand-in for AI Multi over real HTTP | what moves each way and what doesn't, one request when nothing changed, paging and batches, deletes and tombstones, both sides changing, answers that never come, edits made during a sync, every error, a renewed token, a connection that may only look, another account, whose ID it knows, an expired cursor, what AI Multi refuses, reminders that follow, when a sync runs, what changes while the app is open going out in one request, with none after reading, after what a sync brings or again after one that failed, telling AI Multi where to send push messages, a task deleted on the web leaving the phone as soon as its message comes, or when the app opens, also seconds after the last sync (#1006), several messages leading to one sync, a message about what the phone has already leading to none, and signing out ending them |
| `ChangeBundlesTest` | pure JVM + `kotlinx-coroutines-test` | when changes go out while the app is open, by a clock that the test moves on: three seconds after the last one, ten seconds apart, never without a change, a slow request neither stopped nor overtaken, whether a change still waits, and nothing once the person left |
| `OfflineChangesTest` | the same as `AiMultiSyncTest` | what changes without a connection (#998): all of it in one request once there is one, no request with nothing to send, the app closed, left or swiped away right after the change, each way that AI Multi doesn't answer and the tries after it, what another sync took along, the files, nothing that the person hasn't agreed to, a connection that may only look, logging out and a sign-in that AI Multi ended with another account after it, and a note that changed on both sides |
| `SwipedAwayTest` | the same as `AiMultiSyncTest` | what changes with a connection right before the app ends (#1002): it goes by itself, also what changed while a request was under way or after minutes of writing. An ordinary change still makes one request, someone who writes on makes none, and Android's job adds none to one that is under way |
| `FirstUploadTest` | the same as `AiMultiSyncTest` | what was on the phone before the person signed in: the lists as they were until the first sync is done, also when it stops halfway, the counts, nothing sent before the person's yes, everything added beside what AI Multi has, the trash with its delete times, how far it is, an upload that stops going on without making anything twice, what AI Multi refuses, a new account without a question, another account, the same one again, and a connection that may only look |
| `ApartWorkTest` | the same as `AiMultiSyncTest` | what is only on the phone (#908): left out and kept over a restart, out of the lists, with its reminders off, added later, all of it or one item with what it needs, deleted with its files, back once nobody is signed in but not when AI Multi ends the sign-in, and two accounts on one phone, whose work never mixes and is all back once its account is |
| `LogOutTest` | the same, with the files and the chats of the same phone | logging out (#909), with every table of the database checked for leftovers: with everything sent nothing of the account is left, nor its recordings, files, reminders, drafts, chats and notifications; what waits goes first, also what was made and deleted since the person signed in; what can't go or was refused, the reminders to come and the files that only this phone has, a recording among them, counted before anything leaves, then staying logged in or losing them; what stays: what was left out, another account's, what can't go there, what was made on a connection that only reads, and the phone's own trash; an AI Multi that takes too long, an app that ends partway, a sign-in that AI Multi ended; and everything back once, after logging in again |
| `SubtaskSyncTest` | the same | subtasks, project members and assignees both ways, the parent first, both sides changing, moving and deleting a parent, someone leaving the project, an AI Multi that doesn't know subtasks yet and one that learns, parents that AI Multi doesn't have or refuses, and a task that moves, is deleted for good or comes back around a sync, with its subtasks in the same place on both sides |
| `StartTimeSyncTest` | the same | when events start, both ways: AI Multi's times and the phone's, both sides changing, an AI Multi that doesn't take the phone's yet, which stay on the phone and bring nothing back that was deleted there, and one that learns to, which gets the ones set before |
| `SyncConvergenceTest` | the same | random stories of two phones and AI Multi, with a first upload from each phone, the app open or not, lost answers, edits during a sync, wrong clocks and expired cursors, end with the same items everywhere and no text lost |
| `AiMultiFilesTest` | the same, with a stand-in for the storage that files wait in | files on tasks and notes: one check-in after the first sync and none without news; an AI Multi that doesn't know files yet; a photo that is here once the push message is over; one picked on this phone that is on the other's page; the token never going to the storage; downloads that stop halfway, come damaged or are gone, and when Android starts the app for them; videos on Wi-Fi; a phone that is almost full; files that another device needs, also from an app that was closed; what AI Multi refuses or has no room for; files deleted on either side, removed from this phone only, of a project the person left, and of a note that goes back as a new one; signing out and another account |
| `RecordingSyncTest` | the same | voice notes on a phone, another phone and the web (#907): a recording from each of them that plays on the others, with its name, its length and what became of its words; words that come later going after their text, from one device only; one without words, whose note is "Voice note"; what goes to an AI Multi that doesn't know recordings yet, and once it does; one deleted alone, in the trash, back from it and gone for good; and the recordings from before, which go along with a note that is in the account and wait for the person's answer on one that isn't |
| `PrivateAttachedFilesTest` | pure JVM | a file that is there only once all of it is, what stops halfway leaving nothing, another name for a file, room for everything else on the phone, a name that isn't an ID never reaching a file, and the recordings taken from the folder they had before #907, also when the app ends halfway |
| `FileRulesTest` | pure JVM | which files AI Multi takes, by their extension, size and number, and the words for the ones it doesn't; names cleaned, given the extension of their type and cut; and sizes as a person reads them |
| `ContentPickedFilesTest` | Robolectric + a stand-in for another app | a picked file's name, size and bytes, what an app doesn't say about it, and one that can't be read any more |
| `PicturesTest` | Robolectric with Android's own graphics | a photo's preview: small, in its shape, at most 8 KB however many details it has, white where it's see-through, and none for a broken photo or another file |
| `RoomAttachmentsRepositoryTest` | Robolectric + in-memory Room + a real folder | files added in the order picked, showing at once and never going away meanwhile; what isn't taken refused with nothing left behind, 20 on a note also when two pages add at once, its recordings among them, a phone that is almost full; the app ending or the note deleted while one is added; each state a file can have; getting, removing and deleting one; and all of it without AI Multi |
| `AttachmentsViewModelTest`, `AttachmentWordsTest` | pure JVM + `kotlinx-coroutines-test` | only the files of the page in front, adding them and what the refused ones say, asking before one is deleted and when it's the last copy, what fails; and the words for each state, a note called after its first file |
| `ZoomTest` | pure JVM | a photo zoomed in around the fingers, up to 5 times, moved no further than its edges, and whole again in the middle |
| `RoomProjectChatsTest` | Robolectric + in-memory Room + a stand-in for AI Multi over real HTTP | the list and a chat as they come and as the phone keeps them, offline too; asking only for what changed; which messages notify, also in an app that Android just started, and what they ask; a message sent once whatever happens to its answer, waiting offline, in its order, refused, edited and deleted; what leaves the phone when the person leaves a project or logs out, and what stays and goes on when AI Multi ends the sign-in; and an open chat coming once they sign in again over it; and a database that can't be read, which a chat says, and which a pushed message and one that waits survive (#1018) |
| `ChangedWhileAskingTest` | Robolectric + in-memory Room + a stand-in for AI Multi over real HTTP | what the person sends, edits and deletes while an answer about the chat is on its way: it stays, in the chat and in the list, also in a chat that opens for the first time or starts over; what others did shows all the same, and the next answer brings what another device changed too |
| `RoomProjectChatsFilesTest` | Robolectric + in-memory Room + a stand-in for AI Multi and one for R2 over real HTTP | files in the box, over a restart too, and why some aren't taken; a message with files sent once, offline too, with nothing sent twice and the token never sent to R2; what AI Multi lost going again; a message edited or taken back while its files go, and a big file that holds no other chat; files of others coming once, their links asked for together, and what a file says that doesn't come; and what is deleted with a message, a project, the account and at the next start |
| `ChatFilesTest` | pure JVM + a real folder | the files that weren't opened for longest going past the limit, no half files, a file that is deleted while it comes, one that Android took away, and IDs that aren't names |
| `ChatRowsTest`, `ChatViewModelTest` | pure JVM; Robolectric | a chat's days, authors and the "New messages" line, times in the list and what TalkBack reads; what is typed staying until it's sent, files in the box going with it, editing in the same box, older messages asked for once, and the list coming once the person signs in over it; and both pages saying what can't be read, until Try again |
| `SyncSendServiceTest` | Robolectric | how Android is asked to send what waits (#998): one job that needs a connection, is kept over a restart and has no timer, a plain one once the app has used up its expedited ones, a pause between tries that stays unless the phone is offline, and another try only while something waits |
| `ChatNotifierTest`, `ChatSendServiceTest` | Robolectric | one notification for each chat, which opens it, on a channel of its own; and what waits going out once there's a connection, also after a restart, and later again when it doesn't work |
| `ServiceLocatorTest` | Robolectric | a test that puts another account in gets sync, files, the assistant and chats made with that one, not those of the test before (#902) |
| `PushMessageServiceTest` | Robolectric, with the same stand-in | a "changed" message starts exactly one sync and shows no notification, one about a chat goes to the chats and starts none, other messages do nothing, the phone's address goes to sync and is kept, a build without Firebase's settings just has no messages, and Firebase isn't asked anything when the app starts |
| `PictureFormatTest` | pure JVM | every picture in the app is the PNG, JPEG or WebP its ending says: a release build stops at a JPEG named `.png`, and CI only makes debug builds |
| `UploadWordsTest` | pure JVM | how the AI Multi page says what an upload has in it, and the question what goes along from the phone's trash |
| `OnlyHereViewModelTest` | Robolectric | the "Only on this phone" page (#908): what is the person's and what is another account's, who can add, an item open to read, also once Android ended the app, and deleting, with what it says when that fails; and a list that can't be read |
| `SyncLineTest` | pure JVM | what the account sheet says about sync, for every state it can be in, how many changes wait or weren't accepted, and when it opens the AI Multi page |
| `OAuthAiMultiAccountTest` | Robolectric + a stand-in for AI Multi over real HTTP | signing in with AI Multi's page and with Google's ID token, creating an account, what each refusal means, who is signed in and what AI Multi calls them, also in an app that Android just started, without asking AI Multi, AI Multi's addresses kept for an hour and only at its own address, tokens renewed one at a time and kept over a restart, a connection that AI Multi ended, which is told once, signing out, when the person signed in, someone else signing in, which first forgets the account before, and no token in the log |
| `AccountPictureTest` | pure JVM | a person's initial and the color of their picture, against what AI Multi's own code gives. `ShellViewModelTest` covers whom the top bar shows, that a sign-in ended, until it's told, and what signing in leads to (#908): the line, the question, which comes back after it was closed, and what became of the yes, told once; and how far logging out is, with the answer to its question, and what the top bar goes on saying meanwhile (#909) |
| `CredentialManagerGoogleAccountsTest` | Robolectric + a stand-in for Credential Manager | what Google is asked for, and each way its list can end |
| `SignInPageTest` | Robolectric + AppAuth's own activities | the way to AI Multi's page and back from the browser: Allow, Cancel, a closed page, an answer to another request and an error, and only the app's own scheme comes back |
| `AccountViewModelTest`, `AccountNoticeTest` | Robolectric + `kotlinx-coroutines-test`; pure JVM | each way to sign in, what opens for it and the first sync after it, Google offered only once AI Multi says so, what each ending says, in the web's words where it has some and with email always left, how long to wait after too many tries, one thing at a time, uploading and logging out, with what the sheet goes on saying meanwhile; the account sheet asking AI Multi for nothing when it opens, and what closing it ends and what goes on; and who is signed in while the database can't be read |
| `SignInOfferTest` | instrumented, on an Android 15 emulator in CI | the first start offers to sign in, with no tabs, until Use it without an account, Back or signing in, also when the phone turns while Google's list is open; a link shows its screen instead; with a note on the phone, the app opens and asks about it there; the account sheet has the same choices, from Settings too |
| `SignInButtonsTest` | instrumented, on an Android 15 emulator in CI | the first start's page at its design's sizes (#910), and all of it within reach on a small phone, on one on its side and with the largest text; the buttons stay in place while Google's isn't known yet and when something is said above them, and wait while one is at work; TalkBack hears how it goes; Google's terms open on AI Multi |
| `OnlyOnThisPhoneTest` | instrumented, on an Android 15 emulator in CI | what Home and the pages that need an account say to someone who isn't signed in: under the day at the design's sizes, nothing cut from 320 to 412 dp wide with text up to twice as large, and its buttons |
| `AccountSheetTest` | instrumented, on an Android 15 emulator in CI | the account sheet: who is signed in, or what signing in gives and the three ways to; why a sign-in ended; each thing its line says about sync, which TalkBack hears and which opens the AI Multi page when there is more to say; the theme as one of three; Settings, whoever is signed in; × and Back; the sign-in buttons staying in place under what is said; Privacy and Terms; and all of it within reach, 48 dp tall, with the largest text on a small phone and a very long name |
| `AccountScreenTest` | instrumented, on an Android 15 emulator in CI | the AI Multi page says who is signed in or opens the sheet to sign in, lists what waits and what happened to it, shows how far an upload is, says what is left and tries again when it stops, but not on a connection that may only look, and how much is only on the phone, which opens that page; that files sync too once AI Multi has them, and a phone that is almost full |
| `SyncVisitsTest` | instrumented, on an Android 15 emulator in CI | the app asks for a sync when it is opened and left, and not when the screen turns |
| `AppLaunchTest` | instrumented, on an Android 15 emulator in CI | a fresh install opens on Home, with its tab selected, without crashing |
| `NavigationTest` | instrumented, on an Android 15 emulator in CI | each tab opening its first screen, lit, with Back going Home and then out of the app; each tab keeping its screens, and tapping it again going to its first one; Back closing the menu, then ending the selection of notes, then closing the page, and going back one page each time or leaving the app when it comes before the next frame, as with two quick presses; Notes from the menu, as it was left; the menu reaching every section with no tab lit, a deleted note opening over the Trash, and the theme from the account sheet and Settings, which opens from there; the + opening New task over every tab with what was typed in it, also after Android makes the activity again; the tabs stepping aside for the page's keyboard but not for the task sheet's, also after Back from a note that was typed in; each tab's name, place and size for TalkBack and touch; the app reopening on the tab and screen it was left on, a note that is deleted or was just typed included, also from Recents; what the widget and the notifications open, with which tab lit, and where Back goes from there; a screen still being as it was after a link opened another tab; an editor that Android brings back; a note open in two editors keeping what is typed in both, or closing once it's deleted; a note that sync changes while it's open; and the notes list's ⋯ menu staying open when the notes come late |
| `TabSwitchTest` | instrumented, on an Android 15 emulator in CI | frame by frame, with a database that answers late: each tab, menu section and link going from one whole page to the next in one step, opened for the first time and again, with the AI bar and the tabs going and coming back in the same frame; the tapped tab lit at once, with nothing else on it; each tab opening where it was left; and a page that takes over a second showing what it has |
| `TabsBehindTheKeyboardTest` | instrumented, on an Android 15 emulator in CI | step by step, as Android tells a page about its keyboard (#1005): the tabs, the + and the AI bar staying where they are while it comes and goes, with the box of the AI page stopping above them, and none of them there for TalkBack once it's up, also over one that is lower than the tabs |
| `MenuTest` | instrumented, on an Android 15 emulator in CI | the menu in the app: its numbers, those of what the phone has; a project opening its own tasks, where a new one starts in it, with Back to all of them, also after another project; that page closing once the project is gone; New task over the page in front; the first project from "Create one" and the next from the +; and ×, Back and a swipe closing the menu |
| `TopBarTest` | instrumented, on an Android 15 emulator in CI | the top bar's parts in the web's order, places and sizes, what TalkBack calls each, and from 320 to 412 dp wide, with text up to twice as large and with a page's own button: nothing over anything else, every target at least 48 dp, "AI Multi" and "Sign in" whole |
| `AppMenuTest` | instrumented, on an Android 15 emulator in CI | the menu by itself: its parts in the web's places and sizes; a long list of projects scrolling between a top and a bottom that stay in place; who is signed in, nobody, and a build without accounts; nothing yet; and its words whole on 320 dp and with text up to twice as large |
| `WhoIsSignedInTest` | instrumented, on an Android 15 emulator in CI | the picture on every page with the menu, or Sign in, opening the account sheet over the page in front, Home too, and so does the menu's last row; the theme picked there; what waits or wasn't accepted, opened from the sheet with the reason; signing in there, which goes back to the page, also when Android ended the app meanwhile; Home's card about the work that is only on this phone, until Not now, for good, or signing in; the same on Chats and the AI page; the question about what was on the phone before, on the page they signed in on; the logo opening Home; a sign-in that AI Multi ended, while the app was open or closed, told once with Sign in, above the tools on a note, until they sign in again |
| `SignInQuestionTest` | instrumented, on an Android 15 emulator in CI | signing in from start to end (#908), with the app's own sync and `FakeSyncServer` on the phone: the line while the work comes, over the page the person is on, the question, nothing sent before the answer, Add with what it says then, the question again after it was closed, Leave it out, the "Only on this phone" page with an item read, added and deleted, and no connection, then Try again |
| `SendingOfflineChangesTest` | the same | what changed offline going out through Android's own job (#998): the account sheet from "Offline: 1 change waiting" to "Up to date", and with the app closed |
| `LoggingOutTest` | the same | logging out from the account sheet (#909): "Logging out…" until AI Multi has everything, then the offer to sign in, laid out as in a new app, Home as a new app has it, a widget that opens the empty list, and nothing left in the database; without a connection the question, Stay logged in, which changes nothing, and Log out and lose them; what was left out back in the lists; and the app in the background meanwhile |
| `LogOutDialogTest` | the same | the question on its own: what would be lost, both buttons, one thing or more, and Back. `LogOutWordsTest`, pure JVM, has its words for each case |
| `TabBarTest` | instrumented, on an Android 15 emulator in CI | the tabs and the + in the web's order, places and sizes, the current one bold in the accent, and the bar growing with the phone's text |
| `NoteEditorDictationTest`, `TaskSheetDictationTest` | instrumented, on an Android 15 emulator in CI | the microphone shows only where speech to text works, the words show while the person speaks, what was said goes in at the cursor of the field last typed in, also in the middle of the text, where the cursor follows it, also after the note was changed in another editor, closing the task sheet stops listening, and the sheet says to check a guessed date |
| `NotePageTest` | instrumented, on an Android 15 emulator in CI | the note page as the web has it (#906): the bar's and the tools' places and sizes; the tools right above the keyboard, with the line being typed over them, also in the biggest letters and after sync changed the note, and at the bottom without it; the files that come and go while the note is open, also after its text came from another device (#907); a long voice note opening at its player; ⋯ saying when the note was edited, with the text sizes and Delete; and the note's event under its title, opening in the calendar until it's gone |
| `NoteToolsTest` | instrumented, on an Android 15 emulator in CI | a note's tools by themselves: on one line and as tall as the web's, with no word cut and nothing over anything else on phones from 320 to 412 dp wide and with text up to twice the size, every target 48 dp; and none that the phone can't do |
| `AiBarMicrophoneTest` | instrumented, on an Android 15 emulator in CI | with a scripted recognizer: the round button being the microphone until there is text, on every page and in the open bar; the words showing as they are said, then waiting in the bar until they are sent and saved; Stop, Cancel and Back; why nothing was heard, over the page and in the open bar; what TalkBack says; a refused permission; the gray arrow on a phone that can't turn speech into text; what was said kept, once, when Android makes the activity again; a voice note that goes on with what was said; and an event said in English and in Spanish, edited in its sheet, where a guessed date's note goes once the event repeats on weekdays |
| `AiBarTest` | instrumented, on an Android 15 emulator in CI | the owner's test: on Calendar, the bar open with half a sentence opens again so after the app is closed; one text on every tab, kept by Back and ⌄; Send showing the task, kept after the app is closed, and Save making it and only then emptying the bar; the task's open calendar still there after Android makes the activity again; Edit opening New task filled in; the ✦ and hiding the bar, kept after the app is closed, and Settings bringing it back; the bar stepping aside for the page's keyboard; and no bar on a note |
| `AssistantTest` | instrumented, on an Android 15 emulator in CI | with a fake assistant: the bar asking it only on Send, with the chat there when it opens again; a spoken question waiting in the box until Send, in the bar and on the AI page; the AI page without the bar, where a proposal changes nothing before Apply; without a connection, the text staying and the phone adding it by itself; the page opening again with half a sentence, and nothing asked; and Chat history opening a past chat |
| `ChatsTest` | instrumented, on an Android 15 emulator in CI | with fake chats: a chat read from the menu and a message sent; a notification's link opening its chat, where the next message comes by itself; what is typed there again after the app is closed; a message edited and deleted by holding it, and the question before that still there after Android makes the activity again; older ones while scrolling up; a photo picked, there again after the app is closed, sent, opened and deleted; photos, a video and a PDF from others coming once and opening; a chat from its project in the menu, whose pages stay as the person left them; and one from Projects, gone after signing out |
| `TypingFastTest` | instrumented, on an Android 15 emulator in CI | typing faster than the app draws losing no letter in the AI bar, on Home's quick add line and in a note's title and text; there the keyboard types small letters, sentences start with a capital, and the cursor stays where the person types, also in the middle of the text |
| `HomeDayTest` | instrumented, on an Android 15 emulator in CI | the day as Home's heading, over what is due and overdue in AI Multi's words, with the first card where the design has it; the day in its place while Home loads; the row growing with the text on small phones, with nothing cut (#898) |
| `HomeTest` | instrumented, on an Android 15 emulator in CI | what is due and overdue said under the day as the tasks change; a task added on the quick add line shows in Focus and checks off there with Undo, as Done this week counts it; Focus with the tasks due later and without a date, and with nothing to focus on only once none is open; Done this week counting the last seven days and listing their tasks; the Overdue number lists only the overdue tasks, with Back going to the task list and then Home; the next event today opens on the Calendar tab, with Back going Home; Suggested next starts its task, opens it and then says Continue, and with nothing planned "Add a task" goes to the quick add line (#904); what is typed on the quick add line there again after the app is closed, and its open calendar after Android makes the activity again |
| `HomeNumbersTest` | instrumented, on an Android 15 emulator in CI | what each of Home's numbers counts in whole words, on phones 412, 360 and 320 dp wide and with text up to twice the size (#903), and the numbers' sizes, the web's |
| `NowAndNextCardTest` | instrumented, on an Android 15 emulator in CI | what each part of Home's band says and opens (#904): the task or the event that's on, the next event and the one after it, the calendar when none is left, Start, Continue and Open, and the one line with nothing planned; Now and Next in equal halves; and its words and times never cut, nor the event after the next one down to "The…", in a band 380, 328 and 288 dp wide and with text up to twice the size |
| `SearchTest` | instrumented, on an Android 15 emulator in CI | Search from the top bar: the words found in every kind and nothing in the trash, with how many results TalkBack says; a note opened, and Back to the same results; a task, an event and a goal changed over them; the app opening again on the search with its sheet, and the next search empty; and typing with 5,000 notes |
| `SearchScreenTest` | instrumented, on an Android 15 emulator in CI | the results starting from the top for other words and staying where they are for the same ones, a quick flick through them putting the keyboard away, and TalkBack told how many there are once, when the typing stops |
| `SegmentPageTest` | instrumented, on an Android 15 emulator in CI | the end of a page above the AI bar, or above the keyboard while that still covers the bar |
| `PageColorTest` | instrumented, on an Android 15 emulator in CI | a page having one color from top to bottom in light and dark, also under the Trash's last row |
| `KeyboardTest` | instrumented, on an Android 15 emulator in CI | `tap()`, which the tests press with, finding a button that moves just then, as when the keyboard comes up |
| `DraftsTest` | instrumented, on an Android 15 emulator in CI | a new task's, a task's, a project's and a new event's text there again after Back and after the app is closed, with its sheet open, and the task sheet left closed when a link opens the app; Discard, with Undo, and Save leaving the next sheet empty; a task's and an event's changes there after the app is closed, on top of what sync changed meanwhile; a new mindset opening again with its text, and not once it's saved; a task's open calendar, with the day picked in it, and the question before a label is deleted still there after Android makes the activity again |
| `CalendarTest` | instrumented, on an Android 15 emulator in CI | the Calendar tab's three views turning with swipes and arrows, two quick taps turning two months, what TalkBack reads for a day, an event and a task, tasks on their day until Settings hides them, the event sheet from a new repeating event with a reminder to the trash and Undo, a start time set and cleared there, an event's note, and a reminder's link to its day. The calendar library draws on Compose 1.7 (#819) |
| `WeeklyGoalsTest` | instrumented, on an Android 15 emulator in CI | a new goal from its sheet to the page, where today is checked off or marked missed; its name changed, and deleting it asking first; the last goal done celebrating the week once and leading to Past weeks; a week that ended in Past weeks, where it can be deleted, while its goal starts over; a mindset added, hidden, changed and deleted; and the goals calendar opening from ⋯ |
| `TrashTest` | instrumented, on an Android 15 emulator in CI | the Trash from the menu: notes, events and tasks in one list, the last one deleted first, with their days left; each restored, until it's empty; the filter, whose button deletes only what shows; a deleted task and event opened to read, also after Android makes the activity again, and deleted forever only after asking; a deleted note restored or deleted forever from its page; and, from the notes list, only the notes at first |
| `SegmentedControlTest` | instrumented, on an Android 15 emulator in CI | the segments as wide as each other, and no word cut with the biggest font on a small phone |
| `PageStatesTest` | instrumented, on an Android 15 emulator in CI | what every page shows while it loads, when it's empty and when it couldn't be loaded (#915): the web's sizes, its dashed line and its colors in light and dark; what loads said to TalkBack at once and shown only once it takes long; each way to start or to try again; and nothing cut in the biggest letters on a small phone |
| `NoTasksTest` | instrumented, on an Android 15 emulator in CI | the Tasks page while it loads, without tasks, in a project without any, with filters that none match and when they can't be read (#915): All, Active and Done in one place through all of them, "Clear filters" going back to All, and the page `surface` to its end, also behind the AI bar |
| `HomeStatesTest` | instrumented, on an Android 15 emulator in CI | Home without anything in it, whose Focus leads to the quick add line; while it loads; and when the tasks can't be read (#915) |
| `UnreadableDatabaseTest` | instrumented, on an Android 15 emulator in CI | the app on a phone that can't open its database file, also while it sets the reminders after a reboot: it stays open, Home and the "Only on this phone" page say so, and Try again brings back what they show and the reminders (#1018) |
| `FailedPagesTest` | instrumented, on an Android 15 emulator in CI | in the app, Home, Tasks, Calendar, Projects, Notes and Weekly Goals saying that what they list couldn't be read, and Try again showing it (#915) |
| `GoalCardsTest` | instrumented, on an Android 15 emulator in CI | what TalkBack finds on a goal's card, a mindset's and a past week's, and what a tap does on each of their parts: the goal opening from its card, its check marking only today, a day asking whether it was done or missed, a long description unfolding, the days of a past week only showing, and 48 dp to tap |
| `AudioNoteTest` | instrumented, on an Android 15 emulator in CI | with a scripted microphone: a voice note saved before its last words are in, then listed with its length; Discard, which asks after a few seconds and leaves no note and no file; a problem that says why; Pause, and a call that takes the microphone; words that can't be written, which the note says; the switch of an older phone, which comes first and is remembered; the player's speed, and its sound deleted while the words stay; a voice note added to a note, and a second one with a player of its own (#907); Write the words, with what it says while it does and when it can't; a recording that isn't here yet, that AI Multi didn't take, or that another device deletes while the note is open; and a note that has no room for one |
| `RecordingsOnAndroidTest` | instrumented, on an Android 15 emulator in CI | what only Android can show of recordings (#907): the sound in this app's files and in a browser's read as it was heard, a file without sound, and its connections taking the request that says what became of the words |
| `AttachmentsTest` | instrumented, on an Android 15 emulator in CI | with Android's pickers and other apps answering as they would: a photo added to a task, opened over the whole screen and deleted after asking; a video that plays in the app; a file on a new note, opened in its app, with the note called after it; and a note's files staying while its keyboard is up |
| `NoteTextFieldTest` | instrumented, on an Android 15 emulator in CI | what is copied or cut from a note having the capitals that show, a link that shows and is copied as it was typed, and a note in the trash showing as it is |
| `NoteCardTest` | instrumented, on an Android 15 emulator in CI | a note's card in the list as one button for TalkBack, with its title, text, when it was edited and its words, and "Select" on a long press; its event a button of its own that opens the event; a voice note's length in place of its words, or only the sound bars when it isn't known, "Writing the words…" until it has some, and how many files a note has; and while notes are selected, a checkbox that says whether it's checked, where a long press is a tap |
| `ButtonNamesTest` | instrumented, on an Android 15 emulator in CI | the buttons that start a note, a project or a task, those that share or delete the notes selected, and those that add files and open a file's menu, have their name and their click for TalkBack |
| `ReadOnceTest` | instrumented, on an Android 15 emulator in CI | what TalkBack says where it isn't just the text on the screen, each word once: a project, the section titles on Tasks and Projects, the filters on Tasks, the pages, numbers and projects in the menu, the rows of Trash and its filter, a chat in the list and a message with what can be done with it, a label in "Edit labels", the quick add line and Now, Next and Suggested next on Home, the text fields of the label picker and the AI bar, a change of the assistant's to confirm, and the files on a task, with their section's title; and that each still has its click, its heading, and whether it's selected or folded |

All of the above run in CI on every pull request (`.github/workflows/ci.yml`).
