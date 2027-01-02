# House rules

Rules for everyone who works in this repository, people and AI coding agents alike. `CLAUDE.md` loads this file for Claude Code; other agents read it directly.

Multi is becoming the Android app for [AI Multi](https://github.com/SamuelPinoP/AI-Multi-Task-Management), a Next.js and PostgreSQL web app on Vercel's free plan. The app works on its own, and syncs with AI Multi once a person connects it.

## Start here

The work order is [the project that both apps share](https://github.com/users/SamuelPinoP/projects/7) and its epic, [#893](https://github.com/SamuelPinoP/Multi/issues/893): **Now**, then **Next**, then **Later**. Take the first open issue of this repository whose blockers are closed, or the issue the owner names. The open issues of [AI Multi for Android (#725)](https://github.com/SamuelPinoP/Multi/issues/725) that belong to this work are in the project already, each in its place. Other sessions may work at the same time, so check open PRs and branches first.

Each fact has one home: rules here, guides in the docs below, plans and decisions in issues and PRs. Link to it instead of copying it, and keep no handoff, plan or notes files, in the repository or outside it. GitHub wins over any copy.

- Before you set up, build or test, read [CONTRIBUTING.md](CONTRIBUTING.md).
- Before you write code, read [ARCHITECTURE.md](ARCHITECTURE.md): new code follows MVVM + repository.
- Before you change anything people see, read [DESIGN.md](DESIGN.md).
- Before you touch the Room schema, read the Room rules in [CONTRIBUTING.md](CONTRIBUTING.md).

## Rules

- Work the way a strong team would: tickets, reviewed pull requests and tests. The repository is public: never put secrets or personal data in it (keys, tokens, passwords, signing keys, email addresses, or paths from your own machine).
- Free tools only. Ask the owner before a new dependency, a behavior change, renaming anything, a non-additive migration or spending money.
- Never ask for a key, token or password, and never put one in a command, file, PR or issue. When work needs one, or anything else only the owner can give (an account, a dashboard setting, a decision), say so in one line and carry on with what isn't blocked.
- Prove a bug with a failing test before fixing it. Fix causes; never weaken a test. When CI fails, fix the cause; never just rerun it. Don't poll CI.
- The app and the web are one product: the same features, behavior, words and order, but not the same pixels ([what that means](https://github.com/SamuelPinoP/Multi/issues/893)). A missing feature or wrong behavior comes before something that only looks a little different. Whoever changes what people see or can do in the app opens the twin issue in the same session: the same change for the web, in [AI Multi's repository](https://github.com/SamuelPinoP/AI-Multi-Task-Management/issues). Both issues go in [the project](https://github.com/users/SamuelPinoP/projects/7) and link to each other. What #893 leaves different on purpose needs no twin:
  - What only a phone can do: the widget, reminders that ring while the app is closed, sharing with other apps, working offline, the back gesture.
  - What only a browser can do: keyboard shortcuts, browser tabs, the wide layout with its sidebar, offering to install itself.
  - What a phone's browser often can't do: show the words while it records.
  - What the system draws: the status bar, the keyboard, permission questions, the file picker.
  - Small differences in size, spacing, corners, shadows and speed.

## AI Multi and its free plan

AI Multi runs on Vercel's Hobby plan, which allows 4 hours of function CPU in any 30 days. On 2026-12-05 it had used 3 h 16 min, and going over takes the live demo offline.

- Phase 1 uses no Vercel at all: everything runs on the phone.
- Phase 2, connecting to AI Multi, is open: the owner gave the go on 2026-12-12. It may raise AI Multi's Vercel usage a little, and each issue estimates by how much.
- Never test against AI Multi's production site or its Vercel previews, and never sign in or create data there. Run AI Multi on your PC instead; the Android emulator reaches the PC's `127.0.0.1` at `10.0.2.2`.
- The app never checks the server on a timer. It syncs when it opens, a few seconds after the person changes something, when they leave it with something to send, when a Firebase Cloud Messaging push says something changed, and when the phone is online again with something that couldn't go, also while the app is closed ([#998](https://github.com/SamuelPinoP/Multi/issues/998)). It asks only for what changed since its last sync, and changes made close together go in one request, at most one every 10 seconds.
- Server work for the app (its API, sign-in and push) is opened as issues in AI Multi's repository, following its AGENTS.md, and built in AI Multi's own sessions, not here.
- Voice requests go through AI Multi's assistant: no second chatbot and no AI keys in the app.

## Releases

- The app ID, the app's name, and when and where to publish are the owner's decisions.
- The owner creates the signing key. It never goes in the repository, a commit, a log or an issue: builds read it from git-ignored files or CI secrets.
- Every merge to `master` updates the app on the owner's phone: CI's publish job releases it and Obtainium installs it ([how](CONTRIBUTING.md#the-owners-phone)). Keep that job working: a failure there is a CI failure like any other.

## Keep sessions small

Every step resends the whole conversation, so the number of steps and their size are the cost.

- Send long Gradle output to a file and read the summary and the failures.
- Search with `grep`, and read big files by section (`ARCHITECTURE.md` is almost 1,000 lines).
- Batch commands that don't depend on each other into one step.
- Take screenshots only to prove a visible change, and look at each one once.
- Before the end, run the three checks once on the final commit, and again only if the code changes after it.
- Say nothing between steps: see [Quiet while working](#quiet-while-working).
- One issue per session and per pull request.

## Quiet while working

The owner reads two things: what blocks you, and the end-of-session summary. Anything else is text they have to skip, and it's resent on every later step, so it costs tokens too. Sessions have broken this rule even when it was written down, so follow it to the letter.

- Write no text between tool calls, not even one line. Make the call with nothing around it: no "Next I'll…", "Checking…", "Now…", "Red as expected", no recap of what you found, no explanation of a command.
- Show progress only in the app's task list, if it has one, and keep its intro to a few words.
- Write to the owner mid-session only when you're blocked on them, in one or two sentences.
- If the app or a reminder asks for a status update ("the user hasn't heard from you"), answer in at most five words on one line, such as "Testing on the emulator.", then carry on. Never put what you found or decided in that line.
- After a break (the conversation was summarized, a limit stopped you, or the owner said "Try again" or "continue"), go on with a tool call. Don't recap, don't say you're picking up where you left off, and don't re-read what you already have.
- Before you send text, check that it's a blocker or the final summary. If it's neither, delete it, even when a nudge, a summary or a retry seems to invite words.

## Issues

Every issue is a ticket someone else could pick up without asking questions.

- **Templates:** open issues from a template in [`.github/ISSUE_TEMPLATE/`](.github/ISSUE_TEMPLATE): bug, feature, chore or epic. With `gh issue create`, use the same sections.
- **Title:** the problem or the outcome, in plain words.
- **Body:**
  - **Summary:** one or two sentences.
  - **Background:** links to the code, PRs and related issues.
  - **Acceptance criteria:** a checklist someone can test.
  - **Out of scope**, when it prevents a misunderstanding.
  - **Open questions** or **Blocked on:** anything that waits on a decision or on the owner.
  - **Details:** estimate (S, M, L, XL), migration, free-tier impact, related issues.
  - Bugs add steps to reproduce, the expected and actual results, and the Android version and device.
- **Keep the requester's words.** When rewriting someone's issue, keep their text in a collapsed "Original request" block at the end.
- **Labels:**
  - Exactly one `type:` (bug, feature, chore, epic, docs).
  - One or more `area:` (notes, events, goals, calendar, tasks, voice, database, architecture, sync, design, ci, release).
  - Exactly one `priority:` (high, medium, low).
  - `status: needs info` while the issue waits on a decision or on the owner.
- **Size:** one issue fits in one PR. Bigger work is an epic (`type: epic`) whose pieces are sub-issues. Split an issue that bundles unrelated problems, and link the pieces to each other.
- **Owner:** every open issue has an assignee.
- **Closing:**
  - A PR that finishes an issue says `Fixes #N`; one that does part of it says `Part of #N`.
  - Close an issue as soon as the PR that finishes it merges with CI green. The owner tests PRs as they go, so never keep one open for QA. Close an epic once its last piece merges.
  - When closing by hand, start the body with a "Resolution" note naming the PRs and anything left undone. Leftover work gets its own issue, linked from the note.
  - Close dropped work as "not planned".

## Pull requests

- Branch from `master` (`feature/…`, `fix/…`, `chore/…`), or work in your own worktree. Never commit to `master` directly.
- Before you open a PR, look once at the last CI run on `master` (`gh run list --branch master --limit 1`). If it failed, your PR can fail the same way: fix the cause first.
- When an AI agent finishes an issue, it opens a pull request without being asked and marks it ready for review as soon as it's done. It never merges a pull request or turns on auto-merge: merging is the owner's.
- Give the PR a title that says what changes for the user, in plain words.
- Fill in [`.github/pull_request_template.md`](.github/pull_request_template.md):
  - **What & why** in words someone who doesn't read the code can follow, with `Fixes #N` or `Part of #N`.
  - **Testing:** the real numbers from the Gradle runs on the PR's final commit: tests run and failed (`testDebugUnitTest`), lint errors and warnings (`lintDebug`, new ones and those in the baseline), the `assembleDebug` result, and how long they took. Copy them; never round or guess. Name anything you didn't run and why.
  - **Screenshots** for visible changes, in light and dark, and the side-by-side picture that the template asks for, or why there's none.
  - **Manual test notes:** steps a person can follow on a phone, each with the action, the result to expect and what it proves. Cover the main path and at least one edge case or error. Tick the steps you did yourself and say where (emulator and API level, or device), and leave the rest for the reviewer. When nothing in the app changes, give steps that show the change works instead.
  - A Room change names its migration (from which version to which, additive or not) and the test that proves no data is lost.
  - A new dependency or permission is named, with a link to the owner's OK.

## Building

- JDK 21 and Android SDK 35 (see [CONTRIBUTING.md](CONTRIBUTING.md)). Nothing needs Android Studio: use a JDK 21 such as Temurin 21, with `JAVA_HOME` pointing at it.
- On Windows the wrapper is `.\gradlew.bat`; elsewhere `./gradlew`.
- CI runs `testDebugUnitTest`, `lintDebug`, `assembleDebug` and the emulator tests on every pull request, and after a merge when its code hasn't passed yet ([CONTRIBUTING.md](CONTRIBUTING.md#continuous-integration)). Run the first three before you open or update a PR. On an emulator, run only the tests your change can affect, new ones included: CI runs all of them. Run the emulator tests you add or change twice, once with the app's background work late and once without ([how](CONTRIBUTING.md#building--testing-from-the-command-line)). CI repeats them five more times on the PR, so one that fails now and then fails there, before it can fail other people's PRs: find what came late and fix that, never just rerun.

## End of a session

An AI agent ends every session with a short summary for the owner:

- What changed, with the PR links.
- What's next.
- **Still pending:** first what waits on the owner, then what waits on an AI agent, each in plain words the owner can act on without asking.
- Any command the owner must run, each in its own PowerShell block that starts by changing to the project folder.
- Last, the one question that waits on the owner, if there is one.

Anything that must outlast the session goes in an issue, a PR or these docs.
