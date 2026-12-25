#!/usr/bin/env bash
# JARVIS 2.0.0: a whole update on a test phone, seen in the upgrade chamber: the preview, a wrong
# file, a dropped connection, leaving mid-download, closing Android's install screen, installing for
# real, and the new version waking once.
# Usage: emulator-test-upgrade.sh <this-version.apk> <next-version.apk> <out-dir>
set -u
APK=$1; NEXT=$2; OUT=$3; PKG=com.jithish.jarvis
HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd)
fail=0
dump() { rm -f /tmp/ui.xml; for i in 1 2 3; do adb shell uiautomator dump /sdcard/ui.xml 2>&1 | grep -q dumped && adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 && return 0; sleep 1; done; echo "<none/>" > /tmp/ui.xml; }
pic() { adb exec-out screencap -p > "$OUT/$1.png"; }
shot() { pic "$1"; dump; cp /tmp/ui.xml "$OUT/$1.xml"; }
miss() { echo "MISSING: $1" | tee -a "$OUT/problems.txt"; fail=1; }
seen() { echo "ok: $1" | tee -a "$OUT/passed.txt"; }
expect() { for i in 1 2 3 4; do dump; grep -q "responding" /tmp/ui.xml && { tap "Wait"; sleep 2; dump; }; grep -qiE -- "$1" /tmp/ui.xml && { seen "$1"; return 0; }; sleep 1; done; miss "$1"; return 1; }
absent() { dump; if grep -qiE -- "$1" /tmp/ui.xml; then miss "should not show: $1"; else seen "not shown: $1"; fi; }
tap() { for i in 1 2 3; do dump; if pos=$(python3 "$HERE/ui.py" /tmp/ui.xml "$1"); then adb shell input tap $pos; echo "tapped '$1'"; return 0; fi; sleep 1; done; miss "tap target '$1'"; return 1; }
read W H < <(adb shell wm size | tail -1 | sed -E 's/.*: ([0-9]+)x([0-9]+).*/\1 \2/')
X=$((W / 2)); Y=$((H / 2)); LOW=$((H * 80 / 100))
find_tap() { for i in $(seq 1 40); do dump; if read -r _ py < <(python3 "$HERE/ui.py" /tmp/ui.xml "$1"); then [ "${py:-0}" -gt $((H * 88 / 100)) ] && { adb shell input swipe $X $LOW $X $((H * 60 / 100)) 700; sleep 2; }; tap "$1"; return 0; fi; adb shell input swipe $X $LOW $X $((H * 50 / 100)) 400; sleep 1; done; miss "after scrolling: $1"; return 1; }
wait_log() { for i in $(seq 1 $2); do adb logcat -d | grep -qE -- "$1" && { seen "log: $1"; return 0; }; sleep 1; done; miss "log: $1"; return 1; }
send() { adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >> "$OUT/test-wake.txt" 2>&1; }
code() { adb shell dumpsys package $PKG | grep -m1 -oE "versionCode=[0-9]+" | cut -d= -f2; }

python3 "$HERE/mock-update.py" 8001 "$NEXT" 7000000 > "$OUT/update-server.txt" 2>&1 &
SRV=$!
SHA=$(sha256sum "$NEXT" | cut -d' ' -f1); SIZE=$(stat -c %s "$NEXT")
BAD=$(echo "$SHA" | tr '0123456789abcdef' '123456789abcdef0')
offer() { send "--es updatetest http://10.0.2.2:8001/$1 --es updatesha $2 --el updatesize $SIZE"; sleep 1; }

# The test phone's own launcher sometimes stalls; its dialog would cover the app. JARVIS's own crashes are still read from the log.
adb shell settings put global hide_error_dialogs 1
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; exit 0; }
for p in RECORD_AUDIO POST_NOTIFICATIONS CAMERA; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow; adb shell appops set $PKG REQUEST_INSTALL_PACKAGES allow
adb logcat -G 16M >/dev/null 2>&1; adb logcat -c
BEFORE=$(code); echo "version before: $BEFORE" | tee -a "$OUT/passed.txt"

# 1. A first install doesn't pretend to be an update.
adb shell am start -n $PKG/.ui.MainActivity; sleep 8
sleep 6
for i in $(seq 1 20); do dump; if grep -q "responding" /tmp/ui.xml; then tap "Wait"; elif grep -q "Tap to talk" /tmp/ui.xml; then break; fi; sleep 4; done
shot 01-first-open; expect "Tap to talk"; absent "SYSTEM UPGRADE"

# 2. The card in Settings and the preview, recorded.
adb shell input swipe $X $Y $X $Y 1200; sleep 3
find_tap "Preview the upgrade screen" && {
  adb shell screenrecord --time-limit 22 --bit-rate 12000000 /sdcard/preview.mp4 & REC=$!
  sleep 3; pic 02-preview-a; sleep 4; pic 03-preview-b; sleep 14
  wait $REC; adb pull /sdcard/preview.mp4 "$OUT/preview.mp4" >/dev/null
  shot 04-preview-end; expect "Play again"; expect "PREVIEW"; expect "ONLINE"
  tap "Close"; sleep 2
}
shot 05-settings-card; expect "Check for updates now"
[ "$(code)" = "$BEFORE" ] && seen "preview installed nothing" || miss "preview changed the version"
adb shell input keyevent 4; sleep 2

# 3. A file that isn't the real JARVIS is refused.
offer app.apk "$BAD"
send "--es ask 'update yourself'"; sleep 6
pic 06-receiving
wait_log "JarvisUpdate: .*didn.t match its fingerprint" 90; sleep 2
shot 07-wrong-file; expect "Try again"; expect "STOPPED"

# 4. The connection drops.
offer drop.apk "$SHA"; tap "Try again"
adb logcat -c; wait_log "JarvisUpdate: The download of 9.9.9-test didn.t finish" 90; sleep 2
shot 08-dropped; expect "Try again"

# 5. The real one, leaving the screen half way.
offer app.apk "$SHA"; adb logcat -c; tap "Try again"; sleep 7
pic 09-receiving
adb shell input keyevent 4; sleep 2; pic 10-chip-on-home
tap "JARVIS update"; sleep 2; pic 11-back-in-chamber
adb shell input keyevent 4; sleep 1
# Android 12 and newer may let an app update itself without its "Update?" screen; older ones always ask.
ASKED=
for i in $(seq 1 150); do adb logcat -d | grep -qE "JarvisUpdate: confirm screen" && { ASKED=yes; break; }; [ "$(code)" = 99 ] && break; sleep 1; done
if [ -n "$ASKED" ]; then
  seen "Android asked before installing"; sleep 2; shot 12-android-asks
  # 6. Closing Android's screen changes nothing and says so; Install brings it back without a new download.
  adb shell input keyevent 4; sleep 3
  wait_log "JarvisUpdate: installer answered 3" 15
  adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 2
  adb logcat -c; send "--es ask 'update yourself'"; sleep 3; pic 13-verifying-again
  wait_log "JarvisUpdate: confirm screen" 60; sleep 2
  # 7. Install it.
  shot 14-android-asks-again; adb logcat -c
  tap "Update" || tap "Install"
  for i in $(seq 1 60); do [ "$(code)" = 99 ] && break; sleep 1; done
else seen "Android let JARVIS update itself without asking"; fi
[ "$(grep -c 'sent .*app.apk' "$OUT/update-server.txt")" = 2 ] && seen "no second download" || miss "downloads: $(cat "$OUT/update-server.txt")"
AFTER=$(code); echo "version after: $AFTER" | tee -a "$OUT/passed.txt"
[ "$AFTER" = 99 ] && seen "the new version is installed" || miss "new version (still $AFTER)"

# 8. JARVIS comes back by itself and wakes as the new version, once.
if wait_log "JarvisUpdate: arrived: [0-9.]+ -> 9.9.9" 40; then seen "came back by itself"; fi
pic 15-waking; sleep 1; pic 16-waking; sleep 4
shot 17-online; expect "JARVIS 9.9.9"; expect "Continue"
wait_log "JarvisAnnounce" 5
tap "Continue"; sleep 4; shot 18-home; expect "Tap to talk"
adb shell am force-stop $PKG; sleep 1; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 6
shot 19-next-open; absent "SYSTEM UPGRADE"

kill $SRV 2>/dev/null
adb logcat -d > "$OUT/logcat.txt"
adb logcat -b crash -d > "$OUT/crash.txt"
if grep -q "$PKG" "$OUT/crash.txt"; then echo "CRASH" | tee -a "$OUT/problems.txt"; fail=1; fi
echo "fail=$fail" > "$OUT/RESULT.txt"
exit $fail
