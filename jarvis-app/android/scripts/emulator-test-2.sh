#!/usr/bin/env bash
# JARVIS 2.0.0 on a test phone: pictures from the gallery into 3D by tap and by voice, changing and
# walking through a floor plan, saving it, every kind of failure, a mission that writes a PDF, a daily
# routine, and the conversation after a restart.
# Usage: emulator-test-2.sh <apk> <out-dir> [studio|desk]   (the two halves run on two phones at once)
set -u
APK=$1; OUT=$2; PART=${3:-all}; PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd); fail=0
# A test phone that stops answering ends in a clear failure instead of hanging for hours.
ADB=$(command -v adb); adb() { timeout 180 "$ADB" "$@"; }
calm() { grep -q "isn.t responding" /tmp/ui.xml && { p=$(python3 "$HERE/ui.py" /tmp/ui.xml "Wait") && adb shell input tap $p; sleep 2; }; }
dump() { look; calm && look; }
look() { rm -f /tmp/ui.xml; for i in 1 2 3; do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 && return; done; echo "<hierarchy/>" > /tmp/ui.xml; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
miss() { echo "MISSING: $1" | tee -a "$OUT/problems.txt"; fail=1; }
tap() { for i in 1 2 3; do dump; if pos=$(python3 "$HERE/ui.py" /tmp/ui.xml "$1"); then adb shell input tap $pos; echo "tapped '$1'"; return 0; fi; sleep 2; done; miss "tap target '$1'"; cp /tmp/ui.xml "$OUT/no-$(echo "$1" | tr -c 'a-zA-Z0-9' '-').xml"; return 1; }
expect() { for i in 1 2 3; do dump; grep -qiE -- "$1" /tmp/ui.xml && { echo "seen: $1"; return 0; }; sleep 2; done; miss "$1"; return 1; }
wait_log() { for i in $(seq 1 $2); do adb logcat -d | grep -qE -- "$1" && { echo "log seen after ${i}s: $1"; return 0; }; sleep 1; done; miss "log: $1"; return 1; }
send() { adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >> "$OUT/test-wake.txt" 2>&1; }
# Puts a picture in the gallery as the newest one.
picture() { adb push "$HERE/pictures/$1" "/sdcard/Pictures/$1" >/dev/null; adb shell touch "/sdcard/Pictures/$1"; adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null 2>&1; adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$1" >/dev/null 2>&1; sleep 3; }
pick() { sleep 3; shot "$1"; tap "Photo taken"; sleep 1; }
# With a job of two parts the emulator's own renderer crashes the whole test phone when a row lies just at this screen's bottom edge
# (SIGSEGV in its compiled drawing code, seen in a core dump; the same page 30 dp further down is fine). A common shorter screen avoids it.
[ "$PART" = desk ] && { adb shell wm size ${DESK_SIZE:-1080x2280}; sleep 3; }
read W H < <(adb shell wm size | tail -1 | sed -E 's/.*: ([0-9]+)x([0-9]+).*/\1 \2/')

python3 "$HERE/mock-openjarvis.py" 8000 > "$OUT/mock-server.txt" 2>&1 & MOCK=$!
# The test phone's own launcher sometimes stalls; its dialog would cover the app. JARVIS's own crashes are still read from the log.
adb shell settings put global hide_error_dialogs 1
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; kill $MOCK; exit 1; }
for p in RECORD_AUDIO POST_NOTIFICATIONS CAMERA; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow || true
adb logcat -G 16M >/dev/null 2>&1 || true; adb logcat -c
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 9
for i in 1 2 3 4 5 6; do dump; grep -q "3D studio" /tmp/ui.xml && break; sleep 5; done; sleep 4
shot 01-home; expect "3D studio"; expect "Command"

if [ "$PART" != desk ]; then
# 1. A tilted phone photo of a floor plan, chosen by tapping.
picture floor-plan.jpg
tap "3D studio"; sleep 3; shot 02-studio-door; expect "Choose a picture"
tap "Choose a picture"; pick 03-picker
wait_log "JarvisStudio: built PLAN: .* [2-9] rooms" 40; sleep 1; shot 04-plan-building; sleep 4; shot 05-plan
expect "Floor plan"
adb shell input swipe $((W/4)) $((H*4/10)) $((W*3/4)) $((H*45/100)) 500; sleep 1; shot 06-plan-turned
tap "More: Walls"; sleep 1; tap "More: Floors"; wait_log "changed: walls 1.25 floors 2" 10; sleep 1; shot 07-two-floors
send "--es ask 'make the walls blue'"; wait_log "changed: .*paint ff4f8df0" 10; sleep 2; shot 08-blue-by-voice
send "--es ask 'show it as a hologram'"; sleep 3; shot 09-hologram; send "--es ask 'make it solid again'"; sleep 2
send "--es ask 'walk inside'"; sleep 3; shot 10-inside; expect "Drag to look around"
tap "Walk"; sleep 1; tap "Walk"; sleep 1; adb shell input swipe $((W*3/4)) $((H*4/10)) $((W/4)) $((H*4/10)) 500; sleep 1; shot 11-inside-walked
send "--es ask 'come back outside'"; sleep 2
send "--es ask 'save it as a file'"; wait_log "JarvisStudio: saved .*\.glb" 15; sleep 7; shot 12-share; expect "My floor.glb"
adb shell input keyevent 4; sleep 2
adb shell ls -l /sdcard/Download/JARVIS/ | tee "$OUT/downloads.txt"; adb pull "/sdcard/Download/JARVIS/." "$OUT/files" >/dev/null 2>&1

# 2. A photo, asked for by voice from the home screen of the phone.
adb shell input keyevent 3; sleep 2; picture coffee.jpg
send "--es ask 'Jarvis, picture to 3D design'"; pick 13-picker-voice
wait_log "JarvisStudio: depth read in" 60; wait_log "JarvisStudio: built PHOTO: .*depth read" 40; sleep 1; shot 14-photo-building; sleep 4; shot 15-photo
adb shell input swipe $((W/4)) $((H*4/10)) $((W*6/10)) $((H*42/100)) 500; sleep 1; shot 16-photo-turned
tap "Take apart"; sleep 2; shot 17-photo-apart

# 3. A logo.
picture logo.png; send "--es ask 'make my logo 3D'"; pick 18-picker-logo
wait_log "JarvisStudio: built SHAPE" 40; sleep 5; shot 19-logo

# 4. Pictures that can't work say why, and the way on works.
picture blank.png; send "--es ask 'make my floor 3D'"; pick 20-picker-blank
wait_log "JarvisStudio: no model: I couldn.t find walls" 40; sleep 2; shot 21-no-walls; expect "That one didn.t work"; expect "Choose another picture"
printf 'not a picture' > /tmp/broken.jpg; adb push /tmp/broken.jpg /data/local/tmp/broken.jpg >/dev/null
tap "As a photo"; wait_log "no model: That picture looks empty" 20; shot 22-empty
# Backing out of the picker leaves nothing stuck.
tap "Choose another picture"; sleep 3; adb shell input keyevent 4; sleep 2; shot 23-picker-cancelled; expect "Choose another picture"
adb shell input keyevent 4; sleep 2; shot 24-shelf; expect "Your models"

# 5. A restart keeps the models.
adb shell am force-stop $PKG; sleep 1; adb shell am start -n $PKG/.ui.MainActivity --ez studio true >/dev/null; sleep 8
expect "My floor"; tap "My floor"; sleep 4; shot 25-floor-after-restart; expect "Floor plan"
adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 2

# 9. A short film of the home screen, a floor plan being built, turned and walked through.
adb shell am force-stop $PKG; sleep 1; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 7
adb shell screenrecord --bit-rate 6000000 --time-limit 42 /sdcard/film.mp4 & FILM=$!
sleep 4; tap "3D studio"; sleep 2; tap "My floor"; sleep 7
adb shell input swipe $((W/4)) $((H*4/10)) $((W*3/4)) $((H*42/100)) 900; sleep 1
send "--es ask 'walk inside'"; sleep 3; tap "Walk"; sleep 1; tap "Walk"; wait $FILM
adb pull /sdcard/film.mp4 "$OUT/film.mp4" >/dev/null 2>&1
fi

if [ "$PART" != studio ]; then
# 6. A mission: planned, worked through, a PDF written, checked and reported.
send "--es brain 10.0.2.2:8000"; sleep 1
send "--es ask 'start a mission to work out the prices and write a quotation as a PDF'"; sleep 3; shot 26-mission-plan
wait_log "JarvisMission: Working" 30; sleep 2; shot 27-mission-working; expect "Work out the prices"
wait_log "JarvisPdf: made .*pdf" 40; wait_log "JarvisMission: Done: Done, Done" 40; sleep 3; shot 28-mission-done; expect "37,760"
adb shell input keyevent 4; sleep 3; shot 29-home-file; expect "Quotation for website and apps.pdf"
adb pull "/sdcard/Download/JARVIS/." "$OUT/files" >/dev/null 2>&1; ls -l "$OUT/files" | tee -a "$OUT/downloads.txt"
ls "$OUT"/files/*.pdf >/dev/null 2>&1 || miss "the PDF in Downloads"

# 7. A daily routine set by voice, shown, and run.
send "--es ask 'every morning at 8, tell me the time'"; sleep 4; shot 30-routine-set; expect "8:00 AM"
wait_log "JarvisRoutine: next: 8:00 AM" 10
adb shell dumpsys alarm | grep -A3 "$PKG" | grep -q "RoutineReceiver" && echo "alarm is set" || miss "the routine's alarm"
sleep 8; send "--ez routine true"; wait_log "JarvisRoutine: done: " 30; sleep 2; shot 31-routine-ran
tap "Command"; sleep 3; for i in 1 2 3 4; do adb shell input swipe $((W/2)) $((H*8/10)) $((W/2)) $((H*3/10)) 300; done; sleep 1; shot 32-routines; expect "Tell me the time"
adb shell input keyevent 4; sleep 2

# 8. The conversation is still there after a restart.
send "--es ask 'what time is it'"; sleep 5
adb shell am force-stop $PKG; sleep 1; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 8
tap "content-desc:Conversation"; sleep 3; shot 33-conversation; expect "what time is it"
adb shell input keyevent 4; sleep 2
tap "content-desc:Look with the camera"; sleep 4; shot 34-look; adb shell input keyevent 4; sleep 2
tap "content-desc:Settings"; sleep 3; shot 35-settings; adb shell input keyevent 4; sleep 1
fi

adb shell dumpsys gfxinfo $PKG | head -40 > "$OUT/frames.txt"
adb logcat -d | grep -E "JarvisStudio|JarvisMission|JarvisPdf|JarvisRoutine" > "$OUT/log.txt"
adb logcat -d -b crash > "$OUT/crashes.txt"
grep -q "Process: $PKG" "$OUT/crashes.txt" && miss "no crash (see crashes.txt)"
kill $MOCK
[ $fail = 0 ] && echo "ALL SEEN" | tee "$OUT/RESULT.txt" || { echo "PROBLEMS" | tee "$OUT/RESULT.txt"; cat "$OUT/problems.txt"; }
exit $fail
