#!/usr/bin/env bash
# JARVIS 0.8.0 walk-through: the voice-first screen, the OpenJarvis brain (a stand-in server on
# the test computer), a plug-in voice server, announcements and the new settings.
# Usage: emulator-test-08.sh <apk> <out-dir>
set -u
APK=$1; OUT=$2; PKG=com.jithish.jarvis
HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
fail=0
# A phone that dies mid-test must end the test, not hang it.
ADB=$(command -v adb); adb() { timeout 90 "$ADB" "$@"; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; dump; cp /tmp/ui.xml "$OUT/$1.xml" 2>/dev/null; }
miss() { echo "MISSING: $1" | tee -a "$OUT/problems.txt"; fail=1; }
tap() { dump; if pos=$(python3 "$HERE/ui.py" /tmp/ui.xml "$1"); then adb shell input tap $pos; echo "tapped '$1'"; else miss "tap target '$1'"; fi; }
expect() { dump; if grep -qiE -- "$1" /tmp/ui.xml; then echo "seen: $1"; else miss "$1"; fi; }
read W H < <(adb shell wm size | tail -1 | sed -E 's/.*: ([0-9]+)x([0-9]+).*/\1 \2/')
X=$((W / 2)); Y=$((H / 2)); LOW=$((H * 80 / 100))
find_tap() {
  for i in $(seq 1 40); do
    dump; if python3 "$HERE/ui.py" /tmp/ui.xml "$1" >/dev/null; then tap "$1"; return 0; fi
    adb shell input swipe $X $LOW $X $((H * 55 / 100)) 400; sleep 1
  done
  miss "after scrolling: $1"; return 1
}
scroll_to() {
  for i in $(seq 1 40); do dump; grep -qiE -- "$1" /tmp/ui.xml && { echo "seen: $1"; return 0; }; adb shell input swipe $X $LOW $X $((H * 55 / 100)) 400; sleep 1; done
  miss "after scrolling: $1"; return 1
}
wait_log() { for i in $(seq 1 $2); do adb logcat -d | grep -qE -- "$1" && { echo "log seen after ${i}s: $1"; return 0; }; sleep 1; done; miss "log: $1"; return 1; }
send() { adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >> "$OUT/test-wake.txt" 2>&1; }

# A stand-in OpenJarvis server; the emulator reaches the test computer at 10.0.2.2.
python3 "$HERE/mock-openjarvis.py" 8000 > "$OUT/mock-server.txt" 2>&1 &
MOCK=$!
sleep 1

# The test phone's own launcher sometimes stalls; its dialog would cover the app. JARVIS's own crashes are still read from the log.
adb shell settings put global hide_error_dialogs 1
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; kill $MOCK; exit 1; }
for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS CAMERA; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow || true
adb logcat -G 16M >/dev/null 2>&1 || true
adb logcat -c
("$ADB" logcat -v time | grep --line-buffered -E "Jarvis|FATAL|AndroidRuntime|Emulat|SurfaceFlinger|lowmemory|lmkd|Watchdog" > "$OUT/live-logcat.txt") &
adb shell am start -n $PKG/.ui.MainActivity; sleep 8

# 1. The voice-first screen is what opens after the update.
shot 01-voice-home
expect "J.A.R.V.I.S."
expect "Tap to talk"
expect "Give me my British voice"
sleep 3; shot 01b-voice-home

# 2. A quick question answered on the phone, shown under the reactor.
send "--es ask 'what time is it'"; sleep 4
shot 02-time
expect "It.s [0-9]"

# 3. Settings by holding the screen.
adb shell input swipe $X $Y $X $Y 1200; sleep 3
shot 03-settings
scroll_to "Voice-first JARVIS"
scroll_to "Quick turn-taking"
scroll_to "Instant replies"
scroll_to "Double clap to wake"
scroll_to "Welcome home"
scroll_to "Butler manner"
scroll_to "The voice"; shot 04-voice-settings
find_tap "ElevenLabs"; sleep 1; scroll_to "Voice ID"; expect "Voice ID"; shot 04b-elevenlabs
find_tap "My voice server"; sleep 1; scroll_to "Voice name"; shot 04c-voice-server
find_tap "192.168.1.20:8880"; sleep 1; adb shell input text "10.0.2.2:8000"; adb shell input keyevent 111; sleep 1
find_tap "Test the voice"; sleep 6
shot 05-voice-test
wait_log "cloud voice first sound in" 15
grep -q "mock: speech" "$OUT/mock-server.txt" && echo "voice server was asked" || miss "voice server request"

# 4. The OpenJarvis brain: connect, then ask something only the server answers.
scroll_to "Brain · your OpenJarvis server"
find_tap "192.168.1.20  or  my-pc.tail123.ts.net"; sleep 1; adb shell input text "10.0.2.2"; adb shell input keyevent 111; sleep 1
find_tap "Test and connect"; sleep 5
shot 06-openjarvis
expect "Connected. Your server offers 2 models"
expect "qwen3:8b"
scroll_to "Say who.s calling"; shot 07-announce-settings
expect "Say who messaged"
scroll_to "Files on this phone"; shot 08-phone-settings
expect "Screen control"
adb shell input keyevent 4; sleep 2
send "--es ask 'tell me how you are thinking today'"; sleep 8
shot 09-server-answer
expect "OpenJarvis brain on your computer"
grep -q "mock: chat model=qwen3:8b" "$OUT/mock-server.txt" && echo "server brain was asked" || miss "server brain request"

# 5. A message arrives: JARVIS says who it's from.
# He keeps back while he listens for a follow-up, so the message comes once that's over.
for i in $(seq 1 20); do dump; grep -q 'text="LISTENING"' /tmp/ui.xml || break; sleep 1; done; echo "follow-up over after $i looks"
send "--es announce Ravi"; sleep 4
shot 10-announce
wait_log "JarvisAnnounce" 10

# 5b. "Daddy's home": the welcome home.
send "--es ask 'daddys home'"; sleep 5
shot 10b-welcome-home
expect "Welcome home"
# 5c. A double clap (from the wake word's microphone, so only checked in the log when "Hey Jarvis" is on).

# 6. Tap anywhere to talk.
sleep 6
# After "Daddy's home" JARVIS may still be listening for an answer; a tap would then stop it.
for i in 1 2 3 4 5 6; do dump; grep -q "content-desc=\"Talk\"" /tmp/ui.xml && break; sleep 4; done
adb shell input tap $X $Y; sleep 1
# The first talk of a morning starts with the briefing.
expect "LISTENING|couldn.t|catch|recognizer|microphone|Good morning, sir"
shot 11-listening
adb shell input tap $X $Y; sleep 2

# 7. Chat with a double-tap, then back.
adb shell input tap $X $Y; adb shell input tap $X $Y; sleep 3
shot 12-chat
adb shell input keyevent 4; sleep 2
shot 13-back-home

# 8. 0.9.0: a reminder set by voice, then rung now with JARVIS in the background.
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 3
send "--es ask 'remind me in 2 minutes to call Ravi'"; sleep 4
expect "Reminder set"
shot 14-reminder-set
adb shell input keyevent 3; sleep 2
send "--ez ring true"; sleep 5
wait_log "JarvisReminder" 10
shot 15-reminder-ringing
expect "JARVIS reminder|REMINDER"
expect "call Ravi"
tap "Done"; sleep 2
shot 16-after-done

# 9. 0.9.0: the hologram workbench by voice, said from the home screen.
adb shell input keyevent 3; sleep 2
send "--es ask 'open the workshop'"; sleep 5
expect "WORKBENCH"
shot 17-workbench
send "--es ask 'take it apart'"; sleep 4
shot 18-workbench-apart
expect "apart|parts"
send "--es ask 'show me the engine'"; sleep 4
shot 19-workbench-engine
send "--es ask 'close the workshop'"; sleep 3
shot 20-workbench-closed

# 10. 1.0.0: the live agent does a job in another app (free brain), then the same with Astra.
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility
adb shell settings put secure accessibility_enabled 1
sleep 10
adb shell input keyevent 3; sleep 2
send "--es live 'open Settings and open Display'"; sleep 3
shot 21-live-start
wait_log "JarvisLive: step 1" 30
sleep 4; shot 22-live-working
wait_log "JarvisLive: end: Finished" 60
shot 23-live-done
expect "Brightness|Display|Dark theme"
adb shell input keyevent 3; sleep 2
send "--es astrabase 'http://10.0.2.2:8000/v1'"; sleep 1
send "--es live 'open Settings and open Display' --ez hard true"; sleep 3
wait_log "JarvisLive: start astra" 20
grep -q "mock: astra" "$OUT/mock-server.txt" && echo "astra was asked" || miss "astra request"
wait_log "JarvisLive: end: Finished" 60
shot 24-astra-done
# Stop in the middle of a job, by voice ("Hey Jarvis, stop" arrives as "stop").
adb shell input keyevent 3; sleep 2
send "--es live 'scroll through the settings forever'"; sleep 5
shot 25-live-stop-bar
send "--es ask 'stop'"; sleep 2
wait_log "JarvisLive: stopped" 10
shot 26-after-stop
"$ADB" get-state >/dev/null 2>&1 || { echo "THE TEST PHONE DIED" | tee -a "$OUT/problems.txt"; echo "fail=1" > "$OUT/RESULT.txt"; exit 1; }
# 11. 1.1.0: a live session: listening all the time, reflexes mid-job, recap, end.
adb shell input keyevent 3; sleep 2
send "--ez session true"; sleep 4
wait_log "JarvisLive: session start" 10
shot 27-session-bar
send "--es live 'scroll through the settings forever'"; sleep 4
send "--es heard 'hold on'"; sleep 2
wait_log "JarvisLive: reflex Pause" 10
shot 28-session-paused
send "--es heard 'carry on'"; sleep 3
wait_log "JarvisLive: reflex Resume" 10
send "--es heard 'stop'"; sleep 2
wait_log "JarvisLive: reflex Stop" 10
send "--es heard 'what did you do'"; sleep 3
wait_log "JarvisLive: reflex Recap" 10
shot 29-session-recap
send "--es heard 'go home'"; sleep 2
wait_log "JarvisLive: reflex Do" 10
send "--es heard 'thats all'"; sleep 3
wait_log "JarvisLive: session end" 10
shot 30-session-ended
"$ADB" get-state >/dev/null 2>&1 || { echo "THE TEST PHONE DIED" | tee -a "$OUT/problems.txt"; echo "fail=1" > "$OUT/RESULT.txt"; exit 1; }
# 12. 1.1.0: a floor plan turned into a 3D hologram on the workbench.
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 3
send "--ez testplan true"; sleep 5
adb shell am start -n $PKG/.ui.MainActivity --ez studio true >/dev/null; sleep 4
wait_log "JarvisStudio: built PLAN" 10
expect "Sample house"
shot 31-floor-3d
send "--es ask 'take it apart'"; sleep 4
shot 32-floor-apart
adb shell input keyevent 4; sleep 2; adb shell input keyevent 4; sleep 2
adb logcat -d | grep -E "JarvisLive" > "$OUT/live-log.txt" || true

# 13. Updates have their own test since 1.3.0: emulator-test-upgrade.sh.

# 14. 1.2.0: a TV with only Sony's Simple IP control (like the owner's), using a stand-in on the test computer.
python3 "$HERE/mock-simple-ip.py" 20060 > "$OUT/simple-ip-mock.txt" 2>&1 &
SIP=$!
sleep 1
adb logcat -c
send "--es tvsetup 10.0.2.2"; sleep 12
wait_log "JarvisTv: simple ip: true" 20
wait_log "JarvisTv: Your TV is set up through Sony's Simple IP control" 20
send "--es tvdo volume --es tvvalue up"; sleep 4
wait_log "JarvisTv: tv said: TV volume 23" 10
send "--es tvdo home"; sleep 4
wait_log "JarvisTv: tv said: Going to the TV's home screen" 10
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 2
adb shell input swipe $X $Y $X $Y 1200; sleep 3
shot 36-tv-setup
adb logcat -d | grep -E "JarvisTv" > "$OUT/tv-log.txt" || true
grep -q "IRCC0000000000000006" "$OUT/simple-ip-mock.txt" || miss "Simple IP stand-in got the Home key"
kill $SIP 2>/dev/null

# Crashes and logs.
adb logcat -d > "$OUT/logcat.txt"
grep -E "FATAL EXCEPTION|AndroidRuntime: (java|kotlin|Caused)" "$OUT/logcat.txt" | head -40 > "$OUT/errors.txt" || true
grep -E "JarvisVoice|JarvisAnnounce|JarvisReminder|cloud voice" "$OUT/logcat.txt" | tail -40 > "$OUT/voice-log.txt" || true
if grep -q "FATAL EXCEPTION" "$OUT/logcat.txt"; then echo "CRASH" | tee -a "$OUT/problems.txt"; fail=1; fi
kill $MOCK 2>/dev/null
echo "fail=$fail" > "$OUT/RESULT.txt"
exit $fail
