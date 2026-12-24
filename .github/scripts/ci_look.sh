#!/usr/bin/env bash
# For a branch that is never merged (#816): what the phone's keyboard does to a cursor that a test moves. Parts 1 to 7 with the
# phone's keyboard, 8 to 12 without it.
set -uo pipefail
mkdir -p look
grep '^adb ' .github/scripts/ci_emulator_tests.sh > look/lines.sh; bash -x look/lines.sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
keyboard=phone; [ "$PART" -gt 7 ] && keyboard=none
probe=com.example.multi.ui.voice.CursorProbe
adb logcat -G 16M; adb logcat -c
run() { # name, test, options
  name=$1; test=$2; shift 2
  adb shell am instrument -w "$@" -e keyboard $keyboard -e class "$probe#$test" com.example.multi.test/androidx.test.runner.AndroidJUnitRunner > "look/$name.txt" 2>&1
  adb logcat -d > "look/$name.log"; adb logcat -c
  echo "$name $keyboard: $(grep -E '^OK|^Tests run|^Time' "look/$name.txt" | tr '\r\n' '  ') $(grep -h ComparisonFailure "look/$name.txt" | head -1)"
  grep -E "P816K.*(LOOP|WRONG|B the|B title)" "look/$name.log" | cut -c1-200 | tail -n 12
}
[ $keyboard = phone ] && run a a_theTestPlaysTheKeyboard
for n in 1 2 3; do run b$n b_thePhonesKeyboard_saysItRightAfterTheMove; done
for n in 1 2 3; do run c$n c_again -e seconds 110 -e spread 900 -e seed $((PART * 10 + n)); done
exit 0
