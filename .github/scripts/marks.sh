#!/usr/bin/env bash
# For a branch that is never merged: where the logo on the screen differs from its drawing (#871).
set -uo pipefail
mkdir -p look
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
for run in 1 2 3 4; do
  late=; [ $run -gt 2 ] && late='-e listener com.example.multi.SlowBackgroundWork'
  adb logcat -c
  adb shell am instrument -w $late -e class com.example.multi.ui.components.MarkLookTest,com.example.multi.ui.components.MultiMarkTest com.example.multi.test/androidx.test.runner.AndroidJUnitRunner > look/run-$run.txt 2>&1
  adb logcat -d -v raw -s LOOK > look/marks-$run.txt
  adb exec-out screencap -p > look/screen-$run.png
  cat look/run-$run.txt look/marks-$run.txt | cut -c1-600
done
exit 0
