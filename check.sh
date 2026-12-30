#!/usr/bin/env bash
# Does work that starts and stops within a moment close the app? Battery at 6%, as on the Fold on December 30, 2026.
set -uo pipefail
shots=build/update; . ./emulator.sh
adb shell settings put global hide_error_dialogs 0
apk=${1:-first.apk}; echo "Android $(adb shell getprop ro.build.version.release), $(adb shell getprop ro.build.version.sdk)"; adb install $apk; adb shell dumpsys package $app | grep -m1 -o "versionCode=[0-9]*"; adb shell setprop debug.hwui.renderer skiavk
adb shell settings put secure show_ime_with_hard_keyboard 1
cover
adb logcat -c
adb shell dumpsys battery unplug; adb shell dumpsys battery set level 60
adb shell am start -W -n $screen > /dev/null; sees "Tell Sema what to build" 90
# A stand-in for the model that writes code. The app takes it for the real one, so a real plan starts, as on the Fold.
adb shell am force-stop $app; adb shell mkdir -p /sdcard/Android/data/$app/files/models; adb shell "echo no > /sdcard/Android/data/$app/files/models/Qwen3.5-9B-Q4_0.gguf"
adb shell am start -W -n $screen > /dev/null; sees "Tell Sema what to build" 90; tap "Look around with sample projects"; sees "Ask Sema or start something" 60; sleep 4
crashed() { adb logcat -d -b crash | grep -E "FATAL|Exception|Process:|at com.emilioeh|signal" | head -12; adb shell dumpsys activity exit-info $app 2>/dev/null | grep -E "reason=|description=|process=" | head -9; }
pid() { adb shell pidof $app | tr -d '\r'; }
stop="am startservice --user 0 -n $app/com.emilioeh.semachorus.work.WorkService -a com.emilioeh.semachorus.work.STOP"
start="am startservice --user 0 -n $app/com.emilioeh.semachorus.work.WorkService --es title Work"
adb root; sleep 4; adb wait-for-device
# The app sends both notes itself, one right after the other. Holding the app still for a moment makes sure it reads them only after both are there.
together() { # name, first, second
  adb shell am start -W -n $screen > /dev/null; sleep 5; adb logcat -c; adb logcat -b crash -c; a=$(pid)
  echo "=== $1"; adb shell "kill -STOP $a; $2; $3; sleep 1; kill -CONT $a"; sleep 14
  echo "main process before: $a, now: $(pid)"; crashed; adb logcat -d | grep -iE "did not then call|Bringing down service while" | head -4; adb shell am force-stop $app; }
together "work starts, then stops" "$start" "$stop"
together "work stops, then starts" "$stop" "$start"
together "work starts, nothing after" "$start" true
adb shell am start -W -n $screen > /dev/null; sleep 4; a=$(pid)
echo "=== ten times stop and start in a row"; adb shell "kill -STOP $a; for i in 1 2 3 4 5 6 7 8 9 10; do $stop; $start; done; kill -CONT $a" > /dev/null; sleep 14; echo "main process before: $a, now: $(pid)"; crashed
adb shell dumpsys activity services $app | grep -E "ServiceRecord|isForeground" | head -4
exit 0
