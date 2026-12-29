#!/usr/bin/env bash
# For a branch that is never merged: repeats LoggingOutTest for seven minutes, without MainActivity's fix on the emulators with an odd number.
set -uo pipefail
mkdir -p look
grep '^adb ' .github/scripts/ci_emulator_tests.sh > look/lines.sh; bash -x look/lines.sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -G 16M
unfixed=true; [ $((PART % 2)) = 0 ] && unfixed=false
end=$(( $(date +%s) + 420 )); n=0
while [ "$(date +%s)" -lt $end ]; do
  n=$((n + 1)); adb logcat -c
  late=; [ $((n % 3)) = 0 ] && late='-e listener com.example.multi.SlowBackgroundWork'
  adb shell am instrument -w $late -e unfixed $unfixed -e class com.example.multi.LoggingOutTest com.example.multi.test/androidx.test.runner.AndroidJUnitRunner > "look/run-$n.txt" 2>&1
  adb logcat -d -s PROBE:V TestRunner:I > "look/run-$n.log"
  echo "RUN $n unfixed=$unfixed ${late:+late}: $(grep -E '^OK|^Tests run|^Time' "look/run-$n.txt" | tr '\r\n' '  ')"
  grep -E '^[0-9]+\) |AssertionError|TimeoutException' "look/run-$n.txt" | cut -c1-240; grep PROBE "look/run-$n.log" | sed 's/^.*PROBE *: //' | sort | uniq -c
  if [ "$n" = 1 ]; then
    adb shell am start -W -n com.example.multi/.MainActivity >/dev/null; sleep 3; adb exec-out screencap -p > look/screen.png
  fi
  grep -q '^OK' "look/run-$n.txt" || adb logcat -d > "look/run-$n.full"
done
exit 0
