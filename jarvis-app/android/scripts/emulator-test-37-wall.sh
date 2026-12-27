#!/usr/bin/env bash
# JARVIS 3.7.0: the TV app. "tv": on an Android TV by itself, with a stand-in phone on this computer.
# "both": the phone app and the TV app side by side on one test device, joined through the real link.
# Usage: emulator-test-37-wall.sh <tv|both> <apk-dir> <out-dir>
set -u
MODE=$1; APKS=$2; OUT=$3; PKG=com.jithish.jarvis; TV=com.jithish.jarvis.tv; HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd); fail=0
ADB=$(command -v adb); adb() { timeout 90 "$ADB" "$@"; }
look() { rm -f /tmp/ui.xml; for i in 1 2 3; do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 && return; done; echo "<hierarchy/>" > /tmp/ui.xml; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
miss() { echo "MISSING: $1" | tee -a "$OUT/problems.txt"; fail=1; }
expect() { for i in 1 2 3 4; do look; grep -qiE -- "$1" /tmp/ui.xml && { echo "seen: $1"; return 0; }; sleep 1; done; miss "$1"; cp /tmp/ui.xml "$OUT/not-seen-$(echo "$1" | tr -c 'a-zA-Z0-9' '-' | cut -c1-40).xml"; return 1; }
never() { look; grep -qiE -- "$1" /tmp/ui.xml && miss "nothing like '$1' on the TV"; }
wait_log() { for i in $(seq 1 $2); do adb logcat -d -s JarvisWall | grep -qE -- "$1" && { echo "log seen after ${i}s: $1"; return 0; }; sleep 1; done; miss "log: $1"; return 1; }
said() { adb shell "am broadcast -a $TV.TEST --es said '$1' -n $TV/.WallTestReceiver" >> "$OUT/test.txt" 2>&1; }
code() { look; grep -oE '"[A-Z2-9]{4} [A-Z2-9]{4}"' /tmp/ui.xml | head -1 | tr -d '" '; }
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell settings put global hide_error_dialogs 1
adb install -r "$APKS/jarvis-tv-test.apk" || { echo "TV install failed" > "$OUT/problems.txt"; exit 1; }
adb logcat -G 8M >/dev/null 2>&1; adb logcat -c
adb shell appops set $TV SYSTEM_ALERT_WINDOW allow || true # 4.0.0 asks for it on the screen; that is tried in emulator-test-40.sh

if [ "$MODE" = tv ]; then
  adb shell "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER" | tee "$OUT/launcher.txt" | grep -q "$TV" || miss "JARVIS among the TV's apps"
  adb shell am start -a android.intent.action.VIEW -d jarvis-tv://wall >/dev/null; sleep 8; shot 01-pairing; expect "Join this TV to your phone"; C=$(code); echo "code read: ${#C} letters"; [ ${#C} = 8 ] || miss "a code of eight"
  # OK held gives another code.
  adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2; C2=$(code); [ ${#C2} = 8 ] && [ "$C" != "$C2" ] || miss "a new code after holding OK"
  P=$(adb logcat -d -s JarvisWall | grep -oE "waiting on [0-9]+" | head -1 | grep -oE "[0-9]+"); adb forward tcp:47399 tcp:$P
  adb shell screenrecord --bit-rate 6000000 --time-limit 60 /sdcard/film.mp4 & FILM=$!
  (cd "$HERE/../../core" && gradle -q wallDriver --args="127.0.0.1:47399 $C2 13000" > "$OUT/driver.txt" 2>&1) & DRIVE=$!
  wait_log "joined to the phone, newly paired" 60; wait_log "joined to the phone$" 15; sleep 4; shot 02-quiet; expect "Patients in care"; expect "Press OK and talk"
  for i in $(seq 1 20); do grep -q "showing jobs" "$OUT/driver.txt" && break; sleep 1; done; sleep 3; shot 03-jobs; expect "Plan the shop launch"; adb shell dumpsys gfxinfo $TV reset >/dev/null; sleep 5; adb shell dumpsys gfxinfo $TV | head -30 > "$OUT/frames-tv.txt"
  said "how many duties today"; sleep 2; grep -q "from the TV: ask how many duties today" "$OUT/driver.txt" || miss "what was said into the remote reaches the phone"
  for i in $(seq 1 20); do grep -q "showing a call" "$OUT/driver.txt" && break; sleep 1; done; sleep 3; shot 04-call; expect "Answer it on your phone"
  # OK pressed: this test TV has no microphone, so it must say so and not hang.
  adb shell pm grant $TV android.permission.RECORD_AUDIO; adb shell input keyevent KEYCODE_DPAD_CENTER; sleep 3; shot 05-ok-pressed
  wait $DRIVE; grep -q "driver: done" "$OUT/driver.txt" || miss "the stand-in phone's whole round"; sleep 2; shot 06-phone-gone; expect "out of reach"; wait $FILM; adb pull /sdcard/film.mp4 "$OUT/film.mp4" >/dev/null 2>&1
  # While it listens, the first Back only ends the listening.
  look; grep -q "m listening" /tmp/ui.xml && { adb shell input keyevent KEYCODE_BACK; sleep 2; look; grep -q "m listening" /tmp/ui.xml && miss "Back ends the listening"; echo "Back ended the listening first" >> "$OUT/test.txt"; }
  adb shell input keyevent KEYCODE_BACK; sleep 2; adb shell dumpsys activity activities | grep -E "ResumedActivity" | grep -q "$TV" && miss "Back closes it"
else
  B=http://127.0.0.1:8036; python3 "$HERE/mock-brains.py" 8036 > "$OUT/brains.txt" 2>&1 & BRAINS=$!; python3 "$HERE/mock-business.py" 8031 > "$OUT/business.txt" 2>&1 & BIZ=$!
  send() { adb shell "am broadcast --include-stopped-packages -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >> "$OUT/test.txt" 2>&1; }
  adb install -r "$APKS/jarvis-test.apk" || { echo "install failed" > "$OUT/problems.txt"; exit 1; }
  for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p || true; done; adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow || true
  # The stand-in office counts its days in India, and so does the owner's phone.
  adb shell cmd alarm set-timezone Asia/Kolkata
  adb shell wm size 1920x1080; adb shell wm density 320; adb shell settings put system accelerometer_rotation 0
  adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 12; send "--es lanes http://10.0.2.2:8036 --ei n 4"; send "--es bizbase http://10.0.2.2:8031 --es biz careva"; sleep 3
  # One small test phone plays the phone and the TV at once here; the phone's own character over the TV app would be a second one to draw. It has its own tests.
  send "--ez personon false"; sleep 1
  adb shell am start -n $TV/.WallActivity >/dev/null; sleep 6; shot 01-pairing; C=$(code); P=$(adb logcat -d -s JarvisWall | grep -oE "waiting on [0-9]+" | tail -1 | grep -oE "[0-9]+")
  # A wrong code first.
  send "--es wallpair AAAA2222 --es wallat 127.0.0.1:$P"; wait_log "paired: That isn't the code" 15; expect "That wasn.t the code"
  send "--es wallpair $C --es wallat 127.0.0.1:$P"; wait_log "paired: Done" 20; wait_log "on the TV" 15; sleep 4; shot 02-joined; expect "Duties today"; expect "Press OK and talk"
  said "start two jobs: plan the opening of a small tea shop; compare three phones for travel"; wait_log "asked from the TV, as a guest" 8; sleep 9; shot 03-jobs; expect "Tea shop opening"; expect "2 jobs"
  said "how is the tea shop going"; sleep 5; shot 04-answer; expect "tea shop"
  duties() { said "how many duties today"; sleep 3; shot 05-duties; for i in 1 2 3; do look; grep -qE "(three|3) duties " /tmp/ui.xml && return 0; sleep 1; done; return 1; }
  # A job that finishes just then is told next and takes the answer's place on the board: then it's asked once more.
  duties || { sleep 6; duties; } || expect "(three|3) duties "
  # A guest at the TV gets nothing private.
  said "who called"; sleep 4; expect "callers today"; said "send a WhatsApp message to Amma saying hello"; sleep 6; shot 06-private; expect "private|on the phone"
  # With the names off, the TV doesn't say what the jobs are about.
  adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 3; send "--ez wallnames false"; adb shell am start -n $TV/.WallActivity >/dev/null; wait_log "on the TV" 5; sleep 7; shot 07-no-names; expect "Job 1"; never "tea shop opening"; send "--ez wallnames true"
  adb shell dumpsys activity services $PKG | grep -q WallService || miss "its note while on the TV"; adb shell dumpsys gfxinfo $TV | head -30 > "$OUT/frames-both.txt"
  said "take yourself off the TV"; sleep 5; shot 08-off; expect "out of reach"; adb shell dumpsys activity services $PKG | grep -q WallService && miss "its note gone"
  # The phone's own page for it.
  adb shell am start -n $PKG/.ui.MainActivity >/dev/null; adb shell wm size 1080x2400; adb shell wm density 420; sleep 3; send "--es ask 'open the TV page'"; sleep 2; adb shell am start -n $PKG/.ui.MainActivity --ez tvpage true >/dev/null; sleep 4; shot 09-page; expect "JARVIS on the TV"; expect "Show it on the TV"; adb shell wm size reset; adb shell wm density reset
  kill $BRAINS $BIZ
fi
adb logcat -d -s JarvisWall > "$OUT/log.txt"; adb logcat -d -b crash > "$OUT/crashes.txt"; grep -q "Process: com.jithish" "$OUT/crashes.txt" && miss "no crash (see crashes.txt)"
[ $fail = 0 ] && echo "ALL SEEN" | tee "$OUT/RESULT.txt" || { echo "PROBLEMS" | tee "$OUT/RESULT.txt"; cat "$OUT/problems.txt"; }
exit $fail
