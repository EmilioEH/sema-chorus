#!/usr/bin/env bash
app=com.emilioeh.semachorus.preview
adb install -r "$1"; free -m | sed -n 2p
[ "${4:-}" = skiavk ] && adb shell setprop debug.hwui.renderer $4
for i in 1 2 3 4 5 6 7 8; do
  [ $i = 1 ] && adb shell am start -W -n $app/com.emilioeh.semachorus.Stage --es move "$2" --ei dp "$3" --es skip "${5:-x}" | tail -2
  sleep 3; echo "$i alive=$(timeout 5 adb shell echo yes 2>&1 | head -1) qemu_mb=$(ps -eo rss,args | grep '[q]emu-system' | sort -n | tail -1 | awk '{print int($1/1024)}') free=$(free -m | awk 'NR==2{print $7}')"
done
timeout 20 adb shell dumpsys gfxinfo $app | grep -E "Total frames|Janky frames:|percentile" | head -12
timeout 20 adb logcat -d | grep -iE "fatal|OpenGLRenderer|HWUI|skia|GraphicBuffer|EGL" | tail -15
dmesg 2>/dev/null | tail -5; sudo dmesg | tail -8
exit 0
