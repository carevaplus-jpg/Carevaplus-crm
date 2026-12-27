#!/usr/bin/env bash
# JARVIS 3.6.0 on a test phone, with stand-in brains that have limits of their own: one big job split into parts
# that run together, two jobs at once, a brain at its limit, every brain at its limit with the phone asleep, being
# told to pause, change and stop, being closed in the middle, and what the command centre costs.
# Usage: emulator-test-36.sh <apk> <out-dir>
set -u
APK=$1; OUT=$2; PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd); fail=0; B=http://127.0.0.1:8036
ADB=$(command -v adb); adb() { timeout 90 "$ADB" "$@"; }
look() { rm -f /tmp/ui.xml; for i in 1 2 3; do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 && return; done; echo "<hierarchy/>" > /tmp/ui.xml; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
miss() { echo "MISSING: $1" | tee -a "$OUT/problems.txt"; fail=1; }
put() { echo "$1" | tee -a "$OUT/numbers.txt"; }
tap() { for i in 1 2 3; do look; if pos=$(python3 "$HERE/ui.py" /tmp/ui.xml "$1"); then adb shell input tap $pos; echo "tapped '$1'"; return 0; fi; sleep 1; done; miss "tap target '$1'"; cp /tmp/ui.xml "$OUT/no-$(echo "$1" | tr -c 'a-zA-Z0-9' '-').xml"; return 1; }
expect() { for i in 1 2 3; do look; grep -qiE -- "$1" /tmp/ui.xml && { echo "seen: $1"; return 0; }; sleep 1; done; miss "$1"; cp /tmp/ui.xml "$OUT/not-seen-$(echo "$1" | tr -c 'a-zA-Z0-9' '-' | cut -c1-40).xml"; return 1; }
# Only what was logged since the last mark counts.
mark() { adb logcat -d -s JarvisMission >> "$OUT/log.txt" 2>/dev/null; adb logcat -c; }
wait_log() { for i in $(seq 1 $2); do adb logcat -d -s JarvisMission | grep -qE -- "$1" && { echo "log seen after ${i}s: $1"; return 0; }; sleep 1; done; miss "log: $1"; return 1; }
send() { adb shell "am broadcast --include-stopped-packages -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >> "$OUT/test-wake.txt" 2>&1; }
ask() { echo "ask: $1"; send "--es ask '$1'"; }
ticks() { adb shell cat /proc/$(adb shell pidof $PKG | tr -d '\r')/stat | awk '{print $14+$15}'; }
cpu() { local a=$(ticks) t=$(date +%s%3N); sleep "$2"; local b=$(ticks) u=$(date +%s%3N); put "$1 cpu_pct $(awk "BEGIN{printf \"%.1f\", ($b-$a)*1000/($u-$t)}")"; }
mem() { put "$1 mem_kb $(adb shell dumpsys meminfo $PKG | grep -m1 -E "TOTAL PSS|TOTAL" | grep -oE "[0-9]+" | head -1)"; }
centre() { adb shell am start -n $PKG/.ui.MainActivity --ez missions true >/dev/null; sleep 2; top; }
read W H < <(adb shell wm size | tail -1 | sed -E 's/.*: ([0-9]+)x([0-9]+).*/\1 \2/')
top() { for k in 1 2; do adb shell input swipe $((W/2)) $((H*30/100)) $((W/2)) $((H*85/100)) 200; done; sleep 1; }
up() { for k in $(seq 1 ${1:-1}); do adb shell input swipe $((W/2)) $((H*75/100)) $((W/2)) $((H*30/100)) 400; sleep 1; done; }

python3 "$HERE/mock-brains.py" 8036 > "$OUT/brains.txt" 2>&1 & BRAINS=$!
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
adb shell settings put global hide_error_dialogs 1
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; kill $BRAINS; exit 1; }
for p in RECORD_AUDIO POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow || true
adb logcat -G 16M >/dev/null 2>&1; adb logcat -c
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 9
for i in 1 2 3 4 5 6; do look; grep -q "Command" /tmp/ui.xml && break; sleep 5; done; sleep 3; shot 01-home
send "--es lanes $(echo $B | sed s/127.0.0.1/10.0.2.2/) --ei n 4"; sleep 1

cpu home_front 10

# 1. The command centre with nothing to do: how it looks, and what it costs to leave open.
tap "Command"; sleep 4; shot 02-nothing-on; expect "Ready for a big job"; expect "Tell me the job"
sleep 4; cpu centre_idle 20; mem centre_idle; adb shell dumpsys gfxinfo $PKG reset >/dev/null

# 2. One big job, split into parts that run together, filmed.
mark; adb shell screenrecord --bit-rate 8000000 --time-limit 60 /sdcard/film.mp4 & FILM=$!
sleep 1; ask "plan the opening of a small tea shop"
wait_log "note: Split into 8 parts, 6 of them at once" 20; sleep 3; shot 03-one-job; sleep 3; shot 04-one-job-later
# Reading the screen can take ten seconds here, so the second job is asked for first: both looks then fall while the first job still runs.
ask "start a mission to compare three phones for travel"; wait_log "note: Split into 4 parts" 20; shot 05-two-jobs; expect "2 jobs"; expect "at work now|AT ONCE"
cpu centre_working 10; mem centre_working
wait_log "times: 8 parts" 120; wait_log "times: 4 parts" 90; wait $FILM; adb pull /sdcard/film.mp4 "$OUT/film.mp4" >/dev/null 2>&1
adb logcat -d -s JarvisMission | grep "times:" | sed 's/.*times: /two at once: /' | tee -a "$OUT/numbers.txt"
put "asked at the same moment: $(curl -s $B/seen)"
adb shell dumpsys gfxinfo $PKG | head -20 > "$OUT/frames-centre.txt"
sleep 2; centre; shot 06-finished; expect "Three phones compared"; up 2; tap "Tea shop opening"; sleep 1; up 1; shot 07-finished-below; expect "Open the document"
adb shell ls "/sdcard/Download/JARVIS/" | tee "$OUT/downloads.txt"; grep -qi "tea shop" "$OUT/downloads.txt" || miss "the document in Downloads"; adb pull "/sdcard/Download/JARVIS/." "$OUT/files" >/dev/null 2>&1

# 3. The same job alone, on four brains and then on one, to see what the others bring.
for n in 4 1; do curl -s $B/calm >/dev/null; sleep 61; send "--es lanes http://10.0.2.2:8036 --ei n $n"; mark; ask "plan the opening of a small tea shop"; wait_log "times: 8 parts" 240; adb logcat -d -s JarvisMission | grep "times:" | sed "s/.*times: /$n brain(s): /" | tee -a "$OUT/numbers.txt"; done
curl -s $B/calm >/dev/null; send "--es lanes http://10.0.2.2:8036 --ei n 4"; sleep 61

# 4. One brain reaches its limit in the middle: the part goes on in another, and the job says so.
curl -s "$B/spend?model=120b&for=100" >/dev/null; mark; ask "start a mission to compare three phones for travel"
wait_log "note: .*(limit|busy).*Another brain took over" 40; centre; shot 08-another-brain; expect "rests to"; wait_log "Done: Done" 90; sleep 30

# 5. Told what to do in the middle: how is it going, pause, go on, change, stop.
curl -s $B/calm >/dev/null; mark; ask "plan the opening of a small tea shop"; wait_log "Working: .*Working" 25; sleep 2
ask "how is the tea shop going"; sleep 2; ask "pause the tea shop job"; wait_log "Paused:" 15; centre; shot 09-paused; up 1; expect "Go on"
ask "continue the tea shop job"; wait_log "Working:" 10; sleep 3
ask "change the tea shop job: serve only cold drinks"; wait_log "note: You added" 10; wait_log "note: .*(being done for that|had to be done)" 40; shot 10-changed
ask "stop the tea shop job"; wait_log "Stopped" 10; sleep 2; shot 11-stopped

# 6. Every brain at its limit and the phone asleep: the job sleeps too, wakes by itself and is finished.
curl -s $B/calm >/dev/null; mark; ask "plan the opening of a small tea shop"; wait_log "Working: .*Working" 25; curl -s "$B/spend?model=all&for=125" >/dev/null
adb shell input keyevent 3; sleep 1; adb shell dumpsys battery unplug; adb shell input keyevent 26; sleep 2; adb shell dumpsys deviceidle force-idle | tee -a "$OUT/doze.txt"
wait_log "sleeping: goes on in" 90; adb shell dumpsys deviceidle get deep | tee -a "$OUT/doze.txt"; adb shell dumpsys power | grep -iE "_WAKE_LOCK .*jarvis:mission" > "$OUT/wakelock-asleep.txt"; [ -s "$OUT/wakelock-asleep.txt" ] && miss "the processor let go while the job sleeps"
cpu asleep 20
wait_log "going on: Resting" 200; adb shell dumpsys deviceidle get deep | tee -a "$OUT/doze.txt"; wait_log "Done: Done" 120
sleep 3; adb logcat -d -s JarvisMission | grep -E "sleeping|going on|times" | sed 's/.*JarvisMission: /asleep: /' | tee -a "$OUT/numbers.txt"
adb shell dumpsys deviceidle unforce >/dev/null; adb shell dumpsys battery reset; adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 2; shot 12-after-sleep

# 7. Closed by Android in the middle: it goes on where it was, and nothing is done twice.
curl -s $B/calm >/dev/null; mark; ask "plan the opening of a small tea shop"; wait_log "Working: .*Done" 40; sleep 1; adb shell am force-stop $PKG; sleep 2
send "--es lanes http://10.0.2.2:8036 --ei n 4"; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; wait_log "going on: Working, [1-9] of 8" 25; wait_log "Done: Done" 120

# 8. A part that needs the owner's screen waits for their word, while the rest is finished.
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; adb shell settings put secure accessibility_enabled 1; sleep 4
mark; ask "start a mission to get the sports day ready"; wait_log "Asking:" 60; centre; shot 13-needs-you; expect "I need your screen for"; tap "Skip it"; wait_log "Done: Done, Done, Failed, Done" 30; sleep 2; shot 14-skipped; tap "Read it"; sleep 1; up 1; shot 14b-read; expect "didn.t want your screen"

# 9. In another app while two jobs run: the note, and what it costs.
curl -s $B/calm >/dev/null; mark; ask "start two jobs: plan the opening of a small tea shop; compare three phones for travel"; adb shell am start -a android.settings.SETTINGS >/dev/null; sleep 6
cpu other_app 10; adb shell cmd statusbar expand-notifications; sleep 2; shot 15-note; expect "jobs at once|parts done"; adb shell cmd statusbar collapse
wait_log "times: 8 parts" 150; sleep 3; adb shell dumpsys activity services $PKG | grep -q "JobService" && miss "its service gone when the jobs are done"

# 10. On a small phone with large letters.
adb shell wm size 720x1280; adb shell wm density 320; adb shell settings put system font_scale 1.3; sleep 2; curl -s $B/calm >/dev/null; ask "start two jobs: plan the opening of a small tea shop; compare three phones for travel"; sleep 7; centre; shot 16-small
adb shell input swipe 360 960 360 380 400; sleep 1; shot 17-small-below; adb shell wm size reset; adb shell wm density reset; adb shell settings put system font_scale 1.0

mark; adb shell dumpsys gfxinfo $PKG | head -30 > "$OUT/frames.txt"
adb logcat -d -b crash > "$OUT/crashes.txt"; grep -q "Process: $PKG" "$OUT/crashes.txt" && miss "no crash (see crashes.txt)"
kill $BRAINS
[ $fail = 0 ] && echo "ALL SEEN" | tee "$OUT/RESULT.txt" || { echo "PROBLEMS" | tee "$OUT/RESULT.txt"; cat "$OUT/problems.txt"; }
exit $fail
