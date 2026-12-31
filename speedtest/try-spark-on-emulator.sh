#!/usr/bin/env bash
# Goes through the Spark test app on an emulator. The engine can't run there, so this checks the screens and the way around trouble.
set -euo pipefail
app=com.emilioeh.semachorus.spark; shots=shots; mkdir -p $shots
shot() { adb exec-out screencap -p | python3 -c 'import sys; b=sys.stdin.buffer.read(); sys.stdout.buffer.write(b[b.index(b"\x89PNG"):])' > "$shots/$1.png"; }
look() { adb exec-out uiautomator dump /dev/tty > ui.xml 2>/dev/null || true; }
fail() { echo "FAILED: $1"; grep -o 'text="[^"]*"' ui.xml | grep -v 'text=""' || true; shot failed; adb logcat -d | grep -E "AndroidRuntime|FATAL" | tail -20; exit 1; }
wait_for() { local end=$((SECONDS + $2)); while [ $SECONDS -lt $end ]; do look; grep -qF "$1" ui.xml && { echo "ok, sees: $1"; return; }; sleep 1; done; fail "waited $2 s for: $1"; }
tap() {
  local xy=""
  for try in 1 2 3 4; do
  look
  xy=$(python3 -c 'import re,sys; m=re.search(r"text=\""+re.escape(sys.argv[1])+r"[^\"]*\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",open("ui.xml").read()); print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else None' "$1")
  [ -n "$xy" ] && break; sleep 1; done
  [ -n "$xy" ] || fail "nothing to tap: $1"; adb shell input tap $xy; echo "tapped: $1"
}
open_app() { adb shell am start -W -n $app/com.emilioeh.semachorus.speedtest.SparkActivity > /dev/null; sleep 2; }
python3 slow-server.py > server.log 2>&1 & server=$!; trap 'kill $server' EXIT
adb install -r "$1"; open_app
wait_for "Get Qwen" 10; grep -qF "Download 40 MB" ui.xml || fail "the button should say how big it is"; shot 1-start
tap "Download"; wait_for "Downloading" 10; sleep 4; shot 2-downloading
tap "Pause"; wait_for "Go on downloading" 10; shot 3-paused
tap "Go on downloading"; wait_for "Ready to test" 200; shot 4-ready
tap "Start the test"; sleep 1; look; shot 5-testing
wait_for "Copy it instead" 200; shot 6-result
grep -qF "It never got that far" ui.xml || fail "should say that it never got that far"
adb shell am force-stop $app; open_app; wait_for "Copy it instead" 10
tap "Copy it instead"; sleep 1; shot 7-copied
 adb logcat -d | grep -E "FATAL EXCEPTION" && fail "it crashed" || echo "no crash"
