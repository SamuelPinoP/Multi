#!/usr/bin/env bash
# For a branch that is never merged: the new logo (#871) in the app, the app list, the start screen, a reminder and as a themed icon.
set -uo pipefail
mkdir -p look; export PYTHONIOENCODING=utf-8
app=com.example.multi
ui() { python3 .github/scripts/ui.py "$@"; }
shot() { adb exec-out screencap -p > "look/$1.png"; echo "$1: $(ui dump | cut -c1-60 | head -12 | tr '\n' '|')"; }
demo() { adb shell am broadcast -a com.android.systemui.demo "$@" > /dev/null; }
home() { adb shell input keyevent HOME; sleep 2; }
applist() { home; adb shell input swipe 540 1900 540 400 300; sleep 3; }
clear_all() { adb shell cmd statusbar expand-notifications; sleep 2; ui tap "Clear all" > /dev/null 2>&1; sleep 1; adb shell cmd statusbar collapse; sleep 1; }

adb shell settings put global hide_error_dialogs 1
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
# The offer to sign in that a new phone opens with is answered, so the app opens on its own screens.
adb shell "run-as $app sh -c 'mkdir -p shared_prefs; echo \"<?xml version=\\\"1.0\\\" encoding=\\\"utf-8\\\" standalone=\\\"yes\\\" ?><map><boolean name=\\\"answered\\\" value=\\\"true\\\" /></map>\" > shared_prefs/ai_multi_offer.xml'"
adb shell settings put global sysui_demo_allowed 1; demo -e command enter; demo -e command clock -e hhmm 0900; demo -e command notifications -e visible false
demo -e command battery -e level 100 -e plugged false; demo -e command network -e wifi show -e level 4 -e mobile hide

for night in no yes; do
  adb shell cmd uimode night $night; sleep 3
  applist; shot "apps-$night"
  xy=$(ui dump | grep "'AI Multi'" | head -1 | awk '{print $1}'); echo "the icon is at $xy"
  # The start screen: pictures one after another while the app starts from its icon.
  adb shell am force-stop $app
  adb shell 'cd /data/local/tmp; rm -f s*.png; for i in 01 02 03 04 05 06 07 08 09 10 11 12; do screencap -p s$i.png; done' &
  sleep 0.4; adb shell input tap ${xy%,*} ${xy#*,}; wait $!
  for i in 01 02 03 04 05 06 07 08 09 10 11 12; do adb pull -q /data/local/tmp/s$i.png "look/start-$night-$i.png" > /dev/null 2>&1; done
  sleep 4; shot "top-$night"
  ui tap "Open the menu"; sleep 2; shot "menu-$night"
  home; clear_all
  adb shell "run-as $app am broadcast --user 0 -n $app/.NotificationReceiver --es event_type event_reminder --es title Dentist --es description 'At 10 in the clinic'"
  sleep 3; adb shell cmd statusbar expand-notifications; sleep 3; shot "reminder-$night"; clear_all
done

# On the home screen, then themed.
adb shell cmd uimode night no; sleep 3; applist
xy=$(ui dump | grep "'AI Multi'" | head -1 | awk '{print $1}')
adb shell input draganddrop ${xy%,*} ${xy#*,} 540 1250 1500; sleep 3; home; shot "home-no"
adb root; sleep 3; adb wait-for-device
for launcher in com.google.android.apps.nexuslauncher com.android.launcher3; do
  adb shell content update --uri content://$launcher.settings/icon_themed --bind boolean_value:b:true 2>&1 | head -3
done
sleep 5; home; shot "themed-no"
adb shell cmd uimode night yes; sleep 4; shot "themed-yes"
adb shell input swipe 540 900 540 900 1200; sleep 2; shot "home-menu"; ui tap "Wallpaper & style"; sleep 8; shot "style-1"
ui tap "Home screen"; sleep 3; adb shell input swipe 540 2000 540 700 400; sleep 3; shot "style-2"
exit 0
