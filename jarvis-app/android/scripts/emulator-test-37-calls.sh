#!/usr/bin/env bash
# JARVIS 3.7.0: the front desk, on a test phone that really rings. The calls are the emulator's own; the caller's
# voice comes from files (an emulator has no sound on its line), what's said is written down by a stand-in for
# Groq, and the office's list is a stand-in server. The callers are made up.
# Usage: emulator-test-37-calls.sh <apk> <out-dir>
set -u
APK=$1; OUT=$2; PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd); F=/sdcard/Android/data/$PKG/files
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd); fail=0; B=http://127.0.0.1:8036
ADB=$(command -v adb); adb() { timeout 90 "$ADB" "$@"; }
look() { rm -f /tmp/ui.xml; for i in 1 2 3; do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 && return; done; echo "<hierarchy/>" > /tmp/ui.xml; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
miss() { echo "MISSING: $1" | tee -a "$OUT/problems.txt"; fail=1; }
expect() { for i in 1 2 3; do look; grep -qiE -- "$1" /tmp/ui.xml && { echo "seen: $1"; return 0; }; sleep 1; done; miss "$1"; cp /tmp/ui.xml "$OUT/not-seen-$(echo "$1" | tr -c 'a-zA-Z0-9' '-' | cut -c1-40).xml"; return 1; }
mark() { adb logcat -d -s JarvisDesk JarvisCall >> "$OUT/log.txt" 2>/dev/null; adb logcat -c; }
wait_log() { for i in $(seq 1 $2); do adb logcat -d -s JarvisDesk JarvisCall | grep -qE -- "$1" && { echo "log seen after ${i}s: $1"; return 0; }; sleep 1; done; miss "log: $1"; return 1; }
send() { adb shell "am broadcast --include-stopped-packages -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >> "$OUT/test.txt" 2>&1; }
say() { python3 - "$1" "$B" <<'P'
import sys, urllib.parse, urllib.request
urllib.request.urlopen(sys.argv[2] + "/calls?say=" + urllib.parse.quote(sys.argv[1])).read()
P
}
ring() { adb emu gsm call "$1" | tail -1; }
end() { adb emu gsm cancel "$1" >/dev/null; sleep 3; }
state() { adb shell dumpsys telephony.registry | grep -m1 -oE "mCallState=[0-9]" | grep -oE "[0-9]"; }
desk() { adb shell am start -n $PKG/.ui.MainActivity --ez desk true >/dev/null; sleep 3; }
# The caller's sentences, as sound.
voices() { rm -rf /tmp/callin; mkdir -p /tmp/callin; n=1; for t in "$@"; do espeak-ng -v en-us -s 150 -w /tmp/callin/in$n.wav "$t"; n=$((n+1)); done; adb shell "rm -rf $F/callin; mkdir -p $F/callin"; adb push /tmp/callin/. $F/callin/ >/dev/null; adb shell "chmod -R 777 $F/callin"; }

python3 "$HERE/mock-brains.py" 8036 > "$OUT/brains.txt" 2>&1 & BRAINS=$!; python3 "$HERE/mock-business.py" 8031 > "$OUT/office.txt" 2>&1 & BIZ=$!
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell settings put global hide_error_dialogs 1
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; exit 1; }
adb logcat -G 16M >/dev/null 2>&1; adb logcat -c
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS; adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 10; adb shell "mkdir -p $F"

# 1. The page before anything is set up: the four steps, and no calls are touched.
desk; shot 01-not-set-up; expect "Four things, once"; expect "Phone and call list"
ring 9000000009; sleep 7; [ "$(state)" = 1 ] || miss "a call just rings while the desk isn't set up"; end 9000000009
for p in READ_PHONE_STATE READ_CALL_LOG ANSWER_PHONE_CALLS READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p; done
send "--es lanes http://10.0.2.2:8036 --ei n 4"; sleep 1

# 2. The helper app Shizuku itself, started the way a computer starts it, and what it finds on this phone.
if [ -f /tmp/shizuku.apk ]; then
  adb install -r /tmp/shizuku.apk; adb shell am start -n moe.shizuku.privileged.api/moe.shizuku.manager.MainActivity >/dev/null 2>&1; sleep 4
  L=$(adb shell pm path moe.shizuku.privileged.api | sed 's/package://' | tr -d '\r'); unzip -o -q -j /tmp/shizuku.apk lib/x86_64/libshizuku.so -d /tmp/shz; adb push /tmp/shz/libshizuku.so /data/local/tmp/shizuku_starter >/dev/null; adb shell "chmod 755 /data/local/tmp/shizuku_starter; chown 2000:2000 /data/local/tmp/shizuku_starter; su 2000 /data/local/tmp/shizuku_starter --apk=$L" > "$OUT/shizuku.txt" 2>&1; sleep 4; desk; shot 02-helper-running
  mark; send "--ez deskfacts true"; sleep 4; look; for w in "Allow all the time" "Allow"; do pos=$(python3 "$HERE/ui.py" /tmp/ui.xml "$w") && { adb shell input tap $pos; break; }; done; sleep 3; shot 03-helper-allowed
  ring 9000000008; sleep 2; adb emu gsm accept 9000000008 >/dev/null; adb shell input keyevent 5; sleep 3; send "--ez deskfacts true"; wait_log "facts: helper: ready" 25; adb logcat -d -s JarvisDesk JarvisCall | grep -E "facts:|line open|hear |speak " | tail -20 | tee "$OUT/helper-facts.txt"; end 9000000008
else miss "the helper app itself"; fi

# 3. The test call, on a phone where the first way to hear is dead and the first way to speak isn't heard.
voices "I am in Salem"; adb shell "touch $F/callin/deaf"; say "I am in Salem"; send "--es deskline callin"; mark
send "--es desktest 9000000001"; wait_log "lines ready" 200; adb logcat -d -s JarvisDesk | grep "lines ready" | tee -a "$OUT/numbers.txt"; desk; shot 04-test-waiting; expect "Now call this phone"
ring 9000000007; sleep 6; [ "$(state)" = 1 ] || miss "somebody else's call isn't taken by the test"; end 9000000007
ring 9000000001; sleep 9; shot 05-test-speaking; expect "Do you hear me in the other phone"; send "--es deskyes no"; wait_log "way 0 isn't heard" 15; sleep 4; expect "way 2 of 4"; send "--es deskyes yes"; wait_log "way 1 is heard" 15; sleep 5; shot 06-test-quiet
send "--es deskyes yes"; wait_log "hung up" 60; sleep 2; shot 07-test-done; expect "It works|I heard"; adb shell "rm -f $F/callin/deaf"; end 9000000001

# 4. Switched on: a caller whose call nobody takes is talked with, and becomes an enquiry.
send "--es deskline callin --ez deskon true --ei rings 5"; send "--es bizbase http://10.0.2.2:8031 --es biz careva"; sleep 3
voices "I need a nurse for my mother" "She is seventy two" "In Salem" "From tomorrow, for the nights" "My name is Sample"; say "I need a nurse for my mother|She is seventy two|In Salem|From tomorrow, for the nights|My name is Sample"; mark
adb shell input keyevent 3; ring 9000000002; sleep 3; [ "$(state)" = 1 ] || miss "it rings for the owner first"; wait_log "test line open" 15; sleep 6; adb shell cmd statusbar expand-notifications; sleep 2; shot 08-talking-note; expect "front desk"; adb shell cmd statusbar collapse; desk; shot 09-talking-page
wait_log "call over: talked, 5 answers" 90; sleep 3; [ "$(state)" = 0 ] || miss "it hangs up when the talk is over"; adb logcat -d -s JarvisDesk | grep -E "heard in" | tee -a "$OUT/numbers.txt"
adb pull $F/callin/said.wav "$OUT/what-jarvis-said.wav" >/dev/null 2>&1; [ "$(stat -c %s "$OUT/what-jarvis-said.wav" 2>/dev/null || echo 0)" -gt 300000 ] || miss "what it said, as sound"
desk; shot 10-callers; expect "Sample Caller"; expect "Home Nursing Care.*mother, 72.*Salem"; expect "isn.t open to me yet"
curl -s http://127.0.0.1:8031/openlist >/dev/null; send "--ez desksync true"; wait_log "office list: saved" 15; sleep 1; grep "NEW ENQUIRY" "$OUT/office.txt" | tee "$OUT/enquiry.txt"; grep -q '"svc": "Home Nursing Care"' "$OUT/enquiry.txt" || miss "the enquiry in the office's list"; grep -c "NOT a wav" "$OUT/brains.txt" | grep -qx 0 || miss "the sound sent on is right"

# 5. Danger comes first: 108, their name, and no more questions.
voices "My father is not breathing" "My name is Sample"; say "My father is not breathing|My name is Sample"; mark; ring 9000000003; wait_log "call over: talked, 2 answers" 60; desk; shot 11-urgent; expect "May be urgent"

# 6. Calls that aren't JARVIS's: people the owner knows, and one the owner takes.
adb shell "content insert --uri content://com.android.contacts/raw_contacts --bind account_type:n: --bind account_name:n:"; R=$(adb shell "content query --uri content://com.android.contacts/raw_contacts --projection _id" | tail -1 | grep -oE "[0-9]+$" | tr -d '\r')
adb shell "content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$R --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:9000000004"
mark; ring 9000000004; wait_log "not mine: in contacts" 8; sleep 7; [ "$(state)" = 1 ] || miss "a contact's call just rings"; end 9000000004
mark; ring 9000000005; sleep 2; adb shell input keyevent 5; sleep 7; adb logcat -d -s JarvisCall | grep -q "test line open" && miss "a call the owner took is left alone"; end 9000000005

# 7. Hung up before JARVIS could pick up, in the middle of the talk, and taken over by the owner.
mark; ring 9000000006; sleep 3; adb emu gsm cancel 9000000006 >/dev/null; wait_log "noted: missed" 12
voices "Hello, I want to ask something"; say "Hello, I want to ask something"; mark; ring 9000000016; wait_log "test line open" 20; sleep 6; adb emu gsm cancel 9000000016 >/dev/null; wait_log "call over: hung up" 12
mark; say "Hello"; ring 9000000017; wait_log "test line open" 20; sleep 3; send "--ez desktake true"; wait_log "call over: taken over" 12; sleep 1; [ "$(state)" = 2 ] || miss "the call goes on for the owner"; end 9000000017

# 8. Asleep and locked, with the app closed: it still answers.
voices "I am looking for a job as a nurse" "I finished GNM" "Erode" "Sample"; say "I am looking for a job as a nurse|I finished GNM and worked three years|Erode|My name is Sample"; mark
adb shell am force-stop $PKG; send "--es lanes http://10.0.2.2:8036 --ei n 4"; send "--es deskline callin --ez deskon true --ei rings 5"; adb shell input keyevent 26; sleep 2; ring 9000000018; wait_log "call over: talked" 80; adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 2; desk; shot 12-all-callers; expect "Looking for work"

mark; adb logcat -d -b crash > "$OUT/crashes.txt"; grep -q "Process: $PKG" "$OUT/crashes.txt" && miss "no crash (see crashes.txt)"
# No caller's number or words in the phone's log.
grep -E "90000000|nurse for my|not breathing" "$OUT/log.txt" && miss "nothing about callers in the log"
kill $BRAINS $BIZ
[ $fail = 0 ] && echo "ALL SEEN" | tee "$OUT/RESULT.txt" || { echo "PROBLEMS" | tee "$OUT/RESULT.txt"; cat "$OUT/problems.txt"; }
exit $fail
