# Contributing to Multi

The rules for people and AI agents (issues, pull requests, and what needs the
owner's OK) are in [AGENTS.md](AGENTS.md).

## Prerequisites

* JDK 21, such as Eclipse Temurin 21, with `JAVA_HOME` pointing at it. On
  Windows: `winget install EclipseAdoptium.Temurin.21.JDK`.
* The Android SDK with API 35. On Windows it's in `%LOCALAPPDATA%\Android\Sdk`;
  Gradle finds it through `local.properties` or `ANDROID_HOME`.
* Android Studio is optional: building, testing and the emulator work without
  it. Without it, add or update SDK packages with Google's free
  [command-line tools](https://developer.android.com/studio#command-line-tools-only)
  (`sdkmanager`).

## Building & testing from the command line

On Windows, run `.\gradlew.bat` in place of `./gradlew`.

```bash
# Unit tests (fast, no device needed)
./gradlew testDebugUnitTest

# Static analysis
./gradlew lintDebug

# Debug APK -> app/build/outputs/apk/debug/
./gradlew assembleDebug

# Instrumented tests (app/src/androidTest) on a running emulator
./gradlew connectedDebugAndroidTest
```

CI runs all of these on every pull request: see
[Continuous integration](#continuous-integration).

`connectedDebugAndroidTest` installs the app on every connected emulator and
phone and uninstalls it when the tests end, which deletes the app's data
there. Run it on an emulator, with the phone you use the app on unplugged.

Instrumented tests drive the app through Compose's test APIs
(`onNodeWithText(…).performClick()` and the like), which reach the app's views
directly. Don't use Espresso's view actions or key presses (`pressBack()`,
`closeSoftKeyboard()`, `typeText()`): they wait for the app's window to have
the focus, which an emulator doesn't promise, and a key press goes to the
keyboard first while it's opening. For Back, call the activity's
`onBackPressedDispatcher.onBackPressed()`, as `AudioNoteTest` does (#796).

In a test the app opens on its own screens, not on the offer to sign in that a
new phone shows first (#850):
[`SignInOfferAnswered`](app/src/androidTest/java/com/example/multi/SignInOfferAnswered.kt),
which the tests' own `AndroidManifest.xml` gives to the test runner, answers the
offer before every test.

The app keeps what is typed in a sheet or the AI bar, and which sheet is open,
on the phone ([Drafts](ARCHITECTURE.md#drafts)), so the next test would find it
there. A test that opens one keeps drafts in a file of its own, cleared before
each test, as [`DraftsTest`](app/src/androidTest/java/com/example/multi/DraftsTest.kt)
does (#827).

A test also waits for what it sets off before it goes on. CI's emulator is
slower than yours, so a test that doesn't wait passes on your PC and fails on
CI now and then. `waitForIdle()` waits only for Compose:

- A screen opens before it has read the database or a file, so wait for the note
  itself, not only for the screen it's on.
- Android hands a link to an app that is open a moment later: open links with
  `composeRule.openLink(…)`, which waits for that.
- The keyboard tells a text field things on its own, such as which word it
  underlines, and sometimes late. That can put the cursor back where it was
  before the test moved it. So a test that moves the cursor
  (`performTextInputSelection()`) keeps the phone's keyboard out, with
  `WithoutTheKeyboard { … }`.
- The keyboard comes up a moment after a field gets the focus, and moves a
  sheet's buttons up. `performClick()` can then press where a button was. So in a
  test that opens a sheet or a text field, press with `tap()`
  ([`Keyboard.kt`](app/src/androidTest/java/com/example/multi/Keyboard.kt)).
  A test that compares two places there reads both in one `runOnIdle { … }`:
  between two looks, the keyboard moves only the second one (#906).
- After `recreate()`, Compose doesn't know the window's bars or keyboard on CI's
  Android 15: `WindowInsets.isImeVisible` stays true and the bars take no room
  (#908). Android keeps the window there, and makes room for them itself. When it
  makes the activity again for a person, as when the phone changes to dark, the
  window is new and all is right. `MainActivity` has it right in both cases, as
  the app starts over that way after logging out (#909). Another activity in a
  test doesn't.
- A page saves what was typed last as it closes, and that takes a moment. A test
  that reads the database after closing a page waits for it with `waitUntil`.
- A flow that the test itself changes is changed on the main thread
  (`runOnUiThread { … }`), as the app does. From the test's own thread, a change
  now and then never reaches the screen.
- An effect in the app (`LaunchedEffect`, `produceState`) that waits for
  background work does it with
  [`offMainThread(…)`](app/src/main/java/com/example/multi/util/OffMainThread.kt),
  so that it continues on the main thread in a test too. After `withContext(…)`
  alone, it continues in the background there, and what the main thread changes
  at that moment now and then never reaches the screen: a tap did nothing (#816).

The keyboard also covers more of CI's screen than of most others, and a list
draws only its rows on screen. So scroll to a row before you look for it
(`performScrollToNode(…)`), also when yours shows it. `adb shell wm size
1080x2300` leaves a Pixel 6 emulator as little room as CI's has, and `adb shell
wm size reset` undoes it.

CI's emulator has no graphics card, and Android's three buttons at the bottom
instead of the gesture bar. A test that looks at the colors on the screen can
pass on yours and fail there (#972). Start yours with `-gpu
swiftshader_indirect`, and give it the buttons with `adb shell cmd overlay
enable-exclusive --category com.android.internal.systemui.navbar.threebutton`;
`gestural` in place of `threebutton` undoes it.

It also has a hole for the camera that reaches further down than its status bar:
128 px against 63. On a real phone the bar is at least as tall as the hole. So a
test that measures the room at the top goes by both, as the app does
(`systemBars() or displayCutout()`, #915). `adb shell cmd overlay enable
com.android.internal.emulation.pixel_6` gives yours the hole, and `disable` in
place of `enable` undoes it.

Before you open a pull request, run new and changed tests twice: once with
[`SlowBackgroundWork`](app/src/androidTest/java/com/example/multi/SlowBackgroundWork.kt),
which makes the database and the files late, so a test that doesn't wait for
them fails every time, and once without it. CI runs them the same way on the
pull request and then five times more, so a test that fails only now and then
fails there, before it reaches `master`. Repeating them is CI's job, as in
larger projects: on a PC it took about 45 minutes of one session (#814). CI
repeats only the `@Test` functions that the pull request adds or changes, or
their whole class when it changes something they share, such as a helper or
`@Before`, and [shares the work out](#how-the-emulator-tests-are-shared-out)
over 6 to 12 emulators at once (#832, #999).

```bash
./gradlew connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.example.multi.NavigationTest \
  -Pandroid.testInstrumentationRunnerArguments.listener=com.example.multi.SlowBackgroundWork
```

When a test still fails only now and then, find out what came late and let the
test do that itself at the worst moment, so it fails every time. Then fix the
cause. `NavigationTest` does this with the keyboard (#804).

### Lint baseline

Pre-existing lint findings (deprecated APIs, etc.) are recorded in
`app/lint-baseline.xml`. Lint fails the build only on **new** issues. When you
knowingly clear an existing one, regenerate the baseline:

```bash
./gradlew updateLintBaseline
```

Do not add new entries to the baseline to silence your own code.

### Signing in to a local AI Multi

Debug builds connect to the AI Multi on the PC that runs the emulator,
`http://10.0.2.2:3000`, all but the one CI publishes for the owner's phone
([The owner's phone](#the-owners-phone)). Release builds connect to the real
AI Multi, at the address in `app/build.gradle.kts`, and the build stops if that
is empty or isn't https. Never use AI Multi's production site or its previews:
sign in with a debug build, and leave release builds to the owner.

1. In a clone of [AI Multi](https://github.com/SamuelPinoP/AI-Multi-Task-Management),
   follow its README to run it with a local database, with
   `MOBILE_APP_ENABLED="true"` and a `MCP_TOKEN_SECRET` in `.env`, and
   without `APP_BASE_URL`.
2. Add `allowedDevOrigins: ["10.0.2.2"]` to its `next.config.ts`, without
   committing it. Otherwise its pages open on the emulator without their
   scripts.
3. Run `npm run dev`, then tap Sign in with email in Multi: on the screen that
   a new install opens with, or on the one that Sign in opens at the top of
   Home.

Logging in there ends on "This site can't be reached", because the development
server sends the browser to `localhost`. The login worked: go back to Multi and
tap Sign in with email again.

The app offers to sign in only until someone signs in or taps Use it without an
account. To see that screen again, log out, or delete the emulator's data for the
app: `adb shell pm clear com.example.multi`.

**Continue with Google** (#850) shows only while AI Multi offers it. To try it
with your local AI Multi:

1. Set up Google sign-in in its `.env` first, as its `.env.example` says:
   `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET`, of a Web application client in
   a Google Cloud project of your own. It's free.
2. In the same project, make an Android client (Google Auth Platform, Clients)
   for the package name `com.example.multi` and the SHA-1 of your debug key,
   which `./gradlew :app:signingReport` prints. Put its client ID in
   `GOOGLE_ANDROID_CLIENT_IDS` in `.env`. It isn't a secret.
3. Restart `npm run dev`. Its `/.well-known/oauth-authorization-server` now has
   `google_sign_in`.
4. Open Multi on an emulator with Google Play services and a Google account.
   Without an account, Google's own page to add one opens instead of its list.

If the button isn't there, AI Multi doesn't offer it yet; the app looks again
after an hour, or when it starts again. If Multi says "Google sign-in didn't
work", the client's package name or SHA-1 isn't your build's:
`adb logcat -s GoogleAccounts` shows Google's reason. The tests need none of
this: they have stand-ins for AI Multi and for Google.

Sync starts as soon as the phone is signed in
(SamuelPinoP/AI-Multi-Task-Management#688), and the AI bar and the AI page talk
to AI Multi's assistant (#715). With
`AI_PROVIDER="fake"` in AI Multi's `.env`, its assistant answers without a
key and without asking a real model.

### Push messages

AI Multi tells the phone that something changed through Firebase Cloud
Messaging. That needs Firebase's settings for the app, `google-services.json`,
which isn't in the repository. Without it, as in CI's checks, everything builds
and works the same, and the phone just gets no push messages. CI's build for
[the owner's phone](#the-owners-phone) takes it from a secret. To get them in
your own builds:

1. Make a project in the [Firebase console](https://console.firebase.google.com).
   It's free and works without Google Analytics.
2. Add two Android apps to it, one for each of the app's IDs (#745):
   `io.github.samuelpinop.aimulti` (release builds) and `com.example.multi`
   (debug builds, until the app is on Google Play) as the package name.
3. Once both are there, download `google-services.json` into `app/`: one file
   holds the settings of every app in the project. Git ignores it: never
   commit it.
4. Build again, and use an emulator with Google Play services.

A `google-services.json` without the build's ID stops the build. One made
before #745, for `com.example.multi` alone, stops release builds:

```text
No matching client found for package name 'io.github.samuelpinop.aimulti'
```

Add an Android app with the package name it names to the same Firebase
project, then download `google-services.json` again and put it in `app/` in
place of the old one. Or delete the file to build without push messages. On
Windows, Gradle keeps the file open after a build: if Windows says it's in use,
run `./gradlew --stop`, or close Android Studio, first.

Gradle keeps the settings in the `build` folders: if you take the file away
later, run `./gradlew clean` too.

AI Multi sends the messages with a key of the same Firebase project, so a phone
only gets them from an AI Multi that has it
(SamuelPinoP/AI-Multi-Task-Management#689). You can also hand one to a debug
build yourself, with or without the settings. If the app is connected to AI
Multi, it syncs at once:

```bash
adb shell run-as com.example.multi am broadcast --user 0 \
  -n com.example.multi/com.google.firebase.iid.FirebaseInstanceIdReceiver \
  -a com.google.android.c2dm.intent.RECEIVE --es type changed
```

For a new message in a [project's chat](ARCHITECTURE.md#project-chats), end it
with `--es type chat --es projectId <the project's ID>` instead.

## Continuous integration

[`ci.yml`](.github/workflows/ci.yml) runs four checks on every pull request, and
again after a merge [when its code is new](#after-a-merge). Each one shows up on
its own on the pull request, and the emulator tests also show their parts:

| Check | What it runs | It fails when |
| --- | --- | --- |
| **Unit tests** | `testDebugUnitTest`, and the tests of the CI scripts in `.github/scripts` and of the [side-by-side check](#side-by-side-with-the-web) | a unit test fails, or the tests run over 10 minutes because one hangs: the log then shows where each of their threads was; or a CI script's test fails |
| **Android Lint** | `lintDebug` | lint finds an error that isn't in the baseline |
| **Build debug APK** | `assembleDebug` | the app doesn't build, or the database changed without its exported schema in `app/schemas/` (see [Room schema changes](#room-schema-changes)) |
| **Emulator tests (Android 15)** | `connectedDebugAndroidTest` in 6 to 12 parts at once, each on a fresh emulator ([how](#how-the-emulator-tests-are-shared-out)). Together they run every test once. On a pull request, they first run the tests that it adds or changes, once with the app's background work late and then five times. Those are the changed `@Test` functions, or every test of their class when the pull request changes something they share: a helper, `@Before` or `@After`, a rule, a field, or an import that other code uses ([`ci_changed_tests.py`](.github/scripts/ci_changed_tests.py)) | an instrumented test fails, for example because the app crashes at start, or a new or changed one fails in any of its runs, or a test ran less often than it has to, or a part is cancelled or runs out of time |

Each run's summary page lists the test results, those of each part of the
emulator tests on their own, and any new lint findings, and
links the debug APK so you can install a pull request's build on a phone.
Failed tests and lint errors also appear next to their line in the pull
request. Reports and the APK are kept for 14 days. CI runs on GitHub's
runners, which are free for a public repository, and never uses Vercel.

On CI, libraries come from Google's copy of Maven Central first
([`settings.gradle.kts`](settings.gradle.kts)), because Maven Central now and
then turns GitHub's shared runners away (`429 Too Many Requests`). The Android
that Robolectric runs the unit tests on comes the same way, as the
`robolectricAndroid` dependency, so nothing in CI downloads from Maven Central
around Gradle and its cache.

The emulator and its Android come from Google, while the app builds. A download
that comes broken is tried up to three times more
([`ci_get_emulator.sh`](.github/scripts/ci_get_emulator.sh)), and each one shows
as a warning on the run's summary page.

A ruleset on `master`, "Protect master", accepts changes only through pull
requests, blocks force pushes and deleting the branch, and lets a pull request
merge only once all four checks pass. It matches the checks by job name, so
renaming a job in `ci.yml` needs the owner to update the ruleset as well;
otherwise pull requests wait for a check that never reports. The emulator
tests' parts aren't in the ruleset: the job named "Emulator tests (Android 15)"
passes only when all of them do, so adding or removing a part needs no change
there.

### How the emulator tests are shared out

The slowest emulator sets the wait. So before they start, the **Share out the
emulator tests** job decides which part runs what
([`ci_share_tests.py`](.github/scripts/ci_share_tests.py), #999):

- **By time.** Every run that passes keeps how long each test took, in the
  artifact `emulator-test-times`. The job takes the middle one of each test's
  times in the last five runs, and gives every part about as much to do. A new
  test counts as the average of its class.
- **6 to 12 parts.** Only a pull request that repeats many tests gets more than
  six. With its other checks, a run with twelve takes 15 of the
  [20 jobs](https://docs.github.com/en/actions/reference/limits) that GitHub's
  free plan runs at a time, so a second big one waits for machines.
- **Repeats on different emulators.** A changed test runs with the background
  work late on one emulator, then five more times on five. One of those is the
  same emulator right after, so a test that leaves something behind on the phone
  fails too.

The job's summary shows how much each part has to do, and the artifact
`emulator-test-plan` has every name. Which tests run together changes a little
with their times: when one fails only after another, the plan says which ones
ran before it.

No test depends on the script knowing about it. The last part runs everything
that no other part does, and when all have passed, "Emulator tests (Android 15)"
counts how often each test ran, and fails when one ran less often than it has
to. Without times from earlier runs the parts are less even, and that's all.

### After a merge

A pull request's run tests its code merged into `master`. Unless `master` has
moved on since, the merge puts exactly those files there, and CI doesn't test
them a second time (#973):

1. When the emulator tests pass on a pull request, the run writes down the git
   tree that it tested, in the name of an artifact. The tree is a fingerprint of
   the whole repository: it changes with any byte of any file, CI's own included.
2. After the merge, the **Already tested?** job looks for a pull request's run
   that passed all four checks with the same tree
   ([`ci_tested_code.py`](.github/scripts/ci_tested_code.py)). If there is one,
   the merge is published at once.
3. If there isn't, every check runs and has to pass before that. This is so when
   another pull request was merged in between, since the two then come together
   for the first time, when the run was over 14 days ago, and whenever the job
   can't tell.

To run every check on `master` anyway, start CI by hand: **Actions › CI › Run
workflow**. It also fills Gradle's caches, which pull requests only read. GitHub
deletes them after a week without use, and pull requests are slower until then.

## Side by side with the web

The app and [AI Multi's web app](https://github.com/SamuelPinoP/AI-Multi-Task-Management)
are one product, with the same features, behavior and words
([#893](https://github.com/SamuelPinoP/Multi/issues/893)). They don't have to
match to the pixel. One command puts each page of both side by side, so that you
see what's missing and what changed by accident (#896):

```bash
node scripts/side-by-side/run.mjs
```

It starts AI Multi and an emulator on your PC, fills AI Multi with made-up
data, signs both apps in to the same account, and opens the same pages in both
at the same size (412 dp wide), date, theme and text size. For each page it
makes one picture: the web on the left, the app in the middle, and what differs
in red on the right, with the share of pixels that differ. They are in
`build/side-by-side/report`: open its `index.html`. The bars, the keyboard and
whatever else the system draws are left out.

Every run covers the pages of the menu and the tabs, and the sheets for a task,
an event, a note and a project, in light and dark, with data, without any, and
not signed in. A page that one of the apps doesn't have yet shows as missing,
with its issue.

It needs, besides what the app's build needs:

* Node 24, AI Multi's own version.
* PostgreSQL's programs, 16 or later. The check starts a database of its own on
  a free port, and never touches the one that may run on your PC. If it doesn't
  find them, name the folder that has `initdb` in `POSTGRES_BIN`.
* A virtual phone, such as `Multi_Test` or any you made in Android Studio's
  Device Manager. What the check does on it is gone when it stops.

The first run downloads AI Multi's code and its packages into
`build/side-by-side`, and a browser into Playwright's own folder: about 1.5 GB on
the disk. It installs nothing else, and nothing in it reaches AI Multi's real
site, its database or Vercel. A run of every page takes about five minutes, and
the first one about ten.

While you work on a page, run only that one, which takes under a minute:

```bash
node scripts/side-by-side/run.mjs --only home,tasks --theme light
```

`--help` lists the other options, such as `--ai-multi` for a branch, a commit or
a folder of AI Multi that you changed.

### What the numbers are for

They're an alarm for changes that nobody meant to make, not a score to bring
down. [`limits.json`](scripts/side-by-side/limits.json) has one for each page: the
percent of it that may differ, and the commit of AI Multi it was measured with.
The command fails when a page is further apart than that by more than half a
point, which is what two computers can differ in drawing the same letters. Then
look at the page's picture:

* You didn't mean to change that page: find out why it changed, and fix it.
* You did, and it has the web's features, words and order: keep its new number,
  also when it went up, and say why in the pull request.

Commit the new number with your change, also when a page got closer, so that the
alarm stays right:

```bash
node scripts/side-by-side/run.mjs --only home --accept
```

When AI Multi changed since a page was measured, the command names the commit to
compare with, so you can tell whether it was the web or the app that moved.

Two letters are never drawn with the same pixels on the web and on Android, so a
pixel counts as the same when the other picture has its color within one pixel of
the same place. A thing that's in another place, or has another size, shape or
color, counts, even a color so close that nobody sees it. So a page can have
everything that the web's has and still a high number, when it starts a little
higher or lower.

### Adding a page

Add it to [`pages.json`](scripts/side-by-side/pages.json), in the order of the
menu:

```json
{
  "id": "event",
  "name": "An event",
  "states": ["full"],
  "web": { "path": "/events", "steps": [{ "tap": "Design review" }] },
  "app": { "screen": "calendar", "steps": [{ "tap": "Design review" }] }
}
```

* `states`: `full` (made-up data), `empty` (a new account) and `signed-out`.
* `path` is the web's address of the page, and `screen` the app's route of it
  ([`Screen.kt`](app/src/main/java/com/example/multi/ui/navigation/Screen.kt)).
* `steps` are what to do there first: `tap` something by its name, `type` text,
  `scroll` by so many dp, `wait` for some words, or `message` for a message at
  the bottom with these words, which then stays for its picture. The check waits
  for each page by itself: on the web until AI Multi has answered everything
  that the page asked for, and in the app until its database has nothing to do,
  no circle turns and nothing moves. When a step opens another page of the web,
  add a `wait` for words that only that page has, as `task` does. If they don't
  come, the picture counts as one that couldn't be opened, and never gets the
  number of another page.
* `"sounds": true`, for a page with the players of voice notes: the sounds of the
  made-up recordings are on the phone and in the browser then, as silence of the
  right length ([`sound.mjs`](scripts/side-by-side/sound.mjs)). AI Multi itself
  keeps no sounds.
* `"last"`, with the reason, for a page that changes what others show, such as one
  that checks off a task. It comes after them, and the database is put back before
  it. What any other page of the web sends never arrives.
* In place of a page that an app doesn't have, name its issue:
  `"app": { "missing": "https://github.com/SamuelPinoP/Multi/issues/946" }`.
  When you build that page, put its `screen` there.

Then run it with `--only <id> --accept`, look at the picture, and commit both
files. The made-up data is AI Multi's own demo workspace, with what
[`seed.ts`](scripts/side-by-side/seed.ts) adds.

### On CI

It isn't one of the checks that every pull request needs. Start it from the
Actions tab, under **Side by side**, or for a branch with

```bash
gh workflow run side-by-side.yml --ref <branch>
```

The run's summary lists the pages, and its artifact has the pictures. A pull
request that changes the check itself runs it on its own, and the check's tests
with it: one of them needs its browser, which the **Unit tests** check doesn't
have.

## The owner's phone

Every merge to `master` reaches the owner's phone by itself (#822):

1. Once the merged code has passed the four checks, most often already
   [on its pull request](#after-a-merge), the **Publish to the owner's phone**
   job in [`ci.yml`](.github/workflows/ci.yml) builds the debug APK, signed with
   the owner's debug keystore from the `DEBUG_KEYSTORE_BASE64` secret, as version
   `1.0.<run number>`. It publishes it as a
   [GitHub Release](https://github.com/SamuelPinoP/Multi/releases). That takes
   about 4 minutes after the merge, and about 12 when the checks run again.
2. [Obtainium](https://github.com/ImranR98/Obtainium), a free and open-source
   app on the phone, checks the releases and installs the new one. On Android
   12 and later it does that in the background, with no tap, once it has
   installed AI Multi the first time. To get a release at once, open Obtainium
   and pull down to check.

The published APK is the same debug build Android Studio installs, with the app
ID `com.example.multi` and signed with the same key, so it installs over the
app on the phone and keeps its notes, tasks and goals. That's why debug builds
keep the ID from before #745 until the app is on Google Play: to Android a new
ID is another app. An APK signed with any other key can't either: Android would
ask to uninstall AI Multi first, which deletes them. The job checks the APK's
signature before it publishes.

It differs in two things:

* **It connects to the real AI Multi,**
  `https://ai-multi-task-management-vercel.vercel.app`, so the owner can sign
  in, sync and use AI Multi's assistant on the phone (#854). The job gives
  Gradle that address as `-PmultiAiMultiUrl`, and checks that the APK has it
  before it publishes. It must be exactly the `issuer` in AI Multi's
  `/.well-known/oauth-authorization-server`. Release builds have the same
  address (#846), and `AiMultiAddressTest` fails if the two differ. Every other
  debug build, CI's other jobs too, uses the
  [local AI Multi](#signing-in-to-a-local-ai-multi). Only the owner signs in to
  production.
* **It gets AI Multi's [push messages](#push-messages)** (#856), so what
  changes on AI Multi reaches the phone at once. The job puts Firebase's
  settings, from the `GOOGLE_SERVICES_JSON_BASE64` secret, in
  `app/google-services.json`, and checks that the APK has them. Without that
  secret it says so in the run, stays green and publishes a build that syncs at
  all the other moments.

Every release is public, like the code: anyone can download the APK, and read
Firebase's settings in it. Those only say which Firebase project is meant, and
[aren't secret](https://firebase.google.com/docs/projects/api-keys): every app
that uses Firebase has them in its APK. The key that sends the messages never
leaves AI Multi.

Pull requests never publish. Without the `DEBUG_KEYSTORE_BASE64` secret the job
publishes nothing, says so in the run's summary, and stays green.

A build from a PC has version 1, lower than the phone's, so `adb install`
needs `-r -d` to put it on the phone, and only the owner's PC has the key that
the phone accepts. It connects to the local AI Multi, which the phone can't
reach, so tap your picture and log out first. That takes your AI Multi work off
the phone. The next release brings the real AI Multi back, and logging in there
brings back your work.

### One-time setup (owner)

1. Add the keystore as a secret. This reads the file and hands it to `gh`
   without showing it:

   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\.android\debug.keystore")) | gh secret set DEBUG_KEYSTORE_BASE64 --repo SamuelPinoP/Multi
   ```

   Keep a copy of `debug.keystore` somewhere safe outside the repository: a
   secret can't be read back, and without that key the phone's AI Multi can only
   be replaced by uninstalling it.
2. On the phone, install Obtainium from its
   [releases page](https://github.com/ImranR98/Obtainium/releases).
3. In Obtainium, tap **Add App**, enter `https://github.com/SamuelPinoP/Multi`
   and add it. Don't uninstall the app first.
4. Tap the app's **Install** or **Update** once. Android asks to let Obtainium
   install apps, then to update AI Multi.
5. In Obtainium's settings, turn on background updates and pick how often it
   checks.
6. For push messages, add Firebase's settings as a secret too. In the folder of
   the clone whose `app/` has the `google-services.json` from [Push
   messages](#push-messages):

   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\app\google-services.json")) | gh secret set GOOGLE_SERVICES_JSON_BASE64 --repo SamuelPinoP/Multi
   ```

   The next merge to `master` builds with it. Do this again whenever you
   download a new `google-services.json`. If it isn't that file, or doesn't have
   `com.example.multi` in it, the job fails and says so. AI Multi also needs the
   same Firebase project's key: `FIREBASE_SERVICE_ACCOUNT` in its README.

## Room schema changes

`EventDatabase` (`events.db`) holds everyone's notes, events, tasks, labels, projects and goals,
so a schema change must never lose a row:

1. Bump `EventDatabase.LATEST_VERSION`.
2. Write a `Migration(old, new)` in `EventDatabase` and add it to
   `ALL_MIGRATIONS`.
3. Build once. Room exports the new schema to
   `app/schemas/com.example.multi.data.EventDatabase/<version>.json`. Commit it,
   and never edit an exported schema: the migration tests check against it.
4. Add a test to `EventDatabaseMigrationTest` that fills the old version with
   data, migrates it and checks every row.

A new table also gets a `uuid` column with a unique index and an `updatedAt`
column, which only its repository writes: see
[IDs that sync](ARCHITECTURE.md#ids-that-sync-uuid-and-updatedat). If people
can delete its rows, it also gets `deletedAt` and `purged`, and its repository
marks rows deleted instead of removing them: see
[Deletes that sync](ARCHITECTURE.md#deletes-that-sync-deletedat-and-purged).
A table that is part of another's rows, such as `task_labels`, gets none of
these: writing it sets its owner's `updatedAt` instead. Sync's own tables,
`sync_items`, `sync_state` and `apart_items`, get none either, nor does what only
sync writes, such as `project_members`, or a copy of what AI Multi keeps, such as
`chats` and `chat_messages`.

A new column of a note, task, event, label or project stays on the phone, and
sync leaves it as it is. If AI Multi has it too, map it in `SyncKind` and
`PhoneItems`, and add it to AI Multi's API first: see
[Sync with AI Multi](ARCHITECTURE.md#sync-with-ai-multi).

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
* **New features follow MVVM**: a screen's composable renders, `ViewModel` holds state and
  logic, a `Repository` interface owns data access. See [ARCHITECTURE.md](ARCHITECTURE.md).
* No data access from composables or `MainActivity` — go through a repository.
* Every new piece of non-UI logic ships with a unit test. Prefer pure-JVM tests
  with a fake over Robolectric where possible.
* Room schema changes follow [Room schema changes](#room-schema-changes) above.

## Commit messages

Short imperative subject line ("Add notes repository", not "Added"/"Adds").
Reference the area touched when useful ("notes:", "calendar:", "ci:").
