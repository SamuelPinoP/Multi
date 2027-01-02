# Changelog

All notable changes to this project are documented here.
The format is loosely based on [Keep a Changelog](https://keepachangelog.com/).

## [Unreleased]

### Added
* **A voice note made on the phone plays on the web and on your other phones**
  (#907), and theirs play here. Recordings go along with their notes, as the other
  files on them do. A note can have several: each has its name and its time over
  its player, "Recording 2 · 3:15 PM", and the words of each new one go at the end
  of the text, under its name. One that came without its words, such as from a
  phone's browser, has Write the words under its player: the phone listens to it
  and writes them, for free and without a limit. That needs Android 13, and an
  older phone says where they can be written instead. While a sound isn't on the
  phone yet, its player says so, and a tap gets it. Deleting one deletes it
  everywhere, and its words stay. The recordings you have keep working. Those on
  notes that are in your account go there once the app is updated, and a voice
  note without a title and a text, which never could go, waits for your answer
  first. Database version 29 puts them among the files of their notes.
* **What you change offline goes to AI Multi by itself** (#998). Once the phone is
  online again, everything that waited goes together: within seconds while the
  app is open, and normally within a few minutes when it's closed, also after the
  phone was restarted. Before, it waited until you opened the app or changed
  something else. If AI Multi can't be reached, the app tries again later, with a
  longer pause each time. The AI Multi page says so too.
* **Logging out takes your AI Multi work off the phone** (#909), as on the web.
  First the app sends what AI Multi doesn't have yet. Then your account's tasks,
  notes, events, projects, chats, files, recordings, reminders and drafts leave
  the phone, and the app opens as a new one does. Logging in again brings your
  work back. If something would be lost, nothing leaves until you say so: "3
  changes aren't on AI Multi yet", with Stay logged in and Log out and lose them.
  Your reminders are never on AI Multi, so the app asks about them too. What was
  only on the phone stays: what you left out of your account, your weekly goals,
  and events that repeat. When AI Multi signs the phone out by itself, everything
  stays, and signing in again goes on where it was.
* **Signing in opens your work right where you are, and asks one question** (#908).
  Wherever you sign in, the app stays on that page, with a thin "Getting your
  work…" line until everything is there. If the phone has work that isn't in your
  account, one sheet says how much, by kind: add it to your account, or leave it
  out. Nothing goes up before you answer, and closing the sheet asks again the
  next time you open the app. After Add it says "Added 7 items. This phone and the
  web now match." What you leave out stays safe on the phone, apart from your
  account's lists, under "Only on this phone" in Settings, where you can read it,
  add it later or delete it. A new account gets the phone's work without asking.
  Signing in to another account never puts the first one's work in it: that waits
  on the phone until you sign in to the first one again.
* **A note is a whole page, with its tools above the keyboard** (#906). The tabs
  and the AI bar step aside for it. Adding files, the microphone and Voice note
  are in one row right above the keyboard, or at the bottom without it. The
  microphone writes only the words, where the cursor is, and Voice note keeps the
  sound too. Under the title is the event the note is for, with its day, and a tap
  opens it. The title, the files, the recording and the text scroll together, and
  the line you type in always shows. The top has only "Saved", Share and ⋯, which
  has when you edited the note, its words, the text size and Delete. Notes open at
  the web's text size, now called Small, which is a little smaller than the size
  they opened at before; the other four are in ⋯ as well.
* **Without an account, Home says that your work is only on this phone** (#902).
  A card under the date says what signing in gives, with Sign in and Not now,
  which puts it away for good. Chats and the AI page say the same, with the same
  button. Signing in now takes you back to the page you were on.
* **Your picture opens your account** (#900). Tap it at the top, or tap your name
  at the bottom of the menu: a sheet shows your name and email address, how sync
  is going, the theme, Log out, and AI Multi's Privacy and Terms, as on the web.
  The line about sync says "Up to date", "Syncing…", "Offline: 3 changes waiting"
  or "2 changes weren't accepted", and a tap on the last two lists the changes and
  why they are still here. Not signed in, the same sheet says what signing in
  gives, with Continue with Google, Sign in with email and Create an account. The
  AI Multi page in Settings keeps the details of sync; signing in and out moved to
  the sheet, where Sign out is now called Log out.
* **A voice note keeps its sound, with its words under it** (#905). Tap Voice
  note while you speak to the AI bar, in the Notes header or inside a note: the
  recording starts, your words show as you say them, and Pause, Stop and save and
  Discard are at the bottom. It goes on with the screen off, and waits by itself
  while a call has the microphone. The note has a player over its words, with the
  speed (1×, 1.5×, 2×) and a menu to share, save or delete the sound; the words
  are the note's text, to correct, search and share, and changing them never
  changes the sound. The sound is saved before anything else, and when the words
  can't be written, the note says so. The notes list shows how long each one is.
  Before Android 13 a phone can't do both at once, so the page asks which one you
  want, Sound or Words, and remembers it. The audio notes you have keep their
  sound and their words, and are called voice notes now.
* **The microphone is in the AI bar, on every page** (#899). While the bar is
  empty, its round button is a microphone, and as soon as you type, it's the
  arrow that sends. Tap it and speak: the page dims, and your words show over the
  bar as you say them. Stop, or a pause, puts them in the box, where you can
  correct them before you send. Nothing is sent or saved by itself, and Cancel
  drops what you said. It's in the open bar and on the AI page too, with AI Multi
  or without. It replaces the microphone on Home, which did what you said right
  away. A phone that can't turn speech into text shows the gray arrow instead.
* **The app next to AI Multi's web app, page by page** (#896).
  `node scripts/side-by-side/run.mjs` starts both on your PC with the same made-up
  data, opens the same pages at the same size, date and theme, and makes a picture
  of each: the web, the app, and what differs in red. `limits.json` keeps how far
  apart each page may be, so the command fails when one gets worse. It also runs
  on GitHub on demand. See `CONTRIBUTING.md`, "Side by side with the web".
* **Home says what to do now, what comes next and what to start** (#904, #826),
  as AI Multi does. Now has the first task of Focus. Next has today's next event,
  with its time and how long until it starts, and the one after it. Suggested next
  has what the planner picks after that, with why: Start sets the task to In
  progress and opens it. With no other task, it may suggest a note you edited
  lately, a project that needs a look or a chat with news. With no event today and
  no open task, there is one line with a link to add one. The phone works it all
  out by itself, also without a connection.
* **Events can have a start time** (#769). The event sheet has a row for it: a
  tap sets or changes the time, and × clears it. An event without one lasts all
  day, as before. The calendar lists a day's events that last all day first,
  then the others by when they start, with the time beside each, and Search puts
  the events of a day in the same order. The reminder keeps a time of its own; a
  request such as "Schedule dentist tomorrow at 5 pm" sets both, and you can
  change either. Events from AI Multi come with their time. A time set on the
  phone stays there until AI Multi takes it, with
  SamuelPinoP/AI-Multi-Task-Management#722.
* **What you type in the task and project sheets is kept until you save it**
  (#816), as in an event's and a goal's. It's still there after you close the
  sheet, switch apps, swipe Multi away or restart the phone, and a sheet that was
  open when Multi closed opens again with its text. Save and Discard clear it,
  and so do 7 days without a change. What sync changes in the task or the project
  meanwhile shows under what you typed. The sheets now say it too: "Closing keeps
  your draft."
* **Photos, videos and files in your projects' chats** (#859). Photos show in
  their message and open over the whole screen with a tap, to zoom in and swipe
  through the message's others. Videos play in the app, and any other file opens
  in the app you have for it. The paperclip beside the box adds up to 5 photos,
  videos or files to a message, from Android's own pickers, and each has a × to
  take it out again. They stay in the box when the app closes, and go with a
  message you write offline once there's a connection. A file that's too big, or
  of a kind that AI Multi doesn't take, says so right away. Videos come only when
  you tap them. A file you opened before opens again without a download: the
  phone keeps up to 200 MB of them, and signing out deletes them all.
* **Your projects' chats** (#858), on a phone that is signed in to AI Multi. The
  menu has Chats, with how many have new messages, and each project on the
  Projects page opens its own. Read and write there, edit or delete your
  messages by holding them, and scroll up for older ones. A chat you opened
  before opens right away, offline too, and a message you write offline goes out
  once there's a connection, also if the app is closed by then. When someone
  else writes, one notification for each chat says so, without their name or
  their words, and a tap opens it; Android's settings have a switch for them of
  their own.
* **Photos, videos and files on tasks and notes** (#865). A task's sheet and the
  note editor have "Add files", which opens Android's own pickers: choose
  several photos, videos or files at once, and each shows right away. Tap a
  photo to see it over the whole screen, zoom in and swipe to the next one.
  Videos play in the app, and other files open in the app you have for them.
  Remove from this phone deletes only this copy, and Delete asks first, then
  deletes the file for everyone. All of it works with no connection and without
  AI Multi. Photos and files can have 10 MB and videos 100 MB, 20 on each task
  or note. A file you import as a note is now kept on that note, and the notes
  list says how many files each note has.
* **The files on your tasks and notes, on your phone too** (#864). On a phone
  connected to AI Multi, photos, videos and other files that you or your team
  attach there come to the phone by themselves, within seconds and also while
  the app is closed, and stay there. Videos wait for Wi-Fi. Your phone also
  passes on a file that another device of yours or your team's still needs. A
  file deleted on AI Multi goes from the phone too, and a phone that's almost
  full says so and gets no more files. The files stay out of Google Drive
  backups, and before you log out, the app names the ones that no other device
  has. AI Multi's half is SamuelPinoP/AI-Multi-Task-Management#748.
* **Sign in to AI Multi the first time you open the app** (#850). A new phone
  first offers Continue with Google, one tap in Android's own list of your
  accounts, Sign in with email, which opens AI Multi's page as before, and
  Create an account. Not now closes it for good: the app works on its own, and
  Sign in at the top keeps the same choices. The first sync starts right after
  signing in, and the app still asks before it uploads what was on the phone.
  "Connect to AI Multi" is now "Sign in", and the page says "Signed in as" with
  your address once AI Multi tells the app who you are, at once with Google. If
  signing in doesn't work, the app says why and what to do. Google's button
  shows only where AI Multi has Google sign-in on for the app.
* **Subtasks and assignees** (#855). A task's sheet lists its subtasks: add
  them one after another, check them off, and tap one to edit or delete it. The
  list and Home say how many are done, such as "2/5". In a project that others
  are in too, a task shows who it's assigned to, and you can pick someone else
  or nobody. Both sync with AI Multi once its half
  (SamuelPinoP/AI-Multi-Task-Management#742) is in; until then a subtask stays
  on the phone, and everything else syncs as before.
* **Speak to AI Multi's assistant** (#744). On a phone connected to AI Multi,
  what you say after tapping the microphone on Home goes to its assistant as
  text, never as sound, and the AI bar's sheet opens on its answer: Apply makes
  what it proposes, and a sync brings it to the phone. With no connection, when
  today's messages are used up or when the assistant can't answer, Multi says
  so and understands the sentence on the phone, as before, opening the editor
  of what it asks for. Without AI Multi nothing changes.
* **Chat with AI Multi's assistant** (#766), on a phone connected to AI Multi.
  Send in the AI bar asks it, and it answers about your tasks, events, notes
  and goals, or proposes tasks, events and notes: you pick the ones to apply,
  and nothing changes before that. What it makes comes to the phone with a
  sync. The menu's new AI page shows the whole chat and your past ones. Nothing
  is sent without a tap, at most 15 messages a day, and with no connection your
  text stays. "Add it on this phone instead" works as before, without AI Multi.
  It waits for AI Multi's half (SamuelPinoP/AI-Multi-Task-Management#715), so
  for now only debug builds have it.
* **Search** (#765). The search button in the top bar finds tasks, events,
  notes and goals by the words in their titles and text, whatever their case,
  while you type. Each kind shows its first five and can list them all, with the
  words marked, and what is in the Trash never shows. A tap opens the item, and
  Back returns to the same results. It all happens on the phone, so it works
  with no connection, and it stays quick with 5,000 notes. TalkBack says how
  many results there are once you stop typing.
* **One Trash for notes, events and tasks** (#764). The menu's Trash lists
  everything deleted in the last 30 days, the last one first, with the days it
  has left, and Restore puts it back. Deleted tasks are there for the first
  time. A filter shows one kind, and the button at the top then deletes only
  that kind. A tap opens an event or a task to read what it had, and a note on
  its page; that is also where one is deleted forever, after asking. ⋯ › Trash
  on the Notes tab opens it on the notes. The two old trash screens are gone.
* **Weekly Goals in the new design** (#763). Each goal is a card with the days
  done, why it matters and a circle for each day, with a ring around today. One
  tap checks today off, and a tap on a day marks it done or missed. "+ Goal",
  the goals calendar and the past weeks are at the top of the page. A goal's
  name, description and days a week share one sheet, and a mindset has its own;
  both keep what is typed until it's saved or discarded. Deleting a goal, a
  mindset or a past week asks first, because nothing brings it back. With
  "Remove animations" on, no confetti falls, and TalkBack says how each day
  went. Lottie is gone, as only the old empty page used it.
* **Notes and the note editor in the new design** (#762). Each note is a card
  with its title, the start of its text, when it was last edited, its words,
  and a chip for its recording, its file or its event, which opens the event in
  Calendar. "+ Note", the new audio note button and ⋯ sit by the title, and a
  long press selects notes, with a bar to share or delete them. The editor's
  top bar says whether the note is saved and holds the text size, Share and
  Delete; under the title, a line says when it was edited and how many words it
  has. TalkBack says whether a note is selected.
* **One Calendar tab for events, tasks and goals** (#761). Agenda, Month and
  Goals are three views of one page, which opens on the one used last. One
  sheet creates and edits events, with their date or repeat, reminder, address
  and note, and keeps what is typed until it's saved or discarded. Tasks show
  on their due day, unless Settings hides them, and a reminder opens the
  calendar on its day. Changing an event's date, days or words now changes its
  reminder too (#771).
* **Home shows today at a glance** (#760). The day, a greeting and what is
  due; Due today, Overdue and Done this week, with a bar for each day, each
  opening the tasks it counts; a quick add line that reads a day in what is
  typed, as "Call the bank tomorrow", and keeps its text until the task is
  added; Focus, the overdue tasks and those due today, to check off in place;
  and this week's goals. A new person is welcomed instead.
* **The AI bar on every screen** (#759). It sits above the tabs and adds a
  task from anywhere, or an event or a note when the sentence says so,
  understood on the phone. Send shows what it will make, with Edit and Save,
  and nothing is saved until Save. What is typed is one text for the whole
  app, kept until it's saved: switching screens, closing Multi or restarting
  the phone brings the bar back as it was, open or not. The ⋯ menu and
  Settings › AI bar minimize it to a ✦ button or hide it, and every page ends
  above it.
* **Every merge reaches the owner's phone.** Once CI passes on `master`, it
  publishes the app as a GitHub Release, signed with the owner's debug key, and
  Obtainium on the phone installs it. Building no longer needs Android Studio,
  only a JDK 21 (#822).
* **House rules** for people and AI agents in `AGENTS.md` (loaded by
  `CLAUDE.md`), and bug, feature, chore and epic issue templates adapted from
  AI Multi.
* **Design system** (`ui/theme/` + `ui/components/`), documented in `DESIGN.md`,
  in AI Multi's look (#768).
  * AI Multi's teal colors in light and dark as named colors
    (`MultiTheme.colors`), with Material 3's roles set from them. Colors never
    come from the wallpaper.
  * **Geist** and **Geist Mono**, bundled as variable fonts with their SIL Open
    Font License, in DESIGN.md's type scale (`MultiTheme.typography`). They
    replace Space Grotesk and Inter and take 0.46 MB less in the APK.
  * Corners of 8, 12, 16 and 24 dp, an 8-pt spacing scale
    (`MultiTheme.spacing`), and motion tokens (`MultiMotion`).
  * Reusable components: `MultiCard`, `Pill`, `SectionHeader`, `EmptyState`,
    `MonogramAvatar`, `StatValue`.
  * `DesignTokensTest` checks the colors, Material's roles and every contrast
    pair against `DESIGN.md`.
* One-tap light/dark toggle in every screen's app bar.
* **Room schema export and migration tests.** Each database version's schema
  is committed under `app/schemas/`, and `EventDatabaseMigrationTest` proves that
  upgrading keeps every note, event and goal.
* **Emulator tests in CI.** Every pull request installs the app on a fresh
  Android 15 emulator and runs the instrumented tests, starting with
  `AppLaunchTest`: a fresh install opens on the home screen.
* **Sign in to AI Multi** (#740). The cloud on the home screen opens a page that
  connects the phone to the person's AI Multi account, on AI Multi's own sign-in
  page, so Multi never sees the password. It shows whether the phone may change
  their work or only see it, signs out, and says when AI Multi ended the
  connection. Debug builds connect to a local AI Multi, and release builds
  don't offer it until they have an address. Adds AppAuth and the internet
  permission.
* **Sync with AI Multi** (#741). While the phone is connected, notes, tasks,
  labels, projects and one-day events are the same on the phone and on AI
  Multi. The app syncs when it opens and when the person leaves it after a
  change, never on a timer, and sends and fetches only what changed, in one
  request. Without a connection, changes wait for the next time. When both sides
  changed the same item, changes to different fields are all kept, the later
  change to the same field wins, a note's text that lost is kept as a note of
  its own, "(conflict copy)", and an edit beats a delete. Deletes sync too, and
  the rows that were only kept for that go once AI Multi has them. An editor
  that is open while sync runs saves only what the person changed. The AI Multi
  page says when the phone last synced, what went wrong and what AI Multi
  can't have as it is. Weekly goals, reminders and repeating events stay on the
  phone. It starts once AI Multi has its half
  (SamuelPinoP/AI-Multi-Task-Management#688).
  Database version 22 adds two tables for it and changes nothing else.
* **The first upload to AI Multi** (#743). What was on the phone before you
  connected goes to AI Multi once you say so (how the app asks is in #908).
  Nothing that's on AI Multi already changes, and what's in the phone's trash
  goes to AI Multi's trash with the time it was deleted. The AI Multi page shows
  how far the upload is. If it stops, the page says what's left, with a Try
  again button, and the upload goes on when Multi opens again, without making
  anything twice. With another account, Multi asks again. Adds no database
  version. It starts once AI Multi has its half
  (SamuelPinoP/AI-Multi-Task-Management#688).
* **Push messages from AI Multi** (#742). When something changes on AI Multi, a
  connected phone gets word of it through Firebase Cloud Messaging and syncs,
  also while the app is closed. The message has nothing in it that anyone wrote
  and never shows as a notification, and several in a row lead to one sync. A
  phone that isn't connected asks nothing of Firebase. It starts once AI Multi
  has its half (SamuelPinoP/AI-Multi-Task-Management#689). Adds Firebase Cloud
  Messaging and two permissions that people aren't asked about: seeing whether
  there is a network, and receiving Firebase's messages. Builds without
  Firebase's settings work as before, without push messages.
* **Tasks** (#734), shaped like AI Multi's and kept on the phone, ready for
  sync: a title, a description, a due date, a priority (Urgent, High, Medium,
  Low or none) and a status (To do, In progress or Done). The home screen's new
  Tasks button opens the list in the new look: open tasks in Overdue, Today,
  Upcoming and No due date, each by due date and then priority, overdue ones
  marked in red, and the done ones folded at the bottom, with All, Active and
  Done above. A sheet creates and edits a task, with Undo after Discard; the
  ring checks it off, with Undo, and a task moved to the trash can come back
  with Undo and stays there for 30 days. TalkBack reads each task's title, due
  date, priority and status.
  Database version 19 adds the `tasks` table, with a `uuid`, `updatedAt`,
  `deletedAt` and `purged` from the start, and changes nothing else.
* **Labels and projects for tasks** (#735), shaped like AI Multi's and kept on
  the phone, ready for sync. A label has a name and one of AI Multi's eight
  colors, and is personal or a project's; a task has up to 20 labels of its own
  scope, and names are unique ignoring case. A project has a name, a color and
  a status: Active, Completed or Archived. The task sheet's Project and Labels
  chips find, pick and create them, and Edit labels renames, recolors and
  deletes labels; deleting one takes it off every task. Each task shows its
  project and up to two labels, and the list filters by project, no project
  included, and by label. The Projects page, opened from the task list's top
  bar until the menu, lists the projects by status with their open tasks, and
  creates, renames, recolors, completes and archives them. Label colors meet
  3:1 in light and dark. Database version 20 adds the `labels`, `task_labels`
  and `projects` tables and `tasks.projectUuid`, and changes nothing else.
* **Speak a note or a task** (#736). A microphone button in the note editor's
  top bar and the task sheet's header turns speech into text with Android's own
  recognition: on the phone with its on-device recognizer, from Android 12,
  and otherwise with the phone's regular recognizer, offline first. The words
  show while the person speaks, and what was said goes in at the cursor in the
  phone's language. Multi asks for the microphone (the new `RECORD_AUDIO`
  permission) at first use with a line on why; if it's denied, the app keeps
  working and the button says how to allow it in Settings. TalkBack says
  "Listening" when the microphone turns on. Phones without speech recognition
  show no button.
* **Audio notes** (#737). A microphone button in the notes list records a
  note: the recording stays on the phone, in the app's own storage and out of
  Google Drive backups, and from Android 13 what is said becomes the note's
  text while it records, on the phone when it can. Older phones choose between
  keeping the audio and typing the words, and the choice is remembered. The
  page shows the time and the words, and recording goes on with the screen off,
  with a notification that can stop it (new permissions: `FOREGROUND_SERVICE`
  and `FOREGROUND_SERVICE_MICROPHONE`). The note opens with a player above its
  text, and the list marks it "Audio". The trash keeps the recording; deleting
  the note for good deletes it. Database version 21 adds `notes.audioFile` and
  changes nothing else.
* **Say what to create** (#738). A microphone button on the home screen
  understands sentences such as "Create an event on Saturday the 12th, camping
  trip" on the phone, with rules and no AI: what to make (an event, a task or a
  note), the day (today, tomorrow, weekdays, "the 12th", "December 12",
  "12/24"), an event's time ("at 5", "5 pm", "17:30"), and the title and the
  description. The new-event form, the new-task sheet or a new note opens
  filled in, and nothing is saved until its button is tapped. When the weekday
  said doesn't match the day of the month, the form says which date it chose.
  When the sentence doesn't say what to make, Multi asks. It understands
  English and Spanish ("Crea un evento el sábado 12, viaje de campamento"),
  in the phone's language; the app's own screens stay in English.
* **Multi opens on the screen you left** (#756), also after it's swiped away,
  the system closes it, Force stop or a phone restart. Back goes to the home
  screen, then out of the app. The note editor opens on the same note, or on
  the notes list if the note was deleted. A form for something new opens its
  list. The widget and the reminders still open what they point to, but
  opening Multi from Recents no longer opens the last one's screen again.
  After a crash, Multi opens on the home screen.
* **What you type is kept until you save it** (#757). The new-event form, an
  event's dialog, and the goal, mindset and description dialogs of Weekly
  Goals keep what was typed when they close with Back or a tap outside, when
  another app comes in front, and when Multi is swiped away or the phone
  restarts. A dialog that was open when Multi closed opens again with its
  text. Save, Cancel and Delete clear it, and a draft untouched for 7 days is
  dropped, as on AI Multi. What sync changes in an event meanwhile shows under
  what was typed.

### Changed
* **Chips, buttons and text fields look the same on every page** (#1017), as on the
  web. Chips are round. There is one kind of button, where there used to be three:
  Restore in Trash, Today and + Event in Calendar, and what is at the bottom of a
  sheet or in the chat with the AI all look like the buttons of the dialogs. The
  line to add a task on Home and the field in Search have AI Multi's ring around
  them while you type.
* **A tap on the messages at the bottom shows all of them** (#1017), when there's
  more than one. They spread out over each other, up to three, each with its own
  Undo and its own ×, and stay as long as you need. A tap anywhere else puts them
  back behind the newest one. TalkBack has a button for it: "Show the last 3
  messages".
* **Pages that are loading, empty or couldn't be loaded look as on the web** (#915),
  in its words, its sizes and its colors. An empty page says what goes there, in a
  card with a dashed line, and its button starts the first one: a note, a project,
  an event. Home is the same for a new person as for everyone, and Focus leads to
  the line where you add a task. On Tasks, All, Active and Done stay where they are
  whatever shows under them, and "Clear filters" goes back to all tasks. What takes
  a moment shows where it will be instead of a spinner. When something can't be
  read, the page says so and has Try again. Before, it said that there was nothing
  yet, as if your notes or tasks were gone. With large text everything gets taller,
  and nothing is cut.
* **The short messages at the bottom are AI Multi's** (#915), such as "Task
  completed" with Undo. Each is a card with the web's icon, colors and size, and a
  second line says what it's about. It stays 4 seconds, as on the web, and its time
  stands still while your finger is on it or the app is out of sight. A swipe down
  or to the right sends it off, and so does its ×. It goes along when you open
  another page, and Undo works from there. A new one goes in front of those before
  it. None covers the tabs, the AI bar, the keyboard or the box you type in, and
  nothing on the page moves for it. A note that you delete on its own page can be
  brought back with Undo too, and hiding the AI bar says where it went: "Moved to AI
  page". With large text a message gets taller, and nothing in it is cut.
* **Dialogs and menus are AI Multi's** (#915), at the web's sizes, in its colors and
  with its icons. A question, such as before something is deleted, has a mark that
  says what is at stake, and its answers are wide buttons, one under the other. A ⋯
  menu opens right under its button and ends where that does, or over it near the
  bottom, and what deletes in it is red: a note's now says Delete note. Renaming a
  chat starts with its name selected, so what you type takes its place. The
  switches are the web's too. With large text a dialog gets taller, and what
  doesn't fit scrolls.
* **The first page on a new phone says what an account gives you** (#910): "One
  workspace, on your phone and on the web", why it helps, in one sentence, and
  three things it brings. Under it are Continue with Google, Sign in with email,
  Create an account and "Use it without an account", which was Not now. When
  signing in doesn't work, here or on the account sheet, the app says why in the
  web's own words and in its red box, and after too many tries, how many minutes
  to wait.
* **The menu is AI Multi's** (#901). ☰ opens the web's own menu, with the pages
  that the app has: New task and the AI at the top; Home, Chats and Tasks, with
  how many chats have news and how many tasks are open; Calendar and Notes; your
  projects, each with its color and its open tasks; and Goals. A tap on a project
  opens its own tasks, where a new task starts in it, its arrow shows its chat,
  and the + starts a new project. At the bottom are your account, and Trash while
  it holds something. A long list scrolls between them. The light and dark switch
  and Settings are on the sheet that your account opens.
* **A tab shows its page at once** (#959), as on the web. A tap on a tab, or on a
  page in the menu, goes straight from one whole page to the next: nothing fades,
  and no page comes without its list first. The page before stays for the moment
  that the new one needs to read its list, a second at most. The tapped tab
  doesn't flash gray any more. Inside a section, screens still slide over each
  other.
* **Behind a sheet, a dialog or the menu, the page looks as on the web** (#972):
  a little blurred, and shaded in the web's color, also under Android's bars at
  the top and the bottom. A dialog over a sheet does the same to the sheet. A
  sheet now reaches the bottom edge of the screen, behind the gesture bar. While
  "Reduce blur effects" is on in Android's settings, and before Android 12, the
  page is only shaded.
* **The top bar shows who is signed in** (#895), as on the web. At its end is
  your picture, your initial on the same color as there, or a Sign in button.
  Either one opens the AI Multi page over the page you're on. The logo and "AI
  Multi" open Home. If AI Multi ends your sign-in, because you disconnected the
  phone there, changed your password or were away for a long time, the button is
  back and the app says why, once. The bar has the web's icons and sizes, and on
  a narrow phone or with large text its words get smaller instead of being cut
  off.
* **Projects is in the tabs, as on the web** (#897). The tabs at the bottom are
  now AI Multi's own: Home, Tasks, the +, Calendar and Projects, with the web's
  icons, sizes and colors. Notes is in the menu, right after Calendar, where the
  web has it. Search, the widget and notifications open notes as before, and the
  app still opens on Notes if you left it there.
* **Home starts with your day** (#898). Its first row is the day, such as
  "Wednesday, Dec 23", over what is due. The big greeting is gone, so your next
  event, your numbers and the rest of Home start higher up. The row grows with
  large text, and TalkBack reads the day as the page's heading.
* **The task list moves its rows with Compose 1.7's own `animateItem`** (#820)
  instead of `animateItemPlacement`, which Compose 1.7 deprecates. The rows
  slide to their new places as before, and don't fade.
* **Release builds sign in to the real AI Multi** (#846), at the same address as
  the build on the owner's phone. Until now they had none, so they didn't offer
  to sign in. The build stops if that address is empty or isn't https.
* **What you change reaches AI Multi while the app is open** (#856). A task you
  mark done, or anything else you change, goes to AI Multi three seconds after
  your last change, instead of when you leave the app. What you change close
  together goes in one request, with at most one every ten seconds, and nothing
  goes out unless you changed something. If a request fails, your changes stay
  on the phone and go with your next change, when you leave the app or when you
  open it. CI's build for the owner's phone can now get AI Multi's push messages
  too: the publish job takes Firebase's settings from the
  `GOOGLE_SERVICES_JSON_BASE64` secret and checks that the APK has them, and
  without the secret it builds as before (CONTRIBUTING.md, "The owner's phone").
* **The owner's phone connects to the real AI Multi** (#854). The debug build
  that CI publishes for it signs in to
  `https://ai-multi-task-management-vercel.vercel.app`, so sign-in, sync and AI
  Multi's assistant work there. The publish job passes that address to Gradle
  as `multiAiMultiUrl` and checks that the APK has it before it publishes. The
  ID and the signing stay the same, so the release installs over the app.
  Every other debug build, CI's other jobs too, keeps the local AI Multi, and
  the build stops if the address isn't https.
* **The app calls itself AI Multi** (#851), as Android has since #745: on Home,
  in the top bar and the menu, in Settings › About, in what it says about the
  microphone and Alarms & reminders, and when you speak to it. Where a sentence
  also names AI Multi, the website, it says "the app" instead, such as "so the
  app understood it on this phone". It signs in to AI Multi as "AI Multi for
  Android", the name AI Multi already shows for it, and the releases for the
  owner's phone are "AI Multi 1.0.N", with the file `ai-multi-1.0.N.apk`.
* **A new app ID and name: AI Multi** (#745). Release builds are now
  `io.github.samuelpinop.aimulti`, the ID the app keeps on Google Play, and
  Android names the app AI Multi, under its icon and in its settings. Debug
  builds keep `com.example.multi` until the app is on Google Play: to Android a
  new ID is another app, so this way they still update the app on a phone, and
  it keeps what's in it. Firebase's settings for push messages need the release
  ID too (CONTRIBUTING.md, "Push messages").
* **A new logo** (#844, #871, #877): five ribbon arrows woven together, for
  tasks, events, notes, goals and projects, in soft mint, seafoam and blue. It's
  the app's icon, on pale seafoam, with a one-color version for themed icons on
  Android 13 and later, and it shows in the top bar, the menu, notifications and
  the Last Note widget. It looks the same in light and dark. The old icon,
  Android's default green one, is gone.
* **Tabs at the bottom, a menu and a + instead of the medallion** (#758).
  Multi opens on Home, with four tabs at the bottom: Home, Tasks, Calendar and
  Notes. Each tab keeps its own screens and where its list was scrolled, and
  tapping the tab in front goes back to its first screen, then to the top.
  Back on a tab's first screen goes Home, and Back on Home leaves the app. The
  + between the tabs opens New task over any screen and keeps what was typed
  in it. ☰ opens the menu, with every section: the tabs, Projects, Weekly
  Goals, Trash with the number of items in it, and Settings, and the light and
  dark switch, which leaves the app bars. Multi opens again on the same tab
  and screen, and the widget, the reminders and the recording's notification
  open their screen in its own tab, where Back goes to the tab's first screen.
  * Home greets the person and shows this week's events, goals and notes,
    each opening its screen (#760 finishes it).
  * The Calendar tab opens the calendar used last, as the medallion did. Its
    first screen lists the calendars and the events list.
  * Settings has the theme, which now follows the phone until the person
    picks Light or Dark, the AI Multi page and the app's version.
  * Trash opens the deleted notes and the deleted events (#764 makes them one
    list, with the tasks).
  * The medallion, its quick actions, its images and `LegacyMultiTheme` are
    gone.
* **One activity instead of 15** (#739). `MainActivity` hosts every screen in a
  Compose Navigation graph (`androidx.navigation:navigation-compose` 2.7.7), and
  each `…Activity` is now a `…Destination` composable with typed arguments
  (`Screen`) and its own ViewModels. The screens look the same, and the widget
  and the notifications open the same ones.
  * What is typed in an event or goal form is still there after Android ends
    the app in the background.
  * The widget no longer opens a second copy of the note that is in front.
  * Deleting a note that the widget opened goes to the home screen instead of
    closing the app.
  * Switching between light and dark changes every open screen at once.
* **`DESIGN.md` describes the redesign** (#754) in the look the owner chose
  in #755: AI Multi's phone layout, its teal colors and its Geist type. It
  covers navigation, the AI bar's states, the rules, color, type, shapes,
  motion, components, where today's 13 screens go, and accessibility, with
  mockups of every screen in light and dark in `docs/design/screens/`.
* **Pull requests that change many tests wait about 14 minutes for their
  checks, not 24** (#999). CI shares the emulator tests out by how long each one
  took in its last runs, so its emulators finish at about the same time. A pull
  request that repeats many tests gets up to twelve emulators instead of six,
  and a changed test repeats on five different ones. Every test still runs as
  often as before: a new last step counts them, and fails the check when one ran
  too little.
* **A merge reaches the phone in about 4 minutes, not 11 to 27** (#973). CI
  doesn't test it a second time when exactly its code has just passed on the
  pull request, as for 61 of the last 69 merges. When it hasn't, every check
  still runs and has to pass before the merge is published. The emulator tests
  run in six parts at once instead of four, so a pull request that changes many
  of them waits less. When GitHub's machine for a job stops answering, CI gives
  up on it sooner: for Android Lint after 15 minutes, not 25.
* **Pull requests wait far less for the emulator tests** (#832). They run in
  four parts at once, each on its own emulator, and a pull request repeats only
  the tests it adds or changes, not every test of their classes, unless it
  changes something those tests share. #831 waited 57 minutes for them.
* **CI is four checks instead of one**: unit tests, Android Lint, the debug
  build and the emulator tests, each reported on its own on the pull request.
  Each run's summary lists the test results and new lint findings and links the
  debug APK, and the build fails when the exported Room schema isn't committed.
* **`master` is protected** by the "Protect master" ruleset: changes arrive
  only through pull requests whose four checks passed, and force pushes and
  deleting the branch are blocked.
* **CI no longer depends on Maven Central**, which turned away the runner that
  built #740 (`429 Too Many Requests`). It asks Google's copy of it first, and
  Gradle now also gets the Android that Robolectric runs the unit tests on,
  which every run used to download from Maven Central without a second try.
* The database no longer deletes everything when a migration is missing or an
  older build is installed over it: the app stops at start instead. Only
  databases older than version 15 still start over, as before.
* **Events read and write through a repository and ViewModels** (#728), like
  Notes. `EventsRepository` owns events and their trash, `EventReminders`
  wraps AlarmManager, and `EventsViewModel`, `EventTrashViewModel` and
  `CreateEventViewModel` hold the screens' state and logic, with JVM tests
  against fakes and Robolectric tests for Room and the alarms. Nothing changes
  on screen. The unused `CreateEventActivity` is removed.
* **AI agents stay quiet while they work** (#779): `AGENTS.md` now says to
  write nothing between steps, except to report a blocker, and to answer
  status nudges in a few words.
* **Weekly Goals read and write through a repository and ViewModels** (#729),
  like Events. `WeeklyGoalsRepository` owns the goals, their past weeks and the
  days they were done, `WeeklyGoalsPreferences` holds what the screen keeps
  outside the database, and `WeeklyGoalsViewModel` and `RecordViewModel` hold
  the screens' state and logic. The start of a new week is plain code, tested
  mid-week, on Sunday, after skipped weeks and across the new year, and it is
  saved in one transaction. Nothing changes on screen.
* **The calendars read and write through the repositories and ViewModels**
  (#730), like Events and Weekly Goals. The events calendar shares
  `EventsViewModel` with the Events list, and the goals calendar gets
  `GoalsCalendarViewModel`. Which events fall on a day and the days goals were
  done are worked out by plain functions, tested across month and year
  boundaries. Nothing changes on screen, except that both calendars now follow
  the database: a change made on another screen shows when you come back.
* **The note editor, the notes trash, the home screen and the widget read and
  write through repositories and ViewModels** (#731), like the rest of the app,
  so only `ServiceLocator` opens the database. `NoteEditorViewModel` saves the
  note one save at a time, so a new note is inserted once however fast you
  type, and each save finishes even if the screen closes meanwhile.
  `NoteTrashViewModel` owns the notes trash, and `HomeViewModel` the home
  screen's counts, its Notes button and the 30-day purge at start. Nothing
  changes on screen.
* **Every note, event and goal has a permanent ID and a last-changed time**
  (#732), ready for syncing with AI Multi. Each row gets a `uuid` that it keeps
  for good, even through the trash and back, and an `updatedAt` time that the
  repositories set on every write; each day a goal was done also keeps its
  goal's uuid. Database version 17 adds them to existing rows without changing
  anything else, and moving notes or events to the trash and back is now all or
  nothing. Nothing changes on screen.
* **Deleting marks items as deleted instead of removing them** (#733), so that
  a delete made on the phone can sync with AI Multi later. Notes, events,
  goals and past weeks get a `deletedAt` time and a `purged` flag: the trash is
  now the deleted notes and events themselves, and "Delete forever", "Empty
  trash", the 30-day purge and deleting without the trash keep a small
  tombstone with the item's uuid and its text cleared, which nothing shows.
  Database version 18 moves `trashed_notes` and `trashed_events` into the notes
  and events, with the time each was deleted, and drops them. The trash screens
  and their 30 days work as before. Because an item now keeps its ID, a
  restored event comes back with its reminder, its attached note and its place
  in the list, and a restored note opens where it was left.
* **Notes list and Note editor redesigned** to a portfolio finish; every other
  screen (except the home screen) inherits the new theme automatically.
* The **home screen keeps its original design** — layout, "sophisticated"
  shortcut buttons, dynamic wallpaper colours and the platform font are
  preserved via `LegacyMultiTheme`; it is the one screen that opts out of the
  design system.
* App bar flattened (no drop shadow / corner clip); cold-start window
  background now matches the Compose canvas so there is no colour flash.
* `MultiTheme` never uses dynamic colour, so Multi looks the same on every
  phone.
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
* **A file that comes to a note while it's open shows in it, whatever came before**
  (#907). Once another device had changed the text of an open note, files that it
  put on the note after that, or took off it, didn't show until you opened the
  note again.
* **Links work again in notes from AI Multi that you had already opened**
  (#1010). The app had put capitals in them (#1004), and the next word you wrote
  in such a note on the phone broke the link on the web too. The first time you
  open the updated app, it puts back the letters that AI Multi has. A link that
  has the capitals on AI Multi too, or that is only on the phone, keeps them
  until you put it right.
* **Links in your notes keep their small letters** (#1004), so they still open.
  The app took every period for the end of a sentence, so
  "https://docs.python.org/3/library/os.path.html" became
  "https://docs.Python.Org/3/library/os.Path.Html", which leads nowhere. Now a
  capital comes only where a sentence starts. Email addresses, file names
  ("notes.txt") and what follows a number ("3.5 km", "5 km run") stay as you
  write them too, also when you say them in a voice note.
* **The tabs and the + stay where they are while the keyboard comes and goes**
  (#1005), as in a phone's browser. On the AI page and in a project's chat, the
  box fell to the bottom of the screen as the keyboard closed, and jumped up again
  when the tabs came back a moment later. Now the keyboard slides over the tabs
  and away from them, and the box stops above them. Home's AI bar stays too.
* **What you change right before you swipe the app away reaches AI Multi too**
  (#1002). A change made within three seconds of closing the app in Recents waited
  on the phone until you opened the app again. Now it goes by itself, normally
  within a few minutes.
* **What changes on the web shows on the phone sooner** (#1006). A task deleted on
  the web leaves the phone as soon as AI Multi says that something changed: the app
  waited two more seconds each time. And the app asks AI Multi each time you open
  it. Within 15 seconds of the last sync it didn't, so a task you had just deleted
  could still be there for half a minute.
* **Chats has your chats as soon as you sign in there** (#902). After signing in
  over it, the page said "Couldn't load your chats" until you tapped Try again,
  and a chat that was open kept loading.
* **A dialog keeps its round corners while another one is open over it** (#982).
  Behind the question before a label is deleted, "Edit labels" had square corners,
  each with a dark notch in it, and was a little larger on every side. Now it's
  blurred and shaded with its round corners, as on the web.
* **While the app listens, the page is darker down to the bottom edge** (#980). On
  a phone with Android's three buttons there, the strip behind them stayed white
  while you spoke to the AI bar.
* **Back pressed twice quickly no longer leaves an empty page** (#976). When Back
  came in the same moment as another Back, or as a tap on Home, it took Home away
  too: the page stayed empty, and every tab opened with ← instead of ☰. Now each
  Back goes back one page, and from Home it leaves the app, however quickly they
  come. Back also closes the menu over every page. It did so only over Home: over
  any other page, that page closed and the menu stayed open.
* **Words and numbers are as heavy as on the web** (#905). On some pages, medium
  text was drawn in the regular weight, such as the tasks and the days on
  Calendar, and so were some times and counts. It happened when Android loaded
  the app's two fonts one right after the other in the same weight.
* **An open calendar or question stays when the phone turns dark or light** (#979).
  The calendar of a task's due date, also in the AI bar, the one beside Quick add
  on Home, and the questions before a label or a chat message is deleted closed by
  themselves at that moment. Now they stay open, with the day picked in them.
* **Home shows what is due next, and a week that ends today** (#903), as on the
  web. Focus said "All clear" as soon as nothing was overdue or due today. It now
  lists up to six open tasks: the overdue ones, then today's, the later ones and
  those without a date, and says "All clear" only when no task is open. The row
  "2 more in Tasks" is gone; All tasks opens them all. Done this week counts the
  last seven days, today included, instead of starting again each Sunday, and the
  list it opens shows the same tasks. Due today and Overdue have a bar for each of
  the last seven days too, and what each number counts shows in whole words,
  where it could end in "Done this w…".
* **The side-by-side check takes each picture once its page is there** (#962).
  When AI Multi answered late, as on a busy PC, the web's picture of a task could
  show the Tasks list, and Search, Notifications, a note and the app's chat could
  be without what they load. The check now waits for it, and goes on when the app
  takes long to open. It also finds the web's account sheet again, which AI
  Multi's new top bar opens in another way. Nothing changes in the app.
* **Every page has one color from top to bottom** (#957), as on the web. The
  app's pages got lighter toward the bottom, almost white above the tabs in the
  light theme and gray in the dark one. In the Trash, the lighter color behind
  the deleted items now ends with the last one.
* **What you delete or edit in a project's chat stays that way** (#892). A
  deleted message could come back, and an edited one could show its old text, if
  the chat was asking AI Multi what's new at that very moment, as when someone
  else's message arrived. It stayed so until the chat asked again. In the same
  way, a message that you deleted right after an edit could come back, and one
  that you sent just as a chat opened for the first time could be missing. The
  unit test of a deletion that waits for a connection no longer fails at random.
* **A subtask is always in the same task and project on the phone and on AI
  Multi** (#861). When something else changed during a sync, the two could
  disagree for good. A subtask that arrives while you move its task now moves
  with it. One whose task is deleted for good while both go up stays with that
  task on both sides. One that went up without its task, because AI Multi had
  deleted that, is a task of its own on both sides, also if you restore the
  task. And a task moved to a project that AI Multi has deleted is in no project
  on both sides, with its subtasks. `SyncConvergenceTest`'s first 800 random
  stories now all pass.
* **The test of a sign-in that AI Multi ended no longer fails at random** (#973).
  It changed the sign-in from its own thread, while the app draws on the main
  one, and Compose now and then lost one of two changes that came at once: the
  person's picture stayed where the Sign in button belongs. The test now makes
  its changes on the main thread, as the app does. Nothing changes in the app.
* **The test of typing in a note's title no longer fails at random** (#882). A
  note puts the cursor in its text just after it shows. Now and then
  `TypingFastTest` tapped the title before that, and the text took the cursor
  back. It now waits for the note first. Nothing changes in the app.
* **The voice test leaves nothing open in the app** (#827).
  `VoiceCommandHomeTest` opens the new-event sheet, and the app keeps that for
  the person, as it should. So the next time that emulator opened the calendar,
  the sheet was open. The test now keeps drafts in a file of its own.
  `NavigationTest`, which failed from its second run on for the same reason, has
  had one since #765. Nothing changes in the app.
* **Typing fast in a note no longer loses letters** (#863). When the keyboard
  didn't write a sentence's capital itself, the app changed the letter in the
  box. Android then connects the keyboard to the box again, and what is typed
  meanwhile is lost: "hello there. next one" became "Hllo there. Nt one". Now
  the box keeps each letter as typed, and the capitals are in what shows, and in
  what is saved, copied and shared. `TypingFastTest` checks both the title and
  the text.
* **All unit tests pass on Windows too** (#872). The four tests of
  `PicturesTest` use Android's own graphics, which Robolectric 4.11.1 has for
  Linux and macOS only, so `testDebugUnitTest` failed on every Windows PC while
  CI, on Linux, stayed green. Robolectric 4.13 has them for Windows as well.
  Only the unit tests use Robolectric: nothing changes in the app.
* **A unit test of signing in no longer fails at random** (#884). It closes the
  tests' stand-in for AI Multi and checks that the app then says it can't be
  reached, but now and then the stand-in still answered. Once it's closed, it now
  answers nothing. Nothing changes in the app.
* **Two tests of the files in the chats no longer fail at random** (#878). They
  looked in the chats' folders while the app was still deleting them, and one
  of them also deleted a chat before the app had seen it. They now wait for the
  app. Nothing changes in the app itself.
* **Reminders that come at the same moment all show** (#858). Two in the same
  thousandth of a second had the same number for Android, and the second one took
  the first one's place.
* **A task moved to a project that was just deleted is in no project on both
  sides** (#856). When AI Multi's answer said that the project was gone right
  after the task was moved there on the phone, the phone took the task out of
  it and AI Multi kept it in its old project, for good. `SyncConvergenceTest`
  found it once the app was also open in its random stories.
* **A sheet stays where it is when a long text in it gets short** (#868). With
  Android's "Remove animations" on, typing over or cutting a title or a
  description of 2,000 characters slid the sheet behind the keyboard. With 3,000
  it was gone, the page took no taps until Back, and what was typed was lost.
  Compose was looking for the cursor, and what was left of that scroll pulled
  the sheet down as a finger does. So did TalkBack or a mouse wheel at the top
  of any sheet that scrolls, also with animations on, and a long screenshot had
  the sheet's top in it more than once. Now only a finger moves a sheet.
  `SheetStaysInPlaceTest` checks that, and that a finger still closes it, and
  `SheetQuickSwipeTest` that a very quick swipe does too.
* **What was sent no longer comes back in the AI bar** (#845). A keyboard says
  which word it underlines a moment after the last letter. When that came after
  the answer had emptied the box and before the box showed it, the box took it
  for typing, and the text that was sent came back. Now only a change to the
  text counts. `AssistantTest` underlines a word at that moment.
* **The logo keeps its "M" with big text** (#830), in the top bar and in the
  menu. The letter grew with the phone's font size while its square stayed as
  it was, so it slid down from 130% and was cut off at 200%. Both places now
  show one `MultiMark`, whose "M" always has the same size, in the middle of its
  square. `MultiMarkTest` looks at where the letter is drawn.
* **Typing fast no longer loses letters** (#766) in the AI bar and on Home's
  quick add line. What was typed went to the ViewModel and came back a moment
  later, over the letters typed since. `TypingFastTest` types faster than the
  app draws.
* **Going back from a note closes its keyboard at once** (#765). It stayed up
  over the notes list for about a second. The app also went on as if the note
  were still being typed in, so the tabs then stepped aside for the task sheet's
  keyboard too. Now a screen gives up its focus as soon as another one comes in
  front.
* **The end of a page no longer goes blank while the keyboard closes** (#765).
  The page left room for the keyboard and for the AI bar behind it at the same
  time. `SegmentPageTest` checks how much it leaves.
* **The keyboard no longer makes CI's emulator tests pass or fail by chance**
  (#765). On about half of CI's emulators the home screen hung at the start, and
  Android's "isn't responding" message over the app kept the keyboard away, so a
  test that failed with the keyboard up passed there. Android now closes the home
  screen instead. Tests press with `tap()`, which finds a button also while the
  keyboard moves it, and `SearchTest` scrolls to what the keyboard covers.
* **`TaskSheetDictationTest` no longer misses what the phone hears** (#765). It
  changed that on the test's own thread, and about one change in two thousand
  never reached the sheet. It now does so on the main thread, as the app does.
* **TalkBack says each row once** (#836). It read what Multi tells it to say, and
  then the text on the screen that those words stand for: "Upcoming, 14 tasks,
  UPCOMING, 14". It did so for a project, the section titles on Tasks and
  Projects, the filters on Tasks, a label in "Edit labels", Trash in the menu
  and its two rows, the quick add line on Home, and the text fields of the AI
  bar and of the label and project pickers. `ReadOnceTest` checks that each is
  said once and still does what it did.
* **TalkBack finds "New project" and "+ Note" as buttons** (#800). Once there
  was a project in the list, TalkBack skipped "New project", because Material
  hides that button's text from it and the icon had no description. "+ Note",
  at the top of Notes, was read as plain text, because the way its name was set
  took its click away. Both now say their name and "button", and a double tap
  presses them. `ButtonNamesTest` checks them, with the buttons that replaced
  the others that had no name.
* **Multi no longer crashes when it closes while a keyboard is up** (#819).
  Compose's text field, as the app left, asked Android whether it still took
  typing; Android finished the word being typed in the middle of that question,
  and the field then read what it had just cleared. It took the app down in a
  test on CI's emulator. Compose is now 1.7.4, the first version that checks
  again after asking.
  The calendar library moves to 2.6.0, its version for Compose 1.7, and
  Material3 stays 1.2.1, whose thin sliders and progress bars look like AI
  Multi's. `LeavingWhileTypingTest` closes the app with the keyboard up, and
  `CalendarTest` opens both calendars, which the old calendar library crashed
  on Compose 1.7.
* **The release build works** (#810). It stopped at one of the pictures behind
  the home screen's wheel, a JPEG named `.png`. Debug builds, the only ones CI
  makes, take such a picture as it is, so nobody noticed. The picture is now
  named `.jpg` and looks the same, and `PictureFormatTest` checks that every
  picture is what its ending says.
* **A note that the home-screen widget opens a second time no longer loses what
  was typed** (#799). The editor that had the note open already kept its older
  text and saved it over the newer one. An editor now reads its note again when
  you come back to it and goes on from the newest text, or closes if the note
  was deleted meanwhile. One that you left never saves over a newer note, also
  when the keyboard still reports to it.
* **CI no longer fails at random on five emulator tests.** Two pressed Back
  before Android had handed the app the link they had just opened, and three
  looked for a note or a recording before the app had read it, which happens now
  and then on CI's slower emulator. They now wait for it, and tests open links
  with `openLink()`, which waits until the app has the link. CI also runs the
  emulator tests that a pull request adds or changes once with the app's
  background work late, so one that doesn't wait fails every time, and then five
  times, so one that fails only now and then fails on its own pull request.
* **The audio note emulator test no longer fails at random** (#796). It left
  the editor with Espresso's Back, which waits for the app's window to have the
  focus and went to the keyboard while it was opening. It now uses the editor's
  own Back handling, and `CONTRIBUTING.md` says to drive instrumented tests
  through Compose's test APIs.
* **Edits to an open note are no longer lost when Android ends Multi in the
  background** (#784). The editor came back with the copy of the note it was
  opened with and saved it over the newer edits. It now reads the note from the
  database again, with the cursor where it was, and a new note keeps being
  updated instead of saved a second time.
* Text that was hard to read, mostly in dark, now takes the theme's colors:
  event addresses, "Note attached", "No events yet" and "No goals yet", the
  days on Weekly goals and Past weeks, and the choices that aren't selected in
  the event and goal dialogs (#768).
* `TextMetricsTest.urlsEmojisAndPunctuation_notOverCounted` was asserting an
  impossible count and failed the whole `testDebugUnitTest` task; the metric and
  its expectations are now consistent.
