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
for i in $(seq 1 30); do w=$(python3 -c "print([3,4,5,6,7,8,9,10,12,14][($i-1)%10])")
  adb shell am force-stop $PKG; sleep 1; adb logcat -c; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep $w; adb shell input tap $P; sleep 3; adb exec-out screencap -p > /tmp/s.png; look
  if grep -qE "Your models|New model|Floor plan|As a photo|Choose a picture" /tmp/ui.xml; then r=opened; ok=$((ok+1)); elif grep -qiE 'LISTENING|catch that|content-desc="Stop"' /tmp/ui.xml; then r=LISTENS; talk=$((talk+1)); cp /tmp/s.png out/listens-$i.png; cp /tmp/ui.xml out/listens-$i.xml; else r=nothing; none=$((none+1)); cp /tmp/s.png out/nothing-$i.png; cp /tmp/ui.xml out/nothing-$i.xml; fi
  echo "go $i, tap after ${w}s: $r; $(adb logcat -d | grep -cE 'JarvisPerson.*drawing with') person, skipped $(adb logcat -d -s Choreographer | grep -oE 'Skipped [0-9]+' | grep -oE '[0-9]+' | sort -n | tail -1)"
done; echo "RESULT $KIND: opened $ok, listens $talk, nothing $none"
