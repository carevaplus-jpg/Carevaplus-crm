#!/usr/bin/env bash
# JARVIS 3.2.0 on a test phone, with stand-ins for OpenAI and ElevenLabs: signing in with a plan, handing over,
# a job watched on the screen (light, arrow, question, stop), drawing on the screen, and the live translator.
# Usage: emulator-test-32.sh <apk> <out-dir>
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

python3 "$HERE/mock-openai.py" 8097 10.0.2.2 > "$OUT/openai.txt" 2>&1 & OAI=$!
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
n=0; for who in "Ravi Kumar:5550123" "Ravi Shankar:5550188"; do n=$((n+1))
  adb shell content insert --uri content://com.android.contacts/raw_contacts --bind account_type:n: --bind account_name:n:
  adb shell "content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$n --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:'${who%%:*}'"
  adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$n --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:${who##*:} --bind data2:i:2
done
adb shell cmd alarm set-timezone Asia/Kolkata; adb shell "echo 'chrome --disable-fre --no-default-browser-check --no-first-run --disable-features=PaintPreviewShowOnStartup' > /data/local/tmp/chrome-command-line"; adb shell am set-debug-app --persistent com.android.chrome
# Chrome's very first start on a new phone can drop the page it was asked for and show its own instead, so that start is over before JARVIS needs it.
adb shell monkey -p com.android.chrome -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 15; adb exec-out screencap -p > "$OUT/00-chrome-first.png"; adb shell input keyevent 3; sleep 2

# The test phone's own launcher sometimes stalls; its dialog would cover the app. JARVIS's own crashes are still read from the log.
adb shell settings put global hide_error_dialogs 1
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; exit 1; }
for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS CALL_PHONE READ_CALENDAR; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow || true; adb shell appops set $PKG WRITE_SETTINGS allow || true
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; adb shell settings put secure accessibility_enabled 1
adb shell cmd notification allow_listener $PKG/$PKG.services.NotificationReader
adb logcat -G 16M >/dev/null 2>&1; adb logcat -c
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 9
for i in 1 2 3 4 5 6; do dump; grep -q "Command" /tmp/ui.xml && break; sleep 5; done; sleep 4
# 4.0.0: the character's door stands first in the lower row, so the translator is one swipe along it.
along() { look; grep -q 'content-desc="Live translator"' /tmp/ui.xml && return; set -- $(where "content-desc:My business"); [ $# = 2 ] && adb shell input swipe $((W*85/100)) $2 $((W*15/100)) $2 400; sleep 2; }
shot 01-home; along; expect "Live translator"

M=http://10.0.2.2:8097
film() { adb shell "rm -f /sdcard/$1.mp4"; timeout 100 "$ADB" shell "screenrecord --size 540x1200 --bit-rate 6000000 --time-limit $2 /sdcard/$1.mp4" & FILM=$!; sleep 1; }
cut_film() { adb shell pkill -INT screenrecord; wait $FILM 2>/dev/null; sleep 2; adb pull "/sdcard/$1.mp4" "$OUT/$1.mp4" >/dev/null; }
access() { adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; sleep 2; }
send "--es planbase $M"; send "--es elevenbase $M/v1/mcp"; sleep 1

# 1. Continue with ChatGPT, in the browser and back.
tap "content-desc:Connections"; sleep 3; shot 02-connections; for a in Calendar ChatGPT Claude Gemini; do expect "$a"; done
find_tap "ChatGPT"; sleep 2; shot 03-chatgpt-card; expect "terms for using your plan"
find_tap "Continue with ChatGPT"; for i in 1 2 3 4 5 6; do sleep 3; grep -q "authorize" "$OUT/openai.txt" && break; dump; for w in "Use without an account" "Accept & continue" "No thanks" "No, thanks" "Not now" "JARVIS"; do q=$(python3 "$HERE/ui.py" /tmp/ui.xml "$w") && [ "$w" != JARVIS ] && { adb shell input tap $q; sleep 2; dump; }; done; done; shot 04-browser
wait_file "authorize client=dynamic_agent_client name=JARVIS" "$OUT/openai.txt" 20; wait_file "token authorization_code app_test1" "$OUT/openai.txt" 25; wait_log "plan sign-in: true" 20
sleep 3; for i in 1 2 3; do dump; grep -q "using your ChatGPT plan" /tmp/ui.xml && break; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 3; done; shot 05-signed-in; expect "You.re using your ChatGPT plan"; find_tap "Got it"; sleep 1; expect "Using ChatGPT plan"; down; shot 06-plan-card; expect "Manage usage"; expect "of 500 you allow"
home; ask "tell me something nice about the sea"; wait_file "plan model=" "$OUT/openai.txt" 30; said "through your ChatGPT plan"; shot 07-answer

# 2. The others: a hand-over, and ElevenLabs by signing in.
home; ask "ask Claude to write a poem about rain"; sleep 5; shot 08-claude; adb logcat -d | grep -E "JarvisApps: (handed|opened)" | tail -2 | tee -a "$OUT/notes.txt"
home; tap "content-desc:Connections"; sleep 3; find_tap "ElevenLabs"; sleep 2; shot 09-elevenlabs; find_tap "Continue with ElevenLabs"; wait_file "eleven allow client=https://cdn.jsdelivr.net" "$OUT/openai.txt" 30; wait_file "eleven token" "$OUT/openai.txt" 20; sleep 4; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 3; shot 10-elevenlabs-in
for a in Canva Figma Adobe; do home; tap "content-desc:Connections"; sleep 2; find_tap "$a"; sleep 2; shot 11-$a; done

for i in 1 2 3 4; do timeout 20 "$ADB" shell echo alive | grep -q alive && break; sleep 5; done; timeout 20 "$ADB" shell echo alive | grep -q alive && { echo "LIVED through the first half"; exit 0; }; echo "DEAD phone"; exit 1
