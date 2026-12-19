#!/usr/bin/env bash
# Installs JARVIS on an emulator, walks through the main screens and records screenshots,
# the screen tree and any crash. Usage: emulator-test.sh <apk> <out-dir>
set -u
APK=$1; OUT=$2; PKG=com.jithish.jarvis
HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"
fail=0
shot() { adb exec-out screencap -p > "$OUT/$1.png"; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1; }
tap() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
  if pos=$(python3 "$HERE/ui.py" /tmp/ui.xml "$1"); then adb shell input tap $pos; echo "tapped '$1' at $pos"; else echo "NOT FOUND: '$1'" | tee -a "$OUT/problems.txt"; fail=1; fi
}
expect() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
  if grep -qE -- "$1" /tmp/ui.xml; then echo "seen: $1"; else echo "MISSING: $1" | tee -a "$OUT/problems.txt"; fail=1; fi
}

read W H < <(adb shell wm size | tail -1 | sed -E 's/.*: ([0-9]+)x([0-9]+).*/\1 \2/')
echo "screen $W x $H" > "$OUT/screen.txt"
X=$((W / 2)); LOW=$((H * 80 / 100)); HIGH=$((H * 30 / 100))
up() { adb shell input swipe $X $LOW $X $HIGH 350; sleep 1; }
# Scroll down a page until the text is on screen (at most 25 tries), then tap it.
find_tap() {
  for i in $(seq 1 25); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
    if python3 "$HERE/ui.py" /tmp/ui.xml "$1" >/dev/null; then tap "$1"; return; fi
    adb shell input swipe $X $LOW $X $((H * 55 / 100)) 400; sleep 1
  done
  echo "NOT FOUND after scrolling: '$1'" | tee -a "$OUT/problems.txt"; fail=1
}
# Waits up to $2 seconds for a pattern in the screen tree.
wait_for() {
  for i in $(seq 1 $(( $2 / 5 ))); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
    grep -qE -- "$1" /tmp/ui.xml && { echo "seen after $((i * 5))s: $1"; return 0; }
    sleep 5
  done
  echo "MISSING after $2 s: $1" | tee -a "$OUT/problems.txt"; fail=1; return 1
}
ask() { tap "class:android.widget.EditText"; sleep 1; adb shell input text "$1"; adb shell input keyevent 111; sleep 1; tap "Send"; }
down() { adb shell input swipe $X $HIGH $X $LOW 350; sleep 1; }
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; exit 1; }
for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS CAMERA; do adb shell pm grant $PKG android.permission.$p || true; done
adb logcat -c
adb shell am start -W -n $PKG/.ui.MainActivity
sleep 8
shot 01-home
expect "J A R V I S"
expect "android.widget.EditText"

# A quick command that needs no cloud: the time.
tap "class:android.widget.EditText"; sleep 1
adb shell input text "what%stime%sis%sit"; sleep 1
adb shell input keyevent 111   # hide the keyboard
sleep 1
tap "Send"; sleep 4
shot 02-time-answer
expect "It.{1,6}s [0-9]"

# Without a key the cloud brain explains what to do.
tap "class:android.widget.EditText"; sleep 1
adb shell input text "tell%sme%sa%sjoke"; adb shell input keyevent 111; sleep 1
tap "Send"; sleep 5
shot 03-no-key
expect "free key"
sleep 10
shot 03b-after-speaking
expect 'content-desc="Talk"'

# Settings
tap "Settings"; sleep 3
shot 04-settings-top
for i in 1 2 3 4 5 6 7 8 9 10; do up; shot "05-settings-$(printf %02d $i)"; done

# Turn on the wake word and check the service runs.
for i in 1 2 3 4 5 6 7 8 9 10 11 12; do down; done
find_tap 'Listen for "Hey Jarvis"'; sleep 6
shot 06-wake-on
adb shell dumpsys activity services $PKG > "$OUT/services.txt"
if grep -q "WakeService" "$OUT/services.txt"; then echo "wake service running"; else echo "MISSING: wake service not running" | tee -a "$OUT/problems.txt"; fail=1; fi
adb shell dumpsys notification --noredact | grep -A3 "pkg=$PKG" > "$OUT/notification.txt" || true

# Memory screen
find_tap "What I remember about you"; sleep 2
shot 07-memory
adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 2

# Conversation screen
tap "Conversation"; sleep 2
shot 08-conversation
adb shell input keyevent 4; sleep 2

# Orb: start listening (emulator may have no recognizer; we only check nothing crashes)
tap "JARVIS orb"; sleep 4
shot 09-orb-tap
tap "JARVIS orb"; sleep 2

# Open an app by voice command text
tap "class:android.widget.EditText"; sleep 1
adb shell input text "open%ssettings"; adb shell input keyevent 111; sleep 1
tap "Send"; sleep 4
shot 10-opened-settings
adb shell dumpsys activity activities | grep -m1 -E "mResumedActivity|topResumedActivity" > "$OUT/top-activity.txt" || true
adb shell am start -n $PKG/.ui.MainActivity; sleep 3

# ---------- 0.2.0 ----------
# 3D hologram, full screen and pyramid view.
adb shell input keyevent 111; sleep 1
tap "content-desc:Hologram"; sleep 4
shot 11-hologram
tap "Pyramid view"; sleep 3
shot 12-pyramid
tap "Close"; sleep 2

# Camera vision with the emulator's virtual camera. With no key it explains what's needed.
tap "Camera vision"; sleep 6
shot 13-vision
expect "JARVIS VISION"
tap "Take photo and ask"; sleep 8
shot 14-vision-answer
expect "free Groq key"
adb shell input keyevent 4; sleep 2
# Saying (typing) "what do you see" opens the camera by itself.
ask "what%sdo%syou%ssee"; sleep 5
shot 15-look-command
expect "JARVIS VISION"
adb shell input keyevent 4; sleep 2

# Hand gestures and eye control: switch on, then check the camera mirror runs on the home screen.
tap "Settings"; sleep 3
find_tap "Hand gestures"; sleep 1
find_tap "Eye control"; sleep 1
shot 16-senses-settings
adb shell input keyevent 4; sleep 10
shot 17-senses-home
expect "Front camera for hand and eye control"
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
if grep -q "couldn't start" /tmp/ui.xml; then echo "MISSING: senses failed to start" | tee -a "$OUT/problems.txt"; fail=1; fi
adb logcat -d | grep -iE "mediapipe|JarvisSenses" | tail -40 > "$OUT/senses-log.txt" || true
# Switch them off again so the camera is free.
tap "Settings"; sleep 3
find_tap "Hand gestures"; sleep 1
find_tap "Eye control"; sleep 1

# Offline brain: download the small model, switch it on, and ask with no cloud key.
for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18; do down; done
find_tap "Download Small · Qwen2.5 0.5B"; sleep 5
shot 18-offline-downloading
wait_for "is ready|in use" 900
shot 19-offline-ready
find_tap "Use the offline brain"; sleep 1
adb shell input keyevent 4; sleep 2
ask "What%sis%sthe%scapital%sof%sFrance?"
wait_for "Paris" 240
shot 20-offline-answer
adb shell run-as $PKG ls -la files/models > "$OUT/models.txt" 2>&1 || true

# ---------- 0.3.0 ----------
# Scroll down until the text is on screen, without tapping it.
scroll_to() {
  for i in $(seq 1 25); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
    grep -qi -- "$1" /tmp/ui.xml && return 0
    adb shell input swipe $X $LOW $X $((H * 55 / 100)) 400; sleep 1
  done
  echo "NOT FOUND after scrolling: '$1'" | tee -a "$OUT/problems.txt"; fail=1
}
for p in ACCESS_COARSE_LOCATION READ_CALENDAR; do adb shell pm grant $PKG android.permission.$p || true; done
adb emu geo fix 80.2707 13.0827 || true
# A test calendar with one event starting in 8 minutes (best effort; the emulator may refuse).
NOW=$(( $(date +%s) * 1000 ))
adb shell content insert --uri "content://com.android.calendar/calendars?caller_is_syncadapter=true\&account_name=jarvis-test\&account_type=LOCAL" \
  --bind account_name:s:jarvis-test --bind account_type:s:LOCAL --bind name:s:Test --bind calendar_displayName:s:Test \
  --bind visible:i:1 --bind sync_events:i:1 --bind calendar_access_level:i:700 --bind ownerAccount:s:jarvis-test > "$OUT/calendar.txt" 2>&1 || true
CAL=$(adb shell content query --uri content://com.android.calendar/calendars --projection _id 2>/dev/null | grep -oE "_id=[0-9]+" | tail -1 | cut -d= -f2)
if [ -n "$CAL" ]; then
  adb shell content insert --uri content://com.android.calendar/events --bind calendar_id:i:$CAL --bind title:s:Standup \
    --bind dtstart:l:$((NOW + 8 * 60000)) --bind dtend:l:$((NOW + 38 * 60000)) --bind eventTimezone:s:UTC >> "$OUT/calendar.txt" 2>&1 || true
fi
adb shell am force-stop $PKG; sleep 1
adb shell am start -n $PKG/.ui.MainActivity; sleep 1
shot 21-boot
sleep 8
shot 22-hud-home
expect "POWER"
expect "ATMOS"
expect "AGENDA"
ask "status%sreport"; sleep 8
shot 23-briefing
expect "Battery at [0-9]+ percent"
ask "weather"
wait_for "degrees|location|weather service" 40
shot 24-weather
ask "set%svolume%sto%s40"; sleep 3
expect "Volume at"
ask "pause%sthe%smusic"; sleep 3
expect "Paused"
shot 25-controls
# Low battery heads-up.
adb shell dumpsys battery unplug; adb shell dumpsys battery set level 15
wait_for "Battery at 15 percent" 75
shot 26-heads-up
adb shell dumpsys battery reset
# The new settings section.
tap "Settings"; sleep 3
for i in $(seq 1 30); do down; done
scroll_to "Personality and briefings"; sleep 1
shot 27-settings-personality
scroll_to "Butler"
expect "Butler"
shot 27b-settings-personality
scroll_to "Hear a briefing now"; sleep 1
shot 28-settings-briefing
adb shell input keyevent 4; sleep 2
shot 29-hud-final

adb logcat -d > "$OUT/logcat.txt"
if grep -E "FATAL EXCEPTION|ANR in $PKG" "$OUT/logcat.txt" > "$OUT/crashes.txt"; then echo "CRASH found"; fail=1; else rm -f "$OUT/crashes.txt"; fi
grep -iE "jarvis|onnx|mediapipe|llama|AndroidRuntime" "$OUT/logcat.txt" | grep -iE " E |error|exception" | head -80 > "$OUT/errors.txt" || true
echo "fail=$fail" > "$OUT/RESULT.txt"
exit 0
