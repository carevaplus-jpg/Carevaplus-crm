#!/usr/bin/env bash
# How long the light and the arrow stay, for the last version and this one on the same test phone: from the moment they come up
# to the moment they go, beside how long the job itself took. Usage: stays.sh <old apk> <new apk> <out-dir>
set -u
PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd); OUT=$3; mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd); fail=0
ADB=$(command -v adb); adb() { timeout 90 "$ADB" "$@"; }
send() { adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >/dev/null 2>&1; }
put() { echo "$1" | tee -a "$OUT/stays.txt"; }
access() { adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; adb shell settings put secure accessibility_enabled 1; sleep 3; }
still() { send "--es ask stop"; sleep 3; }
page() { still; adb shell input keyevent 3; adb shell am force-stop com.android.settings; sleep 1; adb shell am start -a android.settings.SETTINGS >/dev/null; sleep 5; }
# What the log says of one job, in ms: light up, light gone, the end of the job.
read_log() { adb logcat -d -v epoch -s JarvisStage JarvisLive JarvisGlow > "$OUT/$1.log"; python3 - "$OUT/$1.log" "$1" <<'PY' | tee -a "$OUT/stays.txt"
import re, sys
on = off = start = end = glow = dark = None; ends = ""; hands = lost = 0
for l in open(sys.argv[1], errors="ignore"):
    m = re.match(r"\s*(\d+\.\d+)\s+\d+\s+\d+ \w (\w+)\s*: (.*)", l)
    if not m: continue
    t, tag, w = float(m[1]) * 1000, m[2], m[3]
    if w.startswith("start"): start = start or t
    if w.startswith("light on"): on = on or t; off = None
    if w.startswith("light off"): off = off or t
    if w.startswith("end:"): end = t; ends = w[5:60]
    if w == "yours": hands += 1
    if tag == "JarvisGlow" and w == "show": glow = glow or t
    if tag == "JarvisGlow" and w == "hide": dark = t
f = lambda a, b: "never" if a is None else "still up" if b is None else "%d ms" % (b - a)
print("%s: light stayed %s, job took %s, after the end %s, hands seen %d, listening glow %s. %s" % (sys.argv[2], f(on, off), f(start, end), f(end, off) if end else "-", hands, f(glow, dark), ends))
PY
}
stay() { python3 - "$OUT/$1.log" <<'PY'
import re, sys
on = off = None
for l in open(sys.argv[1], errors="ignore"):
    m = re.match(r"\s*(\d+\.\d+)\s.*JarvisStage: light (on|off)", l)
    if m and m[2] == "on": on = on or float(m[1]); off = None
    elif m: off = off or float(m[1])
print(0 if on is None else 99999 if off is None else int((off - on) * 1000))
PY
}
run() { adb logcat -c; send "$2"; for i in 1 2 3 4; do sleep 0.7; adb exec-out screencap -p > "$OUT/$1-$i.png"; done; sleep ${3:-10}; read_log "$1"; }
python3 "$HERE/mock-openjarvis.py" 8000 > "$OUT/mock.txt" 2>&1 & MOCK=$!
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell settings put global hide_error_dialogs 1; adb shell settings put global stay_on_while_plugged_in 7
round() { local v=$1; adb uninstall $PKG >/dev/null 2>&1; adb install "$2" >/dev/null || { put "$v: install failed"; return; }
  for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p; done; adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
  adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 12; access; send "--es brain 10.0.2.2:8000"; sleep 2
  # 1. One press on an open page, asked for in the chat.
  page; run "$v-one-press" "--es ask 'Press Connected devices'" 9
  # 2. An app opened by its name.
  still; adb shell input keyevent 3; sleep 1; run "$v-open-app" "--es ask 'open Clock'" 7
  # The same words the owner was given to try.
  still; adb shell input keyevent 3; adb shell am force-stop com.android.settings; sleep 1; run "$v-display" "--es ask 'open the Display settings'" 14; adb shell dumpsys activity activities | grep -m1 ResumedActivity | tee -a "$OUT/stays.txt"
  # 3. A job whose brain stops answering, and one that turns out to be done already.
  page; run "$v-brain-lost" "--es live 'the brain talks nonsense'" 14; page; run "$v-done-at-once" "--es live 'is it already done'" 9
  # 4. An ordinary job, start to finish.
  still; adb shell input keyevent 3; adb shell am force-stop com.android.settings; sleep 2; run "$v-whole-job" "--es live 'open the Display settings'" 22
  # 5. Android restarts Screen access in the middle of a job.
  page; adb logcat -c; send "--es live 'scroll through the settings forever'"; sleep 7; adb logcat -d | grep -E "Jarvis(Stage|Live)" > "$OUT/$v-before-restart.log"; adb shell settings put secure enabled_accessibility_services '""'; sleep 1.5; adb logcat -c; access; sleep 6
  adb exec-out screencap -p > "$OUT/$v-restart.png"; adb logcat -d | grep -E "Jarvis(Stage|Live)" > "$OUT/$v-restart.log"
  put "$v-restart: steps after it $(grep -c 'JarvisLive: step' "$OUT/$v-restart.log"), light again $(grep -c 'light on' "$OUT/$v-restart.log")"; send "--es ask stop"; sleep 3; }
round old "$1"; round new "$2"
adb logcat -d -b crash > "$OUT/crashes.txt"; kill $MOCK 2>/dev/null
# This version: never gone in a moment, and there from start to finish.
for n in one-press open-app display brain-lost done-at-once whole-job; do s=$(stay "new-$n"); [ "$s" -ge 2400 ] || { echo "MISSING: $n stays in view ($s ms)" | tee -a "$OUT/problems.txt"; fail=1; }; done
[ "$(grep -c 'light on' "$OUT/new-restart.log")" -ge 1 ] || { echo "MISSING: the light after a restart" | tee -a "$OUT/problems.txt"; fail=1; }
grep -q "Process: $PKG" "$OUT/crashes.txt" && { echo "MISSING: no crash" | tee -a "$OUT/problems.txt"; fail=1; }
[ $fail = 0 ] && echo "ALL SEEN" > "$OUT/RESULT.txt" || echo "PROBLEMS" > "$OUT/RESULT.txt"; exit $fail
