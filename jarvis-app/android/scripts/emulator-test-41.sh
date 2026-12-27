#!/usr/bin/env bash
# JARVIS 4.0.1: a tap on him over another app keeps the owner in that app. He listens, answers, takes typing, works,
# asks for the quick yes and lets Android ask for a permission right there. Android's own record of what came to the
# front shows at the end that no page of JARVIS's did.
# Usage: emulator-test-41.sh <apk> <out-dir>
set -u
APK=$1; OUT=$2; PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd); fail=0
ADB=$(command -v adb); adb() { timeout 90 "$ADB" "$@"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
miss() { echo "MISSING: $1" | tee -a "$OUT/problems.txt"; fail=1; }
note() { echo "$1" | tee -a "$OUT/notes.txt"; }
keep() { adb logcat -d -v time -s JarvisTalk JarvisPerson JarvisNeeds JarvisLive JarvisMission JarvisPdf AndroidRuntime:E | grep -vE "a second|JarvisGlow.*draw" >> "$OUT/log.txt"; }
# The card says where its buttons are only when they change, so the last word on them outlives a clear.
LAST=""; buttons() { local b; b=$(adb logcat -d -s JarvisTalk | grep "buttons: " | tail -1); [ -n "$b" ] && LAST="$b"; echo "$LAST"; }
clear() { buttons >/dev/null; keep; adb logcat -c; }
wait_log() { for i in $(seq 1 $2); do adb logcat -d -s JarvisTalk JarvisPerson JarvisNeeds JarvisLive JarvisMission JarvisPdf | grep -qE -- "$1" && { echo "log seen after ${i}: $1"; return 0; }; sleep 0.7; done; miss "${3:-log: $1}"; return 1; }
send() { adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >> "$OUT/test-wake.txt" 2>&1; }
ask() { echo "ask: $1"; send "--es ask '$1'"; }
front() { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity|ResumedActivity" | grep -oE "[a-zA-Z0-9_.]+/[a-zA-Z0-9_.]+" | head -1; }
frame() { adb shell dumpsys window windows | tr -d '\r' | grep -A40 "Window{.*$1" | grep -m1 -oE " frame=\[[-0-9]+,[-0-9]+\]\[[-0-9]+,[-0-9]+\]" | grep -oE "[-0-9]+" | tr '\n' ' '; }
card() { adb shell dumpsys window windows | grep -q "JARVIS answer"; }
tap_him() { set -- $(frame "JARVIS character"); [ $# = 4 ] || { miss "he stands over $(front)"; return 1; }; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); }
# Presses a button of the card, where the card itself says it is.
press() { sleep 1; buttons >/dev/null; P=$(echo "$LAST" | grep -oE "$1 at [0-9]+ [0-9]+" | grep -oE "[0-9]+ [0-9]+"); [ -n "$P" ] && adb shell input tap $P || miss "the button $1"; }
still_in() { F=$(front); note "$2: in front is $F"; case "$F" in *"$1"*) ;; *) miss "$2: still in $1, but $F is in front";; esac; }
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell settings put global hide_error_dialogs 1
python3 "$HERE/mock-openjarvis.py" 8000 > "$OUT/mock.txt" 2>&1 & MOCK=$!
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; exit 1; }
for p in RECORD_AUDIO POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p; done; adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell pm grant com.google.android.contacts android.permission.POST_NOTIFICATIONS 2>/dev/null
adb logcat -G 16M >/dev/null 2>&1; adb logcat -c
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 14; send "--es brain 10.0.2.2:8000"; sleep 1
# The morning's briefing isn't what's being tried here.
ask "status report"; sleep 12
contacts() { adb shell am start -a android.intent.action.VIEW -d content://com.android.contacts/contacts -t vnd.android.cursor.dir/contact >/dev/null 2>&1; }
clock() { adb shell am start -a android.intent.action.SHOW_ALARMS >/dev/null 2>&1; }
contacts; sleep 5; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1; P=$(python3 "$HERE/ui.py" /tmp/ui.xml "Skip") && adb shell input tap $P
wait_log "standing over other apps" 20; sleep 3; note "wake service: $(adb shell dumpsys activity services $PKG | grep -cE 'ServiceRecord.*WakeService')"
adb logcat -b events -c; clear
adb shell screenrecord --size 540x1200 --bit-rate 5000000 --time-limit 120 /sdcard/film.mp4 & FILM=$!
# 1. The first app: a tap, he listens, and the answer stands there to read.
A=com.google.android.contacts; tap_him; wait_log "over the app" 8 "a tap starts a talk over Contacts"; wait_log "hearing|no microphone" 10; sleep 0.6; shot 01-contacts-listens; card || miss "the card is up while he listens"; still_in contacts "after the tap"
N=$(adb logcat -d -s JarvisTalk | grep -c "no microphone"); ask "tell me something nice"; sleep 4; shot 02-contacts-answers; [ "$(adb logcat -d -s JarvisTalk | grep -c "no microphone")" = "$N" ] || miss "a word from the old listening doesn't touch the answer"; card || miss "the answer card over Contacts"; still_in contacts "while he answers"
adb shell uiautomator dump --windows /sdcard/w.xml >/dev/null 2>&1 && adb pull /sdcard/w.xml "$OUT/windows.xml" >/dev/null 2>&1 && { grep -qi "OpenJarvis brain" "$OUT/windows.xml" && note "the answer can be read on the card" || note "the card's words weren't in the dump"; }
# 2. A follow-up by the button, and one that's typed.
clear; sleep 5; ask "remind me in 10 minutes to call Ravi"; sleep 5; shot 03-contacts-reminder; still_in contacts "after a reminder"
press Talk; wait_log "hearing|no microphone" 10 "Talk on the card listens"; sleep 1; ask "what can you do"; sleep 5
clear; tap_him; sleep 1; tap_him; sleep 1.5; press Aa; wait_log "typing line open" 5; sleep 2; adb shell input text "tell%sme%sa%sjoke"; sleep 1; shot 04-contacts-typing; adb shell input keyevent 66; sleep 5; shot 05-contacts-typed-answer; still_in contacts "after typing"; wait_log "typing line shut" 5
# 3. The quick yes, over the app.
clear; send "--es yesno 'Delete the note milk?'"; sleep 3; shot 06-contacts-yes; press Delete; wait_log "answered: true" 8 "the yes is taken on the card"; still_in contacts "after a yes"
clear; send "--es yesno 'Pay 500 rupees?'"; sleep 3; press No; wait_log "answered: false" 8 "the no is taken on the card"
# 4. Android refuses the microphone, once and for good: he never opens a page of his own for it.
clear; sleep 2; send "--ei deaf 1"; wait_log "door: microphone allowed" 12 "the see-through step gets the microphone"; wait_log "hearing|no microphone \(code [0-9]+\), try 2" 10; sleep 1; shot 07-contacts-refused-once; still_in contacts "refused once"
ask "stop"; sleep 2; clear; send "--ei deaf 2"; wait_log "try 2" 12; sleep 1.5; shot 08-contacts-refused-twice; card || miss "he says on the card that he can't hear"; still_in contacts "refused twice"
# 5. Android's own question for a permission comes up over the app, and what was asked goes on after it.
clear; ask "call Ravi Kumar"; sleep 4; shot 09-permission; note "for contacts, in front is $(front)"; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1; P=$(python3 "$HERE/ui.py" /tmp/ui.xml "Allow") && adb shell input tap $P || miss "Android's own question for the contacts"; wait_log "answer: allowed" 8; sleep 5; shot 10-after-permission; still_in contacts "after the permission"
wait $FILM; adb pull /sdcard/film.mp4 "$OUT/film.mp4" >/dev/null 2>&1
# 6. The second app, with the wake word, the glow off, and the orb in his place.
press Close; sleep 1; clear; clock; sleep 5; tap_him; wait_log "over the app" 8 "a tap starts a talk over the clock"; ask "how is the job going"; sleep 4; shot 11-clock-answers; still_in deskclock "over the clock"; press Close; wait_log "closed by the owner" 6; sleep 1; card && miss "Close takes the card away"
clear; send ""; wait_log "over the app" 8 "the wake word starts a talk over the clock"; sleep 2; shot 12-clock-wake-word; still_in deskclock "after the wake word"; press "(Close|Stop)"; sleep 3; send "--ez glowon false"; press Close; sleep 1
clear; tap_him; wait_log "over the app" 8 "with the glow off he stays too"; sleep 1.5; shot 13-clock-no-glow; still_in deskclock "with the glow off"; press Close; send "--ez glowon true"
clear; send "--ez personon false"; sleep 4; set -- $(frame "JARVIS orb"); [ $# = 4 ] && adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)) || miss "the orb"; wait_log "over the app" 8 "a tap on the orb starts a talk"; sleep 1.5; shot 14-clock-orb; still_in deskclock "after a tap on the orb"; press "(Close|Stop)"; sleep 1; send "--ez personon true"; sleep 5
# 6b. A big job, begun over the clock: he goes on with it while the owner does something else, and says there how it ended.
clear; tap_him; sleep 1.5; ask "start a mission to work out the prices and write a quotation as a PDF"; sleep 5; shot 14b-big-job; press "(Close|Stop)"; wait_log "Done: Done, Done" 60 "the big job is done"; sleep 4; shot 14c-big-job-done; card || miss "the big job's end stands on the card"; still_in deskclock "after the big job"; press "(Close|Stop)"; sleep 1
# 7. A real job in the phone's apps, begun with a tap: he opens Settings himself, and tells how it went on the card.
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; adb shell settings put secure accessibility_enabled 1; sleep 4; contacts; sleep 4; clear
tap_him; sleep 1.5; ask "open Settings and open Display"; sleep 5; shot 15-job-working; wait_log "end: " 40 "the job ends"; sleep 4; shot 16-job-done; note "after the job, in front is $(front)"; card || miss "what came of the job stands on the card"
sleep 3; ask "what is on my screen"; sleep 6; shot 17-screen-read; adb shell input keyevent 3; sleep 4; shot 18-home
# 8. He lets the microphone go when the talk is over.
for i in $(seq 1 50); do adb shell dumpsys activity services $PKG | grep -qE "ServiceRecord.*TalkService" || break; sleep 1; done; [ "$i" = 50 ] && miss "the talk's service ends with the talk"; card && miss "the card goes away by itself"; note "talk over after ${i} looks"
# 9. What came to the front, as Android wrote it down.
adb logcat -b events -d | grep -E "wm_set_resumed_activity|wm_on_resume_called" > "$OUT/fronts.txt"; grep -E "$PKG" "$OUT/fronts.txt" | tee -a "$OUT/notes.txt"; grep -qE "$PKG/?.*(MainActivity|VoiceActivity)" "$OUT/fronts.txt" && miss "a page of JARVIS's own came to the front"; [ "$(grep -c . "$OUT/fronts.txt")" -gt 3 ] || miss "Android's record of the fronts"
keep; grep -E "FATAL|ANR in $PKG" "$OUT/log.txt" | head -5 | while read -r l; do echo "$l" >> "$OUT/problems.txt"; done; grep -qE "FATAL|ANR in $PKG" "$OUT/log.txt" && fail=1
kill $MOCK 2>/dev/null; [ $fail = 0 ] && echo PASS > "$OUT/RESULT.txt" || echo FAIL > "$OUT/RESULT.txt"; cat "$OUT/RESULT.txt"; exit $fail
