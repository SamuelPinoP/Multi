#!/usr/bin/env bash
# For a branch that is never merged: the new logo (#871) as a themed icon on the home screen, light and dark.
set -uo pipefail
mkdir -p look; export PYTHONIOENCODING=utf-8
ui() { python3 .github/scripts/ui.py "$@"; }
shot() { adb exec-out screencap -p > "look/$1.png"; echo "$1: $(ui dump | cut -c1-50 | head -30 | tr '\n' '|')"; }
demo() { adb shell am broadcast -a com.android.systemui.demo "$@" > /dev/null; }
home() { adb shell input keyevent HOME; sleep 2; }
adb shell settings put global hide_error_dialogs 1
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb shell settings put global sysui_demo_allowed 1; demo -e command enter; demo -e command clock -e hhmm 0900; demo -e command notifications -e visible false
demo -e command battery -e level 100 -e plugged false; demo -e command network -e wifi show -e level 4 -e mobile hide
home; adb shell input swipe 540 1900 540 400 300; sleep 3
xy=$(ui dump | grep "'AI Multi'" | head -1 | awk '{print $1}'); echo "the icon is at $xy"
adb shell input draganddrop ${xy%,*} ${xy#*,} 540 1250 1500; sleep 3; home; shot "home"
adb shell input swipe 540 900 540 900 1200; sleep 2; ui tap "Wallpaper & style"; sleep 8; ui tap "Home screen"; sleep 3
adb shell input swipe 540 2000 540 700 400; sleep 3
y=$(ui dump | grep "Themed icons" | head -1 | awk '{print $1}' | cut -d, -f2); echo "the switch is at 940,$y"
adb shell input tap 940 $y; sleep 5; shot "style"
home; sleep 3; shot "themed-no"
adb shell cmd uimode night yes; sleep 5; home; shot "themed-yes"
exit 0
