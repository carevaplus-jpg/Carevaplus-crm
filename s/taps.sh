#!/usr/bin/env bash
# Cold start, one tap on "3D studio" at a given moment: does the studio open, or does JARVIS start to listen?
set -u; APK=$1; KIND=$2; PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd); ADB=$(command -v adb); adb() { timeout 40 "$ADB" "$@"; }; mkdir -p out
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell settings put global hide_error_dialogs 1; adb install -r "$APK" >/dev/null || exit 1
for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p; done; adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow; adb logcat -G 16M
look() { rm -f /tmp/ui.xml; for k in 1 2 3; do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 && return; done; echo "<hierarchy/>" > /tmp/ui.xml; }
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 20
P=; for i in 1 2 3 4 5 6; do look; P=$(python3 "$HERE/ui.py" /tmp/ui.xml "3D studio") && break; sleep 4; done; echo "studio at $P"; [ -n "$P" ] || exit 1
[ "$KIND" = without ] && { adb shell am broadcast --include-stopped-packages -a com.jithish.jarvis.TEST_WAKE --ez personon false -n $PKG/.services.WakeTestReceiver >/dev/null; sleep 3; }
ok=0; talk=0; none=0
now() { adb shell date +%H:%M:%S.%3N | tr -d '\r'; }
for i in $(seq 1 13); do
  adb shell am force-stop $PKG; sleep 1; adb logcat -c; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 7
  adb shell screenrecord --bit-rate 6000000 --time-limit 30 /sdcard/film.mp4 & F=$!
  sleep 4; [ $((i % 2)) = 0 ] && sleep 3; look; Q=$(python3 "$HERE/ui.py" /tmp/ui.xml "3D studio"); a=$(now); adb shell input tap ${Q:-$P}; b=$(now); sleep 6; look
  if grep -qE "Your models|New model|Floor plan|As a photo|Choose a picture" /tmp/ui.xml; then r=opened; ok=$((ok+1)); elif grep -qiE 'LISTENING|catch that|content-desc="Stop"' /tmp/ui.xml; then r=LISTENS; talk=$((talk+1)); else r=nothing; none=$((none+1)); fi
  echo "go $i: $r; at ${Q:-none}; tap $a to $b; person $(adb logcat -d | grep -E 'JarvisPerson.*drawing with' | awk '{print $2}' | tr '\n' ' ') skipped $(adb logcat -d -s Choreographer | grep Skipped | awk '{print $2"="$8}' | tail -5 | tr '\n' ' ')"
  adb logcat -d | grep -iE "JarvisTalk|SpeechRecog|startListening|JarvisEar|AudioRecord" | head -3 | cut -c1-150; wait $F
done; echo "RESULT $KIND: opened $ok, listens $talk, nothing $none"
