#!/usr/bin/env bash
# Runs one part of the instrumented tests on the emulator that the CI job has
# started: part PART of the plan in the file PLAN, counting from 1. The parts run
# at the same time, each on its own emulator (ci.yml), and ci_share_tests.py has
# dealt the tests out to them. Which tests ran goes to the file RAN.
#
# On a pull request, a part first runs some of the tests that the pull request
# adds or changes: once with the app's background work late
# (SlowBackgroundWork.kt), then once more. Over all the parts, each changed test
# runs late once and then five more times. A test that goes on before the app is
# ready passes on a fast PC, and on CI's slower emulator only some of the time:
# this way it fails on the pull request that brings it, not later on master or on
# someone else's.
#
# Then the part runs its share of all the tests, once.
#
# It stops at the first round that fails, and every round replaces the results of
# the one before, so ci_report.py shows the round that failed, or the last one.
set -euo pipefail

# When another app, such as the home screen, is too slow for this emulator,
# Android says that it isn't responding, over the app under test. The app then
# gets no keyboard, on some emulators for the whole run: a test that failed with
# the keyboard up passed there and failed on the others (#765). With this
# setting Android closes the slow app instead. The broadcast closes a dialog
# that is already open.
adb shell settings put global hide_error_dialogs 1
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS

python3 .github/scripts/ci_share_tests.py run --plan "$PLAN" --part "$PART" --ran "$RAN"
