#!/usr/bin/env bash
# Opens the app on an emulator, runs a test with an empty model file and keeps pictures.
# The engine can't run there, so this checks the screens and how the app handles trouble.
set -euo pipefail
app=com.emilioeh.semachorus.speedtest
shots=shots; mkdir -p $shots
# A foldable has two screens, and screencap prints a warning before the picture unless it is told which one.
shot() { adb exec-out screencap -p | python3 -c 'import sys; b=sys.stdin.buffer.read(); sys.stdout.buffer.write(b[b.index(b"\x89PNG"):])' > "$shots/$1.png"; }
tap() { # taps the first button whose text starts with $1
  adb exec-out uiautomator dump /dev/tty > ui.xml || true
  xy=$(python3 - "$1" <<'P'
import re,sys
s=open('ui.xml').read()
m=re.search(r'text="'+re.escape(sys.argv[1])+r'[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s)
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else sys.exit('no button: '+sys.argv[1])
P
)
  adb shell input tap $xy
}
adb install -r "$1"
adb logcat -c
adb shell am start -W -n $app/.MainActivity
sleep 4; shot 1-start
size=$(grep -o 'Q4_0.gguf"), [0-9_]*' app/src/main/java/com/emilioeh/semachorus/speedtest/Plan.kt | head -1 | sed 's/.* //; s/_//g')
adb shell "mkdir -p /sdcard/Android/data/$app/files && truncate -s $size /sdcard/Android/data/$app/files/Qwen3.5-4B-Q4_0.gguf"
adb shell am force-stop $app; adb shell am start -W -n $app/.MainActivity; sleep 3
shot 2-ready
tap "Run the test"
for i in $(seq 60); do
  sleep 3
  adb exec-out uiautomator dump /dev/tty > ui.xml 2>/dev/null || true
  grep -q 'Done. Your results' ui.xml && break
done
sleep 1; shot 3-results
adb logcat -d | grep -E "AndroidRuntime|FATAL" > $shots/crash.txt || true
grep -o 'text="[^"]*"' ui.xml | grep -v 'text=""' > $shots/words.txt; cat $shots/words.txt
grep -q 'Done. Your results' ui.xml
! grep -q "Process: $app, PID" $shots/crash.txt
