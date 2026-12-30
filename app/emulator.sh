# What both emulator scripts use: looking, tapping and typing the way a person would. Set shots= to a folder first.
app=com.emilioeh.semachorus.preview
screen=$app/com.emilioeh.semachorus.MainActivity
mkdir -p $shots; n=0

shot() { n=$((n+1)); adb exec-out screencap -p | python3 -c 'import sys; b=sys.stdin.buffer.read(); sys.stdout.buffer.write(b[b.index(b"\x89PNG"):])' > "$shots/$(printf %02d $n)-$1.png"; }
look() {
  adb exec-out uiautomator dump /dev/tty > ui.xml 2>/dev/null || true
  # The emulator's own launcher sometimes hangs at the start and puts a message on top of the app. That isn't the app's fault.
  if grep -q "Launcher isn.t responding" ui.xml || grep -q "System UI isn.t responding" ui.xml; then
    echo "(the emulator's launcher hung, waiting)"
    adb shell input tap $(python3 -c 'import re; s=open("ui.xml",errors="ignore").read(); m=re.search(r"text=.Wait.[^>]*?bounds=.\[(\d+),(\d+)\]\[(\d+),(\d+)\]",s); a=list(map(int,m.groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2)'); sleep 3
    adb exec-out uiautomator dump /dev/tty > ui.xml 2>/dev/null || true
  fi
}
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
scroll() { local n=0; while ! { look; has "$1"; }; do adb shell input swipe 600 1400 600 800 400; sleep 1; n=$((n+1)); [ $n -gt 14 ] && fail "can't find: $1"; done; echo "ok, sees: $1"; } # down until it shows
pull() { # drags the thing with this name to a height, wherever it is: a line at the top of the app moves everything down
  look; xy=$(python3 - "$1" <<'P'
import sys,re,xml.etree.ElementTree as E
s=open('ui.xml',encoding='utf-8',errors='ignore').read(); s=s[s.index('<?xml'):s.rindex('</hierarchy>')+12]
hit=[x for x in E.fromstring(s).iter('node') if sys.argv[1] in (x.get('text'),x.get('content-desc'))]
if hit: a,b,c,d=map(int,re.findall(r'\d+',hit[-1].get('bounds'))); print((a+c)//2,(b+d)//2)
P
)
  [ -n "$xy" ] || fail "nothing to pull: $1"
  adb shell input swipe $xy ${xy% *} "$2" "${3:-400}"; sleep 1; echo "pulled: $1"
}
