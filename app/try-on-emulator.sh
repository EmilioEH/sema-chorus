#!/usr/bin/env bash
# Uses the app the way a person would: from asking for something to keeping a build, folding the phone on the way.
# The emulator gets the Fold 8's two real screen sizes, one after the other, while the app is running.
set -euo pipefail
shots=build/walk; . ./emulator.sh

# A slow start can make the launcher say it "isn't responding", on top of the app. Crashes are still found in the log.
adb shell settings put global hide_error_dialogs 1
adb install -r "$1"; adb logcat -c
# The emulator's software OpenGL freezes the whole emulator while the pearl moves. The same drawing runs fine through
# Vulkan and on two other software renderers (checked December 29, 2026), so the walk uses Vulkan.
adb shell setprop debug.hwui.renderer skiavk
# The emulator starts with animations off. The pearl has to move here, as it does on a phone.
moving() { for a in animator_duration_scale transition_animation_scale window_animation_scale; do adb shell settings put global $a $1; done; }
moving 1
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell settings put system user_rotation 0; adb shell settings put system accelerometer_rotation 0
cover
adb shell am start -W -n $screen > /dev/null
sees "Tell Sema what to build" 30; shot welcome
tap "Look around with sample projects"; sees "Ask Sema or start something"; shot sema
tap "Projects"; sees "New project"; shot projects; tap "Inbox"; sees "Needs you"; not "Ask Sema or start something"; shot inbox

echo "=== review a build: try first, decide after"
tap "Try it"; sees "Install and try it"; not "Keep it"; shot build
tap "Install and try it"; sees "Pretend build"; sees "Streak"; tap "Read"; sees "5 days"; shot trying
tap "Done"; sees "How did it look?"; sees "Keep it"; shot decide
tap "Fix the bars"; tap "Undo"; sees "Dark mode is ready to try"
tap "Sema"
echo "=== ask for something new, in words"
tap "Ask Sema or start something"; write "Add a weekly summary"; sees "Add a weekly summary"; shot typing
unfold; sees "Add a weekly summary"; sees "Projects"; shot typing-unfolded
cover; sees "Add a weekly summary"
tap "Send"; sees "Where should this go?"; shot where
LOW=1 tap "Recipe Box"; sees "Which screen matters most"; shot question-in-chat
tap "Both"; sees "The plan has 5 steps" 20
unfold; sees "The plan has 5 steps"; shot sema-unfolded; tap "Read"; sees "What you get"; sees "Made for both screens"; shot plan-unfolded
tap "Start"; sees "Started"
cover; pages; tap "Projects"; tap "Recipe Box"; sees "Add a weekly summary"; shot working
tap "Answer" 30; sees "Where should it open from?"; shot job-question
unfold; sees "Where should it open from?"; tap "Settings"; shot answered-unfolded
cover
tap "Try it" 60; sees "Long names get cut off"; tap "Install and try it"; sees "Another one" 10; shot trying-list; tap "Done"
sees "Fix the names"; tap "Fix the names"
tap "Try it" 60; sees "Long names now fit"; tap "Install and try it"; sees "Another one" 10; shot trying-fixed; tap "Done"
sees "Change something"; tap "Keep it"; sees "Kept"; shot kept; pages
echo "=== asking while it works: the answer waits for the step"
# With "Remove animations" on, so this also shows the still pearl. A moving one slows the emulator down so much that
# the step is over before the message can be read.
moving 0
tap "Projects"; tap "Sema Chorus"; tap "Direct Sema Chorus"; write "How is it going"; adb shell input keyevent BACK; sleep 1
tap "Read"; tap "Start"; tap "Send"; shot asked-while-working; sees "I can work or talk"
sees "steps are done" 30; shot answered
unfold; shot chat-beside; cover; back; moving 1
unfold; sees "First test app"; shot team-unfolded; cover; pages
tap "Projects"; tap "Recipe Box"
echo "=== the rest"
tap "Plan"; sees "Add a weekly summary"; shot plan-tab; tap "Notes"; tap "Add a note"; write "Metric only"; tap "Add"; sees "Metric only"; back; shot notes
pages; tap "Settings"; sees "Who does a new job"; tap "Light"; shot settings-light; tap "Dark"
scroll "The battery is low"; tap "The phone gets too hot"; sees "too hot. Work is paused"; shot hot; tap "The phone gets too hot"
back; tap "Projects"; tap "New project"; tap "A pantry tracker that warns me before food goes bad"; shot new-project
back; sees "New project"; back; tap "Projects"; tap "Recipe Box"; tap "Notes"; sees "Metric only"
echo "=== the chat: pull it up for the history, down to close"
tap "Open the chat, new message"; sees "Reply to Sema"; shot chat-half
pull "Chat" 200; shot chat-tall
unfold; sees "Reply to Sema"; cover; sees "Reply to Sema"
pull "Chat" 1800 300; sees "Direct Recipe Box"; not "Reply to Sema"
echo "=== closing the app keeps everything"
sleep 1; adb shell am force-stop $app; adb shell am start -W -n $screen > /dev/null; sees "Metric only"; shot back-again; pages
echo "=== starting with nothing"
tap "Settings"; scroll "Sema Chorus 0"; tap "Start over"; tap "Start over"
tap "Start empty"; sees "Say what to build"; shot empty; tap "Inbox"; sees "Nothing here yet"; tap "Sema"
echo "=== the pearl while it thinks"
tap "Ask Sema or start something"; write "Build me a pantry tracker"; adb shell dumpsys gfxinfo $app reset > /dev/null; tap "Send"; for i in 1 2 3; do shot thinking; done; sees "What should you see first"; shot first-project
tap "Sema's pearl"; sees "Nothing yet"; shot pearl-open
echo "=== the chat as a file in Downloads"
adb shell "rm -f /sdcard/Download/Sema*"
tap "Download chat"; sees "In your Downloads: Sema chat"; shot chat-saved; tap "Download chat"; sleep 2
[ "$(adb shell 'ls /sdcard/Download | grep -c "^Sema chat.*[.]md$"' | tr -d '\r')" = 1 ] || { echo "Not one file in Downloads:"; adb shell ls -l /sdcard/Download; exit 1; }
adb shell 'cat /sdcard/Download/Sema*.md' | tr -d '\r' > "$shots/chat.md"; cat "$shots/chat.md"
grep -q "^# A chat with Sema" "$shots/chat.md" && grep -q "Build me a pantry tracker" "$shots/chat.md" && grep -q "^### Sema, " "$shots/chat.md"
tap "Share"; sleep 3; shot chat-share; sees "Sema chat, "; adb shell dumpsys activity activities | grep -qi "chooser\|resolver" || { echo "Nothing to share with came up"; exit 1; }; back; sees "Nothing yet"
tap "Close the panel"; not "Nothing yet"
adb shell dumpsys gfxinfo $app framestats > frames.txt || true
python3 - <<'P' || true
import statistics as st
head=None; rows=[]
for l in open('frames.txt'):
    c=l.strip().split(',')
    if l.startswith('Flags,'): head=c
    elif head and len(c)==len(head) and c[0]=='0': rows.append(dict(zip(head,map(lambda v:int(v or 0),c))))
ms=sorted((r['SyncQueued']-r['DrawStart'])/1e6 for r in rows)
if ms: print(f"The app's own drawing work per frame, on this slow computer: middle {st.median(ms):.2f} ms, slowest {ms[-1]:.2f} ms, {len(ms)} frames")
P
echo "=== a low battery: Sema says so in the chat, waits, and goes on with the charger"
# On December 30, 2026, build 107 closed on the real Fold right after this tap, with the battery at 6%.
moving 0; pid() { adb shell pidof $app | tr -d '\r'; }
adb shell dumpsys battery unplug; adb shell dumpsys battery set level 6; sleep 2; was=$(pid)
LOW=1 tap "Just build it"; sees "I can't build yet" 20; not "waits until you plug in"; [ "$(pid)" = "$was" ] || fail "the app closed and opened again"; shot no-coder
echo "=== the same with a model that writes code, so that a real plan starts. This one is a stand-in that can't be loaded"
models=/sdcard/Android/data/$app/files/models; adb shell mkdir -p $models; adb shell "echo no > $models/Qwen3.5-9B-Q4_0.gguf"
sleep 1; adb shell am force-stop $app; adb shell am start -W -n $screen > /dev/null; tap "Sema"
tap "Ask Sema or start something"; write "Make me an app for packing lists"; tap "Send"; sleep 8; sees "What should you see first" 20; was=$(pid)
LOW=1 tap "Just build it"; sees "waits until you plug in" 20; shot low-battery; adb shell dumpsys battery set ac 1
sees "I ran into a problem while writing the plan" 60; [ "$(pid)" = "$was" ] || fail "the app closed and opened again"; shot real-plan
# Setting the screen and the battery back made the emulator drop its connection, three times. It's thrown away after this, so only the crash check is left.
adb logcat -d > last.log 2>&1 || { sleep 5; adb reconnect offline; timeout 60 adb wait-for-device; adb logcat -d > last.log; }
[ -s last.log ] || fail "no log to look for crashes in"
grep -q "FATAL EXCEPTION.*" last.log && { grep -A30 "FATAL EXCEPTION" last.log; fail "the app crashed"; }
echo "All good."
