#!/usr/bin/env bash
# Runs the instrumented tests on the emulator that the CI job has started.
#
# On a pull request, the test classes that it adds or changes run first: once
# with the app's background work late (SlowBackgroundWork.kt), then five times.
# A test that goes on before the app is ready passes on a fast PC, and on CI's
# slower emulator only some of the time: this way it fails on the pull request
# that brings it, not later on master or on someone else's.
#
# It stops at the first run that fails, and every run replaces the results of
# the one before, so ci_report.py shows the run that failed, or the last one.
set -euo pipefail

if [ "${GITHUB_EVENT_NAME:-}" = pull_request ]; then
  # GitHub checks out the pull request merged into its base branch, HEAD^1.
  changed=$(git diff --name-only --diff-filter=d HEAD^1 HEAD -- 'app/src/androidTest/java/*Test.kt' |
    sed -e 's|^app/src/androidTest/java/||' -e 's|\.kt$||' | tr / . | paste -sd, -)
  if [ -n "$changed" ]; then
    echo "The changed test classes, with the app's background work late: $changed"
    ./gradlew connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=$changed" \
      "-Pandroid.testInstrumentationRunnerArguments.listener=com.example.multi.SlowBackgroundWork"
    for run in 1 2 3 4 5; do
      echo "Run $run of 5 of the changed test classes: $changed"
      ./gradlew connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=$changed"
    done
  fi
fi

./gradlew connectedDebugAndroidTest
