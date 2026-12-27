#!/usr/bin/env bash
# JARVIS 4.0.0: the character. "phone": on the home screen, over other apps, dragged, told, talking, put away.
# "tv": on an Android TV, on JARVIS's own screen and over other apps, moved by the remote and from a stand-in phone.
# Usage: emulator-test-40.sh <phone|tv> <apk-dir> <out-dir>
set -u
MODE=$1; APKS=$2; OUT=$3; PKG=com.jithish.jarvis; TV=com.jithish.jarvis.tv; HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd); fail=0
ADB=$(command -v adb); adb() { timeout 90 "$ADB" "$@"; }
look() { rm -f /tmp/ui.xml; for i in 1 2 3; do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 && return; done; echo "<hierarchy/>" > /tmp/ui.xml; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
miss() { echo "MISSING: $1" | tee -a "$OUT/problems.txt"; fail=1; }
note() { echo "$1" | tee -a "$OUT/notes.txt"; }
expect() { for i in 1 2 3 4; do look; grep -qiE -- "$1" /tmp/ui.xml && { echo "seen: $1"; return 0; }; sleep 1; done; miss "$1"; cp /tmp/ui.xml "$OUT/not-seen-$(echo "$1" | tr -c 'a-zA-Z0-9' '-' | cut -c1-40).xml"; return 1; }
clear() { adb logcat -d -s JarvisPerson JarvisWall JarvisUpdate JarvisLive JarvisStage AndroidRuntime >> "$OUT/log.txt"; adb logcat -c; }
wait_log() { for i in $(seq 1 $2); do adb logcat -d -s JarvisPerson JarvisWall JarvisUpdate | grep -qE -- "$1" && { echo "log seen after ${i}s: $1"; return 0; }; sleep 1; done; miss "log: $1"; return 1; }
# Where the character's window is: left top right bottom.
frame() { adb shell dumpsys window windows | tr -d '\r' | grep -A40 "Window{.*JARVIS character" | grep -m1 -oE " frame=\[[-0-9]+,[-0-9]+\]\[[-0-9]+,[-0-9]+\]" | grep -oE "[-0-9]+" | tr '\n' ' '; }
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell settings put global hide_error_dialogs 1

if [ "$MODE" = phone ]; then
  python3 "$HERE/mock-openjarvis.py" 8000 > "$OUT/mock.txt" 2>&1 & MOCK=$!
  send() { adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >> "$OUT/test-wake.txt" 2>&1; }
  ask() { echo "ask: $1"; send "--es ask '$1'"; }
  adb install -r "$APKS/jarvis-test.apk" || { echo "install failed" > "$OUT/problems.txt"; exit 1; }
  for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p || true; done; adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
  adb logcat -G 16M >/dev/null 2>&1; adb logcat -c
  read W H < <(adb shell wm size | tail -1 | sed -E 's/.*: ([0-9]+)x([0-9]+).*/\1 \2/')
  adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 16; send "--es brain 10.0.2.2:8000"
  # 1. In the rings of the home screen.
  wait_log "drawing with" 20; adb logcat -d -s JarvisPerson | grep -q "can't draw" && miss "it can be drawn on the test phone"; sleep 4; shot 01-home; expect "Your TV"
  ask "tell me something nice"; for i in 1 2 3 4 5 6; do shot 02-home-talks-$i; sleep 0.5; done; sleep 6
  # 2. Over other apps.
  clear; adb shell screenrecord --size 540x1200 --bit-rate 6000000 --time-limit 100 /sdcard/film.mp4 & FILM=$!
  # Android's own Settings hides every app's windows over it, so another app is used.
  app() { adb shell am start -a android.intent.action.VIEW -d content://com.android.contacts/contacts -t vnd.android.cursor.dir/contact >/dev/null 2>&1; }
  app; sleep 4; adb shell pm grant com.google.android.contacts android.permission.POST_NOTIFICATIONS 2>/dev/null; look; P=$(python3 "$HERE/ui.py" /tmp/ui.xml "Skip") && adb shell input tap $P; wait_log "standing over other apps" 12; sleep 5; shot 03-over; F1=$(frame); note "first place: $F1"; set -- $F1; [ $# = 4 ] || { miss "its window"; set -- $((W*6/10)) $((H*6/10)) $W $((H*8/10)); }
  X=$((($1+$3)/2)); Y=$((($2+$4)/2))
  # Dragged to the middle of the left, not to an edge: it stays exactly where it was put.
  adb shell input swipe $X $Y $((W*35/100)) $((H*30/100)) 1500 & sleep 0.9; shot 04-carried; wait $!; wait_log "put down at 0.[34][0-9], 0.[23][0-9]" 6; sleep 1; shot 05-put-down; note "after the drag: $(frame)"
  ask "stand in the top left corner"; sleep 3; shot 06-corner; set -- $(frame); note "top left: $*"; [ "${1:-999}" -lt $((W/8)) ] && [ "${2:-999}" -lt $((H/8)) ] || miss "it stands in the top left corner"
  B=$(( ${4:-0} - ${2:-0} )); ask "get bigger"; for i in $(seq 1 15); do sleep 1; set -- $(frame); [ $(( ${4:-0} - ${2:-0} )) -gt $B ] && break; done; note "bigger after ${i} looks: $*"; [ $(( ${4:-0} - ${2:-0} )) -gt $B ] || miss "bigger"; shot 07-bigger
  ask "stand in the bottom right corner"; sleep 2; ask "dance"; sleep 2; for i in 1 2 3 4; do shot 08-dance-$i; sleep 0.4; done; sleep 4
  # 3. It talks with JARVIS's voice, listens and thinks.
  clear; ask "tell me something nice"; for i in $(seq 1 10); do shot 09-talks-$i; sleep 0.4; done; wait_log "Speaking, speaking|SPEAKING|speaking" 12; sleep 5
  send "--ez orbtap true"; sleep 2; for i in 1 2 3; do shot 10-listens-$i; sleep 0.5; done; adb shell input keyevent 4; sleep 5
  # 4. JARVIS works where it stands: it steps aside for the touch, and comes back.
  adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; adb shell settings put secure accessibility_enabled 1; sleep 3
  ask "stand in the middle"; sleep 3; app; sleep 1; ask "scroll down"; sleep 1; shot 11-aside; sleep 5; shot 12-back; adb logcat -d -s JarvisPerson | grep -E "stepped aside" | head -2 | tee -a "$OUT/notes.txt"; wait $FILM; adb pull /sdcard/film.mp4 "$OUT/film.mp4" >/dev/null 2>&1
  # 5. The phone turned on its side, and back.
  adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 5; shot 13-turned; note "turned: $(frame)"; adb shell settings put system user_rotation 0; sleep 4; note "back up: $(frame)"
  # 6. Put away on the cross, and called back.
  clear; set -- $(frame); X=$(( (${1:-0}+${3:-0})/2 )); Y=$(( (${2:-0}+${4:-0})/2 )); adb shell input swipe $X $Y $((W/2)) $((H*96/100)) 1600 & sleep 1.3; shot 14-cross; wait $!; wait_log "gone from over other apps" 8; ask "show yourself"; wait_log "standing over other apps" 10; sleep 2; shot 15-called-back
  ask "hide yourself"; wait_log "gone from over other apps" 8; sleep 2; shot 16-orb-instead; ask "show yourself"; sleep 3
  # 7. Its page: who it is.
  adb shell am start -n $PKG/.ui.MainActivity --ez person true >/dev/null; sleep 6; shot 20-page; expect "My character"; P=$(python3 "$HERE/ui.py" /tmp/ui.xml "The gentleman") && adb shell input tap $P; sleep 4; shot 21-gentleman; expect "The gentleman, chosen"; P=$(python3 "$HERE/ui.py" /tmp/ui.xml "The bright one") && adb shell input tap $P; sleep 4; shot 22-bright; P=$(python3 "$HERE/ui.py" /tmp/ui.xml "The futurist") && adb shell input tap $P; sleep 3
  for i in 1 2 3; do adb shell input swipe $((W/2)) $((H*80/100)) $((W/2)) $((H*30/100)) 400; sleep 1; shot 23-page-$i; done; expect "On the TV|ON THE TV"
  # 8. The Updates page says what it knows.
  ask "check for updates"; sleep 14; shot 30-updates; adb logcat -d -s JarvisUpdate | tail -5 >> "$OUT/notes.txt"
  # 9. At rest it costs little, and with the screen off nothing.
  adb shell input keyevent 3; sleep 25; adb logcat -d -s JarvisPerson | grep "a second" | tail -3 | tee -a "$OUT/notes.txt"; adb shell "top -b -n 1 -m 12" > "$OUT/top-at-rest.txt"; adb shell dumpsys meminfo $PKG | head -40 > "$OUT/memory.txt"
  clear; adb shell input keyevent 223; sleep 9; N=$(adb logcat -d -s JarvisPerson | grep -c "a second"); sleep 7; M=$(adb logcat -d -s JarvisPerson | grep -c "a second"); note "drawn with the screen off: $N then $M"; [ "$N" = "$M" ] || miss "nothing drawn with the screen off"; adb shell input keyevent 224; kill $MOCK
else
  adb install -r "$APKS/jarvis-tv-test.apk" || { echo "TV install failed" > "$OUT/problems.txt"; exit 1; }
  adb logcat -G 8M >/dev/null 2>&1; adb logcat -c; key() { adb shell input keyevent "$@"; }; drv() { for i in $(seq 1 $2); do grep -qE "$1" "$OUT/driver.txt" && { echo "driver: $1"; return 0; }; sleep 1; done; miss "stand-in phone: $1"; return 1; }
  adb shell am start -n $TV/.WallActivity >/dev/null; sleep 8; look; C=$(grep -oE '"[A-Z2-9]{4} [A-Z2-9]{4}"' /tmp/ui.xml | head -1 | tr -d '" '); P=$(adb logcat -d -s JarvisWall | grep -oE "waiting on [0-9]+" | tail -1 | grep -oE "[0-9]+"); adb forward tcp:47399 tcp:$P
  (cd "$HERE/../../core" && gradle -q wallDriver --args="127.0.0.1:47399 $C 60000 four $OUT/.go" > "$OUT/driver.txt" 2>&1) & DRIVE=$!
  # 1. On JARVIS's own screen, and the question whether it may stay over other apps.
  wait_log "joined to the phone$" 60; wait_log "drawing with" 20; sleep 3; shot 01-own-screen; expect "Shall I stay on the screen"; shot 02-question; key 22; sleep 1; shot 03-not-now-lit; key 21; key 66; wait_log "door opened" 6; sleep 3; shot 04-tv-page; adb shell dumpsys activity activities | grep -m1 ResumedActivity >> "$OUT/notes.txt"
  # What the owner does there with the remote.
  adb shell appops set $TV SYSTEM_ALERT_WINDOW allow; key 4; sleep 4; adb shell dumpsys activity activities | grep -m1 ResumedActivity | grep -q "$TV" || adb shell am start -n $TV/.WallActivity >/dev/null; sleep 3
  # 2. The remote's arrows move it.
  key 21; key 21; key 21; key 21; key 19; key 19; sleep 1; shot 05-arrows; for i in 1 2 3 4; do key 21; look; grep -q "The arrows move me" /tmp/ui.xml && break; done; grep -q "The arrows move me" /tmp/ui.xml || miss "The arrows move me"; key 21; key 23; wait_log "put down at" 5; drv "from the TV: person at 0.[4-7]" 6; sleep 1; shot 06-moved
  # 3. Over other apps.
  clear; adb shell screenrecord --bit-rate 6000000 --time-limit 120 /sdcard/film.mp4 & FILM=$!
  key 3; wait_log "standing over other apps" 12; sleep 4; shot 07-home; adb shell am start -a android.settings.SETTINGS >/dev/null; sleep 4; shot 08-settings-hides-it; key 3; sleep 2; adb shell dumpsys activity services $TV | grep -q OverService || miss "its service"
  sleep 5; shot 08b-over-home; F1=$(frame); touch "$OUT/.go"; drv "showing jobs" 70; sleep 3; F2=$(frame); note "moved from the phone: $F1 -> $F2"; [ "$F1" != "$F2" ] || miss "the phone moves it"; for i in 1 2 3 4 5 6; do shot 09-talks-$i; sleep 0.6; done; wait_log "speaking" 14
  # 4. "Move me with the remote", over another app.
  clear; F1=$(frame); drv "showing a call" 80; wait_log "picked up" 20; sleep 1; key 22; key 22; key 22; key 22; key 22; sleep 1; shot 10-remote; key 23; wait_log "put down at" 9; sleep 1; F2=$(frame); note "by the remote: $F1 -> $F2"; [ "$F1" != "$F2" ] || miss "the remote moves it over another app"; adb shell dumpsys activity activities | grep -m1 ResumedActivity | tee -a "$OUT/notes.txt"
  sleep 6; for i in 1 2 3; do shot 11-own-voice-$i; sleep 0.7; done
  wait $FILM; adb pull /sdcard/film.mp4 "$OUT/film.mp4" >/dev/null 2>&1; adb shell am start -n $TV/.WallActivity >/dev/null; sleep 5; shot 12-back-on-own-screen; wait $DRIVE; grep -q "driver: done" "$OUT/driver.txt" || miss "the stand-in phone's whole round"
  adb logcat -d -s JarvisPerson | grep "a second" | tail -4 | tee -a "$OUT/notes.txt"; adb shell dumpsys meminfo $TV | head -40 > "$OUT/memory.txt"
  # 5. There again after a restart of the TV.
  clear; adb shell appops write-settings; adb shell appops get $TV SYSTEM_ALERT_WINDOW | tee -a "$OUT/notes.txt"; adb reboot; sleep 5; adb wait-for-device; for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done; for i in $(seq 1 30); do [ -n "$(frame)" ] && break; sleep 2; done; F=$(frame); note "after a restart: $F"; adb shell appops get $TV SYSTEM_ALERT_WINDOW | tee -a "$OUT/notes.txt"; adb shell dumpsys activity services $TV | head -12 >> "$OUT/notes.txt"; sleep 6; [ -n "$F" ] || miss "there again after a restart"; shot 13-after-restart
fi
[ "$MODE" = phone ] && P=$PKG || P=$TV; adb shell dumpsys activity exit-info $P > "$OUT/exits.txt"; adb logcat -d -s ActivityManager | grep -E "ANR|Killing.*jithish|died" | tail -20 >> "$OUT/exits.txt"; F=$(adb shell "ls -t /data/anr 2>/dev/null" | head -1 | tr -d "\r"); [ -n "$F" ] && adb pull "/data/anr/$F" "$OUT/anr.txt" >/dev/null 2>&1
clear; adb logcat -d -b crash > "$OUT/crashes.txt"; grep -q "Process: com.jithish" "$OUT/crashes.txt" && miss "no crash (see crashes.txt)"
[ $fail = 0 ] && echo "ALL SEEN" | tee "$OUT/RESULT.txt" || { echo "PROBLEMS" | tee "$OUT/RESULT.txt"; cat "$OUT/problems.txt"; }
exit $fail
