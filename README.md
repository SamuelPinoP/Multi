# AI Multi for Android

[![CI](https://github.com/SamuelPinoP/Multi/actions/workflows/ci.yml/badge.svg)](https://github.com/SamuelPinoP/Multi/actions/workflows/ci.yml)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-blue.svg)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4.svg)](https://developer.android.com/jetpack/compose)
[![Min SDK 26](https://img.shields.io/badge/minSdk-26-brightgreen.svg)](https://developer.android.com/tools/releases/platforms)

A modern multi-feature productivity hub built with Kotlin and Jetpack Compose,
and the Android app for [AI Multi](https://github.com/SamuelPinoP/AI-Multi-Task-Management):
it works on its own, and syncs with AI Multi once you sign in.

On the phone it's named **AI Multi**, with the app ID `io.github.samuelpinop.aimulti`.
Debug builds keep the old ID, `com.example.multi`, until the app is on Google Play.

Release builds connect to the real AI Multi, `https://ai-multi-task-management-vercel.vercel.app`,
and so does the debug build that CI publishes for the owner's phone. Every other debug build
connects to an AI Multi running on your PC ([how](CONTRIBUTING.md#signing-in-to-a-local-ai-multi)).

AI Multi for Android combines Notes, Tasks with labels and projects, Events, Weekly Goals, and Calendar views into a unified, animated, and theme-adaptive workspace. Built to demonstrate production-level Android development practices including Compose UI, Room persistence, animations, navigation, and modern architecture.

## 🏗 Architecture

The Notes feature follows an **MVVM + repository** design: `NotesDestination` is a
thin Compose renderer, `NotesViewModel` owns state as a single
`StateFlow<NotesUiState>`, and a `NotesRepository` interface abstracts Room so
the ViewModel can be unit-tested against an in-memory fake with no device. A
small `ServiceLocator` wires it together. See **[ARCHITECTURE.md](ARCHITECTURE.md)**
for the diagram and the migration plan for the rest of the app.

Every pull request runs unit tests, Android Lint, a debug build and
the instrumented tests on an Android 15 emulator in
[GitHub Actions](.github/workflows/ci.yml). Contribution guide:
**[CONTRIBUTING.md](CONTRIBUTING.md)**.

✨ Features
🧭 Tabs and a menu

Home, Tasks, Calendar and Projects tabs, each keeping its own screens

A + on every screen for a new task

A menu with every section, also Notes, Weekly Goals, Trash and Settings

Search in the top bar, for the words in your tasks, events, notes and goals

Opens on the screen you left

Light and dark, as the phone or as you choose

## 📸 Screenshots

### Calendar
![Calendar](calendar_agenda.jpg)

### Calendar — Goals
![Calendar Goals](calendar_goals.jpg)

### Weekly Goals
![Weekly Goals](goals_list.png.jpg)

### Weekly Goals — Past weeks
![Past weeks](goals_weekly.jpg)

### Note Editor
![Note Editor](note_editor.jpg)

### Notes List
![Notes List](note_list.jpg)

📝 Notes Workspace

Rich note editor with keyboard-safe scrolling

File and image attachments

Import & export to DOCX, TXT, and PDF

Bulk actions (multi-select delete/restore/move)

Deleted notes stay in the Trash for 30 days, with the deleted events and tasks

🎙 Speech to Text

Speak instead of typing: a microphone in the AI bar on every page, in the note editor and in the task sheet types what you say

Android's own speech recognition, on the phone when it can, in the phone's language

Voice notes: record from the AI bar, the notes list or inside a note, as often as you like, and keep the recording, with what you said as the note's text. Play it back at 1×, 1.5× or 2×, share it, or delete it and keep the words

Signed in to AI Multi, a voice note made on the phone plays on the web and on your other phones, and theirs play here. One that came without its words, such as from a phone's browser, gets them with Write the words, on the phone itself (Android 13 and later)

Recording goes on with the screen off, waits while a call has the microphone, and recordings stay out of Google Drive backups

📅 Events & Scheduling

One Calendar tab with three views: Agenda, Month and Goals

Tasks with a due date, on their day

One sheet to create and edit events: a date or a weekly repeat, a reminder, an address and a note

Configurable local notifications

Map deep links for location-based events

Attach notes to events for richer context

🎯 Weekly Goals

Each goal's week on one card: today checked off in one tap, any day marked done or missed

Past weeks, with how each goal went

Drag-and-drop reordering

Persistent “mindset” cards

Automatic weekly rollover (Sunday-based logic)

Confetti and animations for accomplishments

Tracks daily completions across sessions

🗄 Unified Room Database

One schema powering Notes, Tasks, Events, Weekly Goals, and Trash

Entity mappers for clean data flow

Database migrations included

MVVM architecture with state-driven Compose UI

🛠 Tech Stack

Kotlin 2.0

Jetpack Compose · Material Design 3

MVVM · Repository pattern · `StateFlow` / `collectAsStateWithLifecycle`

Room Database (with migrations)

Coroutines & Flows

Kizitonwose Calendar · Konfetti

JUnit4 · Robolectric · `kotlinx-coroutines-test` (fakes over mocks)

GitHub Actions CI · Android Lint

Git / GitHub (multi-branch workflow)

🚀 Getting Started
Prerequisites

JDK 21, such as Eclipse Temurin 21 (Android Studio is optional)

Android SDK with API 35 (details in [CONTRIBUTING.md](CONTRIBUTING.md))

🔧 Building the App
Using Android Studio

Open the project in Android Studio

Allow dependency syncing

Run the app on a device/emulator

Command Line

Build the debug APK:

./gradlew assembleDebug


Run tests:

./gradlew test


APK output:
app/build/outputs/apk/debug/

🗑 Trash

Deleted notes, events and tasks are in one list for 30 days, unless you restore them or delete them forever earlier. Each shows the days it has left.

📍 Project Link

https://github.com/SamuelPinoP/Multi

