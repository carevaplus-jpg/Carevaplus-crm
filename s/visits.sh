#!/usr/bin/env bash
# Home page and Connections, there and back, many times: does the test phone live through it?
set -u; APK=$1; PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd); ADB=$(command -v adb); adb() { timeout 40 "$ADB" "$@"; }
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell settings put global hide_error_dialogs 1; adb install -r "$APK" >/dev/null || exit 1
for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p; done; adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow; adb logcat -G 16M; adb logcat -c
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 20
P=; for i in 1 2 3 4 5; do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1; P=$(python3 "$HERE/ui.py" /tmp/ui.xml "content-desc:Connections") && break; sleep 4; done; echo "Connections at $P"; [ -n "$P" ] || exit 1
for i in $(seq 1 45); do adb shell input tap $P; sleep 2; adb shell input keyevent 4; sleep 4; [ $((i % 5)) = 0 ] && adb shell am start -a android.settings.SETTINGS >/dev/null && sleep 3 && adb shell am start -n $PKG/.ui.MainActivity >/dev/null && sleep 3
  timeout 20 "$ADB" shell echo alive | grep -q alive || { echo "DEAD after $i visits"; exit 1; }; [ $((i % 9)) = 0 ] && echo "alive after $i, drawing started $(adb logcat -d -s JarvisPerson | grep -c 'drawing with') times"; done
adb logcat -d -b crash | grep -E "Process: com.jithish|signal" ; echo "LIVED through all visits"
