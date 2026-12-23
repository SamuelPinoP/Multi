#!/usr/bin/env bash
# Runs one part of the instrumented tests on the emulator that the CI job has
# started. CI's emulator tests run in PARTS parts at the same time, each on its
# own emulator (ci.yml), and this is part PART of them, counting from 1.
#
# On a pull request, the part first runs its share of the tests that the pull
# request adds or changes (ci_changed_tests.py): once with the app's background
# work late (SlowBackgroundWork.kt), then five times. A test that goes on
# before the app is ready passes on a fast PC, and on CI's slower emulator only
# some of the time: this way it fails on the pull request that brings it, not
# later on master or on someone else's.
#
# Then it runs its share of all the tests, once: the test runner deals them out
# by numShards and shardIndex, so the parts together run every test once.
#
# It stops at the first run that fails, and every run replaces the results of
# the one before, so ci_report.py shows the run that failed, or the last one.
set -euo pipefail

part=${PART:-1}
parts=${PARTS:-1}
runner=-Pandroid.testInstrumentationRunnerArguments

# When another app, such as the home screen, is too slow for this emulator,
# Android says that it isn't responding, over the app under test. The app then
# gets no keyboard, on some emulators for the whole run: a test that failed with
# the keyboard up passed there and failed on the others (#765). With this
# setting Android closes the slow app instead. The broadcast closes a dialog
# that is already open.
adb shell settings put global hide_error_dialogs 1
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS

if [ "${GITHUB_EVENT_NAME:-}" = pull_request ]; then
  # GitHub checks out the pull request merged into its base branch, HEAD^1.
  changed=$(python3 .github/scripts/ci_changed_tests.py --base HEAD^1 --head HEAD --part "$part" --parts "$parts")
  if [ -n "$changed" ]; then
    echo "Part $part's share of the changed tests, with the app's background work late: $changed"
    ./gradlew connectedDebugAndroidTest "$runner.class=$changed" "$runner.listener=com.example.multi.SlowBackgroundWork"
    for run in 1 2 3 4 5; do
      echo "Run $run of 5 of part $part's share of the changed tests"
      ./gradlew connectedDebugAndroidTest "$runner.class=$changed"
    done
  fi
fi

echo "Part $part of $parts of all the tests"
./gradlew connectedDebugAndroidTest "$runner.numShards=$parts" "$runner.shardIndex=$((part - 1))"
