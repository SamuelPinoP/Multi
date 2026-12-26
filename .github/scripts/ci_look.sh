#!/usr/bin/env bash
# For a branch that is never merged (#974): how often a change from the test's own thread never reaches the screen, and
# which other tests change what Compose shows from another thread than the main one.
set -uo pipefail
mkdir -p look
grep '^adb ' .github/scripts/ci_emulator_tests.sh > look/lines.sh; bash -x look/lines.sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
run() {
  name=$1; shift; adb logcat -c
  adb shell am instrument -w "$@" com.example.multi.test/androidx.test.runner.AndroidJUnitRunner > "look/$name.txt" 2>&1
  adb logcat -d -v time > "look/$name.log"
  echo "RUN $name: $(grep -E '^OK|^Tests run|^Time' "look/$name.txt" | tr '\r\n' '  ')"
  grep -E '^[0-9]+\) ' "look/$name.txt"; grep -E 'P973|P816W' "look/$name.log" | cut -c1-900
}
C=com.example.multi
run from-the-tests-thread -e class $C.EndedProbeTest#fromTheTestsThread
run on-the-main-thread -e class $C.EndedProbeTest#onTheMainThread
run fixed-late -e class $C.WhoIsSignedInTest -e listener $C.SlowBackgroundWork
run fixed -e class $C.WhoIsSignedInTest
run all-watched -e numShards "$PARTS" -e shardIndex $((PART - 1)) -e notClass $C.EndedProbeTest -e listener $C.BackgroundWritesProbe
exit 0
