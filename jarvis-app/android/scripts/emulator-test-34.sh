#!/usr/bin/env bash
# JARVIS 3.4.0 on a test phone: the light and the arrow for shortcuts too, jobs done from their own words, a press by eye,
# and what happens when Android takes Screen access away.
# Usage: emulator-test-34.sh <apk> <out-dir>
set -u
APK=$1; OUT=$2; PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd); fail=0
ADB=$(command -v adb); adb() { timeout 90 "$ADB" "$@"; }
calm() { grep -q "isn.t responding" /tmp/ui.xml && { p=$(python3 "$HERE/ui.py" /tmp/ui.xml "Wait") && adb shell input tap $p; sleep 2; }; }
dump() { look; calm && look; }
look() { rm -f /tmp/ui.xml; for i in 1 2 3; do adb shell "rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml" >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 && return; done; echo "<hierarchy/>" > /tmp/ui.xml; }
# Reading the screen this way switches Screen access off for a moment, so nothing is read while JARVIS watches or repeats a job.
where() { dump; python3 "$HERE/ui.py" /tmp/ui.xml "$1"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
miss() { echo "MISSING: $1" | tee -a "$OUT/problems.txt"; fail=1; }
note() { echo "$1" | tee -a "$OUT/notes.txt"; }
tap() { for i in 1 2 3; do dump; if pos=$(python3 "$HERE/ui.py" /tmp/ui.xml "$1"); then adb shell input tap $pos; echo "tapped '$1'"; return 0; fi; sleep 2; done; miss "tap target '$1'"; cp /tmp/ui.xml "$OUT/no-$(echo "$1" | tr -c 'a-zA-Z0-9' '-').xml"; return 1; }
expect() { for i in 1 2 3; do dump; grep -qiE -- "$1" /tmp/ui.xml && { echo "seen: $1"; return 0; }; sleep 2; done; miss "$1"; cp /tmp/ui.xml "$OUT/not-seen-$(echo "$1" | tr -c 'a-zA-Z0-9' '-' | cut -c1-40).xml"; return 1; }
wait_log() { for i in $(seq 1 $2); do adb logcat -d | grep -qE -- "$1" && { echo "log seen after ${i}s: $1"; return 0; }; sleep 1; done; miss "log: $1"; return 1; }
wait_file() { for i in $(seq 1 $3); do grep -qE -- "$1" "$2" && { echo "stand-in got after ${i}s: $1"; return 0; }; sleep 1; done; miss "stand-in: $1"; return 1; }
send() { adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >> "$OUT/test-wake.txt" 2>&1; }
ask() { echo "ask: $1"; send "--es ask '$1'"; }
home() { adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 2; for i in 1 2 3; do dump; grep -q 'content-desc="Your TV"' /tmp/ui.xml && break; adb shell input keyevent 4; sleep 2; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 2; done; sleep 2; }
read W H < <(adb shell wm size | tail -1 | sed -E 's/.*: ([0-9]+)x([0-9]+).*/\1 \2/')
down() { adb shell input swipe $((W/2)) $((H*75/100)) $((W/2)) $((H*35/100)) 350; sleep 1; }
find_tap() { for i in $(seq 1 14); do dump; python3 "$HERE/ui.py" /tmp/ui.xml "$1" >/dev/null && { tap "$1"; return 0; }; down; done; miss "after scrolling: $1"; return 1; }
said() { for i in $(seq 1 ${2:-12}); do dump; grep -qiE -- "$1" /tmp/ui.xml && { echo "said: $1"; return 0; }; sleep 1; done; miss "said: $1"; cp /tmp/ui.xml "$OUT/not-said-$(echo "$1" | tr -c 'a-zA-Z0-9' '-' | cut -c1-40).xml"; return 1; }
bright() { adb shell settings get system screen_brightness | tr -d '\r'; }
front() { adb shell dumpsys activity activities | grep -m1 -E "ResumedActivity"; }

python3 "$HERE/mock-openjarvis.py" 8000 > "$OUT/mock.txt" 2>&1 & MOCK=$!
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell settings put global hide_error_dialogs 1
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; exit 1; }
for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow || true
adb logcat -G 16M >/dev/null 2>&1; adb logcat -c
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 12
clear() { adb logcat -d | grep -E 'Jarvis(Stage|Live|Brain|Needs|Switch)|AndroidRuntime' >> "$OUT/log.txt"; adb logcat -c; }
film() { adb shell "rm -f /sdcard/$1.mp4"; timeout 100 "$ADB" shell "screenrecord --size 540x1200 --bit-rate 8000000 --time-limit $2 /sdcard/$1.mp4" & FILM=$!; sleep 1; }
cut_film() { adb shell pkill -INT screenrecord; wait $FILM 2>/dev/null; sleep 2; adb pull "/sdcard/$1.mp4" "$OUT/$1.mp4" >/dev/null; }
access() { adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; adb shell settings put secure accessibility_enabled 1; sleep 3; }
start_home() { adb shell input keyevent 3; sleep 2; }
thoughts() { grep -c "mock: agent" "$OUT/mock.txt"; }
# One shortcut: the light comes up, says what it is, says how it went, and goes.
shortcut() { clear; start_home; ask "$1"; for i in 1 2 3; do shot $2-$i; done; wait_log "JarvisLive: shown [0-9]+ ms" 6; wait_log "JarvisStage: light on" 3; wait_log "JarvisStage: light off" 60; note "$1: $(adb logcat -d | grep -oE 'shown [0-9]+ ms' | head -1), lights on $(adb logcat -d | grep -c 'light on')"; }
access; send "--es brain 10.0.2.2:8000"; sleep 1

# 1. Shortcuts.
film shortcuts 60
shortcut "open Clock" 10-clock; front | grep -qi "clock" || miss "Clock is open"
shortcut "set an alarm for 6 30 am" 11-alarm
shortcut "volume 40" 12-volume
shortcut "open my notifications" 13-notifications; adb shell input keyevent 4
cut_film shortcuts
# 4.1.0: a page of the phone's Settings is opened by its own door, with no job at all.
shortcut "open the display settings" 15-display; front | grep -qi "Display" || miss "the Display page is open at once ($(front))"
shortcut "battery settings open pannu" 16-battery; front | grep -qi "PowerUsage\|battery" || miss "the Battery page is open at once ($(front))"
shortcut "turn on airplane mode" 14-switch; wait_log "airplane mode on: (Done|Already)" 5; [ "$(adb shell settings get global airplane_mode_on | tr -d '\r')" = 1 ] || miss "airplane mode is on"
adb logcat -d | grep -E "JarvisStage: arrow at" | head -5 >> "$OUT/notes.txt"
ask "turn off airplane mode"; sleep 9; [ "$(adb shell settings get global airplane_mode_on | tr -d '\r')" = 0 ] || miss "airplane mode is off again"

# 2. Jobs done from their own words, with not one thought.
job() { clear; start_home; adb shell am force-stop com.android.settings; sleep 1; a=$(thoughts); ask "$1"; for i in 1 2 3 4 5 6 7 8; do shot $2-$i; adb logcat -d | grep -q "JarvisLive: end" && break; done; wait_log "JarvisLive: straight" 2; wait_log "JarvisLive: end: Finished" 30; note "$1: thoughts $(( $(thoughts) - a )), $(adb logcat -d | grep -oE 'first step [0-9]+ ms' | head -1), $(adb logcat -d | grep -oE 'looked .*' | tail -1)"; [ "$(thoughts)" = "$a" ] || miss "no thought for: $1"; }
film words 60; job "open Settings and open Display" 20-display; sleep 1; dump; cp /tmp/ui.xml "$OUT/display.xml"; grep -q "Screen timeout" /tmp/ui.xml || miss "the Display page is open"; access
adb shell cmd uimode night no >/dev/null; job "open Settings, open Display and turn on Dark theme" 21-dark; adb shell cmd uimode night | tee -a "$OUT/notes.txt" | grep -qi "yes" || miss "the dark theme is on"; cut_film words; adb shell cmd uimode night no >/dev/null
# The words lead as far as they can, and the brain goes on from there.
clear; start_home; a=$(thoughts); ask "open Settings and tap Moon landing"; wait_log "JarvisLive: step 4" 30; sleep 2; [ "$(thoughts)" -gt "$a" ] || miss "the brain goes on when the words aren't enough"; ask "stop"; wait_log "light off" 6

# 3. A press by eye.
send "--es astrabase http://10.0.2.2:8000/v1"; sleep 1; clear; adb shell am start -a android.settings.SETTINGS >/dev/null; sleep 4
send "--es live 'press it by eye' --ez hard true"; shot 30-eye; wait_log "by gesture" 20; wait_log "JarvisLive: end: Finished" 20; shot 31-eye

# 4. Android takes Screen access away: the light still shows for a shortcut, and JARVIS says what happened.
clear; adb shell settings put secure enabled_accessibility_services '""'; adb shell settings put secure accessibility_enabled 0; sleep 10; wait_log "screen access went off" 6
adb shell dumpsys notification --noredact | grep -q "switched off my Screen access" || miss "the note about Screen access"
shortcut "open Contacts" 40-no-access; front | grep -qi "contacts" || miss "Contacts is open"
adb shell input tap $((W/2)) $((H/2)); sleep 1; shot 41-touch-through
access; clear; start_home; ask "open Settings and open Display"; wait_log "JarvisLive: end: Finished" 30; shot 42-back

# What this phone's quick settings hold, so a tile that wasn't found can be told from one that isn't there.
{ adb shell settings get secure sysui_qs_tiles; adb shell cmd statusbar expand-settings; sleep 4; adb exec-out screencap -p > "$OUT/50-panel.png"; dump; python3 - <<'PY'
import re
for m in re.finditer(r'<node [^>]*>', open('/tmp/ui.xml', errors='ignore').read()):
    g=lambda k:(re.search(k+'="([^"]*)"',m[0]) or [0,''])[1]
    if g('clickable')=='true' or 'pager' in g('resource-id') or g('scrollable')=='true': print(g('class'),g('resource-id'),repr(g('text')),repr(g('content-desc')),g('bounds'))
PY
adb shell cmd statusbar collapse; } > "$OUT/panel.txt" 2>&1
adb logcat -d | grep -E "Jarvis(Stage|Live|Brain)" >> "$OUT/log.txt"; adb logcat -d -b crash > "$OUT/crashes.txt"
grep -q "Process: $PKG" "$OUT/crashes.txt" && miss "no crash (see crashes.txt)"
adb logcat -d | grep "ANR in $PKG" | tee -a "$OUT/crashes.txt" | grep -q . && miss "JARVIS never stalls"
kill $MOCK 2>/dev/null
[ $fail = 0 ] && echo "ALL SEEN" | tee "$OUT/RESULT.txt" || { echo "PROBLEMS" | tee "$OUT/RESULT.txt"; cat "$OUT/problems.txt"; }
exit $fail
