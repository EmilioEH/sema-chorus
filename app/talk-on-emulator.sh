#!/usr/bin/env bash
# Downloads the real Gemma 4 E4B inside the app and talks to it, on an emulator. This shows that the parts work together:
# the download, the check, the other process, the words on the screen. It says nothing about speed or heat on the Fold.
set -euo pipefail
shots=build/talk; . ./emulator.sh
talker() { adb shell pidof $app:talker || true; }
quiet() { # waits until Sema is done answering
  local end=$((SECONDS + ${1:-400})); sleep 2
  while :; do look; has "Sema is " || break; [ $SECONDS -ge $end ] && fail "no answer came"; sleep 1; done
}
said() { python3 - <<'P'
import re,html
s=html.unescape(open('ui.xml',encoding='utf-8',errors='ignore').read())
print('      '+' | '.join(t for t in re.findall(r' text="([^"]{12,})"',s)[-5:]))
P
}
# With the model at work, a slow emulator loses the end of a long line of key presses. Then it types the line again.
writes() { for _ in 1 2 3; do write "$1"; sleep 3; look; has "$1" && return; echo "(only a part got typed, once more)"; adb shell input keyevent MOVE_END; adb shell input keyevent $(printf 'DEL %.0s' $(seq ${#1})); sleep 2; done; }
ask() { tap "Ask Sema or start something"; write "$1"; tap "Send"; local t=$SECONDS; shot "asking"; quiet; echo "answered in about $((SECONDS-t)) s:"; said; shot "answer"; }

adb shell settings put global hide_error_dialogs 1
echo "this emulator has $(adb shell nproc) cores and $(adb shell cat /proc/cpuinfo < /dev/null | grep -oE "avx2|avx512f|sse4_2" | sort -u | tr "\n" " ")"
adb install -r "$1"; adb logcat -c
adb shell setprop debug.hwui.renderer skiavk
adb shell settings put secure show_ime_with_hard_keyboard 1
cover
adb shell am start -W -n $screen > /dev/null
sees "Tell Sema what to build" 60; shot welcome
tap "Look around with sample projects"; sees "4.2 GB"; shot not-there-yet
echo "=== the download, with the app closed for a part of it"
tap "Download"; sees "Downloading Gemma 4 E4B"; sleep 6; shot downloading
adb shell am force-stop $app; sleep 5; adb shell am start -W -n $screen > /dev/null; sees "Downloading Gemma 4 E4B" 60
for _ in $(seq 1 60); do look; has "ownload" || has "Checking that" || break; python3 -c 'import re;print("     ",*re.findall(r"text=\"([^\"]*(?:GB|Checking|Wi-Fi|ownload)[^\"]*)",open("ui.xml",errors="ignore").read()))'; sleep 12; done
not "written in advance"; tap "Settings"; scroll "Gemma 4 E4B, on this phone"; back; shot there
echo "=== talking"
ask "What is waiting on me"
adb shell dumpsys meminfo $app:talker | grep -E "TOTAL (PSS|RSS)|TOTAL:" || true
first=$(talker); [ -n "$first" ] || fail "the model has no process of its own"
echo "=== the words grow on the screen, and the pearl shows what Sema did"
tap "Ask Sema or start something"; write "tell me something nice about squirrels"; tap "Send"; lengths=""
end=$((SECONDS + 300)); while [ $SECONDS -lt $end ]; do look; n=$(python3 -c 'import re,html; s=html.unescape(open("ui.xml",encoding="utf-8",errors="ignore").read()); m=re.search(r" text=\"([^\"]*)\"[^>]*content-desc=\"Sema is answering\"",s); print(len(m.group(1)) if m else "")'); [ -n "$n" ] && { lengths="$lengths $n"; [ -z "${grew:-}" ] && { shot growing; grew=1; }; }; has "Sema is " || break; done
echo "letters on the screen while it wrote:$lengths"; [ "$(echo $lengths | tr ' ' '\n' | sort -u | grep -c .)" -ge 2 ] || fail "the words didn't grow"
tap "Sema's pearl"; sees "How I got there"; sees "Wrote an answer"; shot steps; tap "Close the panel"; not "How I got there"
echo "=== today's weather, from the real service"
ask "whats the weather today and what should i wear"; sees "leave your phone"; tap "Look it up"; sees "Which town are you in" 60; ask "Austin"; sees "°"; sees "open-meteo.com"; tap "Sema's pearl"; sees "Got the forecast for Austin"; shot weather-steps; tap "Close the panel"
ask "Thanks"
echo "=== looking into something: notes from the pages, and an answer from the notes"
tap "Ask Sema or start something"; writes "look at a few sources: how do i start growing tomatoes on a balcony"; sees "tomatoes on a balcony" 60; tap "Send"
# The search goes for all sides at once and is over in half a second, so mostly it writes already. The steps have to show the search.
busy() { has "Sema is busy: Searching" || has "Sema is busy: Reading" || has "Sema is busy: Writing it up" || has "Sema is busy: Checking"; }
for _ in $(seq 120); do look; busy && break; sleep 1; done; busy || fail "should see: Searching, Reading, or Writing it up"
 shot looking-into; tap "Sema's pearl"; sees "Split your question up"; sees "Searched"; shot looking-into-steps; tap "Close the panel"; quiet 1100; said; shot looked-into
# A long answer starts at its first line. What stands under it comes when you scroll.
for _ in 1 2 3 4 5; do look; { has "notes from" && has "Copy"; } && break; adb shell input swipe 600 1300 600 600 300; sleep 1; done; sees "notes from"; sees "Copy"; not "See how it"; not "I searched for"; shot looked-into-end
# The button can end up behind the settings button at the top. Then the page goes down a little.
for _ in 1 2 3; do look; has 'text="Open"' && break; adb shell input swipe 600 900 600 1200 400; sleep 1; done
tap "Open"; sees "notes from"; shot notes
not "laptop"; for _ in 1 2 3 4 5 6 7 8; do look; has "Sema wrote each note" && break; not "laptop"; adb shell input swipe 600 1500 600 500 300; sleep 1; done; sees "Sema wrote each note"; shot notes-end; back; tap "Projects"; sees "notes from"; tap "Sema"
echo "=== Android closes the model to free memory"
timeout 20 adb shell su 0 kill -9 $first; sleep 2; [ "$(talker)" != "$first" ] || fail "could not close the model"
ask "What did you find in the dark mode build"
[ "$(talker)" != "$first" ] || fail "the model was not closed"
echo "=== asking for work"
ask "Add a shopping list to the recipe box"; not "Where should this go?"
tap "Projects"; tap "Recipe Box"; tap "Direct Recipe Box"; adb shell input keyevent BACK; sleep 1; tap "Open the chat"; sees "The plan has"; pull "Chat" 200; sees "Add a shopping list to the recipe box" 10; shot recipe-box; back
back; tap "Sema"
echo "=== a new app: questions one at a time, and a name made of what it is for"
ask "Make me an app for packing lists"; sees "Packing"; sees "Just build it"
ask "last week i forgot my charger and had to buy one"
tap "Just build it"; sees "calling it" 60; shot named
echo "=== off topic"
ask "my coffee went cold again"; ask "tell me a joke"
echo "=== an emulator has no AI chip, so the processor did all of this"
tap "Settings"; scroll "It runs on the processor"; sees "Talks with you"; sees "The last answer took"; said; shot processor
echo "=== deleting it"
adb shell input swipe 600 1400 600 900 500; sleep 1
tap "Delete it"; shot delete; tap "Delete it"; sees "Download"
adb shell ls -la /sdcard/Android/data/$app/files/models || true
back; tap "Sema"; sees "written in advance"; shot gone
adb logcat -d | grep -q "FATAL EXCEPTION.*" && { adb logcat -d | grep -A30 "FATAL EXCEPTION"; fail "the app crashed"; }
echo "All good."
