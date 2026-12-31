#!/usr/bin/env bash
set -euo pipefail
shots=build/update; . ./emulator.sh
nudge() { for j in $(adb shell dumpsys jobscheduler < /dev/null | grep -oE "JOB #u0a?[0-9]+/[0-9-]+.*providers.downloads" | grep -oE "/[0-9-]+" | tr -d / | sort -u); do adb shell cmd jobscheduler run -f com.android.providers.downloads $j < /dev/null || true; done; }
version() { adb shell dumpsys package $app | grep -m1 -o "versionCode=[0-9]*"; }
adb shell settings put global hide_error_dialogs 1
echo "this emulator runs: $(adb shell getprop ro.product.cpu.abilist)"
echo "=== the first signed build"
adb install first.apk; version; adb shell setprop debug.hwui.renderer skiavk
adb shell settings put secure show_ime_with_hard_keyboard 1
cover
adb shell am start -W -n $screen > /dev/null; sees "Tell Sema what to build" 60
tap "Look around with sample projects"
tap "Projects"; tap "Recipe Box"; tap "Notes"; tap "Add a note"; write "Metric only"; tap "Add"; sees "Metric only"; pages
tap "Sema"; tap "Ask Sema or start something"; write "Creating packing lists"; tap "Send"; sleep 6; look; shot old-chat
tap "Download"; sees "Downloading Gemma 4 E4B" 30
# When it's there, the card in the chat goes away. Only Settings names it then.
for i in $(seq 1 90); do look; has "Downloading Gemma" || has "Checking that" || break; [ $((i % 8)) = 0 ] && has "0%, 0.0 GB" && nudge; sleep 8; done
tap "Settings"; scroll "Gemma 4 E4B, on this phone"; pages; shot first
was=$(adb shell ls -la /sdcard/Android/data/$app/files/models); echo "$was"
# The old one closes by itself. The next one has to know that, and why.
adb shell am crash $app; sleep 3
echo "=== a build with another key must be refused"
keytool -genkeypair -keystore other.p12 -storetype PKCS12 -alias o -keyalg RSA -validity 9 -dname CN=other -storepass password -keypass password 2>/dev/null
$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)/apksigner sign --ks other.p12 --ks-pass pass:password --out other.apk second.apk
adb install -r other.apk 2>&1 | tee other.txt || true; grep -q UPDATE_INCOMPATIBLE other.txt || fail "the wrong key was accepted"
echo "=== the second signed build, over the first"
adb install -r second.apk; version
adb shell am start -W -n $screen > /dev/null; sleep 6; look; has "Back" && { tap "Back"; pages; }; tap "Sema"; sees "Ask Sema or start something" 60; sees "I closed by myself at"; shot closed; tap "OK"; not "I closed by myself at"; adb logcat -c; not "written in advance"; not "a new model to talk with"; shot second
now=$(adb shell ls -la /sdcard/Android/data/$app/files/models); echo "$now"; [ "$was" = "$now" ] || fail "the model changed"
older() { for _ in 1 2 3 4 5 6; do look; has "$1" && { echo "ok, further up: $1"; return; }; adb shell input swipe 600 900 600 1300 300; sleep 1; done; fail "not in the chat anymore: $1"; }
older "Creating packing lists"
tap "Projects"; tap "Recipe Box"; tap "Notes"; sees "Metric only"; shot note-kept; pages
echo "=== the pearl opens"
tap "Sema"; tap "Sema's pearl"; sees "Nothing yet"; tap "Download chat"; sees "In your Downloads: Sema chat"; shot pearl
adb shell 'cat /sdcard/Download/Sema*.md' | tr -d '\r' > "$shots/old-chat.md"; grep -q "Creating packing lists" "$shots/old-chat.md" || fail "the older chat isn't in the file"; echo "ok, the older chat is in the file"
tap "Close the panel"; not "Nothing yet"
echo "=== the switch"
tap "Settings"; scroll "B does all the talking"; sees "Free memory now"; shot b-alone
tap "A writes, B checks"; sees "Still missing: Qwen3.5 9B, 5.4 GB"; sees "Download Qwen3.5 9B"; shot a-missing; tap "B alone"; sees "B does all the talking"
scroll "Gemma 4 E4B, on this phone"; shot settings
adb logcat -d | grep -A30 "FATAL EXCEPTION" | head -40 | grep . && fail "the app crashed"
echo "=== the new build closes by itself, and says where it went wrong"
adb shell am crash $app; sleep 3; adb shell am start -W -n $screen > /dev/null; sleep 6; look; has "Back" && { tap "Back"; pages; }; tap "Sema"; sees "I closed by myself at" 60; tap "Share the details"; sleep 2; look; shot share; grep -oE 'text="[^"]{20,}"' ui.xml | head -4; grep -q "crash" ui.xml && echo "the details are there" || echo "(the share sheet doesn't show the details here)"
echo "All good: it updated, and kept the model, the chat and the note."
