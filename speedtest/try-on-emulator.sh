#!/usr/bin/env bash
# Goes through the whole app on an emulator, the way a person would, with a slow download.
# The engine can't run there, so this checks the screens and how the app handles trouble.
set -euo pipefail
app=com.emilioeh.semachorus.test
screen=$app/com.emilioeh.semachorus.speedtest.MainActivity
shots=shots; mkdir -p $shots
files=/sdcard/Android/data/$app/files

# A foldable has two screens, and screencap prints a warning before the picture unless it is told which one.
shot() { adb exec-out screencap -p | python3 -c 'import sys; b=sys.stdin.buffer.read(); sys.stdout.buffer.write(b[b.index(b"\x89PNG"):])' > "$shots/$1.png"; }
look() { adb exec-out uiautomator dump /dev/tty > ui.xml 2>/dev/null || true; }
fail() { echo "FAILED: $1"; grep -o 'text="[^"]*"' ui.xml | grep -v 'text=""' || true; shot failed; exit 1; }
sees() { look; grep -qF "$1" ui.xml || fail "should see: $1"; echo "ok, sees: $1"; }
not() { grep -qF "$1" ui.xml && fail "should not see: $1"; echo "ok, doesn't see: $1"; }
wait_for() { # text, seconds
  local end=$((SECONDS + $2))
  while [ $SECONDS -lt $end ]; do look; grep -qF "$1" ui.xml && { echo "ok, sees: $1"; return; }; sleep 1; done
  fail "waited $2 s for: $1"
}
tap() { # taps the first thing whose text starts with $1, scrolling down once if needed
  for try in 1 2 3; do
    look
    xy=$(python3 - "$1" <<'P'
import re,sys
m=re.search(r'text="'+re.escape(sys.argv[1])+r'[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',open('ui.xml').read())
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else None  # prints nothing when it is not there
P
)
    [ -n "$xy" ] && { adb shell input tap $xy; echo "tapped: $1"; return; }
    adb shell input swipe 900 1500 900 400 300; sleep 1
  done
  fail "nothing to tap: $1"
}
open_app() { adb shell am start -W -n $screen > /dev/null; sleep 2; }

rm -f broken; python3 slow-server.py > server.log 2>&1 & server=$!
trap 'kill $server' EXIT

adb install -r "$1"; adb logcat -c
open_app
sees "Step 1 of 3: get the AI model"; not "Run the test"; shot 1-start

echo "--- a slow download"
tap "Download"
wait_for "% done" 20
size=$(adb shell stat -c %s "$files/practice.bin.part" | tr -d '\r'); echo "The file already looks like $size of 40000000 bytes."
not "Run the test"
wait_for "left." 20; not "Run the test"; not "Ready"; shot 2-downloading
adb shell input keyevent HOME; sleep 3; open_app
sees "Step 1 of 3: downloading"; not "Run the test"
grep -q "sent everything" server.log && fail "the download ended too early for this check"
wait_for "Step 2 of 3: run the test" 180
grep -q "sent everything" server.log || fail "said ready before the whole file was sent"
sees "Run the test"; not "Results"; shot 3-ready

echo "--- stopping a test"
tap "Run the test"
wait_for "Step 2 of 3: testing" 15; not "Results"; not "didn't work"; shot 4-testing
tap "Stop the test"
wait_for "You stopped the test" 20; not "Results"; sees "Run the test"; shot 5-stopped

echo "--- closing the app during a test"
tap "Run the test"; wait_for "Step 2 of 3: testing" 15
adb shell am force-stop $app; open_app
sees "The last test was cut off"; shot 6-cut-off

echo "--- a test that can't work, to the end"
tap "Run the test"
wait_for "Step 3 of 3: send the results" 120; sees "Copy the results"; shot 7-results
grep -o 'text="[^"]*"' ui.xml | grep -v 'text=""' > $shots/words.txt
adb shell am force-stop $app; open_app; sees "Step 3 of 3: send the results"
tap "Copy the results"; sees "Copied"

echo "--- a damaged download"
tap "Delete the model from this phone"; wait_for "Step 1 of 3: get the AI model" 10
touch broken; tap "Download"
wait_for "arrived damaged" 60; not "Run the test"; shot 8-damaged

adb logcat -d | grep -E "AndroidRuntime|FATAL" > $shots/crash.txt || true
grep -q "Process: $app, PID" $shots/crash.txt && fail "the app crashed"
echo "All good."
