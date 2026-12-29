#!/usr/bin/env bash
# Uses the app the way a person would: from asking for something to keeping a build, folding the phone on the way.
# The emulator gets the Fold 8's two real screen sizes, one after the other, while the app is running.
set -euo pipefail
app=com.emilioeh.semachorus.preview
screen=$app/com.emilioeh.semachorus.MainActivity
shots=build/walk; mkdir -p $shots; n=0

shot() { n=$((n+1)); adb exec-out screencap -p | python3 -c 'import sys; b=sys.stdin.buffer.read(); sys.stdout.buffer.write(b[b.index(b"\x89PNG"):])' > "$shots/$(printf %02d $n)-$1.png"; }
look() { adb exec-out uiautomator dump /dev/tty > ui.xml 2>/dev/null || true; }
fail() { echo "FAILED: $1"; grep -oE '(text|content-desc)="[^"]+"' ui.xml || true; shot failed; adb logcat -d | grep -A30 "FATAL EXCEPTION" || true; exit 1; }
has() { python3 - "$1" <<'P'
import html,sys
sys.exit(0 if sys.argv[1] in html.unescape(open('ui.xml',encoding='utf-8',errors='ignore').read()) else 1)
P
}
sees() { local end=$((SECONDS + ${2:-15})); while :; do look; has "$1" && { echo "ok, sees: $1"; return; }; [ $SECONDS -ge $end ] && fail "should see: $1"; sleep .5; done; }
not() { look; has "$1" && fail "should not see: $1"; echo "ok, doesn't see: $1"; }
tap() { # taps the last thing on the screen with these exact words
  sees "$1" "${2:-15}"
  xy=$(python3 - "$1" <<'P'
import sys,re,xml.etree.ElementTree as E
s=open('ui.xml',encoding='utf-8',errors='ignore').read(); s=s[s.index('<?xml'):s.rindex('</hierarchy>')+12]
hit=[x for x in E.fromstring(s).iter('node') if sys.argv[1] in (x.get('text'),x.get('content-desc'))]
# LOW=1 takes the lowest one instead: a chat lists its newest message first, whatever is on the screen.
if __import__('os').environ.get('LOW'): hit.sort(key=lambda x: int(re.findall(r'\d+',x.get('bounds'))[1]))
if hit: a,b,c,d=map(int,re.findall(r'\d+',hit[-1].get('bounds'))); print((a+c)//2,(b+d)//2)
P
)
  [ -n "$xy" ] || fail "nothing to tap: $1"
  adb shell input tap $xy; echo "tapped: $1"; sleep .7
}
write() { adb shell input text "'${1// /%s}'"; sleep .5; }
cover() { adb shell wm density 480; adb shell wm size 1248x1972; sleep 3; echo "--- folded"; }
unfold() { adb shell wm density 445; adb shell wm size 2448x1848; sleep 3; echo "--- unfolded"; }
pages() { for _ in 1 2 3 4 5; do look; has 'text="Inbox"' && { echo "ok, back at the three pages"; return; }; back; done; fail "no way back to the three pages"; }
back() { adb shell input keyevent BACK; sleep 1; }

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
adb shell input swipe 600 1500 600 400 300; sleep 1; tap "The phone gets too hot"; sees "too hot. Work is paused"; shot hot; tap "The phone gets too hot"
back; tap "Projects"; tap "New project"; tap "A pantry tracker that warns me before food goes bad"; shot new-project
back; sees "New project"; back; tap "Projects"; tap "Recipe Box"; tap "Notes"; sees "Metric only"
echo "=== the chat: pull it up for the history, down to close"
tap "Open the chat, new message"; sees "Reply to Sema"; shot chat-half
adb shell input swipe 624 920 624 200 400; sleep 1; shot chat-tall
unfold; sees "Reply to Sema"; cover; sees "Reply to Sema"
adb shell input swipe 624 170 624 1800 300; sleep 1; sees "Direct Recipe Box"; not "Reply to Sema"
echo "=== closing the app keeps everything"
sleep 1; adb shell am force-stop $app; adb shell am start -W -n $screen > /dev/null; sees "Metric only"; shot back-again; pages
echo "=== starting with nothing"
tap "Settings"; adb shell input swipe 600 1600 600 200 200; sleep 1; tap "Start over"; tap "Start over"
tap "Start empty"; sees "Say what to build"; shot empty; tap "Inbox"; sees "Nothing here yet"; tap "Sema"
echo "=== the pearl while it thinks"
tap "Ask Sema or start something"; write "Build me a pantry tracker"; adb shell dumpsys gfxinfo $app reset > /dev/null; tap "Send"; for i in 1 2 3; do shot thinking; done; sees "What should you see first"; shot first-project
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
adb logcat -d | grep -q "FATAL EXCEPTION.*" && { adb logcat -d | grep -A30 "FATAL EXCEPTION"; fail "the app crashed"; }
adb shell wm size reset; adb shell wm density reset
echo "All good."
