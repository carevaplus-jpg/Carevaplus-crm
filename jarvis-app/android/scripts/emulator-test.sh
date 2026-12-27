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
# Scroll down until the text is on screen (at most 45 tries), then tap it.
find_tap() {
  for i in $(seq 1 90); do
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
# 0.4.0: God mode hides the text box behind a keyboard button; open it when it's hidden.
ensure_input() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
  grep -q "android.widget.EditText" /tmp/ui.xml || { tap "content-desc:Type instead"; sleep 1; }
}
ask() { ensure_input; tap "class:android.widget.EditText"; sleep 1; adb shell input text "$1"; adb shell input keyevent 111; sleep 1; tap "Send"; }
# Polls every second, for quick states like "SPEAKING".
wait_quick() {
  for i in $(seq 1 $2); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
    grep -qE -- "$1" /tmp/ui.xml && { echo "seen after ${i}s: $1"; return 0; }
    sleep 1
  done
  echo "MISSING after $2 s: $1" | tee -a "$OUT/problems.txt"; fail=1; return 1
}
down() { adb shell input swipe $X $HIGH $X $LOW 350; sleep 1; }
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; exit 1; }
for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS CAMERA; do adb shell pm grant $PKG android.permission.$p || true; done
adb logcat -G 16M >/dev/null 2>&1 || true
adb logcat -c
adb shell am start -W -n $PKG/.ui.MainActivity
sleep 8
sleep 2
shot 01-home
expect "JARVIS"
expect 'content-desc="JARVIS orb"'
expect "is off"
ensure_input
expect "android.widget.EditText"

# A quick command that needs no cloud: the time.
ensure_input; tap "class:android.widget.EditText"; sleep 1
adb shell input text "what%stime%sis%sit"; sleep 1
adb shell input keyevent 111   # hide the keyboard
sleep 1
tap "Send"; sleep 4
shot 02-time-answer
expect "It.{1,6}s [0-9]"

# Without a key the cloud brain explains what to do.
ensure_input; tap "class:android.widget.EditText"; sleep 1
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
scroll_to "Match with"; sleep 2
shot 06b-wake-test
expect "Listening. Say|Paused while"
adb logcat -d | grep -E "JarvisWake" | tail -10 > "$OUT/wake-log.txt" || true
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
ensure_input; tap "class:android.widget.EditText"; sleep 1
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
  for i in $(seq 1 90); do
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
# The 0.3.0 checks look at the HUD, so switch the look to HUD first.
tap "Settings"; sleep 3
scroll_to "Home screen"; adb shell input swipe $X $((H * 60 / 100)) $X $((H * 40 / 100)) 300; sleep 1
tap "HUD"; sleep 1
adb shell input keyevent 4; sleep 2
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

# ---------- 0.4.0: voice first ----------
# Back to God mode, download Alan's voice and hear it.
tap "Settings"; sleep 3
for i in $(seq 1 30); do down; done
scroll_to "Home screen"; adb shell input swipe $X $((H * 60 / 100)) $X $((H * 40 / 100)) 300; sleep 1
tap "God"; sleep 1
for i in $(seq 1 30); do down; done
shot 30-voice-card
find_tap "Download Alan, British"; sleep 5
shot 31-voice-downloading
wait_for "Speaking as Alan" 600
shot 32-voice-ready
adb logcat -c
tap "Hear it"; sleep 1
wait_quick "Speed: (Fast|Keeps|Slow)" 40
shot 33-voice-speed
adb logcat -d | grep -E "JarvisVoice|sherpa|onnx" | tail -40 > "$OUT/voice-log.txt" || true
if grep -q "made [0-9]* ms of speech" "$OUT/voice-log.txt"; then echo "neural voice spoke"; else echo "MISSING: neural voice made no speech" | tee -a "$OUT/problems.txt"; fail=1; fi
adb shell dumpsys audio | grep -iE "usage=USAGE_ASSISTANT|AudioTrack|player" | head -20 > "$OUT/audio-players.txt" || true
adb shell input keyevent 4; sleep 3
shot 34-god-home
expect "J.A.R.V.I.S"
expect "VOX ALAN"
# Ask something with a spoken answer, and catch the core while it talks.
ask "status%sreport"
wait_quick "SPEAKING" 30
shot 35-god-speaking
sleep 2
shot 36-god-speaking-2
wait_quick "STANDING BY|LISTENING" 60
shot 37-god-after

# Screen off and locked: "Hey Jarvis" (simulated) lights the screen with the voice mode.
tap "Settings"; sleep 3
for i in $(seq 1 30); do down; done
scroll_to "Listen with the screen off"; sleep 1
shot 38-wake-settings
scroll_to "Full-screen alerts"; sleep 1
shot 38b-wake-settings
adb shell input keyevent 4; sleep 2
adb shell input keyevent 3; sleep 2          # home: JARVIS goes to the background
adb shell locksettings set-pin 1357 > "$OUT/lock.txt" 2>&1 || true   # a real PIN lock for this test
adb shell input keyevent 26; sleep 4         # screen off, which locks the phone
adb shell dumpsys power | grep -m1 -E "mWakefulness=" > "$OUT/power-before.txt" || true
adb shell am broadcast -a com.jithish.jarvis.TEST_WAKE -n $PKG/.services.WakeTestReceiver > "$OUT/test-wake.txt" 2>&1
sleep 4
adb shell dumpsys power | grep -m1 -E "mWakefulness=" > "$OUT/power-after.txt" || true
adb shell dumpsys window | grep -E "mDreamingLockscreen|isKeyguardShowing|mKeyguardShowing|mShowingLockscreen" | head -5 > "$OUT/keyguard.txt" || true
adb shell dumpsys activity activities | grep -E "VoiceActivity" | head -5 > "$OUT/voice-activity.txt" || true
shot 39-lockscreen-voice
if grep -q "Awake" "$OUT/power-after.txt"; then echo "screen lit"; else echo "MISSING: screen stayed off after the wake" | tee -a "$OUT/problems.txt"; fail=1; fi
if grep -q "VoiceActivity" "$OUT/voice-activity.txt"; then echo "voice mode shown"; else echo "MISSING: voice mode not shown over the lock screen" | tee -a "$OUT/problems.txt"; fail=1; fi
sleep 3
shot 40-lockscreen-voice-2
sleep 15
adb shell dumpsys activity activities | grep -E "VoiceActivity" | head -3 > "$OUT/voice-activity-after.txt" || true
shot 41-after-voice-closed
adb shell dumpsys window | grep -E "isKeyguardShowing|mKeyguardShowing" | head -3 > "$OUT/keyguard-after.txt" || true
adb shell locksettings clear --old 1357 >> "$OUT/lock.txt" 2>&1 || true
adb shell input keyevent 82; sleep 1; adb shell wm dismiss-keyguard; sleep 2

# ---------- 0.5.0: Liquid Glass ----------
adb shell am start -n $PKG/.ui.MainActivity; sleep 3
tap "Settings"; sleep 3
for i in $(seq 1 30); do down; done
scroll_to "Home screen"; adb shell input swipe $X $((H * 60 / 100)) $X $((H * 40 / 100)) 300; sleep 1
tap "Glass"; sleep 1
shot 42-glass-settings
adb shell input keyevent 4; sleep 2
adb shell am force-stop $PKG; sleep 1
adb shell am start -n $PKG/.ui.MainActivity
sleep 1; shot 43-face-scan
sleep 1; shot 43b-face-scan-done
sleep 3
shot 44-glass-home
expect "JARVIS"
ask "status%sreport"
wait_quick "Speaking" 30
shot 45-glass-speaking
sleep 2
shot 45b-glass-speaking
wait_quick "Say .Hey Jarvis.|Tap the orb" 60
shot 46-glass-after
# Locked phone, Liquid Glass voice screen.
adb shell input keyevent 3; sleep 2
adb shell locksettings set-pin 1357 >> "$OUT/lock.txt" 2>&1 || true
adb shell input keyevent 26; sleep 4
adb shell am broadcast -a com.jithish.jarvis.TEST_WAKE -n $PKG/.services.WakeTestReceiver >> "$OUT/test-wake.txt" 2>&1
sleep 1; shot 47-glass-lock-scan
sleep 3; shot 48-glass-lock-voice
sleep 3; shot 48b-glass-lock-voice
adb shell dumpsys activity activities | grep -E "VoiceActivity" | head -3 > "$OUT/glass-voice-activity.txt" || true
if grep -q "VoiceActivity" "$OUT/glass-voice-activity.txt"; then echo "glass voice mode shown"; else echo "MISSING: glass voice mode not shown" | tee -a "$OUT/problems.txt"; fail=1; fi
sleep 15
adb shell locksettings clear --old 1357 >> "$OUT/lock.txt" 2>&1 || true
adb shell input keyevent 82; sleep 1; adb shell wm dismiss-keyguard; sleep 2

# ---------- 0.6.0: Siri-style glow over other apps, proactive and update settings, mic fix ----------
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow >> "$OUT/lock.txt" 2>&1 || true
adb shell am start -n $PKG/.ui.MainActivity; sleep 3
tap "Settings"; sleep 3
scroll_to "How proactive"; sleep 1
shot 49-proactive-settings
expect "Very proactive"
scroll_to "Check for updates now"; sleep 1
shot 50-updates
expect "JARVIS 0.7"
find_tap "Check for updates now"; sleep 8
shot 50b-update-check
scroll_to "Fix microphone"; sleep 3
shot 51-mic-test
expect "Microphone input"
adb shell input keyevent 4; sleep 2
adb shell am start -a android.settings.SETTINGS; sleep 3   # another app in front, phone unlocked
adb shell am broadcast -a com.jithish.jarvis.TEST_WAKE -n $PKG/.services.WakeTestReceiver >> "$OUT/test-wake.txt" 2>&1
sleep 0.6; shot 52-siri-glow
sleep 0.8; shot 52b-siri-glow
adb shell dumpsys window windows | grep -E "JARVIS glow" | head -3 > "$OUT/glow-window.txt" || true
adb shell dumpsys activity activities | grep -E "VoiceActivity" | head -3 > "$OUT/glow-voice-activity.txt" || true
if grep -q "JARVIS glow" "$OUT/glow-window.txt" || grep -q "VoiceActivity" "$OUT/glow-voice-activity.txt"; then echo "glow or voice mode shown over another app"; else echo "MISSING: no glow and no voice mode over another app" | tee -a "$OUT/problems.txt"; fail=1; fi
sleep 12; shot 53-glow-after
# The wake turn ends in about a second on the emulator (no speech recognizer), so also show the glow on its own.
adb shell am broadcast -a com.jithish.jarvis.TEST_WAKE --ez glow true -n $PKG/.services.WakeTestReceiver >> "$OUT/test-wake.txt" 2>&1
sleep 1.5; shot 54-glow-demo
sleep 1; shot 54b-glow-demo
adb shell dumpsys window windows > "$OUT/windows-glow.txt" 2>&1 || true
adb shell dumpsys SurfaceFlinger --list > "$OUT/surfaces-glow.txt" 2>&1 || true

# ---------- 0.7.0: orb, devices, screen sense, Voice ID, hands, moods, memory ----------
# Note: Android's own Settings app hides every app's overlay windows, so overlays are checked over the home screen.
home() { adb shell input keyevent 3; sleep 3; }
visible() { adb shell dumpsys window windows | awk -v w="$1" '$0 ~ "u0 "w"\\}" {f=1} f && /isVisible=/ {print; exit}'; }
adb shell am start -n $PKG/.ui.MainActivity; sleep 3
tap "Settings"; sleep 3
scroll_to "My character"; sleep 1
shot 55-alive-settings
expect "Moods through the day"
scroll_to "Answer in my mix"; sleep 1; shot 56-talk-settings
scroll_to "See what I remember"; sleep 1; shot 57-memory-settings
scroll_to "Screen access"; sleep 1; shot 58-screen-sense-settings
scroll_to "Download Voice ID"; sleep 1; shot 59-voice-id
find_tap "Download Voice ID (30 MB)"
wait_for "Teach JARVIS my voice" 120
shot 60-voice-id-ready
scroll_to "Test the TV"; sleep 1
find_tap "Test the TV"; sleep 2
expect "address isn"
shot 61-devices
adb shell input keyevent 4; sleep 2
adb shell am start -n $PKG/.ui.MainActivity; sleep 2
tap "Settings"; sleep 2
find_tap "See what I remember"; sleep 2
shot 62-memory-screen
expect "ROUTINES"
adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 2
# Home devices by voice command (instant commands work without a cloud key).
adb shell am start -n $PKG/.ui.MainActivity; sleep 2
adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE --es ask 'turn on the TV' -n $PKG/.services.WakeTestReceiver" >> "$OUT/test-wake.txt" 2>&1; sleep 4
shot 63-tv-command
expect "TV.s address isn"
adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE --es ask 'lock my computer' -n $PKG/.services.WakeTestReceiver" >> "$OUT/test-wake.txt" 2>&1; sleep 4
shot 64-pc-command
expect "computer.s address isn"
# The orb over the home screen, for those who like it better than the character of 4.0 (that has a test of its own).
adb shell am broadcast -a com.jithish.jarvis.TEST_WAKE --ez personon false -n $PKG/.services.WakeTestReceiver >> "$OUT/test-wake.txt" 2>&1
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow || true
home; sleep 2
shot 65-orb-home
visible "JARVIS orb" > "$OUT/orb-visible.txt"
if grep -q "isVisible=true" "$OUT/orb-visible.txt"; then echo "orb visible over the home screen"; else echo "MISSING: orb not visible over the home screen" | tee -a "$OUT/problems.txt"; fail=1; fi
adb shell am broadcast -a com.jithish.jarvis.TEST_WAKE --ez orbtap true -n $PKG/.services.WakeTestReceiver >> "$OUT/test-wake.txt" 2>&1
sleep 0.6; shot 66-orb-tap
visible "JARVIS glow" > "$OUT/glow-visible.txt"
sleep 0.8; shot 66b-orb-tap
sleep 5
adb shell am broadcast -a com.jithish.jarvis.TEST_WAKE --ez glow true -n $PKG/.services.WakeTestReceiver >> "$OUT/test-wake.txt" 2>&1
sleep 1.2; shot 67-glow-home
visible "JARVIS glow" >> "$OUT/glow-visible.txt"
if grep -q "isVisible=true" "$OUT/glow-visible.txt"; then echo "glow visible over the home screen"; else echo "MISSING: glow not visible over the home screen" | tee -a "$OUT/problems.txt"; fail=1; fi
sleep 6
# Screen sense over the home screen, with screen access turned on.
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility
adb shell settings put secure accessibility_enabled 1
sleep 3; home
adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE --es ask 'what is this' -n $PKG/.services.WakeTestReceiver" >> "$OUT/test-wake.txt" 2>&1
sleep 1; shot 68-screen-sense
sleep 6
adb shell am start -n $PKG/.ui.MainActivity; sleep 3
shot 68b-screen-sense-answer
expect "what is this"
home
# A swipe changes the song; a wave wakes JARVIS.
adb shell am broadcast -a com.jithish.jarvis.TEST_WAKE --es motion SwipeLeft -n $PKG/.services.WakeTestReceiver >> "$OUT/test-wake.txt" 2>&1
sleep 2
adb shell am broadcast -a com.jithish.jarvis.TEST_WAKE --es motion Wave -n $PKG/.services.WakeTestReceiver >> "$OUT/test-wake.txt" 2>&1
sleep 0.8; shot 69-wave
sleep 5
# Hand-movement watch with the (emulated) front camera.
adb shell am start -n $PKG/.ui.MainActivity; sleep 2
tap "Settings"; sleep 2
find_tap "Wave and swipe"; sleep 3
shot 70-hands-on
home; sleep 3
adb shell dumpsys activity services $PKG | grep -E "GestureWatchService" | head -3 > "$OUT/hands-service.txt" || true
if grep -q "GestureWatchService" "$OUT/hands-service.txt"; then echo "hand watch running"; else echo "MISSING: hand watch not running" | tee -a "$OUT/problems.txt"; fail=1; fi
shot 71-hands-home
adb shell dumpsys window windows > "$OUT/windows-07.txt" 2>&1 || true

adb logcat -d > "$OUT/logcat.txt"
if grep -E "FATAL EXCEPTION|ANR in $PKG" "$OUT/logcat.txt" > "$OUT/crashes.txt"; then echo "CRASH found"; fail=1; else rm -f "$OUT/crashes.txt"; fi
grep -E "JarvisOrb|JarvisGlow|JarvisHands|JarvisScreen|JarvisVoiceId" "$OUT/logcat.txt" | head -200 > "$OUT/seven-log.txt" || true
grep -iE "jarvis|onnx|mediapipe|llama|AndroidRuntime" "$OUT/logcat.txt" | grep -iE " E |error|exception" | head -80 > "$OUT/errors.txt" || true
echo "fail=$fail" > "$OUT/RESULT.txt"
exit 0
