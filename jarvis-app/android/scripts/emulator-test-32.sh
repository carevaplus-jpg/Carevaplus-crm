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

# 3. A job in another app: purple light, black arrow, the last step, then the light goes.
adb shell input keyevent 3; access; adb logcat -c; film job 40
send "--es live 'open Settings and open Display'"; for i in 1 2 3 4 5 6 7 8 9 10; do shot 20-working-$i; adb logcat -d | grep -q "JarvisLive: end" && break; done
wait_log "JarvisStage: light on" 10; wait_log "JarvisStage: arrow at" 20; wait_log "JarvisLive: end: Finished" 50; wait_log "JarvisStage: light off" 15; sleep 3; shot 21-done; cut_film job
adb logcat -d | grep -E "JarvisStage|JarvisLive" | tee -a "$OUT/notes.txt"; expect "Brightness|Dark theme|Lock screen"

# 4. A job that needs to know something: it asks, waits, and goes on to the end.
adb shell input keyevent 3; adb shell am force-stop com.android.settings; access; adb logcat -c
send "--es live 'find the thing with that name in Settings'"; wait_log "JarvisLive: asks:" 40; sleep 3; shot 22-asks; ask "Battery"; wait_log "JarvisLive: end: Finished" 60; wait_log "JarvisStage: light off" 15; sleep 2; shot 23-went-on; expect "Battery"
# Stop, in the middle: the light and the arrow go at once.
adb shell input keyevent 3; access; adb logcat -c; send "--es live 'scroll through the settings forever'"; wait_log "JarvisStage: light on" 10; sleep 6; ask "stop"; wait_log "JarvisStage: light off" 6; sleep 1; shot 24-stopped

# 5. Writing and drawing on the screen.
adb shell am force-stop com.android.settings; adb shell am start -a android.settings.SETTINGS >/dev/null; sleep 4; access; adb logcat -c; film ink 40
ask "circle Notifications"; wait_log "JarvisStage: drew circle" 10; sleep 1; shot 30-circle
ask "write buy milk at six at the bottom of the screen"; wait_log "JarvisStage: drew write" 10; sleep 2; shot 31-write
ask "draw an arrow to Battery"; wait_log "JarvisStage: drew arrow" 10; sleep 1; shot 32-arrow
ask "underline Storage"; wait_log "JarvisStage: drew underline" 10; sleep 1; shot 33-underline
ask "clear the screen"; wait_log "JarvisStage: wiped" 10; sleep 1; shot 34-cleared; cut_film ink

# 6. The live translator.
home; along; tap "content-desc:Live translator"; sleep 3; shot 40-translator; expect "Hands-free|Tap to talk"
# Hands-free off first: the listening wave never rests, and this way of reading the screen needs it still.
HF=$(where "Hands-free"); adb shell input tap $HF; sleep 1
send "--es say 'Take 2 tablets in the morning' --es tongue en"; sleep 6; shot 41-to-tamil; expect "மாத்திரை"
adb shell input tap $HF; sleep 1
send "--es say 'இங்க வலிக்குது, 3 நாளா' --es tongue ta"; sleep 6; shot 42-to-english; adb shell input tap $HF; sleep 6; expect "since 3 days"
adb shell input keyevent 4; sleep 2

# 6b. The air keyboard: the hand reader on a real photo, then a drawn hand typing into a real box in another app, and into JARVIS.
adb shell mkdir -p /sdcard/Android/data/$PKG/files; for u in pointing_up; do curl -sfL -m 30 -o "$OUT/hand-$u.jpg" "https://storage.googleapis.com/mediapipe-tasks/gesture_recognizer/$u.jpg" && { adb push "$OUT/hand-$u.jpg" /sdcard/Android/data/$PKG/files/hand-$u.jpg >/dev/null; send "--es airpic hand-$u.jpg"; }; done
# The reader loads its model first, which takes a busy test phone a while.
for i in $(seq 1 40); do adb logcat -d | grep -q "JarvisAir: picture" && break; sleep 1; done; note "the hand reader answered after ${i} s"
adb logcat -d | grep "JarvisAir: picture" | tee -a "$OUT/notes.txt"; adb logcat -d | grep -q "picture: hands 1" || miss "the hand reader sees a hand"
adb shell pm grant $PKG android.permission.CAMERA; adb shell am force-stop com.android.settings; adb shell am start -a android.settings.SETTINGS >/dev/null; sleep 4; access
dump; S=$(python3 "$HERE/ui.py" /tmp/ui.xml "Search settings" || python3 "$HERE/ui.py" /tmp/ui.xml "Search"); adb shell input tap $S; sleep 4; access; adb logcat -c
ask "open the air keyboard"; wait_log "JarvisAir: open" 10; sleep 3; wait_log "JarvisAir: watching" 15; shot 45-air-open; film air 30; send "--es airtype 'display size'"; for i in 1 2 3 4 5 6; do sleep 1; shot 46-air-typing-$i; done
wait_log "JarvisAir: shown" 40; sleep 1; shot 47-air-typed; cut_film air; dump; typed=$(grep -oE '<node [^>]*class="android.widget.EditText"[^>]*>' /tmp/ui.xml | grep -oE ' text="[^"]*"' | head -1); note "air keyboard typed:$typed"; echo "$typed" | grep -qi 'text="display size"' || miss "air typing reaches the other app's box"
adb logcat -d | grep "JarvisAir:" | grep -v pressed | tee -a "$OUT/notes.txt"
ask "close the keyboard"; wait_log "JarvisAir: closed" 10; sleep 1; shot 48-air-closed
home; tap "content-desc:Air keyboard"; sleep 3; send "--es airtype 'open settings'"; sleep 9; shot 49-air-jarvis; send "--es air close"; sleep 1

# 7. Still signed in after a restart; a used-up plan says so and costs nothing; signing out.
adb shell am force-stop $PKG; sleep 1; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 7; access; send "--es planbase $M"; send "--es elevenbase $M/v1/mcp"; sleep 1
home; ask "tell me something nice about rain"; said "through your ChatGPT plan"; shot 50-after-restart
curl -s http://127.0.0.1:8097/full; home; ask "tell me something nice about tea"; sleep 9; shot 51-plan-full; grep -q "mock: full" "$OUT/openai.txt" || miss "the plan was asked"
# The buttons move while a long answer comes or goes, so the tap is made again if another page opened.
for i in 1 2 3; do home; sleep 4; tap "content-desc:Connections"; sleep 3; dump; grep -q "of [0-9]* ready" /tmp/ui.xml && break; done
find_tap "ChatGPT"; sleep 2; find_tap "Sign out"; wait_file "revoked" "$OUT/openai.txt" 15; sleep 2; shot 52-signed-out
home; tap "content-desc:Settings"; sleep 3; for i in 1 2 3 4 5 6 7 8; do dump; grep -qi "what I can do" /tmp/ui.xml && break; down; done; shot 53-settings; expect "Live translator"
grep -q REFUSED "$OUT/openai.txt" && miss "a request OpenAI's plan use doesn't allow"

adb logcat -d | grep -E "Jarvis(Stage|Live|Apps|Plan|Interpret|Brain|Send)" > "$OUT/log.txt"
adb logcat -d -b crash > "$OUT/crashes.txt"
grep -q "Process: $PKG" "$OUT/crashes.txt" && miss "no crash (see crashes.txt)"
adb logcat -d | grep "ANR in $PKG" | tee -a "$OUT/crashes.txt" | grep -q . && miss "JARVIS never stalls"
kill $OAI 2>/dev/null
[ $fail = 0 ] && echo "ALL SEEN" | tee "$OUT/RESULT.txt" || { echo "PROBLEMS" | tee "$OUT/RESULT.txt"; cat "$OUT/problems.txt"; }
exit $fail
