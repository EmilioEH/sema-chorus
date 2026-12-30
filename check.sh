#!/usr/bin/env bash
# Does work that starts and stops within a moment close the app? Battery at 6%, as on the Fold on December 30, 2026.
set -uo pipefail
shots=build/update; . ./emulator.sh
adb shell settings put global hide_error_dialogs 0
apk=${1:-first.apk}; adb install $apk; adb shell dumpsys package $app | grep -m1 -o "versionCode=[0-9]*"; adb shell setprop debug.hwui.renderer skiavk
adb shell settings put secure show_ime_with_hard_keyboard 1
cover
adb logcat -c
adb shell dumpsys battery unplug; adb shell dumpsys battery set level 60
adb shell am start -W -n $screen > /dev/null; sees "Tell Sema what to build" 60
tap "Look around with sample projects"
crashed() { adb logcat -d -b crash | grep -E "FATAL|Exception|Process:|at com.emilioeh|signal" | head -12; adb shell dumpsys activity exit-info $app 2>/dev/null | grep -E "reason=|description=|process=" | head -9; }
pid() { adb shell pidof $app | tr -d '\r'; }
echo "=== new work, with the battery at 6%"
adb shell dumpsys battery set level 6; sleep 2; a=$(pid)
tap "Sema"; tap "Ask Sema or start something"; write "Make me an app for packing lists"; tap "Send"; sleep 12; look; shot asked
tap "Just build it"; sleep 8; look; shot low
echo "main process before: $a, now: $(pid)"; crashed
echo "=== the charger goes in and out"
for r in 1 2 3 4; do adb shell 'i=0; while [ $i -lt 25 ]; do dumpsys battery set level 6; dumpsys battery set level 60; i=$((i+1)); done'; sleep 6; echo "round $r: process $(pid)"; [ -n "$(pid)" ] || adb shell am start -W -n $screen > /dev/null; done
shot after; crashed
adb logcat -d | grep -iE "Bringing down service while still waiting|did not then call|ForegroundService" | head
