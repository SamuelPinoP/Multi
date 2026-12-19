#!/usr/bin/env bash
# For this branch only, never merged: looks at what SearchTest sees on CI's emulator, again and again.
set -uo pipefail
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
mkdir -p look
five='com.example.multi.SearchTest#withFiveThousandNotes_theResultsKeepUpWithTyping_andAllOfThemCanBeListed'
goal='com.example.multi.SearchTest#aTask_anEvent_andAGoal_openOverTheResults_whichFollowWhatIsSaved'
run() {
  local n=$1; shift
  adb shell rm -f '/sdcard/Android/data/com.example.multi/cache/look-*.png'
  adb logcat -c
  adb shell am instrument -w "$@" com.example.multi.test/androidx.test.runner.AndroidJUnitRunner > "look/run-$n.txt" 2>&1
  adb logcat -d > "look/run-$n.log"
  echo "RUN $n: $(grep -E '^OK|^Tests run|^Time' "look/run-$n.txt" | tr '\r\n' '  ') $(grep -oE 'SearchTest.kt:[0-9]+' "look/run-$n.txt" | tail -1)"
  grep -E 'LOOK +: (before|timeout)' "look/run-$n.log" | sed 's/^.*LOOK *: /    /'
  for s in before timeout; do adb pull "/sdcard/Android/data/com.example.multi/cache/look-$s.png" "look/run-$n-$s.png" > /dev/null 2>&1; done
}
echo "navigation mode: $(adb shell settings get secure navigation_mode), keyboard: $(adb shell settings get secure default_input_method)"
case $PART in
  1 | 2) for n in 1 2 3 4; do run "$n" -e numShards 4 -e shardIndex 1; done ;;
  3) for n in $(seq 1 25); do run "$n" -e class "$goal,$five"; done ;;
  4) for n in $(seq 1 25); do run "$n" -e class "$five"; done ;;
esac
