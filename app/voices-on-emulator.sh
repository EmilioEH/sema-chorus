#!/usr/bin/env bash
# "A writes, B checks" inside the app, with both real models, on an emulator. With little memory they have to take turns,
# and with a lot they may both stay loaded. Then Android closes one of them in the middle. Seconds and heat say nothing about the Fold.
set -euo pipefail
shots=build/voices; . ./emulator.sh
of() { adb shell pidof $app:$1 || true; }
said() { python3 - <<'P'
import re,html
s=html.unescape(open('ui.xml',encoding='utf-8',errors='ignore').read())
print('      '+' | '.join(t for t in re.findall(r' text="([^"]{12,})"',s)[-6:]))
P
}
quiet() { local end=$((SECONDS + ${1:-900})); sleep 2; while :; do look; has "Sema is " || has "Looking up" || break; [ $SECONDS -ge $end ] && fail "no answer came"; sleep 2; done; }
ask() { tap "Ask Sema or start something"; write "$1"; tap "Send"; local t=$SECONDS; quiet; echo "answered in about $((SECONDS-t)) s:"; said; shot "answer"; }
# Now and then Android on the emulator never starts the downloads by itself.
nudge() { for j in $(adb shell dumpsys jobscheduler < /dev/null | grep -oE "JOB #u0a?[0-9]+/[0-9-]+.*providers.downloads" | grep -oE "/[0-9-]+" | tr -d / | sort -u); do adb shell cmd jobscheduler run -f com.android.providers.downloads $j < /dev/null || true; done; }
gone() { for i in $(seq 1 240); do look; has "$1" || return 0; [ $((i % 24)) = 0 ] && has "0%, 0.0 GB" && nudge; sleep 10; done; fail "still there: $1"; }
memory() { adb shell cat /proc/meminfo < /dev/null | grep -E "MemTotal|MemAvailable" | tr '\n' ' '; echo; }

adb shell settings put global hide_error_dialogs 1; memory
adb install -r "$1"; adb logcat -c; adb shell setprop debug.hwui.renderer skiavk; adb shell settings put secure show_ime_with_hard_keyboard 1
cover; adb shell am start -W -n $screen > /dev/null
sees "Tell Sema what to build" 60; tap "Look around with sample projects"; tap "Download"; sees "Downloading Gemma 4 E4B" 30
echo "=== the switch, with A not there yet"
tap "Settings"; scroll "A writes, B checks"; tap "A writes, B checks"; adb shell input swipe 600 1500 600 1000 400; sleep 1
sees "Still missing: Qwen3.5 9B"; shot missing; tap "Download Qwen3.5 9B"; sleep 5; look; shot downloading
gone "Still missing"; sees "Sema tries to keep both loaded"; shot ready; back
echo "=== talking"
ask "just watched a squirrel steal an entire bagel"; sees "loading"; memory
echo "processes: talker $(of talker), writer $(of writer)"
ask "What is waiting on me"
ask "Do we need a save button in the recipe box or should it just save by itself"; memory
tap "Settings"; scroll "Free memory now"; grep -oE "text=\"[^\"]*(loaded|Free memory)[^\"]*\"" ui.xml || true; shot settings; back
echo "=== Android closes one of them while they answer"
tap "Ask Sema or start something"; write "my coffee went cold again"; tap "Send"
hit=""; for _ in $(seq 1 60); do for p in writer talker; do id=$(of $p); if [ -n "$id" ]; then timeout 20 adb shell su 0 kill -9 $id && hit=$p; break 2; fi; done; sleep .5; done
echo "closed: ${hit:-nothing}"; [ -n "$hit" ] || fail "nothing to close"
quiet; said; not "didn't work this time"; shot closed
ask "tell me something nice about squirrels"
tap "Settings"; scroll "Free memory now"; grep -oE "text=\"[^\"]*(loaded|Free memory)[^\"]*\"" ui.xml || true; shot settings-after
echo "=== back to B alone"
adb shell input swipe 600 900 600 1300 400; sleep 1; scroll "B alone"; tap "B alone"; back
ask "Thanks, that helped a lot today"; ask "my plants look sad"; not "A wrote it, and B let it through. my"; shot alone
adb logcat -d | grep -q "FATAL EXCEPTION.*" && { adb logcat -d | grep -A30 "FATAL EXCEPTION"; fail "the app crashed"; }
echo "All good."
