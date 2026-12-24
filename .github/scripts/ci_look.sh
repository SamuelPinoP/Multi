#!/usr/bin/env bash
# For a branch that is never merged (#816): one test again and again on CI's emulators, each time as CI runs it, right after the app is
# installed, with a probe in the app that logs each touch on a sheet.
set -uo pipefail
mkdir -p look
grep '^adb ' .github/scripts/ci_emulator_tests.sh > look/lines.sh; bash -x look/lines.sh
app=app/build/outputs/apk/debug/app-debug.apk; tests=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
runner=com.example.multi.test/androidx.test.runner.AndroidJUnitRunner; slow='-e listener com.example.multi.SlowBackgroundWork'
adb logcat -G 8M
run() { # <name> <options…>
  name=$1; shift
  adb install -r $app > /dev/null; adb install -r -t $tests > /dev/null; adb logcat -c
  adb shell am instrument -w "$@" $runner > "look/$name.txt" 2>&1
  adb logcat -d -v threadtime > "look/$name.log"
  echo "RUN $name: $(grep -E '^OK|^Tests run|^Time' "look/$name.txt" | tr '\r\n' '  ') lost $(grep -c 'RESULT.*LOST' "look/$name.log")"
  if grep -q '^OK' "look/$name.txt"; then grep P816 "look/$name.log" > "look/$name.p816"; rm "look/$name.log"; fi
}
for n in $(seq 1 12); do run "test-$n" $slow -e class 'com.example.multi.AttachmentsTest#aVideoOnATask_playsInTheApp'; done
for n in 1 2 3; do
  run "loop-slow-$n" $slow -e rounds 10 -e class 'com.example.multi.AttachmentsTest#probe816'
  run "loop-fast-$n" -e rounds 30 -e class 'com.example.multi.AttachmentsTest#probe816'
done
exit 0
