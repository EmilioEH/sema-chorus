#!/usr/bin/env bash
set -euo pipefail
shots=build/update; . ./emulator.sh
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
echo "=== a project that the old build names after nothing"
tap "Sema"; tap "Ask Sema or start something"; write "Ok help me build an app then"; tap "Send"; sees "What should you see first" 30
tap "Ask Sema or start something"; write "Creating packing lists"; tap "Send"; sees "The plan has" 40; shot old-name
tap "Download"; sees "Downloading Gemma 4 E2B"
for _ in $(seq 1 60); do look; has "Gemma 4 E2B, on this phone" && break; sleep 12; done
sees "Gemma 4 E2B, on this phone"; shot first
was=$(adb shell ls -la /sdcard/Android/data/$app/files/models); echo "$was"
echo "=== a build with another key must be refused"
keytool -genkeypair -keystore other.p12 -storetype PKCS12 -alias o -keyalg RSA -validity 9 -dname CN=other -storepass password -keypass password 2>/dev/null
$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)/apksigner sign --ks other.p12 --ks-pass pass:password --out other.apk second.apk
adb install -r other.apk 2>&1 | tee other.txt || true; grep -q UPDATE_INCOMPATIBLE other.txt || fail "the wrong key was accepted"
echo "=== the second signed build, over the first"
adb install -r second.apk; version
adb shell am start -W -n $screen > /dev/null; sees "Gemma 4 E2B, on this phone" 60; shot second
now=$(adb shell ls -la /sdcard/Android/data/$app/files/models); echo "$now"; [ "$was" = "$now" ] || fail "the model changed"
tap "Projects"; tap "Recipe Box"; tap "Notes"; sees "Metric only"; shot note-kept
pages; tap "Projects"; sees "Packing lists"; not "Ok help me build"; tap "Packing lists"; sleep 1; not "Ok help me build an app then ·"; shot new-name
echo "All good: it updated and kept the note and the model."
echo "=== extra: does the phone's own engine answer here?"
pages; tap "Sema"; tap "Ask Sema or start something"; write "my coffee went cold again"; tap "Send"
for _ in $(seq 1 180); do look; has "Sema is " || break; sleep 5; done; shot answer
echo "on the screen:"; grep -oE ' text="[^"]{8,}"' ui.xml
adb logcat -d | grep -iE "SIGILL|Fatal signal|libggml|libllama|libsematalk" | grep -v "Punching" | tail -8 | cut -c1-200 || true
has "stopped" && fail "x"; has "talking model" && fail "the phone's engine did not work"; echo "The phone's own engine answered."
echo "=== deleting the model"
tap "Settings"; sees "Talks with you"; tap "Delete it"; sees "Delete Gemma 4 E2B?"; LOW=1 tap "Delete it"; sees "Download"
adb shell ls -la /sdcard/Android/data/$app/files/models; pages; tap "Sema"; sees "written in advance"; echo "Deleted."
