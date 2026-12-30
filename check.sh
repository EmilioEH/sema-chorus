#!/usr/bin/env bash
set -euo pipefail
shots=build/update; . ./emulator.sh
nudge() { for j in $(adb shell dumpsys jobscheduler < /dev/null | grep -oE "JOB #u0a?[0-9]+/[0-9-]+.*providers.downloads" | grep -oE "/[0-9-]+" | tr -d / | sort -u); do adb shell cmd jobscheduler run -f com.android.providers.downloads $j < /dev/null || true; done; }
version() { adb shell dumpsys package $app | grep -m1 -o "versionCode=[0-9]*"; }
adb shell settings put global hide_error_dialogs 1
echo "this emulator runs: $(adb shell getprop ro.product.cpu.abilist)"
echo "=== build 113 closes by itself, and says where it went wrong"
adb install second.apk; version; adb shell setprop debug.hwui.renderer skiavk; cover
adb shell am start -W -n $screen > /dev/null; sees "Tell Sema what to build" 60; tap "Look around with sample projects"; tap "Sema"; sleep 2
adb shell am crash $app; sleep 3; adb shell am start -W -n $screen > /dev/null; sees "I closed by myself at" 60; shot closed; tap "Share the details"; sleep 4
adb exec-out uiautomator dump /dev/tty > ui.xml 2>/dev/null || true; grep -oE 'text="[^"]{8,}"' ui.xml | head -8; shot share; adb shell input keyevent BACK; sleep 1
adb shell run-as $app cat files/ended.txt 2>/dev/null | head -5 || true
sees "I closed by myself at"; tap "OK"; not "I closed by myself at"
echo "All good."
