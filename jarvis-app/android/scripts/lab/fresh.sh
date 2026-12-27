#!/usr/bin/env bash
# The very first opening on a phone that has only just started, the way emulator-test-3.sh does it: is JARVIS in front, and if not, why?
# Usage: fresh.sh <apk> <out> <name>
set -u
APK=$1; OUT=$2; NAME=$3; PKG=com.jithish.jarvis; mkdir -p "$OUT"; ADB=$(command -v adb); adb() { timeout 90 "$ADB" "$@" </dev/null; }
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell settings put global hide_error_dialogs 1; adb logcat -G 16M >/dev/null 2>&1
adb install -r "$APK" >/dev/null || { echo "$NAME: install failed" > "$OUT/numbers.txt"; exit 1; }
for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS CALL_PHONE READ_CALENDAR WRITE_CALENDAR; do adb shell pm grant $PKG android.permission.$p; done
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow; adb shell appops set $PKG WRITE_SETTINGS allow
adb shell am start -n $PKG/.ui.MainActivity > "$OUT/start.txt" 2>&1; seen=""
for i in 1 2 3 4 5 6 7 8; do sleep 5; f=$(adb shell dumpsys activity activities | grep -m1 ResumedActivity | grep -oE "[a-z.]+/[A-Za-z.]+"); seen="$seen ${f##*/}"; [ $i -gt 1 ] && adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; done
adb logcat -d -b main,system,events,crash -v time > /tmp/all.txt; anr=$(grep -cE "am_anr.*jarvis" /tmp/all.txt); w=$(grep -oE "Skipped [0-9]+ frames" /tmp/all.txt | grep -oE "[0-9]+" | sort -n | tail -1)
echo "$NAME: in front every 5 s:$seen; said not to answer $anr times; held up $(( ${w:-0} * 1000 / 60 )) ms; load $(adb shell cat /proc/loadavg)" | tee "$OUT/numbers.txt"
grep -E "Choreographer|Davey|jithish|jarvis|Jarvis|am_anr|ANR in|am_kill|am_low_memory|lowmemorykiller|FATAL" /tmp/all.txt | tail -400 > "$OUT/log.txt"; adb shell dumpsys activity exit-info $PKG > "$OUT/exits.txt"; adb shell "cat /data/anr/* 2>/dev/null | head -600" > "$OUT/anr.txt"; adb exec-out screencap -p > "$OUT/end.png"
