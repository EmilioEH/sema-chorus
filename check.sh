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
adb shell am start -W -n $screen > /dev/null; sees "Gemma 4 E2B, on this phone" 60; sees "a new model to talk with"; shot second
now=$(adb shell ls -la /sdcard/Android/data/$app/files/models); echo "$now"; [ "$was" = "$now" ] || fail "the model changed"
sees "model that writes the code"; sees "Packing lists"
older() { for _ in 1 2 3 4 5; do look; has "$1" && { echo "ok, further up: $1"; return; }; adb shell input swipe 600 900 600 1300 300; sleep 1; done; fail "not in the chat anymore: $1"; }
older "Creating packing lists"
tap "Projects"; tap "Recipe Box"; tap "Notes"; sees "Metric only"; shot note-kept
pages; tap "Projects"; sees "Packing lists"
echo "=== a plan that was never real says what is missing"
tap "Packing lists"; sees "Open Settings"; shot needs-coder; pages
echo "=== the new model, while the old one stays"
tap "Sema"; tap "Download"; sees "Downloading Gemma 4 E4B"; sleep 5; sees "Gemma 4 E2B, on this phone"; shot downloading
for _ in $(seq 1 60); do look; has "Gemma 4 E4B, on this phone" && break; sleep 12; done
sees "Gemma 4 E4B, on this phone"; shot new-model; adb shell ls -la /sdcard/Android/data/$app/files/models
echo "=== the old one can go"
tap "Settings"; sees "Talks with you"
for _ in 1 2 3 4; do has "Delete the old one" && break; adb shell input swipe 600 1400 600 900 500; sleep 1; look; done
sees "Gemma 4 E2B, the one before"; shot both
tap "Delete the old one"; sees "Delete Gemma 4 E2B?"; sees "Your chats and projects stay"; tap "Delete it"; sleep 2; look; not "the one before"
left=$(adb shell ls /sdcard/Android/data/$app/files/models); echo "left: $left"; [ "$left" = "gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf" ] || fail "the wrong file is left"
shot old-gone; back; tap "Sema"; sees "Gemma 4 E4B, on this phone"; older "Creating packing lists"
tap "Projects"; tap "Recipe Box"; tap "Notes"; sees "Metric only"
echo "All good: it updated, switched models, and kept the chat, the projects and the note."
