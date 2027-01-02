# Multi's design

Multi looks and works like [AI Multi](https://github.com/SamuelPinoP/AI-Multi-Task-Management) on a phone. It uses AI Multi's layout, its teal colors and its Geist type, so the app and the website feel like one product. The owner chose this look, "A · Twin", on 2026-12-07 in [#755](https://github.com/SamuelPinoP/Multi/issues/755), for the redesign in [#754](https://github.com/SamuelPinoP/Multi/issues/754).

This file is the spec.

- The pictures in [`docs/design/screens/`](docs/design/screens) are drawn from it.
- Every piece of the redesign is built from it.
- The theme in `ui/theme/` and the shared components in `ui/components/` use the colors, type and shapes below ([#768](https://github.com/SamuelPinoP/Multi/issues/768)). Screens keep today's layouts until their own piece of the redesign rebuilds them.

## The reference

The web's phone layout is the reference: AI Multi as a phone's browser shows it. Where the app or this file differs from it, the web is right, unless [#893](https://github.com/SamuelPinoP/Multi/issues/893) changes both or keeps them different on purpose. This is about features, words, order, colors, type and icons. Sizes and spacing can be a little different. These files in AI Multi's repository define it:

| What | File or folder |
|---|---|
| The top bar | [`src/components/top-bar.tsx`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/blob/main/src/components/top-bar.tsx), with [`account-button.tsx`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/blob/main/src/components/account-button.tsx) |
| The menu, the tabs and the + | [`src/components/app-shell.tsx`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/blob/main/src/components/app-shell.tsx) |
| Page titles, and which tab or menu item is lit | [`src/lib/app-nav.ts`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/blob/main/src/lib/app-nav.ts) |
| Colors, type, shadows and motion | [`src/app/globals.css`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/blob/main/src/app/globals.css) |
| The AI bar | [`src/components/ai/ai-dock.tsx`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/blob/main/src/components/ai/ai-dock.tsx) |
| Sheets, menus, messages and the other shared pieces | [`src/components/ui/`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/tree/main/src/components/ui) |
| Each page | Its `page.tsx` in [`src/app/`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/tree/main/src/app), with its parts in [`src/components/`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/tree/main/src/components) |

They hold the wide layout too: Tailwind classes that start with a width, such as `sm:` or `lg:`, are for wider screens. The pictures that end in `-phone-linux.png` in [`tests/visual/__screenshots__/`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/tree/main/tests/visual/__screenshots__) show the main pages on a phone, 412 px wide.

## Principles

- **One product on two screens.** Things have the same words, colors and places as on AI Multi, so Phase 2's sync maps one to one.
- **One accent.** Teal marks what you can act on and what is selected. Red, amber and green carry meaning (overdue, soon, done) and are never decoration. The medallion's element colors are not kept.
- **Nothing is lost.** The app reopens where you left it, and every box keeps what you typed (see [Rules](#rules)).
- **Everything stays on the phone** until a person signs in to AI Multi ([#740](https://github.com/SamuelPinoP/Multi/issues/740)). From then on, the notes, tasks, labels, projects and one-day events they make or change sync with their account ([#741](https://github.com/SamuelPinoP/Multi/issues/741)). What was there before goes up once, and only after they say yes ([#743](https://github.com/SamuelPinoP/Multi/issues/743)).
- **Within reach of a thumb.** The tabs, the + and the AI bar sit at the bottom. The top bar holds the menu, search and who is signed in.

## Screens

Each phone is 412 × 915 dp, drawn at twice that size, light on top and dark below. The data is made up but consistent: today is Monday, December 7, 2026.

![Home, Tasks, Calendar and Notes over the tabs, in light and dark](docs/design/screens/1-tabs.png)

![The task editor, Calendar's Month and Goals views, the event editor and the note editor while typing, in light and dark](docs/design/screens/2-editors.png)

![The menu over Home, Weekly Goals, Trash and Settings, in light and dark](docs/design/screens/3-menu.png)

![The AI bar while listening, while typing, after Send, with its text kept, minimized to the ✦ button, and the Phase 2 AI page, in light and dark](docs/design/screens/4-ai-bar.png)

## Navigation

| Part | What it is |
|---|---|
| **Top bar** | 56 dp, on the page's color. On the left, ☰ opens the menu; next to it is AI Multi's mark, the logo followed by "AI Multi", which opens Home. On the right, after the page's own actions, are search and who is signed in to AI Multi ([#895](https://github.com/SamuelPinoP/Multi/issues/895)): their picture, or a Sign in button. Either opens the account sheet ([#900](https://github.com/SamuelPinoP/Multi/issues/900)) over the page in front. A page opened from another one, such as a note or past weeks, shows ← and its own actions instead. |
| **Search** | The top bar's search button opens it over the page in front ([#765](https://github.com/SamuelPinoP/Multi/issues/765)), in the same tab, with the keyboard up. Its field is in the top bar, after ←. Back from something it opened returns to the same words and results, where they were scrolled, and a new search starts empty. |
| **Tabs** | Home, Tasks, +, Calendar and Projects, at the bottom of every screen, as on the web ([#897](https://github.com/SamuelPinoP/Multi/issues/897)). Each tab keeps its own back stack and scroll position, and tapping the current tab goes back to its top. Back on a tab's first screen goes to Home, and Back on Home leaves the app ([#758](https://github.com/SamuelPinoP/Multi/issues/758)). |
| **The +** | Sits in the middle of the tabs and opens New task ([#734](https://github.com/SamuelPinoP/Multi/issues/734)) from any screen, as on AI Multi. |
| **The menu** | ☰ slides it in from the left over the page, which is [blurred and shaded](#components). It has the web's parts in the web's order ([#901](https://github.com/SamuelPinoP/Multi/issues/901)): AI Multi's mark and ×; New task and the AI page's ✦; Home, Chats and Tasks; under Work, Calendar and Notes; under Projects, the eight active ones that changed last; and under Tools, Goals. The web's other pages come in as the app gets them. At the bottom are who is signed in, whose tap opens the account sheet ([#900](https://github.com/SamuelPinoP/Multi/issues/900)), and Trash, while it holds something. The top and the bottom stay in place while the rest scrolls. On a page that only the menu has, such as Notes, no tab is lit. |
| **The AI bar** | One line above the tabs on every screen except the AI page ([#759](https://github.com/SamuelPinoP/Multi/issues/759)), the recording page ([#905](https://github.com/SamuelPinoP/Multi/issues/905)) and a note ([#906](https://github.com/SamuelPinoP/Multi/issues/906)). The last two have no tabs either: their own buttons are there. Its round button is the microphone while the bar is empty, and the arrow that sends once there's text ([#899](https://github.com/SamuelPinoP/Multi/issues/899)). Its states are below. |
| **Sheets and pages** | Tasks, events and goals open in a sheet over the page they came from. A note opens as its own page, because notes are long. |
| **The AI page** | The chat with AI Multi's assistant ([#766](https://github.com/SamuelPinoP/Multi/issues/766)), the same one that the AI bar shows. It opens from the menu, and from "Open on the AI page" in the bar's ⋯ menu. The page has its own box above the tabs, with the same round button, so the AI bar hides there. Its header holds the chat history, the chat's title, New chat and ⋯ (Rename, Delete chat), as on AI Multi. The keyboard stays away until the person taps the box. For someone who isn't signed in, the page says so [as every page that needs an account does](#components). |
| **Chats, and a project's chat** | The chats of the person's projects on AI Multi ([#858](https://github.com/SamuelPinoP/Multi/issues/858)), from the menu. A chat opens from there, from the project's row on Projects and from a notification, with the project's name in its top bar. It has a box of its own above the tabs, so the AI bar hides there, and the keyboard stays away until the person taps the box. A message's files ([#859](https://github.com/SamuelPinoP/Multi/issues/859)) are under its text, over its time: photos and videos as square pictures, two beside each other or a big single one, and any other file on a line with its name, kind and size. The box has a paperclip at its start, and what is picked with it waits over the box, on one line that scrolls sideways, each with a ×. |

### The AI bar's states

On its own, the phone adds tasks, and the bar's placeholder says so: "Add a task…". Connected to AI Multi, the bar writes to its assistant, and the placeholder is AI Multi's: "Create a task, ask, or create an event". The last three rows are for that.

| State | What it looks like | How you get there |
|---|---|---|
| **Resting** | A 56 dp pill, 8 dp above the tabs. It shows the spark, then the placeholder or the text kept from before, then the round button: the microphone while there's no text, and the teal arrow once there is. | The default on every screen. |
| **Open, typing** | The bar opens as a sheet over the page, up to the status bar, with the keyboard below it. The header shows "Add a task", ⋯ (Minimize to a button, Hide from pages) and ⌄ (close). Before anything is typed, it says what the bar does. | Tap the bar or the ✦ button. |
| **Listening** | The page dims a little, and a panel covers the bar, or the box of the open bar or of the AI page ([#899](https://github.com/SamuelPinoP/Multi/issues/899)). It shows the words as they are said, how loud the person speaks, Cancel, Voice note and a round stop button. Stop, or a pause, puts the words in the box, with the arrow beside them; nothing is sent or saved without a tap. Voice note opens the recording page and goes on with them there ([#905](https://github.com/SamuelPinoP/Multi/issues/905)). Cancel and Back drop them, and a tap beside the panel does nothing. When nothing was heard, a message says why. | Tap the microphone, while there's no text. The first time, the app says why before Android asks for it. |
| **Sent** | Send shows the text in a bubble and, on a card, what it makes, with Edit and Save task: a task with the text as its title, or, when the sentence says so, an event or a note, understood on the phone ([#738](https://github.com/SamuelPinoP/Multi/issues/738)) with its date. A task's date and priority, and an event's date, can be set on the card. Nothing is saved until Save; Edit opens it in its editor filled in (New task, the event sheet or a new note), and the bar is empty again. | Send, with text in the box. Empty text can't be sent. |
| **Minimized** | A 56 dp ✦ button at the bottom right, above the tabs. | ⋯ › Minimize to a button, or Settings › AI bar › Button. |
| **Hidden** | Gone from every page, with the web's small message: "Moved to AI page", where a tap on "AI page" opens it, and Undo. The + still adds tasks. | ⋯ › Hide from pages, or Settings › AI bar › Hidden. Settings brings it back. |
| **Chatting** | The open sheet holds the chat, the same one as the AI page, with its title in the header, New chat and "Open on the AI page" in ⋯. The answer shows as it arrives: first what the assistant looks at ("Checking your open tasks…"), then its words. Under the box, "Nothing changes until you confirm" and how many messages are left today. An empty chat has two questions to start from, which only fill the box. | Send, on a phone connected to AI Multi. Nothing else sends anything. |
| **To confirm** | The changes the assistant proposes, on a card in the chat. Each has a box to leave it out; what goes in it, such as a task in a new project, goes with it. Apply says how many ("Apply 4 of 6"). Then the card says what became of them: "Applied 4 of 6 changes", with what was left out. | Ask for something to be created or changed. |
| **Not answered** | Why, in the chat: no connection, no messages left today, or AI Multi's own words. The text is back in the box, and so it is when AI Multi's planner answered because the AI couldn't. | Send, when it doesn't work. "Add it on this phone instead", over the box whenever it has text, makes the task, event or note on the phone, as without AI Multi. |

## Rules

1. **The app reopens where you left it** ([#756](https://github.com/SamuelPinoP/Multi/issues/756)): the same tab, screen and scroll position, with any sheet or the AI bar still open.
2. **Every box keeps its text until it's saved or discarded** ([#757](https://github.com/SamuelPinoP/Multi/issues/757)), even if the app closes or the phone restarts.
   - Closing a sheet with ×, Back or a swipe down keeps its draft, and opening it again brings the draft back.
   - Only Discard throws a draft away, and a message offers Undo.
   - The AI bar's text clears only once what it makes is saved, Edit has handed it to its editor, or AI Multi's assistant has answered it.
3. **The AI bar never covers a field being typed in, or a list's last row.**
   - Every page that has it ends 72 dp above the tabs, or 76 dp with the ✦ button, so its last row, its fields and its buttons stay above the bar.
   - While the keyboard is up for any other field, the tabs and the AI bar step aside. It comes up over them and uncovers them as it goes, so they never move, and a page's own box stops above them ([#1005](https://github.com/SamuelPinoP/Multi/issues/1005)).
   - Sheets and the menu cover the bar, and it comes back when they close.
4. **Events have a day, and can have a start time.**
   - An event has a date or a weekly repeat ("Every Monday", "Every other Thursday"), an address, a linked note and a reminder (`Event.kt`).
   - It can also have a start time, but no end time, as the owner decided on 2026-12-07 ([#769](https://github.com/SamuelPinoP/Multi/issues/769)).
   - The agenda lists a day's events with no start time first, marked "All day". The rest follow in order of start time, which shows on the left in the phone's 12- or 24-hour format.
   - The reminder keeps its own time and shows with a bell.
   - Home shows the next event today, with the time until it starts, and the one after it. An event shows there as happening now only once events have an end time ([#929](https://github.com/SamuelPinoP/Multi/issues/929)).
5. **Color is never the only cue.**
   - An overdue task is red and also says when it was due.
   - On the calendar, a task's dot is a ring and an event's dot is filled.
   - The selected tab is teal and bold, and TalkBack says "selected".
6. **One primary button per screen or sheet.** In a sheet it sits at the bottom right.

## Color

These are AI Multi's tokens from [`globals.css`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/blob/main/src/app/globals.css), unchanged; `danger-ink` joins them there with the web's own microphone (SamuelPinoP/AI-Multi-Task-Management#781). The three `alert` colors are the reds of the message box on its log-in and sign-up pages, which come from Tailwind; the dark box is as it looks there, over `surface`. `switch-off` is the gray that the web's switch takes from its `zinc` colors. The logo has [its own](#logo). In code they are named colors in `Color.kt`, read as `MultiTheme.colors.accent`; a name loses its dash, so `accent-soft` is `accentSoft`.

| Token | Light | Dark | Used for |
|---|---|---|---|
| `canvas` | `#f6f8f7` | `#0a0f0e` | The page behind everything, from top to bottom |
| `surface` | `#ffffff` | `#182221` | Cards, lists, the tab bar and the menu's selected row |
| `raised` | `#ffffff` | `#202b2a` | Sheets, dialogs, menus, the AI bar and the ✦ button |
| `sunken` | `#edf1f0` | `#111918` | The menu, segmented tracks, empty day chips and your chat bubbles |
| `hover` | `#e4ebe9` | `#243130` | Pressed rows and buttons, and a button whose menu is open |
| `ink` | `#101a19` | `#e3ebe9` | Text and icons |
| `muted` | `#5d6b67` | `#8fa09b` | Secondary text and icons, placeholders, unselected tabs and check rings |
| `line` | `#dee5e2` | `#2a3634` | Hairlines and card borders, never the only edge of a control |
| `accent` | `#0a6f68` | `#3fc2b4` | Links, the selected tab and view, primary buttons, the + and switches that are on |
| `accent-ink` | `#ffffff` | `#06201d` | Text and icons on `accent` |
| `accent-soft` | `#dcefeb` | `#143532` | The AI's tile in the menu, the linked-event chip, Sign in in the top bar and the menu, the AI bar's microphone, Voice note in a note, Write the words under a recording and your messages in a project's chat |
| `ai-from` → `ai-to` | `#26a198` → `#027e76` | `#5fd3c6` → `#3fc2b4` | The send button's gradient, once there's text |
| `ai-spark` | `#3fc2b4` | `#5fd3c6` | The spark's small star (the big one is `accent`) |
| `danger`, `danger-soft` | `#b3361f`, `#f7e0d9` | `#f08b75`, `#3b1f19` | Overdue, High, a missed day, Empty trash, the button that stops listening |
| `danger-ink` | `#ffffff` | `#2b0f09` | Icons on `danger`, and in light the words of a button that deletes |
| `alert`, `alert-soft`, `alert-line` | `#c10007`, `#fef2f2`, `#ffc9c9` | `#ffa2a2`, `#2a1817`, `#82181a` | Why signing in didn't work: the text, the box and its border |
| `warning`, `warning-soft` | `#9c5300`, `#f8e7cf` | `#f0ab5b`, `#3a2a15` | Due soon, Medium, items about to leave the trash |
| `success`, `success-soft` | `#26733f`, `#d9eddf` | `#74cf90`, `#163020` | Due today, Saved, a day or goal done |
| `success-ink` | `#ffffff` | `#0b2414` | Text on `success` |
| `switch-off` | `#c7d1ce` | `#4e5c58` | The track of a switch that's off |
| Scrim | `#0e1413` at 45% | `#000000` at 60% | Over the page behind a sheet, a dialog or the menu |

Material 3 components take their roles from these tokens:

- `primary` is `accent`, and `onPrimary` is `accent-ink`.
- `primaryContainer` is `accent-soft`, and `onPrimaryContainer` is `accent`.
- `background` is `canvas`.
- `surface` and `surfaceContainer` are `surface`, and `surfaceContainerHigh` is `raised`.
- `onSurface` is `ink`, and `onSurfaceVariant` is `muted`.
- `outline` is `muted`, and `outlineVariant` is `line`.
- `error` is `danger`, and `errorContainer` is `danger-soft`.

The roles not listed follow the same idea, and `Theme.kt` says how. Multi has one accent, so `secondary` and `tertiary` repeat `primary`.

Dynamic color, which takes colors from the wallpaper, stays off, so Multi looks the same on every phone. The theme follows the phone's light or dark setting unless the person picks one on the account sheet or in Settings.

### Label colors

Labels and projects take their color from AI Multi's palette of eight (`LABEL_COLORS` in its [`src/lib/labels.ts`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/blob/main/src/lib/labels.ts)). Multi stores the value AI Multi stores, so colors match once they sync. Light mode shows that value; dark mode shows a lighter tone of the same hue, from `labelTones` in `Color.kt`. A color is a dot or an icon beside the name, never the only way to tell labels apart, so each tone needs 3:1 on `surface` and `raised`, where chips, rows and pickers show it. The ratios are each tone's lowest of the two. `DesignTokensTest` checks this table too.

| Color | Stored as | Light | Dark | Light ratio | Dark ratio |
|---|---|---|---|---|---|
| Teal | `#0f9488` | `#0f9488` | `#2dd4bf` | 3.74:1 | 7.83:1 |
| Blue | `#2563eb` | `#2563eb` | `#60a5fa` | 5.17:1 | 5.73:1 |
| Violet | `#7c3aed` | `#7c3aed` | `#a78bfa` | 5.70:1 | 5.36:1 |
| Pink | `#db2777` | `#db2777` | `#f472b6` | 4.60:1 | 5.50:1 |
| Red | `#e11d48` | `#e11d48` | `#fb7185` | 4.70:1 | 5.42:1 |
| Amber | `#d97706` | `#d97706` | `#fbbf24` | 3.19:1 | 8.73:1 |
| Green | `#65a30d` | `#65a30d` | `#a3e635` | 3.09:1 | 9.67:1 |
| Slate | `#64748b` | `#64748b` | `#94a3b8` | 4.76:1 | 5.69:1 |

### Picture colors

Someone's picture is their initial in white on one of eight colors, the same in light and dark: AI Multi's `AVATAR_COLORS` in its [`src/lib/project-color.ts`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/blob/main/src/lib/project-color.ts). The ID of their account there picks the color by its place in this list, so it's the same one on the web ([#895](https://github.com/SamuelPinoP/Multi/issues/895)). White needs 4.5:1 on each. In code they are `PictureColors` in `Color.kt`, and `DesignTokensTest` checks this table too.

| Picture color | White on it |
|---|---|
| `#0a6f68` | 6.02:1 |
| `#9c5300` | 5.75:1 |
| `#b3361f` | 6.06:1 |
| `#475569` | 7.58:1 |
| `#1d4ed8` | 6.70:1 |
| `#6d28d9` | 7.10:1 |
| `#be185d` | 6.04:1 |
| `#15803d` | 5.02:1 |

## Logo

The logo is five ribbon arrows woven together: tasks, events, notes, goals and projects, each holding the next and each going its own way ([#844](https://github.com/SamuelPinoP/Multi/issues/844), [#871](https://github.com/SamuelPinoP/Multi/issues/871), [#877](https://github.com/SamuelPinoP/Multi/issues/877)). Its colors are soft, so it's easy on the eyes.

| Color | Value | Used for |
|---|---|---|
| `logo_from` | `#7accb6` | The arrows at the top left, where the light comes from |
| `logo` | `#3d9d90` | The arrows in the middle, and a notification's accent |
| `logo_to` | `#33839b` | The arrows at the bottom right |
| `logo_ground_from` | `#f2fbf8` | The app icon's ground, at the top left |
| `logo_ground_to` | `#cbe6de` | The app icon's ground, at the bottom right |

- **Colors:** the same in the light theme as in the dark one, and one color runs over all five arrows. Where an arrow goes under the one before it, it has a soft shadow, and where it lies on top of the next, a soft light. Its head is folded down the middle: the half that faces the top left is lighter, and the other half darker. In the app nothing is behind it: `logo` has at least 3:1 on `canvas` and `raised`, 3.07:1 and 3.27:1 in light, 5.91:1 and 4.46:1 in dark. Nothing recolors it, except where Android draws an app's icon in one color: themed icons and a notification's small icon.
- **One drawing:** one arrow, which points straight up on a 100 × 100 grid, turned five times round the middle. Its ribbon is 10 wide. [`values/logo.xml`](app/src/main/res/values/logo.xml) holds its shape, its colors and how it's built, and the gradients of its shadow and its light are the `logo_…` files in `res/color`. Each arrow is cut 0.8 before the place where it goes under. In one color that cut is 2.2, so it still shows at 24 dp. The picture in color (`logo`), the one in one color (`ic_logo`), the app icon and [`docs/design/logo.svg`](docs/design/logo.svg) all draw that same arrow, and `LogoTest` checks that they still do.
- **App icon:** the logo in color on pale seafoam. On the icon's 108 dp layer it reaches 25.4 dp from the middle, inside the 33 dp that no icon shape cuts. `ic_logo` makes the themed icon, and a notification shows it as its small icon, with `logo` as its accent.

## Type

Everything is set in Geist. Geist Mono is for numbers that line up: counts, start and reminder times, and stats. Both are variable fonts under the SIL Open Font License, bundled with the app as on AI Multi: the Latin files AI Multi serves, in `res/font`, with the license in `assets/licenses/`. Sizes are in sp, so they grow with the phone's font size.

In code each style below is a named style, such as `MultiTheme.typography.pageTitle`, and Material 3's type roles are set from them (`Type.kt`).

| Style | Size / line height | Weight | Used for |
|---|---|---|---|
| Page title | 28 / 34 | 650, −0.02 em | Tasks, Calendar, Notes and the rest (AI Multi's `title`) |
| Item title | 22 / 30 | 650, −0.015 em | A task or event in its sheet. A note's title is 25 / 32, −0.02 em. |
| Day | 20 / 26 | 650, −0.015 em | The day at the top of Home |
| Card title | 15 / 22 | 600 | Card headers and event titles (AI Multi's `card`) |
| Body | 15 / 22 | 400 | Rows and paragraphs. A task's title in a list is 15.5 / 21, and a note's text is 16.5 / 26, with bigger sizes in its ⋯. |
| Secondary | 13 / 18 | 400 | Due dates, places, reminders and other details |
| Small | 12.5 / 17 | 400 to 550 | Chips and notes under a sheet (AI Multi's `xs`) |
| Label | 11 / 16 | 650, +0.07 em, capitals | Section labels such as OVERDUE and MINDSET (AI Multi's `2xs`) |
| Tab label | 11 / 16 | 400, and 700 when selected | The tabs, and what each of Home's numbers counts (AI Multi's `2xs`) |
| Numbers | 12.5 / 18 to 26 / 32 | 500 to 600 | Geist Mono, for start and reminder times, counts and stats |

## Shape, spacing and size

- **Corners:**
  - 8 dp for chips, priority badges, the menu's rows and buttons, and the buttons of dialogs.
  - 10 dp for segmented controls, and 8 dp for their segments.
  - 12 dp for other buttons, the +, fields, property chips, ⋯ menus and the card of an [empty page](#what-every-page-shares).
  - 16 dp for cards, dialogs and the AI box.
  - 24 dp for the top corners of sheets. The menu's are square, as it ends where the screen does.
  - Full (round) for the AI bar, the ✦ and send buttons, switches and day circles.
- **Spacing** uses the steps in `Spacing.kt`: 4, 8, 12, 16, 24, 32 and 48 dp. Pages have 16 dp margins, cards are 12 to 14 dp apart, and the content inside a card is inset 14 to 16 dp.
- **Heights:**
  - Top bar: 56 dp.
  - Tab bar: 61 dp, over the gesture area.
  - AI bar: 56 dp, 12 dp from the sides and 8 dp above the tabs.
  - List rows: at least 56 dp. The menu's are the web's 32 dp.
  - Buttons: 40 dp; small ones are 36 dp, inside a 48 dp touch target. In dialogs they're the web's: 36 dp, or 38 with a border.
- **Elevation:** borders, not shadows, set cards apart: a `line` hairline and at most a 1 dp shadow. Things that float (the AI bar, the ✦ button and sheets) are `raised` with a soft shadow. In dark, where shadows hardly show, `raised` is lighter than the page. Dialogs and ⋯ menus have the web's `shadow-raised` and a `line` border; in dark there's also a white line at 6% along their top. The menu is `sunken`, with a `line` hairline and the web's `shadow-raised` on its right (`Shadows.kt`).

## Motion

Motion uses the tokens in `Motion.kt`.

- **From tab to tab, or to a page in the menu:** nothing moves or fades. The page before stays until the new one has its list, for a second at most. Then the new one takes its place from one frame to the next. Where only one of them has the AI bar or the tabs, those come or go in the same frame ([#959](https://github.com/SamuelPinoP/Multi/issues/959)). Inside a section, a screen slides in over the one before.
- **120 ms** (`DurationFast`): presses, checking a task off, switches, and ⋯ menus, which come in as dialogs do.
- **150 ms** (`DurationScrim`): what is behind a sheet or a dialog getting its blur and its shade, with the web's `ease-out`, and losing them again. Behind the menu, they follow the menu.
- **160 ms** (`DurationDialog`): a dialog fades in and grows from 97%, with the web's `ease-out`. It goes at once, as there.
- **240 ms** (`DurationMedium`): sheets, the menu, and the AI bar opening into its sheet. These use `EasingEmphasized` on the way in and leave a little faster.
- **400 ms** (`DurationMessage`): a message fades in from 24 dp lower, with the web's `ease`, and those before it step back behind it. It leaves the way it came in 200 ms (`DurationMessageOut`), or to the side that a finger sends it.
- **2 seconds:** what stands for something that's [still loading](#what-every-page-shares) fades to half and back, as the web's `animate-pulse`.
- **Checking a task off:** the ring fills, then the row folds into Done, with Undo in a message.
- **Sheets** (`MultiSheet`) move only with a finger, which pulls them closed by the handle or by content that is at its top. Whatever else scrolls what's in them, such as TalkBack, a mouse wheel or the cursor coming into view, leaves them where they are ([#868](https://github.com/SamuelPinoP/Multi/issues/868)).
- **Remove animations:** with Android's "Remove animations" on, everything changes at once.

## Components

| Component | Spec |
|---|---|
| **Top bar** | 56 dp on `canvas`, with no shadow. 4 dp from each side and 2 dp between its parts. Its icon buttons are 48 dp, with 21 to 22 dp icons in `ink`: ☰ and search are the web's own, from Lucide. Where a narrow screen or big text leaves too little room, "AI Multi" and "Sign in" get smaller together, so both stay whole on one line. |
| **AI Multi's mark** (`MultiMark`) | In the top bar and the sign-in offer: the logo in color, 28 dp, with nothing behind it, then, after 9 dp, "AI Multi" at 17 sp and 650. In the menu, as on the web, 32 dp, 10 dp, and 14 sp and 600. It looks the same in light and dark. The logo is a picture, so with big text only the word grows ([#830](https://github.com/SamuelPinoP/Multi/issues/830), [#871](https://github.com/SamuelPinoP/Multi/issues/871)). |
| **A person's picture** (`AccountPicture`) | A 32 dp circle in their [picture color](#picture-colors) with the first letter or digit of their name in white, 14 dp and 650, or their email address's while AI Multi hasn't said their name. With neither, a person's outline. It keeps its size with big text. In the top bar it's in a 48 dp button. In the menu its letter is 12.5 dp and 700, and on the account sheet it's 48 dp with a 20 dp letter. Someone who isn't signed in has a `muted` person's outline on `sunken` instead, with a `line` border (`NobodysPicture`). |
| **Account sheet** (`AccountSheet`) | Who is signed in, how sync is going and how the app looks ([#900](https://github.com/SamuelPinoP/Multi/issues/900)), over any page, at the sizes of AI Multi's own. Its header stays in place while the rest scrolls: the picture, the name at 17 sp and 650, the email address in `muted`, and ×. Its rows are at least 52 dp, with a 20 dp icon in `muted`, 14 dp, and 15 sp text. The first says how sync is going, with a second line in `muted`: a check in `success` with "Up to date"; "Syncing…"; a cloud with "Offline: 3 changes waiting"; or, in `danger`, "2 changes weren't accepted" and "Couldn't sync". Where there's more to say than fits, it has an arrow and opens the AI Multi page. Then Theme, with System, Light and Dark side by side on `sunken`, the picked one on `surface` with a `line` hairline; under the name where they don't fit beside it. Under it, Settings opens the page with the rest: the AI bar, the calendar and the AI Multi page ([#901](https://github.com/SamuelPinoP/Multi/issues/901)). Then Log out, and at the end Privacy and Terms, small and in `muted`. `line` hairlines divide the groups. Not signed in: "You're not signed in", "Your work is only on this phone", what signing in gives, and the sign-in buttons, then Theme, Settings, Privacy and Terms. Ended from AI Multi, the same with "AI Multi signed this phone out" and why. Signing in closes the sheet, and the person is back on the page it was over ([#902](https://github.com/SamuelPinoP/Multi/issues/902)). Log out says "Logging out…" until it's done, and then the app opens on the sign-in offer, as a new one. If something would be lost, it asks first. |
| **Before logging out loses something** (`LogOutDialog`) | A dialog over the page and the account sheet ([#909](https://github.com/SamuelPinoP/Multi/issues/909)), only when AI Multi doesn't have everything. Its title counts it: "3 changes aren't on AI Multi yet", or "Some of your work is only on this phone" when that is all. Under it, that logging out takes the AI Multi work off the phone and what is only here is lost for good, then what else only this phone has: reminders to come, and files by name, a voice note's recording among them, three at most. Stay logged in is the primary button, and Log out and lose them, under it, is in `danger` on `danger-soft`. Back and a tap beside it stay logged in. |
| **Menu** (`AppMenu`) | The web's, at its sizes ([#901](https://github.com/SamuelPinoP/Multi/issues/901)): 288 dp wide, or 85% of a narrower phone, with 10 dp at the sides. New task is a 36 dp `accent` button beside a 50 dp `accent-soft` tile with the spark. A page is a 32 dp row, 2 dp from the next: a 16 dp icon in `muted`, its name at 14 sp, and how much is there at its end, in Geist Mono at 11 sp and `muted`, or on an unread badge for Chats. The page in front is on `surface` with a `line` hairline around it, its icon in `accent` and its name at 600. Work, Projects and Tools are section labels at 600; Projects opens its page, and the + beside it starts a new one. A project has a square in its color, a 6 dp `accent` dot while its chat has new messages, its open tasks, and an arrow that shows its pages under it, along a `line`: Chat, for now. The phone remembers which ones are open. More than eight end with "All 12 projects", and none with "No projects yet. Create one", both in the small style and `muted`. |
| **The menu's last row** | Under a `line` hairline ([#900](https://github.com/SamuelPinoP/Multi/issues/900)): the picture, the name at 14 sp and 600 on one line, and "Settings and theme" in `muted`; or "Not signed in", "Only on this phone" and a round Sign in, `accent` on `accent-soft`, as in the top bar. All of it is one button, at least 48 dp tall. With big text on a narrow phone, Sign in goes under the words. After it is Trash, a 16 dp icon on 32 dp, while the trash holds something. A build that doesn't connect to AI Multi has Settings there instead of who is signed in. |
| **Sign in, in the top bar** | Where the picture goes, for someone who isn't signed in: a round `accent-soft` button, 36 dp tall inside a 48 dp touch target and 14 dp of padding on each side, 8 dp before the bar's edge, with "Sign in" in `accent` at 14 sp and 600. |
| **Only on this phone** (`OnlyOnThisPhone`) | What someone who isn't signed in reads on Home and on every page that needs an account, always in the same words ([#902](https://github.com/SamuelPinoP/Multi/issues/902)). A card with a 20 dp phone in `accent`; 12 dp after it "Your work is only on this phone" at 15 / 21 and 600, and "Sign in to see the same tasks, notes and events here and on the web." at 13.5 / 19 in `muted`; and Sign in, an `accent` button 36 dp tall in its 48 dp target, which opens the account sheet. Home has it under the day, with Not now beside Sign in, as text in `muted`: that puts the card away for good on this phone. Chats and the AI page have it in the middle, at most 480 dp wide and without Not now, under a 44 dp icon and a line in `muted` on what the page has (`NeedsAccount`), and so does any new page that needs an account. Once AI Multi has ended the sign-in it has the work too, so those pages say "AI Multi signed this phone out" and "Sign in again to keep syncing.", and Home has no card. |
| **Search field** (`SearchField`) | In Search's top bar, from ← to the right edge: 48 dp tall with 12 dp corners, on `surface` with a `line` border. A 20 dp search icon in `muted`, then the words in the row title style, or "Search tasks, events, notes, goals" in `muted` while there are none. With words, a `muted` × empties it. |
| **Search results** (`SearchScreen`) | How many there are, such as "12 results", in `muted`. Then a card for each kind found, always in this order: Tasks, Events, Notes, Goals. Over each card, the kind in the label style and how many it has. A card lists five, the ones with the words in their title first, and ends with "Show all 23 notes" in `accent`. While nothing is typed, a line in `muted` says what it finds, and when nothing is found, another says so: "No results for “…”." |
| **Search result** | A row of at least 56 dp: its kind's 20 dp icon in `muted` (for a task, a box that is checked once it's done), the title on up to two lines, then its details in `muted`: a task's due date and project as on Tasks, an event's day and place, when a note was edited, or a goal's days done. When the words aren't in what shows, up to two lines of the text that has them follow. The words are bold in `accent` wherever they show. |
| **Tab bar** (`TabBar`) | The web's, at the web's sizes ([#897](https://github.com/SamuelPinoP/Multi/issues/897)): `surface`, with a `line` hairline on top and 6 dp at the sides. Five equal slots, each a 20 dp icon 2 dp over an 11 sp label. The icons are the web's own, from Lucide: `house`, `square-check-big`, `calendar-days` and `folder-kanban`. The selected tab is `accent` with a bold label, and the others are `muted`. A tap lights its tab at once and shows nothing else on it ([#959](https://github.com/SamuelPinoP/Multi/issues/959)). In the middle, the + is a 44 dp `accent` square with a 20 dp `plus` and the web's small shadow. |
| **The +** | A 48 dp `accent` square with 12 dp corners and a 24 dp `accent-ink` plus. |
| **AI bar** | A `raised` pill with a `line` border and full corners. It holds a 22 dp spark, 15 sp text and a 44 dp round button inside a 48 dp target: while the bar is empty, a 21 dp microphone in `accent` on `accent-soft` ([#899](https://github.com/SamuelPinoP/Multi/issues/899)), and once there's text, a 20 dp `accent-ink` arrow on the AI gradient. A phone that can't turn speech into text has the arrow in `muted` on `sunken` in place of the microphone. The rest of the bar is one button that opens the sheet. |
| **✦ button** | A 56 dp `raised` circle with a 26 dp spark. |
| **Chat** (`ChatThread`) | A question is a `sunken` bubble on the right, up to 80% as wide as the chat, with 18 dp corners and a 6 dp one at the bottom right. Its answer is plain text after a 22 dp spark: what the assistant looked at in `muted`, then its words in the body style, with their paragraphs, lists and bold, and "Used to answer" with the names of the items it used. A notice, such as why the planner answered, is a `surface` box with a `line` border and 12 dp corners; what went wrong is `danger` text. While it arrives, the end of the answer stays in view until the person scrolls. |
| **Proposal card** (`ProposalCard`) | A card: "Choose what to apply" with how many are selected, or "To confirm" for one. Each change is a row of at least 48 dp with an 18 dp box to check, unless it's the only one, a 28 dp square with its kind's icon, then what it does in `muted`, its name in `ink` and its details. What goes inside another is 20 dp further in. The square is `sunken` for something new, `warning-soft` for a change to what exists, `success-soft` for a task to mark as done and `danger-soft` for one to move to the Trash. A text longer than three lines ends with "Show all". At the bottom right, Cancel and Apply. |
| **Behind a sheet, a dialog or the menu** (`PageBehind.kt`) | As on the web ([#972](https://github.com/SamuelPinoP/Multi/issues/972)): the whole page, also under Android's bars, is blurred by 2 dp and then shaded with the scrim. The 2 dp are the blur's standard deviation, as in CSS's `blur(2px)`; Android's radius is about 1.7 times as much. A dialog over a sheet does the same to the sheet, and to the page once more. Android can blur from version 12 on; before it, or while the person has "Reduce blur effects" on, there's only the scrim. |
| **Sheet** (`MultiSheet`) | `raised`, down to the bottom edge of the screen, behind the gesture bar, with 24 dp top corners, a 40 × 4 dp handle and a 52 dp header (the title, then actions). An editor sheet holds the item's title and description, property chips and detail rows, and a task's files and subtasks, then a footer with "Closing keeps your draft.", Discard and the primary button. The AI sheet reaches up to the status bar. |
| **Card** (`MultiCard`) | `surface` with a `line` border and 16 dp corners. An optional header row has a title and a link on the right. |
| **List row** | At least 56 dp. It has a 22 dp check ring (`muted`, or `danger` when overdue), the title and a second line in which the due date takes its meaning's color, with an optional priority badge on the right. After the date come, in `muted`, how many of its subtasks are done after a 15 dp checklist icon ("2/5"), its project, and who it's assigned to after a 15 dp person icon. A subtask that shows by itself says "Subtask of" and its task's title in `muted` under its own. Dividers start where the text does. |
| **Subtasks** (`SubtasksSection`) | In a task's sheet, under a `line` hairline: "Subtasks" and how many are done ("2/5") as a section label, a list row for each, whose ring checks it off at once and whose tap opens it, then "Add a subtask" after a 20 dp `accent` plus. While there's text in it, Add shows on the right in `accent`; Done on the keyboard adds it too, and the field stays ready for the next one. A subtask's sheet is titled "Edit subtask", has "Subtask of Plan the ski trip" in `accent` over its title, which opens that task, and has no Project chip and no subtasks. |
| **Attachments** (`AttachmentsSection`, `FilesRow`) | The photos, videos and other files on a task or a note ([#865](https://github.com/SamuelPinoP/Multi/issues/865)), on one line that scrolls sideways under the page's margins. In a task's sheet they're over the subtasks, under a `line` hairline: "Attachments" and how many there are as a section label, and "Add files" after a paperclip on the right. A photo or a video is a 112 dp square filled with its picture, a video with a play mark on it. Any other file is a card as tall and 200 dp wide: its kind's 24 dp icon in `muted`, its name on up to two lines, then what it is and how big, "PDF document · 1.2 MB". Both have a `line` border and 12 dp corners, and a ⋯ on a 28 dp `raised` circle in the corner: Remove from this phone, and Delete in `danger`, which asks first. A photo that isn't on the phone shows its small preview, and a 40 dp `raised` circle over it says why: a cloud that a tap gets it from, an hourglass while no device that has it is on, a crossed-out cloud when none has it any more, or a ring with how far it has come. A card says it in words. A file on its way to other devices has an `accent` line along its bottom with how much has gone, and one that AI Multi refused an icon in `danger`, with why in its menu. |
| **Photo and video viewer** (`AttachmentViewer`) | A photo or a video over the whole screen, dark in both themes. On top, × and the file's name with "2 of 5" in `muted` under it when there are more; then the photo, as big as fits. A swipe shows the one beside it. Two fingers zoom in, up to 5 times, a double tap to 2.5 times, and then one finger moves the photo. A video starts by itself, with the player over its bottom. Back closes it. |
| **Event row** | A 62 dp column on the left shows the start time, "All day", or "Due" for tasks. Beside it is a card with a 4 dp `accent` bar on its left edge, showing the title, then the reminder (with a bell), the repeat, the place and the note when it has one, each after its icon. Tasks shown on the calendar get a `line` bar and a check ring instead. |
| **Home's first row** (`Day`) | The day, as "Wednesday, Dec 23", in `ink`, over what is due in 14 / 20 `muted`, with what is overdue in `danger` at 600 ([#898](https://github.com/SamuelPinoP/Multi/issues/898)). The row is at least 48 dp tall, starts 4 dp under the top bar and has 14 dp below it, so the first card is 122 dp from the top bar's top edge. Both lines wrap, and the row grows with them. Its right end is for Plan my day, once the app has the Planner page ([#935](https://github.com/SamuelPinoP/Multi/issues/935)). |
| **Now and next** (`NowAndNextCard`) | On Home, AI Multi's band: **Now** and **Next** in two equal halves, a `line` hairline between them, over **Suggested next** on `accentSoft`. Each has 12 dp around it, its label in capitals at 11 / 16 and weight 600, a title at 14 / 20 and weight 600 on up to two lines, and its details at 12.5 in `muted`. Now has the event that's on, with a 6 dp `danger` dot before the label and a 6 dp bar of how much of it is over, or else the first task of Focus: "Top of your list" and when it's due, in `danger` when that's past. Next has today's next event with its time and how long until it starts, and under it the one after it ("Then Dentist, 3:00 PM": a long title is cut, never the time, which goes under the title when it would leave it too little room, as with large text); with none left, "Open calendar" in `accent`. Suggested next has a 14 dp compass before its label, why it's suggested, and a small `accent` button with 8 dp corners: Start, Continue for a task in progress, or Open. With no event today and no open task, the band is one line, "No events today and no open tasks.", and "Add a task", which goes to the quick add line. |
| **Home's numbers** (`StatsCard`) | The web's, at the web's sizes ([#903](https://github.com/SamuelPinoP/Multi/issues/903)): a card with Due today, Overdue and Done this week side by side, a `line` hairline between them. Each has what it counts at 11 / 16 in `muted`, its number at 20 / 28 in `ink`, or `danger` when a task is overdue, and under it a bar for each of the last seven days. A bar is 5 dp wide, 2 dp from the next, and up to 20 dp tall next to that number's busiest day. Today's is the last one, in `accent`; the others are `muted` at 75%. With large text a label takes a second line; it is never cut. A tap lists the tasks the number counts. |
| **Chip** (`Pill`) | 24 dp tall with 8 dp corners and 12 sp text. Neutral chips have a `line` border; a linked event is `accent-soft`; warnings are `warning-soft`. A tappable chip has a 48 dp target. |
| **Property chip** (`PropertyChip`) | 38 dp with 12 dp corners: an icon and a value, such as the due date, priority, status, project, assignee or labels. The assignee's shows only in a project that has members. A set value shows its icon in `accent`, or in the project's color for the project, and a tap opens its picker. |
| **Label chip** (`LabelChip`) | 24 dp tall with full corners: a `line` border on `surface`, an 8 dp dot in the label's color and the name in 12 sp `ink`. A task row shows two, then "+1" for the rest, as AI Multi's rows do. A project shows as its color dot (`ColorDot`) and name. |
| **Filter button** | 36 dp with 12 dp corners, in a 48 dp target: an icon, what it shows and ⌄. It is `ink` with a `line` border on `surface` while it shows everything, and `accent` with an `accent` border on `accent-soft` once it filters, such as "Labels: 2". |
| **Picker** (`PickerDialog`) | A [dialog](#what-every-page-shares): a title and a line on what it does, a field that finds or creates, then 48 dp rows, each with a box to check (a round mark where only one can be chosen), the color dot and the name, and its buttons at the bottom. Typing a name nothing has yet offers "Create label “…”". |
| **Color swatches** (`ColorSwatches`) | The eight label colors as 24 dp circles in 48 dp targets. The chosen one has a 2 dp `ink` ring, so the choice never rests on color alone. |
| **Segmented control** (`SegmentedControl`) | The web's, at its size on a phone ([#915](https://github.com/SamuelPinoP/Multi/issues/915)): a `sunken` track with 10 dp corners, 3 dp around segments at least 34 dp tall, at 15 / 22 and 500. The selected one is `surface` with 8 dp corners, a small shadow and `ink` text; the others are `muted`. The segments are as wide as each other, unless a word wouldn't fit, as with big text: then each is as wide as its word needs. |
| **Calendar day** | A circle, 38 dp in the week strip and 34 dp in the month. The selected day is filled with `accent`; today has an `accent` ring. Dots under the day: a filled `accent` dot for an event, a `muted` ring for a task, and a filled `success` dot for a goal done. With big text, the circle grows with its number. |
| **View tabs** | Agenda, Month and Goals over a `line` hairline, each a 48 dp target. The one in front is bold `ink` over a 2 dp `accent` line; the others are `muted`. |
| **Date and repeat dialog** | A segmented control, "One day" or "Repeats", over Material's date picker, or over a 40 dp circle for each weekday (`accent` when chosen, and the last one stays), "Every week" or "Every other week", and the next day it's on. Both choices are the same height, so the control stays where it was tapped. Cancel and OK are side by side under it. |
| **Day chip** (`DayButtonsRow`) | A 40 dp circle for each day of a goal's week: `success` when done, `danger-soft` when missed, an `accent` ring for today, and `sunken` for days still to come. The ring is on the circle's edge until today is marked, then around it, 2 dp apart. On a narrow phone the circles shrink, with 4 dp between them. On Weekly Goals, a tap opens a small menu with the day, Done and Missed; in past weeks, the days only show. |
| **Chat list** (`ChatsScreen`) | A `surface` card with a row for each chat, at least 64 dp tall, the ones with new messages first and then the latest: a 12 dp dot in the project's color, its name and, on the right, when the last message was written, with who wrote it and its first line below in `muted`. With new messages, the name and that line are semibold in `ink`, the time is `accent`, and an unread badge has their number. |
| **Project chat** (`ChatScreen`) | Messages in bubbles with 18 dp corners. The person's are `accent-soft`, on the right, with a 6 dp corner at the bottom right; the others' are `surface` with a `line` border, on the left, with that corner at the bottom left and their author above the first one in a row. The time is in each bubble. Each day has its name in the middle, and "New messages" in `accent`, between two lines, comes above the first one that is new. A message that hasn't gone yet says so under its bubble: "Sending…", "Waiting to be sent", or why AI Multi didn't take it, in `danger`, with Try again. Holding a message opens its menu: Copy text, and Edit and Delete for one's own; Edit puts it in the box, with "Editing your message" and × above. Scrolled up, a round `raised` button leads to the newest message and says how many came meanwhile. |
| **Unread badge** (`UnreadBadge`) | How many are new, in `accent-ink` on an `accent` pill at least 22 dp wide and tall. In the menu it's 18 dp, at 11 sp and 700, as on the web. With none, there's no badge. |
| **Message** (`Messages`) | What was done, or what went wrong, in the web's words where it has them. [Its look](#what-every-page-shares) is the web's. It offers Undo after a task is checked off, an item goes to the trash, a draft is discarded or the AI bar is hidden. In Trash it only says what was done: "Note restored.", "Deleted forever." or "Trash emptied." In a task's sheet it also says why a file wasn't attached or doesn't come. When AI Multi ended the sign-in, it says so once on whatever page is in front, with what can end one and Sign in. Once what the person added to their account is there, it says "Added 7 items. This phone and the web now match."; what AI Multi couldn't take, or an upload that stopped, has See why, which opens the AI Multi page. These two stay 10 seconds. Only the words that show over Android's own settings, when Multi asks for reminders on time, are Android's toast: no app can draw there. |
| **Microphone button** (`MicrophoneButton`) | Speech to text ([#736](https://github.com/SamuelPinoP/Multi/issues/736)), among a note's tools and in the task sheet's header: a `muted` 21 dp microphone on a 46 dp button in a note and a 48 dp one in the sheet. While it listens, the microphone is `accent-ink` on a 36 dp `accent` circle, and a tap stops it. It's hidden on phones that can't turn speech into text and for notes in the trash. The first tap says why in a dialog before Android asks for the microphone: "Multi listens only while the microphone button is on, and types what you say", with a note in `muted` that Android's speech service may send the audio to Google when the phone can't recognize its language by itself. Once Android won't ask again, a tap says how to allow it in Settings. |
| **Listening over the AI bar** (`AiBarListening`) | What the AI bar's microphone opens ([#899](https://github.com/SamuelPinoP/Multi/issues/899)): a panel over the bar or the box that was tapped, as wide as it and ending where it ends, with the scrim at 55% of its strength over everything else. It's `raised`, with a border of 45% `accent` over `line`, 28 dp corners and a soft shadow. On top, an 18 dp microphone, "Listening" at 13 sp and 14 bars that grow with the voice, all in `accent`, or "Starting…" in `muted` until the microphone is on. Then the words at 17 / 25 on up to six lines, the latest ones when there are more: `ink` once they came the same twice, and `muted` with "…" while they may still change, or "Your words show here as you speak." in `muted` until some come. At the bottom, Cancel and Voice note ([#905](https://github.com/SamuelPinoP/Multi/issues/905)), which has 17 dp sound bars before its words, are 44 dp high buttons with a `line` border, 8 dp apart; with a big font they take two lines. Voice note isn't there while a recording goes on already. At the end, Stop is a 44 dp `danger` circle with a `danger-ink` square. |
| **Listening panel** (`ListeningPanel`) | In the note editor and a sheet, a `raised` box with a `line` border and 16 dp corners, at least 56 dp tall and 12 dp from the sides: above the tools in the note editor, and above the footer in a sheet. A 28 dp `accent` circle with the microphone, then "Listening…" in `muted` until words come, then the words in `ink`, the latest ones when there are many. After a problem, a `sunken` circle with a crossed-out microphone and what went wrong, for 5 seconds. |
| **Notes header** | The page's title, "Notes", in the page title style, then ⋯ (Import a file, Trash), the new voice note button and "+ Note", a 36 dp small button with a `line` border on `surface` and 12 dp corners. Under them, "12 notes" in `muted`. While notes are selected, the buttons step aside for the selection bar. |
| **Note card** (`NoteCard`) | A note in the Notes list: a card with the title in the card title style at 16 / 22 on up to two lines, up to two lines of its text in 14 / 20 `muted`, then a `muted` line in the `small` style with when it was last edited and its words, "Edited today · 214 words". When reads "just now", "today", "yesterday" or the day, such as "Dec 3", with the year when it isn't this one. While the words of a new voice note are written and it has none yet, its text is "Writing the words…". Chips sit at the end of that line: how long a voice note is, "0:36", with all its recordings together, after sound bars, in place of the word count ([#905](https://github.com/SamuelPinoP/Multi/issues/905)), "2 files" with a paperclip for the files on it, "File" for an imported file that stays where it is, which a tap opens there, and the linked event as "Event · Dentist" in `accent-soft`, which opens it in Calendar. A long press selects the note; while notes are selected, each card has a box to check at its start, and a selected one is `accent-soft` with an `accent` border. |
| **Selection bar** | While notes are selected, a `raised` pill with a `line` border and a 6 dp shadow floats at the bottom of the list: × to stop selecting, "3 selected", Share (Word, plain text or PDF) and Delete in `danger`, which moves them to the trash. Back stops selecting too. |
| **Note editor** | A page over the notes list, with neither the tabs nor the AI bar ([#906](https://github.com/SamuelPinoP/Multi/issues/906)). In a 56 dp bar: ← and, on the right, "Saved" in `muted` after a `success` check once the note is saved (or "Not saved" in `danger` when a save fails), Share as plain text, and ⋯. Under it, on `canvas` and 20 dp from the sides, everything scrolls together: the title in the `noteTitle` style; 10 dp under it, the note's event and its day, "Tram tour, Fri", in `muted` on a 30 dp `surface` chip with a `line` border and 10 dp corners, which opens the event; the note's files as in a task's sheet and the players of its recordings, 14 dp under what is over them; and after 16 dp, the text at 16.5 / 26. The tools are a 52 dp `surface` row with a `line` on top, right above the keyboard, or above Android's own bar without one: a `muted` paperclip that adds files and the microphone, each on a 46 dp button, and at the end Voice note, a 38 dp pill in `accent` on `accent-soft` with 18 dp sound bars, which adds a recording to those that the note has ([#905](https://github.com/SamuelPinoP/Multi/issues/905), [#907](https://github.com/SamuelPinoP/Multi/issues/907)). The microphone writes only the words, where the cursor is, and Voice note keeps the sound too. Making a task from the marked words and linking come before and after the paperclip once they work ([#937](https://github.com/SamuelPinoP/Multi/issues/937)). The line being typed always shows between the bar and the tools. ⋯ opens a menu: when the note was edited and how many words it has, then Text size and Delete note. The sizes go from Small, 16.5 sp, which a note opens with, to Largest, 32 sp, until the whole app has one ([#912](https://github.com/SamuelPinoP/Multi/issues/912)); the title grows with the text. The placeholders are "Title" and "Start writing". A note with a recording opens at its top, without the keyboard, to be heard and read, and the keyboard closes once files are picked, so that they show. A note in the trash can't be edited and has no tools: under its title it says "In the trash" with its words, and a warning chip has the days it has left; ⋯ has Restore and Delete forever, which asks first. |
| **Recording page** (`AudioNotePage`) | Voice notes ([#737](https://github.com/SamuelPinoP/Multi/issues/737), [#905](https://github.com/SamuelPinoP/Multi/issues/905)), opened by any Voice note button, with neither the tabs nor the AI bar. "Voice note" at 16 sp is right after the arrow, in a bar as tall as the top bar. From 26 dp under it, in the middle: "Recording" in `danger` at 14 sp after a 10 dp dot, or "Listening" when only words are kept; "Starting…", "Paused", "Waiting for the microphone" and "Saving…" are in `muted`, without the dot. Then the time in Geist Mono at 48 / 56, 34 `accent` bars that grow with the voice, and the words at 18 / 28 from the left edge, the latest ones when there are more than fit: `ink`, and `muted` with "…" while they may still change. In their place, in `muted`: "Your words show here as you speak.", that the words aren't written or have stopped, or who has the microphone. 56 dp above the bottom: Discard, a 56 dp `sunken` circle with a trash can, Stop and save, a 76 dp `accent` circle with a square, and Pause, or Resume with a microphone, each with its name in `muted` under it. Discard asks first from 5 seconds on, or when the note starts with words from the AI bar. In a low window, as with two apps on the screen, the words are beside the rest. Before Android 13, the page opens with a switch, 44 dp segments with an icon: Sound keeps the recording, Words writes what is said. A line says what each keeps, and nothing records before Record, a 76 dp `accent` circle with a microphone, is tapped. A problem shows under Record in a `raised` box with a crossed-out microphone in a `sunken` circle. |
| **Player** (`AudioPlayerCard`) | A voice note's player in the editor, over its words ([#905](https://github.com/SamuelPinoP/Multi/issues/905)): a `surface` card with a `line` border, 16 dp corners and the web's `shadow-card` (`Shadows.kt`), 70 dp tall. A 44 dp `accent` circle with play or pause, a 5 dp line to drag, `accent` up to a 15 dp thumb and `accent` at 22% after it, with the time played and the length under it in Geist Mono at 12 / 16, in `muted`; the speed, "1×", "1.5×" or "2×", in a 30 dp pill with a `line` border, which a tap changes; and ⋯. Its menu is 286 dp wide, `raised`, with 18 dp corners: Share the sound, Save the sound, and Delete the sound in `danger` with "The words stay in the note" under it, which asks first. A note with several recordings has a player for each, 8 dp apart, in the order they were made, and each has its name and its time over the line, "Recording 2 · 3:15 PM", in the `small` style at weight 550 ([#907](https://github.com/SamuelPinoP/Multi/issues/907)); one plays at a time. Under the card, while words come in: a ring and "Writing the words…" in `accent`, and `sunken` lines where the words go when there are none yet, in place of "Start writing". A recording without its words says so there in `muted`, in the `secondary` style, "Its words aren’t written.", "Its words couldn’t be written." or "Some of its words couldn’t be written.", with Write the words at the other end of the row, or under it where both don't fit: a pill like Voice note, with 18 dp lines of text. Before Android 13 the line goes on with "They can be written on the web or on a newer phone." Why AI Multi doesn't take a recording is there too, in `warning`, and ⋯ has Try again. A recording that isn't on the phone says so in the card, "Not on this phone yet. Tap to get it", after a 44 dp `sunken` circle with an arrow down that gets it, then "Getting the recording… 45%"; one that can't be played says so as well. An attached video has the same player over the bottom of its picture, without the speed and ⋯ ([#865](https://github.com/SamuelPinoP/Multi/issues/865)). |
| **New voice note** | In the Notes header, before "+ Note": a 40 dp `raised` circle with a `line` border and an `accent` microphone, on phones with a microphone; it hides while notes are selected. |
| **Weekly Goals header** | The page's title, then ⋯ (Add a mindset, Goals calendar) and "+ Goal", the same small button as "+ Note". Under them, the week and what's left of it, "Dec 6 – 12 · 5 days left", in `muted`, and "Past weeks ›" in `accent` on the right. Opened from Calendar, the page has its title in the top bar instead. |
| **Goal card** (`GoalCard`) | A card with the goal's name in the card title style at 16.5 sp and, level with it, the days done, "1 of 3", in the `numbers` style: the first number is bold `ink`, and `success` once the target is reached. Under the name, why the goal matters in 13.5 / 19 `muted`, on one line; when there's more, it ends in a chevron and a tap shows the rest. Then the day chips. Until today is done, a `success` check on a 32 dp `success-soft` circle in the corner marks it in one tap. A tap anywhere else opens the goal's sheet. |
| **Mindset card** (`MindsetCard`) | A few words to keep in mind, among the goals: `sunken` with 16 dp corners and no border, a 20 dp `accent` quote mark, "MINDSET" in the label style, then the words in 15.5 sp `ink`. A tap hides them behind "Tap to view" or shows them again, and the pencil opens the mindset's sheet. |
| **Goal and mindset sheets** | Editor sheets. A goal's has its name, why it matters ("Add purpose to this goal") and how often: "3 times a week" over a 40 dp circle for each of 1 to 7, `accent` when chosen. A mindset's has one field. The delete button in the header asks first, because goals, mindsets and past weeks have no trash to come back from. |
| **A goal done, and the week** | Confetti falls from the page's four sides for 3 seconds when a goal reaches its target, in `accent`, `success`, `warning`, `ai-from` and `ai-spark`, unless "Remove animations" is on. Once every goal has, a dialog with a trophy says "Week Completed!", with "Past weeks" and "Awesome!", and the page's edges glow in `success` until the week ends. |
| **Past weeks** | A page over Weekly Goals: each week's dates, "Nov 29 – Dec 5", as the title of its goals' cards, the newest first. Each card shows how the goal went, and its only button deletes it after asking. |
| **Trash** (`TrashScreen`) | Every deleted note, event and task ([#764](https://github.com/SamuelPinoP/Multi/issues/764)). The page's title with Empty trash in `danger` on its right, then "Deleted items stay 30 days, then they’re gone for good." in `muted`, and a segmented control: All, Notes, Events and Tasks. Below, the rows on `surface`, the last one deleted first, with a `line` hairline over the first and under the last. With one kind showing, the button is Delete all, and it deletes only what shows; both ask first and say how much goes. Opened from Notes, it shows the notes at first, with its title in the top bar and the button beside the sentence. With nothing to show, the web's cards, 24 dp apart: "Notes" at 24 / 32 and 600 over "No deleted notes." at 16 / 24 in `muted`, then Tasks and Events, or only the kind that is showing. |
| **Trash row** | A 36 dp `sunken` box with the kind's icon, the title on up to two lines, and "Note · 29 days left" in `muted`; with 7 days left or fewer, the days are in `warning`. Restore, a 36 dp small button, is on the right, or under the title with text from 150%. Delete forever isn't here: a tap opens the item first, a note on its page, an event or a task in a sheet. |
| **Deleted event or task** (`TrashItemSheet`) | A sheet to read it in: "Deleted event" or "Deleted task", its title, "In the trash" with the warning chip for the days it has left, its description, and a row for each thing it had, such as its day, place or project. At the bottom, Delete forever, outlined in `danger`, which asks first, and Restore, the primary button. |
| **Sign-in offer** (`SignInOffer`) | What a new phone shows before anything else ([#850](https://github.com/SamuelPinoP/Multi/issues/850), [#910](https://github.com/SamuelPinoP/Multi/issues/910)), with no tabs and no AI bar. AI Multi's mark, 34 dp under the status bar; "One workspace, on your phone and on the web" in the page title style; why an account helps, "Sign in once. What you change in one place shows in the other.", at 16 / 24 in `muted`; and three things it gives, 14 dp apart, each with a 21 dp icon in `accent` 13 dp before its words. At the bottom, in reach of a thumb, the sign-in buttons. How signing in goes shows right above them, so they stay in place. It scrolls when it doesn't fit, as with large text or on a phone on its side, and is at most 480 dp wide. |
| **Sign-in buttons** (`SignInButtons`) | Full-width, 50 dp tall and 10 dp apart, with 12 dp corners and their words at 15.5 sp and 600. "Continue with Google" is as Google's rules want it: its logo in its own colors, 20 dp, and `ink` words on `surface` with a `line` border, so it isn't the primary button. Then Sign in with email, the primary button. On the sign-in offer, Create an account looks like Google's, and "Use it without an account" is text in `muted`, 44 dp tall in its 48 dp target. Last, as on the web's log-in page: "By continuing with Google, you agree to the Terms of Service and the Privacy Policy." at 12.5 / 20 in `muted`, with its links underlined in `ink`. On the account sheet, Create an account is text in `accent`, and what the person agrees to with Google is in one line without links, over the sheet's own. Google's button shows only where AI Multi offers it, and its place is kept until that's known. While one of them is at work, all of them wait, at 60% like the web's buttons. |
| **How signing in goes** (`SignInNews`) | The message box of the web's log-in page ([#910](https://github.com/SamuelPinoP/Multi/issues/910)), over the sign-in buttons: 14 / 20 text with 12 dp beside it and 8 over and under it, 12 dp corners and a hairline around it. "Signing in…" is `ink` on `sunken` with a `line` hairline. Why it didn't work, and what to do next, is `alert` on `alert-soft` with an `alert-line` one, also when the person closed AI Multi's page or Google's. Where the web says the same thing, it's in the web's words. |
| **AI Multi page** | What syncs with AI Multi and how that is going ([#740](https://github.com/SamuelPinoP/Multi/issues/740)), from Settings and from the account sheet's line about sync. One card with a 24 dp cloud icon, the state in the card title style and AI Multi's address under it in `muted`, and what that means, in one or two lines. Signed in: "Signed in as ana@example.com", or "Signed in to AI Multi" when AI Multi doesn't say who, then what Multi may do and how sync is going. Not signed in: "You're not signed in" and Sign in, the primary button, which opens the account sheet. Sync ([#741](https://github.com/SamuelPinoP/Multi/issues/741)) shows when it last finished ("Synced today at 14:05.") and "Syncing…" in `muted`, and what went wrong in `danger`, always with what happens next: "Your changes are safe here, and the app tries again by itself." when something still has to go ([#998](https://github.com/SamuelPinoP/Multi/issues/998)), and else "The app tries again when you change something or open it." A phone that's too full for the files on tasks and notes ([#864](https://github.com/SamuelPinoP/Multi/issues/864)) says so there too, in `danger`, and how to go on. An upload ([#743](https://github.com/SamuelPinoP/Multi/issues/743)) has the second card while it runs: an `accent` bar on `sunken` shows how far it is ("100 of 270 done"). If it stops, the card says what isn't on AI Multi yet and that it's safe here, with Try again. The next card, "Waiting to go to AI Multi" ([#900](https://github.com/SamuelPinoP/Multi/issues/900)), lists what the person changed that AI Multi hasn't yet, the latest first, up to 50: each title with "New task", "Changed note" or "Deleted event" in `muted`. What AI Multi can't have as it is here is in "Not accepted by AI Multi", each title with the reason in `muted`. The last card, "Only on this phone (7)", opens that page. Below the cards, in `muted`: what syncs and when, and what stays on the phone. Ended from AI Multi: "AI Multi signed this phone out", with its icon in `warning`, why, and Sign in. |
| **Getting your work** (`ComingWorkLine`) | A thin line right under the top bar of whatever page the person signed in on ([#908](https://github.com/SamuelPinoP/Multi/issues/908)), until the first sync is done: "Getting your work…" in the small style and `muted`, centered over a 2 dp `accent` bar on `line` that moves. The page under it works as ever. When it can't come: "Couldn’t get your work." in `muted` and Try again in `accent`, one 48 dp row over a `line` hairline. |
| **Adding the phone's work** (`AddWorkSheet`) | What the person is asked once after signing in, if the phone has work that isn't in their account ([#908](https://github.com/SamuelPinoP/Multi/issues/908)), over the page they are on. A sheet with a grab handle and no ×: their picture, "Welcome, Ana" at 17 sp and 650 with the email address in `muted`, "This phone has work that isn’t in your account yet:", and a `surface` card with a `line` border, 14 dp corners and a row for each kind there is any of: a 19 dp `muted` icon, its name, and how many in Geist Mono. Then two 50 dp buttons, 10 dp apart: Add it to my account, the primary one, and Leave it out, outlined. Under them, in `muted`, where it stays if it's left out, and what goes along from the phone's trash. Closing the sheet is no answer: it's back the next time the app opens. |
| **Only on this phone, the page** (`OnlyHereScreen`) | What is on the phone but not in the account ([#908](https://github.com/SamuelPinoP/Multi/issues/908)), from Settings ("Only on this phone (7)") and from the AI Multi page; without any, there's no way to it. What that means in `muted`, then Add all to my account, the primary button, and Delete all in `danger`, over rows as in Trash: the kind's icon, the title, the kind in `muted`, and an outlined Add, under the title when the text is large. A tap opens the item to read, with Delete and Add to my account at the bottom. What is in the account that the phone was signed in to before has a group of its own, "From another account", with only Delete all. Every delete asks first and says what is lost. |

### What every page shares

AI Multi's own, at its sizes ([#915](https://github.com/SamuelPinoP/Multi/issues/915)). Each row names the web's file, in its [`src/components`](https://github.com/SamuelPinoP/AI-Multi-Task-Management/tree/main/src/components): when a part changes there, it changes here. Nothing else opens a dialog or a menu of its own, or shows a message, which `DialogsTest` checks.

| Part | On the web | Spec |
|---|---|---|
| **Dialog** (`MultiDialog`, `TitledDialog`) | `ui/dialog.tsx` | A `raised` card with 16 dp corners in the middle of the screen: 16 dp from its sides, 448 dp wide at most, and 24 dp around what's in it. The title is 20 / 28 at 600 and −0.025 em, and what it does is under it, at 14 / 20 in `muted`. Where there's something to fill in or read, a 32 dp × is in its corner. Its buttons are as wide as the card and 8 dp apart: what the person most likely came for on top, and the way out last. Under a list or a calendar, they share a line, all 38 dp tall. Back and a tap beside it close it. What doesn't fit scrolls, and over the keyboard it's in the middle of what's left. |
| **Question** (`QuestionDialog`, `DeleteForeverDialog`) | `confirm-dialog.tsx` | A dialog that asks before something is lost. Before its title is a 44 dp circle with a 4 dp ring at half its strength: a 20 dp icon in `danger` on `danger-soft`, or in `accent` on `accent-soft` where nothing is lost, as before Android asks for the microphone. |
| **Button** in a dialog (`MultiButton`) | `ui/index.tsx`, `ui/delete-button.tsx` | 14 / 20 at 500, with 8 dp corners and 16 dp at its sides: `surface` with a `line` border, such as Cancel; `accent`; or `danger` on `danger-soft` with a border of 30% `danger`. The one that deletes is all `danger`, at 600 and with a 16 dp trash can, over a soft shadow in its color; its words are `danger-ink` in light and `canvas` in dark. One that can't be used yet is at 60%. |
| **⋯ menu** (`MultiMenu`) | `ui/dropdown-menu.tsx` | A `raised` card with 12 dp corners, 192 to 288 dp wide, 6 dp under what opened it and ending where that does, or over it where there's no room. Its rows are 36 dp, 4 dp from its edges: a 16 dp icon in `muted`, then 14 / 20 in `ink`, or both in `danger` where it deletes. What can only be read is at 12.5 sp in `muted`, over a `line`. The one that's chosen has a check in `accent`. Behind it nothing changes, but its button stands on `hover` while it's open, as large as on the web: 48 dp with 12 dp corners in a page's bar. |
| **A recording's menu** (`RecordingMenu`) | `voice-notes/note-recordings.tsx` | The [player](#components)'s ⋯ has a larger one: 286 dp wide, with 18 dp corners and 46 dp rows, 19 dp icons and 15 / 22 at 500. |
| **Switch** (`SwitchTrack`, `SwitchRow`) | `ui/switch.tsx` | A 28 × 16 dp track, `accent` when it's on and `switch-off` when it isn't, with a white 12 dp circle. The whole row turns it. |
| **Name field** (`NameField`) | `ai/ai-chat-dialogs.tsx` | In a dialog, for one name, such as a chat's: 16 / 24 at 600 on `sunken`, with a `line` border and 12 dp corners. While the person types it's on `surface`, with an `accent` border and a 4 dp ring of 20% `accent`. The dialog opens with the keyboard and the name selected. |
| **Message** (`MessageHost`) | `ui/toaster.tsx` | A `raised` card with 12 dp corners, a `line` border and the web's `shadow-raised`, 16 dp from the screen's sides, or 356 dp wide at the right of a wide one. It has a 20 dp icon of what happened (done, wrong or to know), the words at 13 / 19.5 and 500, a second line at 13 / 18 in `muted`, such as the task's title, and its button, 24 dp tall in `accent`. A 20 dp × is on its top left corner, with 48 dp for the finger. These words are in the phone's own font, as the web's are. It floats 24 dp over what is at the bottom (the tabs, the AI bar, the keyboard, a note's tools, a box to write in, a sheet's buttons) and moves nothing. It stays 4 seconds, longer for people who set Android to give them more time, and its time stands still under a finger and while the app is out of sight. It goes along to the next page. A new one goes in front of those before it, whose edges show behind it. A finger sends it off, down or to the right. |
| **Small message** (`MessageLink`) | `ai/ai-dock.tsx` | Where the AI bar went when it was hidden: "Moved to" in `muted`, "AI page" in `accent`, a `line` and Undo, all at 13 / 19.5, on a card 36 dp tall at the right. It stays 6 seconds. |
| **Loading** (`LoadingCards`, `PageSkeleton`) | each page, `page-skeleton.tsx` | Where a list will be, its first cards without anything in them: `surface` with a `line` border, as tall as most of its own. Where a whole page is still to come, such as Chats, its shape: a field, three numbers and cards, with bars where words go. They [fade](#motion) until the list is there. The phone mostly has it in a moment, so they show only after a quarter of a second, or they'd flash. TalkBack says "Loading notes" from the start. |
| **Empty page** (`EmptyCard`) | each page | What goes there and how to start, in the web's words: a `surface` card with 12 dp corners and a dashed `line` around it, 40 dp over and under what's in it, all centered. A title at 16 / 24 and 600, such as "No notes yet.", a line at 14 / 20 in `muted`, and the button that makes the first one, 34 dp tall. Tasks has the same words without a card (`EmptyWords`), because its page is `surface` from the line under All, Active and Done to the tabs, also behind the AI bar. Inside a card, such as Focus on Home, and where there's nothing to start, such as Search (`EmptyLine`), it's only the line, with what leads on in `accent` under it. |
| **A list that couldn't be read** (`CouldNotLoad`) | each page | A line where the list would be, never "nothing yet": "Could not load your goals. Try again" at 14 / 20 in `danger` on `danger-soft`, with 12 dp corners and a border of 30% `danger`. On Tasks it goes from side to side. All of it tries again, since the finger needs its 48 dp. Notes, Home, Trash and the chats, whose lists the web has with the page, and Only on this phone show the next one. |
| **A page that couldn't be loaded** (`PageError`) | `app/error.tsx` | A card with 16 dp corners, 24 dp from the sides and 40 dp under the top bar, on the web's pale red: "Something went wrong" in capitals at 14 / 20 and 600 in `alert`, "We couldn’t load this page." in the page title style at 600, that everything is still safe, and Try again. Where AI Multi says why, that takes the place of "Try loading it again." |
| **Offline** (`PageOffline`) | `public/sw.js` | For what only AI Multi has, such as a chat that isn't on the phone yet: a `surface` card with 16 dp corners in the middle of the page, with "You’re offline", what still works, and Try again in `accent`. |

## Where today's screens go

Each of today's screens, and the piece of #754 that moves it.

| Today | In the new design | Piece |
|---|---|---|
| `HomeDestination`, the Home tab since #758 | Home as the screen sheets draw it, with the AI bar | Done in #760; the AI bar done in #759, and Now, Next and Suggested next in [#904](https://github.com/SamuelPinoP/Multi/issues/904) |
| `TasksDestination`, the Tasks tab since #758, where the + opens New task | The AI bar opens New task too. | Done in #759 |
| `ProjectsDestination` | The Projects tab since #897 | Done in #758 |
| `AccountDestination` | Settings › AI Multi. Settings is on the account sheet since #901, and so are signing in and Log out. | Done in #758; the sheet in [#900](https://github.com/SamuelPinoP/Multi/issues/900), logging out in [#909](https://github.com/SamuelPinoP/Multi/issues/909) |
| `NotesDestination` | Notes, in the menu since #897. The widget's list button opens it. | Done in #762 |
| `NoteEditorDestination` | The note editor, a page over the notes list. The widget's note opens it. | Done in #762; #906 gave it the web's page |
| `AudioNoteDestination`, opened by Voice note in the AI bar's listening panel, in the Notes header and in a note | Voice note, a page over the notes list | Done in #737; its button moved to the Notes header in #762, and #905 gave it the page the web will have |
| `NoteTrashDestination` (deleted notes) | Trash, in the menu, with the events and the tasks. ⋯ on Notes opens it on the notes. | Done in #764 |
| `EventTrashDestination` (deleted events) | Trash, in the menu while it holds something | Done in #764 |
| `EventsDestination` | The Calendar tab's Agenda view. An event's reminder opens it on that day. | Done in #761 |
| `CreateEventDialog` | The event sheet, from Calendar's "+ Event" or from an event | Done in #761 |
| `CalendarMenuDestination` (choosing a calendar), the Calendar tab's first screen since #758 | Calendar's three views: Agenda, Month and Goals. The tab remembers the last view, as it remembers the last calendar today. | Done in #761 |
| `KizCalendarDestination` (the events month) | Calendar's Month view | Done in #761 |
| `WeeklyGoalsCalendarDestination` | Calendar's Goals view | Done in #761 |
| `CalendarDestination` | The old one is removed. The Calendar tab's page has its name now. | Done in #761 |
| `WeeklyGoalsDestination`, in the menu since #758 | Weekly Goals, as Goals in the menu, with this week's goals also on Home. Its reminders open it. | Done in #763 |
| `RecordDestination` (past weeks) | Weekly Goals › Past weeks, a page | Done in #763 |

## Accessibility

**Contrast.** Every text and icon color pair meets WCAG AA in both themes: 4.5:1 for text, and 3:1 for icons and the edges of controls. Hairlines (`line`) only separate things and are never a control's only edge. The ratios below were computed from the tokens with the WCAG 2 formula. `DesignTokensTest` reads this table and the Color table, and fails when the code's colors differ from them, a pair falls below what it needs, or a ratio here is out of date.

| Pair | Used for | Light | Dark | Needs |
|---|---|---|---|---|
| `ink` on `canvas` | Text on the page | 16.63:1 | 15.93:1 | 4.5:1 |
| `ink` on `surface` | Text on cards and bars | 17.74:1 | 13.44:1 | 4.5:1 |
| `ink` on `raised` | Text on sheets and the AI bar | 17.74:1 | 12.03:1 | 4.5:1 |
| `ink` on `sunken` | Text in the menu, segmented controls and chat bubbles | 15.58:1 | 14.73:1 | 4.5:1 |
| `muted` on `canvas` | Secondary text on the page | 5.23:1 | 7.05:1 | 4.5:1 |
| `muted` on `surface` | Secondary text, unselected tabs, check rings | 5.58:1 | 5.95:1 | 4.5:1 |
| `muted` on `raised` | Placeholders in the AI bar and sheets, words that may still change | 5.58:1 | 5.32:1 | 4.5:1 |
| `muted` on `sunken` | The menu's icons, numbers and section labels, unselected segments, empty day chips | 4.90:1 | 6.52:1 | 4.5:1 |
| `accent` on `canvas` | Links and the selected view on the page | 5.65:1 | 8.82:1 | 4.5:1 |
| `accent` on `surface` | The selected tab, the icon of the menu's selected row, links on cards, the words found by Search | 6.02:1 | 7.43:1 | 4.5:1 |
| `accent` on `raised` | Links in sheets, such as "Open in Maps", and "Listening" | 6.02:1 | 6.66:1 | 4.5:1 |
| `accent` on `sunken` | The dot of a project with new messages in the menu, the quote mark on a mindset | 5.29:1 | 8.15:1 | 3:1 |
| `accent` on `accent-soft` | The spark on the AI's tile in the menu, the linked-event chip, Sign in in the top bar and the menu, the AI bar's microphone, Voice note in a note, Write the words under a recording | 5.04:1 | 6.05:1 | 4.5:1 |
| `ink` on `accent-soft` | A selected note's title, your message in a project's chat | 14.86:1 | 10.93:1 | 4.5:1 |
| `muted` on `accent-soft` | A selected note's text and when it was edited, when you sent a message | 4.67:1 | 4.84:1 | 4.5:1 |
| `accent-ink` on `accent` | Primary buttons, New task in the menu, the +, the selected day, the unread badge, Stop and save, play | 6.02:1 | 7.78:1 | 4.5:1 |
| `accent-ink` on `ai-from` | The send arrow, at the light end of its gradient | 3.17:1 | 9.43:1 | 3:1 |
| `accent-ink` on `ai-to` | The send arrow, at the dark end of its gradient | 4.94:1 | 7.78:1 | 3:1 |
| `danger` on `canvas` | Overdue in Home's summary, Empty trash, "Recording" | 5.68:1 | 7.96:1 | 4.5:1 |
| `danger` on `surface` | Overdue dates, High | 6.06:1 | 6.71:1 | 4.5:1 |
| `danger` on `raised` | Delete forever, in sheets and menus; Delete in the notes' selection bar | 6.06:1 | 6.01:1 | 4.5:1 |
| `danger` on `danger-soft` | A missed day; Log out and lose them, in a dialog | 4.80:1 | 6.20:1 | 4.5:1 |
| `danger-ink` on `danger` | The square that stops listening; in light, a dialog's button that deletes | 6.06:1 | 7.37:1 | 4.5:1 |
| `canvas` on `danger` | In dark, a dialog's button that deletes | 5.68:1 | 7.96:1 | 4.5:1 |
| `alert` on `alert-soft` | Why signing in didn't work | 5.87:1 | 8.81:1 | 4.5:1 |
| `warning` on `surface` | Due soon, Medium, days left in the trash | 5.75:1 | 8.28:1 | 4.5:1 |
| `warning` on `warning-soft` | The warning chip | 4.74:1 | 7.02:1 | 4.5:1 |
| `success` on `surface` | Due today | 5.82:1 | 8.58:1 | 4.5:1 |
| `success` on `raised` | "Up to date", on the account sheet | 5.82:1 | 7.69:1 | 3:1 |
| `success` on `canvas` | "Saved", in the note editor | 5.46:1 | 10.18:1 | 4.5:1 |
| `success` on `success-soft` | The check that marks today done | 4.75:1 | 7.49:1 | 3:1 |
| `success-ink` on `success` | A day done, a goal done | 5.82:1 | 8.67:1 | 4.5:1 |

**Touch targets** are at least 48 × 48 dp, even where the visible part is smaller. The 22 dp check rings, the tappable chips, the 36 dp small buttons, the 44 dp + and send button and the icon buttons all sit in 48 dp targets. The tabs, the ✦ button and the rows are 48 dp or more on their own. Only the menu's rows are less, 32 dp and 2 dp apart, because the web's are ([#901](https://github.com/SamuelPinoP/Multi/issues/901)); New task there is 36 dp, and who is signed in is 48 dp. The rows of ⋯ menus are the web's 36 dp too, and the buttons of dialogs take a tap up to 4 dp outside them, halfway to the next one ([#915](https://github.com/SamuelPinoP/Multi/issues/915)).

**TalkBack:**

| Element | What TalkBack says |
|---|---|
| A tab | Its name, "Tab, 2 of 4", and "Selected" when it is. The + isn't counted as a tab. |
| The + | "New task, button" |
| The AI bar | "Add a task, button". With text kept, the text follows: "Add a task: Buy flowers for Lisa's birthd". Once it's open, its text field is "Add a task" too. |
| The AI bar, connected to AI Multi | "Ask AI Multi" in place of "Add a task", for its ✦ and its text field too |
| A question and its answer | "You: Plan my garden", then "AI Multi" and the answer's words. TalkBack says the answer once it has all arrived, and then what became of its changes. |
| A change to confirm | One checkbox with what it does: "New task, Buy milk, Personal · Due tomorrow", and whether it's checked. The only change of a proposal says the same without a box. "Show all of Buy milk" is a button of its own. |
| The chat's buttons | "Chat history", "New chat" and "Chat options". The chat's title is a heading. |
| Send | "Send". On a phone that can't turn speech into text, it's there, disabled, until there's text. |
| The AI bar's microphone | "Speak". TalkBack says "Listening" once the microphone is on, then starts at "Stop", so a double tap stops, and says "Stopped" once it's off. It doesn't say the words, so it doesn't talk over the person. The panel's other buttons are "Cancel" and "Voice note". |
| The ✦ button | "Add a task" |
| The bar's ⋯ and ⌄ | "More options", "Close" |
| ☰, search and the menu's × | "Open the menu", "Search", "Close the menu" |
| AI Multi's mark | "AI Multi", once. In the top bar it's a button, with "Open Home" for a tap. |
| Who is signed in, in the top bar | "Account, Ana Ruiz", or "Account" while the phone doesn't know the name. For someone who isn't signed in, "Sign in". |
| Who is signed in, in the menu | "Ana Ruiz, Settings and theme", or "Not signed in, Only on this phone, Sign in": one button |
| The account sheet's title | "Account: Ana Ruiz", as a heading |
| How sync is going, on the account sheet | "Offline: 3 changes waiting, Safe on this phone until you're online", also when it changes, and "button" when it opens the AI Multi page |
| Privacy and Terms | "Privacy Policy", "Terms of Service" |
| Continue with Google | "Continue with Google, button". Nothing while AI Multi hasn't said whether it offers it. |
| What you agree to with Google | The sentence as it's written. Its links, "Terms of Service" and "Privacy Policy", are in TalkBack's Actions menu. |
| How signing in goes | "Signing in…", and then why it didn't work, as soon as either shows |
| Search's field | "Search", and its × "Clear" |
| How many results Search has | "12 results for oat milk", or "No results for oat milk", said a second after the last letter |
| A kind's title in Search | Its name and how many there are, as a heading: "Tasks, 7 results" |
| A search result | Its title, its details and the text with the words: "Pack the bags, due Friday, December 18, medium priority, to do, in Winter. Two days before the trip: gloves, boots, and the charger.", and "Open" for a tap. The last row is a button: "Show all 7 tasks". |
| A page in the menu | "Selected" or "Not selected", then its name and how much is there, when there's something: "Tasks, 16 open", "Chats, 2 with new messages", "Trash, 3 items". Work, Projects and Tools are headings, and Projects is a button too. |
| A project in the menu | "Website relaunch, 7 open tasks, 1 unread chat message, button". Its arrow is "Website relaunch pages", with "Shown" or "Hidden", and "Show pages" or "Hide pages" for a tap. The + is "Create a project". |
| A chat in the list | One button with the project's name, when the last message was written, that message and how many are new: "Website redesign, 10:40 AM, Ana: Can we launch on Friday?, 2 new", and "Open the chat" for a tap |
| A message in a project's chat | Who wrote it, when, whether it was edited, its words and how many files it has, in one go: "Ana Ruiz, 10:40 AM, Can we launch on Friday?". What can be done with it is in TalkBack's actions: Copy text, Edit, Delete. |
| A project's chat | "Go to the newest message", with how many are new; the box is "Message", or "Your message" while one is edited, and its button "Send" or "Save" |
| A row in Trash | One button with its title, its kind and the days it has left: "Piano lessons, Event, 20 days left", and "Open" for a tap. Its Restore is a button of its own: "Restore Piano lessons". |
| A task row | Its title, due date, priority and whether it's done, as [#734](https://github.com/SamuelPinoP/Multi/issues/734) asks, then how many of its subtasks are done, its project, who it's assigned to and its labels: "2 of 5 subtasks done, in Home, assigned to Ana, labels Bills and Urgent". A subtask that shows by itself says so after its title: "Book the hotel, subtask of Plan the ski trip". The check ring says "Mark done". |
| The subtasks in a task's sheet | How many are done, as a heading: "Subtasks, 1 of 2 done". Each is a task row, and the field at the end is "Add a subtask". |
| The files in a task's sheet | How many there are, as a heading: "Attachments, 2 files", then the button "Add files", whose menu has "Photos and videos" and "Files" |
| A file on a task or a note | One button with its name, what it is, how big, and what's going on with it: "roses.jpg, JPG image · 2.4 MB", or "Contract.pdf, Waiting for a device that has this file", and "Open", "Play" or "Get it" for a tap. Its ⋯ is a button of its own: "More actions for roses.jpg". |
| The photo and video viewer | "Close", then the name of the file in front and its place, such as "garden.jpg, 2 of 5", said when another one comes in front. A photo says what it is and how big, and TalkBack's actions have "Zoom in" or "Zoom out". |
| The line over a subtask's title | "Subtask of Plan the ski trip", as a button that opens that task |
| A section title on Tasks and Projects | Its name and how many there are, as a heading: "Upcoming, 14 tasks" or "Active, 2 projects". Done, on Tasks, is a button too, "Folded" or "Shown". |
| A project | Its name and its open tasks: "Home, 6 open tasks", and "Edit" for a tap. Its chat is a button of its own: "Open the chat of Home". |
| The day at the top of Home | "Wednesday, Dec 23", as the page's heading, and then what is due: "3 tasks due today and 1 overdue." |
| The work that comes after signing in | "Getting your work…", as soon as it shows, and, when it can't come, "Couldn’t get your work. Try again, button" |
| Adding the phone's work | "Welcome, Ana", as a heading, then each kind with how many: "Tasks, 2". What became of the yes is said when the message shows. |
| An item that is only on this phone | One button with its title and its kind: "Old packing list, Note", and "Open" for a tap. Its Add is a button of its own: "Add Old packing list to my account". |
| Only on this phone, on Home and on the pages that need an account | "Your work is only on this phone", as a heading, then the line on what signing in gives, and the buttons Sign in and, on Home, Not now |
| Home's Now and next | Now and Next are each a heading and a button with all they say: "Now, Send the invoice, top of your list, due today", or "Now, Standup, 24 minutes left, until 10:30 AM", and "Next, in 49 minutes, Design review, 11:00 AM", with "Open" for a tap. The event after it is a button of its own: "Then Dentist, 3:00 PM". Suggested next is a heading, and its button says what it starts: "Start Water the plants" |
| Home's numbers | Each is a button with its number and what its bars show, in AI Multi's words: "Done this week: 6. Tasks completed on each of the last 7 days: Tue 0, Wed 1, Thu 0, Fri 2, Sat 0, Sun 1, Today 2", and "List them" for a tap |
| Home's quick add line | "Quick add a task", so it isn't taken for the AI bar. Its buttons say what they hold: "Due date for the new task: none" and "Priority for the new task: No priority". |
| A goal on Home | Its name and the days done: "Run 3× a week, 1 of 3 days done this week", as a button that opens Weekly Goals |
| A filter button | What it filters and what it shows, such as "Filter by label: Labels: 2" |
| A label in "Edit labels" | Its name and its color: "Bills, Blue", as a button, and "Edit" for a tap |
| The field that finds a label or a project | "Find or create a label" or "Find or create a project" |
| "New project", at the bottom of Projects | "New project" |
| A color swatch | The color's name, such as "Teal", as a radio button |
| A calendar day | For example, "Monday, December 7, today, 2 events, 1 task", then "Selected" when it is. On Goals: "Tuesday, December 8, 1 goal done". |
| An event in the agenda | For example, "Team standup, 10:30 AM, reminder at 10:15 AM, every Monday, at 2 Elm St, with a note". One without a start time says "all day" in its place. |
| An event's start time, in its sheet | "Add a start time" while it has none. Then the time and "Starts (optional)", with "Change the time" for a tap, and a × that says "Clear the start time". |
| A task on the calendar | "Pay the rent, task, due this day". Its ring says "Mark done". |
| A day chip | For example, "Sunday, done", "Monday, today, not done yet", "Tuesday, missed" or "Friday, to come", and "Mark it done or missed" for a tap |
| "+ Goal" | "New goal" |
| A goal's card | One button with its name, the days done and why it matters: "Run 3× a week, 1 of 3 days done, For energy, and to sleep better", and "Edit" for a tap. Days over the target are said too: "4 of 3 days done, 1 over the target". The check is a button of its own, "Mark today done", and so is why it matters when there's more than a line of it, with "Show all of it" or "Show less" for a tap. In a past week, the card is read in one go with its days, and its button says "Delete". |
| How often, in the goal sheet | "Once a week", "Twice a week", "3 times a week" and so on to "Every day", as radio buttons |
| A mindset's card | "Mindset" and its words, or "Tap to view", with "Hide" or "Show" for a tap. Its pencil says "Edit mindset". |
| A message at the bottom | What it says, at once and without moving there: "Task completed, Buy stamps". Then its button, such as "Undo", and "Close message". It can also be closed from TalkBack's actions: "Dismiss". |
| The microphone button | "Speak to type", then "Stop listening" while it listens. TalkBack says "Listening" once the microphone is on, and reads a problem in the listening panel, but not the words, so it doesn't talk over the person. |
| New voice note | "New voice note" |
| "+ Note" | "New note" |
| A note card | One button with the note's title, its text as far as the card shows it, when it was edited, its words and its chips: "Groceries, Milk, eggs, bread, Edited today · 3 words, 2 files", or "Voice note, 36 seconds" for how long one is, and "Select" for a long press. While notes are selected, it's a checkbox that says whether it's checked. Its event chip is a button of its own: "Event · Dentist". |
| The selection bar | "Stop selecting", "3 selected", "Share" and "Delete" |
| The note editor's top bar | "Saved", or "Not saved" when a save fails, said when it changes; "Share"; and "More options", whose menu says when the note was edited, then "Text size" with the one it has, and "Delete note". The five sizes are choices, and it says which is selected. |
| A note's event, under its title | "Event: Tram tour, Fri", with "open the event" for a tap |
| The note editor's tools | "Add files"; "Speak to type", or "Stop listening" while it listens; and "Voice note" |
| The recording page | "Discard", "Stop and save", "Pause" or "Resume", and "Record", as buttons, "Sound" and "Words" as tabs, and the time in words, such as "1 minute 5 seconds". It says "Recording" or "Listening" once the microphone is on, "Paused", who has the microphone, and a problem when it happens, but not the words, so it doesn't talk over the person. |
| The player | "Play the recording" or "Pause the recording", and the slider as "Position in the recording" with where it is, such as "5 seconds of 1 minute 24 seconds". Then "Speed, normal" or "Speed, 1.5 times", with "change it" for a tap, and "More for the sound". In a note with several, the name comes first: "Recording 2 · 3:15 PM". It says "Writing the words…" when that starts. For one that isn't here, "Get the recording", then why: "Recording 2 · 3:15 PM. Not on this phone yet. Tap to get it". For an attached video, "the video" in place of "the recording". |

**Button names:** TalkBack says a button's name, then "button". The name goes on what is in the button, its text or its icon: `clearAndSetSemantics` on the button itself also takes away its click, and TalkBack then reads it as plain text. Material hides the text of its `ExtendedFloatingActionButton`, so there the icon has the name ([#800](https://github.com/SamuelPinoP/Multi/issues/800)).

**Each word once:** TalkBack reads a row's description, then every text in the row. So a description goes on the text it stands for, and TalkBack reads it in that text's place, such as "3 items" for a 3. On the row, both are heard ([#836](https://github.com/SamuelPinoP/Multi/issues/836)). A text that only repeats the name of its row or field, such as a placeholder, is cleared with `clearAndSetSemantics {}`.

**Said without being touched:** TalkBack says a text with a `liveRegion` each time it changes, such as how many results Search has ([#765](https://github.com/SamuelPinoP/Multi/issues/765)). It only looks at the last few changes of a moment, so a text that changes together with a list is often not said: change it alone, a second after the last letter typed, as `SearchScreen` does. Give it a size that stays, such as the page's width, since TalkBack says it again when its size changes. An answer of AI Multi's assistant comes in pieces, so `ChatThread` has TalkBack say all of it at once, when it's over ([#766](https://github.com/SamuelPinoP/Multi/issues/766)).

**Lists that change:** keep one `LazyListState` for a list whose rows change as the person types. With another one, the list no longer tells TalkBack that it scrolls, and TalkBack goes from the last row on the screen back to the top bar ([#765](https://github.com/SamuelPinoP/Multi/issues/765)).

**Font size:** layouts reflow up to 200%. Titles wrap and rows grow, and a segmented control's words and the top bar's stay whole; the tab labels may be shortened, but they never overlap.

**Motion:** "Remove animations" turns off all motion.

**Blur:** "Reduce blur effects" turns off the blur behind a sheet, a dialog or the menu. The scrim stays.

## The mockups

- The images in `docs/design/screens/` are drawn by the HTML in `docs/design/mockups/`: `screens.js` holds the screens and `mockups.css` the look.
- **To change them:**
  1. Edit `screens.js` or `mockups.css`.
  2. Put the fonts in `docs/design/mockups/fonts/`. They aren't in the repository, and `render.sh` says where to get them.
  3. Run `sh docs/design/mockups/render.sh` in Git Bash. It uses headless Microsoft Edge, then shrinks the images with Pillow if it's installed.
- **To look without rendering:** open `docs/design/mockups/index.html` in a browser, which shows all four sheets. Add `?sheet=tabs`, `editors`, `menu` or `ai` to show one.
- The icons are Lucide's (ISC license), as on AI Multi. `icons.js` holds the ones the mockups use. The app's own are the files in `res/drawable/` with Lucide's names, such as `ic_mic.xml`.

## Files

| Path | What it holds |
|---|---|
| `DESIGN.md` | This spec |
| `docs/design/screens/` | The four screen sheets, in light and dark |
| `docs/design/mockups/` | The HTML, CSS and script that draw them, and `render.sh` |
| `app/src/main/java/com/example/multi/ui/theme/` | The theme in code: colors, type, shapes, spacing and motion |
| `app/src/main/res/font/` | Geist and Geist Mono |
| `app/src/main/assets/licenses/Geist-OFL.txt` | Their SIL Open Font License, which ships in the app |
| `app/src/main/assets/licenses/Lucide-ISC.txt` | The license of Lucide's icons, which ships in the app. The icons are the files in `res/drawable/` with Lucide's names, such as `ic_house.xml`. |
| `app/src/main/assets/licenses/Heroicons-MIT.txt` | The license of the icons in the messages, `ic_message_*.xml`, which are Heroicons' as on the web. It ships in the app. |
| `app/src/test/java/com/example/multi/ui/theme/DesignTokensTest.kt` | Checks the code's colors against this file |
| `app/src/test/java/com/example/multi/ui/theme/FontWeightsTest.kt` | Checks that Geist and Geist Mono are drawn in the weight a style asks for |
| `app/src/main/res/values/logo.xml`, `app/src/main/res/color/` | The logo's arrow and colors, and the gradients of its shadow and its light |
| `docs/design/logo.svg` | The logo, for documents and AI Multi |
| `app/src/test/java/com/example/multi/ui/theme/LogoTest.kt` | Checks that every drawing of the logo is the same |
| `app/src/main/java/com/example/multi/ui/components/` | The shared components, such as `MultiCard`, `Pill`, `SectionHeader` and `EmptyCard` |
