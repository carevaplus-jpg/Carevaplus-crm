#!/usr/bin/env bash
# JARVIS 3.1.0 on a test phone: every new pattern read by Android's own engine, a correction that
# sticks, a job shown once and repeated, a shown job that stops before paying, business numbers from
# stand-in servers, a real SMS that waits for an answer, and the three new pages.
# Usage: emulator-test-31.sh <apk> <out-dir>
set -u
APK=$1; OUT=$2; PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd); fail=0
ADB=$(command -v adb); adb() { timeout 90 "$ADB" "$@"; }
calm() { grep -q "isn.t responding" /tmp/ui.xml && { p=$(python3 "$HERE/ui.py" /tmp/ui.xml "Wait") && adb shell input tap $p; sleep 2; }; }
dump() { look; calm && look; }
look() { rm -f /tmp/ui.xml; for i in 1 2 3; do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 && return; done; echo "<hierarchy/>" > /tmp/ui.xml; }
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

python3 "$HERE/mock-business.py" 8070 > "$OUT/biz.txt" 2>&1 & BIZ=$!

adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
n=0; for who in "Ravi Kumar:5550123" "Ravi Shankar:5550188"; do n=$((n+1))
  adb shell content insert --uri content://com.android.contacts/raw_contacts --bind account_type:n: --bind account_name:n:
  adb shell "content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$n --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:'${who%%:*}'"
  adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$n --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:${who##*:} --bind data2:i:2
done
adb shell cmd alarm set-timezone Asia/Kolkata; adb shell "echo 'chrome --disable-fre --no-default-browser-check --no-first-run --disable-features=PaintPreviewShowOnStartup' > /data/local/tmp/chrome-command-line"; adb shell am set-debug-app --persistent com.android.chrome

# The test phone's own launcher sometimes stalls; its dialog would cover the app. JARVIS's own crashes are still read from the log.
adb shell settings put global hide_error_dialogs 1
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; exit 1; }
for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS CALL_PHONE READ_CALENDAR; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow || true; adb shell appops set $PKG WRITE_SETTINGS allow || true
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; adb shell settings put secure accessibility_enabled 1
adb shell cmd notification allow_listener $PKG/$PKG.services.NotificationReader
keep() { adb logcat -d | grep -E "Jarvis(Learn|Later|Know|Send|Needs|Live|Brain)" >> "$OUT/log.txt"; }
adb logcat -G 16M >/dev/null 2>&1; adb logcat -c
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 9
for i in 1 2 3 4 5 6; do dump; grep -q "Command" /tmp/ui.xml && break; sleep 5; done; sleep 4
shot 01-home; expect "My business"; expect "What you.ve taught me"; expect "Replies"
send "--es patterns 1"; wait_log "JarvisLearn: patterns: all" 15; adb logcat -d | grep "patterns:" | tee -a "$OUT/notes.txt"

# 1. Put right once, done that way from then on.
ask "set the brightness to 80 percent"; sleep 5; a=$(bright); ask "no, I meant 20 percent"; sleep 6; b=$(bright); note "brightness $a, put right to $b"; [ "${b:-255}" -lt "${a:-0}" ] || miss "put right at once ($a -> $b)"; shot 02-put-right
ask "when I say reading time, set the brightness to 5 percent"; sleep 5; shot 03-kept; said "reading time"
ask "set the brightness to 90 percent"; sleep 5; a=$(bright); ask "reading time"; sleep 6; b=$(bright); note "reading time: $a -> $b"; [ "${b:-255}" -lt "${a:-0}" ] || miss "the lesson is used ($a -> $b)"
ask "call Ravi"; sleep 7; shot 04-which-ravi; ask "Ravi Shankar"; sleep 8; shot 05-right-ravi; adb shell dumpsys telecom | grep -oE "tel:[^ ,]*" | tail -2 | tee -a "$OUT/notes.txt"; adb shell input keyevent 6; sleep 4
home; ask "call Ravi"; sleep 8; shot 06-ravi-again; adb shell dumpsys telephony.registry | grep -m1 "mCallState" | grep -q "=2" || miss "calls the right Ravi without asking"; adb shell input keyevent 6; sleep 4
home; ask "next time, answer in short sentences"; sleep 5
ask "what did you learn today"; sleep 5; shot 07-learnt-today; said "reading time"

# 2. Shown once, done again when asked.
adb shell cmd uimode night no >/dev/null; adb shell am force-stop com.android.settings
# The finger rests before it lifts, so the page stops at the same place every time, however busy the phone is.
settle() { local y; adb shell "input motionevent DOWN $((W/2)) $((H*70/100)); $(for y in 66 62 58 54 50 46 42 40; do echo -n "input motionevent MOVE $((W/2)) $((H*y/100)); "; done) sleep 1; input motionevent UP $((W/2)) $((H*40/100))"; sleep 2; }
adb shell am start -a android.settings.SETTINGS >/dev/null; sleep 5; settle; D=$(where "Display"); adb shell input tap $D; sleep 3; read _ Y < <(where "Dark theme"); note "Display at ${D:-?}, dark theme row at ${Y:-?}"; sleep 3
adb shell am force-stop com.android.settings; adb shell input keyevent 3; ask "watch me switch the dark look"; wait_log "JarvisLearn: watching" 15; sleep 4; shot 08-watching
adb shell am start -a android.settings.SETTINGS >/dev/null; sleep 6; settle; adb shell input tap $D; sleep 4; adb shell input tap $((W*92/100)) ${Y:-1100}; sleep 3; shot 09-shown; adb shell cmd uimode night | tee -a "$OUT/notes.txt"
ask "done"; wait_log "JarvisLearn: shown: " 15; sleep 6; shot 10-learnt; adb logcat -d | grep "shown:" | tail -1 | tee -a "$OUT/notes.txt"
adb shell cmd uimode night no >/dev/null; sleep 2; adb shell input keyevent 3; sleep 2
ask "switch the dark look"; sleep 3; shot 11-repeating; wait_log "JarvisLearn: end Done" 45; sleep 2; shot 11-repeated; adb shell cmd uimode night | tee -a "$OUT/notes.txt" | grep -qi "yes" || miss "the job was done again"
adb shell cmd uimode night no >/dev/null

# An app opened from its icon starts afresh, so the repeat begins where the showing did. Done twice, a switch stays on.
adb shell input keyevent 3; sleep 2; ask "switch the dark look"; sleep 4; wait_log "JarvisLearn: end Done" 45; for i in $(seq 1 30); do [ "$(adb logcat -d | grep -c 'JarvisLearn: end Done')" -ge 2 ] && break; sleep 1; done; adb shell cmd uimode night | tee -a "$OUT/notes.txt" | grep -qi "yes" || miss "asked twice, the switch stays on"
adb shell cmd uimode night no >/dev/null; adb shell input keyevent 3; sleep 2; I=$(where "Phone"); adb shell input tap $I; sleep 5; K=$(where "Contacts"); note "phone icon ${I:-?}, contacts ${K:-?}"; sleep 2
adb shell input keyevent 3; ask "watch me look at my people"; sleep 6; adb shell input tap $I; wait_log "JarvisLearn: afresh" 10; sleep 5; adb shell input tap $K; sleep 3; shot 11b-people; ask "done"; sleep 5
adb shell input keyevent 3; sleep 1; ask "look at my people"; sleep 14; shot 11c-people-again; for i in $(seq 1 25); do [ "$(adb logcat -d | grep -c 'JarvisLearn: end Done')" -ge 3 ] && break; sleep 1; done; [ "$(adb logcat -d | grep -c 'JarvisLearn: end Done')" -ge 3 ] || miss "the phone job was done again"

# 3. A shown job that pays: everything up to it, then one quick yes.
SHOP="am start -a android.intent.action.VIEW -d http://10.0.2.2:8070/shop com.android.chrome"
adb shell $SHOP >/dev/null; sleep 10; dump; for w in "No thanks" "Not now" "Got it"; do q=$(python3 "$HERE/ui.py" /tmp/ui.xml "$w") && { adb shell input tap $q; sleep 3; dump; }; done; shot 12-shop
B=$(python3 "$HERE/ui.py" /tmp/ui.xml "Open basket"); P=$(python3 "$HERE/ui.py" /tmp/ui.xml "Pay now"); sleep 2
if [ -n "$P" ]; then
  adb shell input keyevent 3; ask "watch me buy the soap"; sleep 6
  adb shell $SHOP >/dev/null; sleep 6; adb shell input tap $B; sleep 3; adb shell input tap $P; sleep 3; shot 12b-buying
  ask "done"; sleep 6; adb logcat -d | grep "shown:" | tail -1 | tee -a "$OUT/notes.txt"; paid=$(grep -c "biz: paid" "$OUT/biz.txt"); looked=$(grep -c "biz: look" "$OUT/biz.txt"); note "while shown: paid $paid, basket $looked"
  adb shell input keyevent 3; keep; adb logcat -c; ask "buy the soap"; wait_log "step 3 of 3" 90; sleep 14; shot 13-asks-before-paying; adb logcat -d -s JarvisLive | grep -E "picture|page is in" | tee -a "$OUT/notes.txt"
  adb shell dumpsys window windows | grep -q "JARVIS answer" && miss "the question stands in one place"
  [ "$(grep -c 'biz: paid' "$OUT/biz.txt")" = "$paid" ] || miss "a shown job waits before paying"
  [ "$(grep -c 'biz: look' "$OUT/biz.txt")" -gt "$looked" ] || miss "a shown job does the steps before paying"
  send "--es ask yes"; sleep 14; shot 14-paid; [ "$(grep -c 'biz: paid' "$OUT/biz.txt")" -gt "$paid" ] || miss "pays after the yes"
else note "no browser page on this test phone; paying is covered by the core tests"; fi

# 4. The business, from stand-in servers.
home; ask "how many Kojiba orders today"; sleep 4; shot 15-not-connected
send "--es bizbase http://10.0.2.2:8070 --es biz kojiba"; wait_log "business kojiba connected" 20
send "--es bizbase http://10.0.2.2:8070 --es biz careva"; wait_log "business careva connected" 20
home; ask "how many Kojiba orders today"; said "4 orders today"; shot 16-orders
ask "innaikku evlo duty irukku"; said "3" ; shot 17-duties
home; tap "content-desc:My business"; sleep 4; shot 18-business; expect "Orders today"; down; shot 19-business-more

# 5. Someone waits for an answer: a real SMS, and a made-up chat.
# The test phone's own radio sometimes swallows a text; one that never reached its inbox is sent again.
home; for try in 1 2 3; do adb emu sms send 5550123 "Can you come at 6 pm today?"; for i in $(seq 1 25); do adb shell cmd notification list | grep -q "apps.messaging" && break 2; sleep 1; done
  adb shell content query --uri content://sms --projection address | grep -q 5550123 && break; done; note "the text showed on try ${try}, after ${i}s"; sleep 3; adb shell cmd notification list | tee -a "$OUT/notes.txt"
send "--es waits Meena --es text 'What time is the meeting tomorrow?' --ei ago 180"; sleep 4; adb shell input keyevent 3; sleep 1; adb shell cmd statusbar expand-notifications; sleep 3; shot 20-heads-up; adb shell cmd statusbar collapse; sleep 1
home; ask "who is waiting for my reply"; sleep 3; shot 21-who; said "Shall I read them"
# He listens for the answer now, and the home page keeps its smaller buttons away while he does.
ask "stop"; sleep 3; home; tap "content-desc:Replies"; sleep 5; shot 22-replies; expect "What time is the meeting"; down; shot 23-replies-more; adb shell input keyevent 4; sleep 2
ask "who is waiting for my reply"; sleep 5; ask "read them"; sleep 5; shot 24-read; ask "say I will tell you tonight"; sleep 5; shot 24b-changed; ask "stop"; sleep 3
home; ask "reply to Ravi Kumar yes, I will come at 6"; sleep 12; shot 25-sent
adb shell content query --uri content://sms --projection address:body:type | tee "$OUT/sms.txt"; grep -q "I will come at 6" "$OUT/sms.txt" || miss "the reply was really sent"; adb logcat -d | grep -E "JarvisSend" | tail -5 | tee -a "$OUT/notes.txt"

# 6. The page of what was taught, still there after a restart, and forgetting.
home; adb shell am force-stop $PKG; sleep 1; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 8
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; sleep 2
tap "content-desc:What you've taught me"; sleep 4; shot 26-taught; expect "dark look"; tap "dark look"; sleep 2; shot 27-steps; expect "Rename"; adb shell input swipe $((W/2)) $((H*75/100)) $((W/2)) $((H*45/100)) 350; sleep 1; down; shot 28-taught-more; expect "reading time|Ravi"
adb shell input keyevent 4; sleep 2
tap "content-desc:Settings"; sleep 3; for i in 1 2 3 4 5 6 7 8; do dump; grep -q "JARVIS 3\.[0-9]" /tmp/ui.xml && break; down; done; shot 29-settings; expect "What you.ve taught me"

keep
adb logcat -d -b crash > "$OUT/crashes.txt"
grep -q "Process: $PKG" "$OUT/crashes.txt" && miss "no crash (see crashes.txt)"
adb logcat -d | grep "ANR in $PKG" | tee -a "$OUT/crashes.txt" | grep -q . && miss "JARVIS never stalls"
kill $BIZ 2>/dev/null
[ $fail = 0 ] && echo "ALL SEEN" | tee "$OUT/RESULT.txt" || { echo "PROBLEMS" | tee "$OUT/RESULT.txt"; cat "$OUT/problems.txt"; }
exit $fail
