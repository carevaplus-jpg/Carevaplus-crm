#!/usr/bin/env bash
# Times two versions on one test phone: from a tap to listening, from the last word said to the first sound of the
# answer, jobs in other apps, and how smoothly pages move. Usage: speed.sh <old apk> <new apk> <ear apk> <out> [parts]
set -u
PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd); OUT=$4; PARTS=${5:-talk smooth jobs}; mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd)
ADB=$(command -v adb); adb() { timeout 60 "$ADB" "$@" </dev/null; }
send() { adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >/dev/null 2>&1; }
put() { echo "$1" | tee -a "$OUT/numbers.txt"; }
front() { adb shell am start -n $PKG/.ui.MainActivity >/dev/null 2>&1; }
MOCK_THINK=0.6 MOCK_FIRST=0.35 MOCK_VOICE=0.25 MOCK_STREAM=0.06 python3 "$HERE/../mock-openjarvis.py" 8000 > "$OUT/mock.txt" 2>&1 & MOCK=$!
adb root >/dev/null 2>&1; sleep 2; adb wait-for-device; adb shell settings put global hide_error_dialogs 1; adb shell settings put global stay_on_while_plugged_in 7; adb shell settings put system screen_off_timeout 1800000
adb install -r "$3" >/dev/null; adb shell settings put secure voice_recognition_service com.jithish.ear/.Ear
# Three in the afternoon, so no morning report comes in between.
adb shell cmd alarm set-timezone Etc/GMT$(python3 -c "import time;h=(time.gmtime().tm_hour-15)%24;h=h-24 if h>12 else h;print('%+d'%h)") >/dev/null 2>&1

talk() { local name=$1; front; sleep 6; : > "$OUT/$name-talk.txt"
  while IFS= read -r said; do
    adb shell settings put global jarvis_ear "'$said'"; adb logcat -c
    adb shell 'log -t LabTap down; cmd input tap 540 1150'
    for k in $(seq 1 40); do adb logcat -d -s JarvisVoice | grep -q "first sound" && break; sleep 0.25; done
    [ -f "$OUT/$name-first.txt" ] || { adb exec-out screencap -p > "$OUT/$name-talk.png"; adb logcat -d -v time | grep -vE "chatty|audit|GnssHAL|wificond" | tail -1500 > "$OUT/$name-first.txt"; }
    adb shell settings put global jarvis_ear "''"; sleep 1.2; adb logcat -d -v epoch -s LabTap Ear JarvisVoice JarvisTurn >> "$OUT/$name-talk.txt"; echo "== $said" >> "$OUT/$name-talk.txt"
    adb shell am force-stop $PKG; front; sleep 7
  done <<'S'
what is the capital of France
turn on the torch
why is the sky blue in the morning
who wrote the epic Silappathikaram
turn off the torch
S
}
smooth() { local name=$1; front; sleep 9
  phase() { adb shell dumpsys gfxinfo $PKG framestats > /tmp/g.txt; python3 "$HERE/frames.py" "$name" "$1" /tmp/g.txt | tee -a "$OUT/numbers.txt"; adb shell dumpsys gfxinfo $PKG reset >/dev/null; }
  adb shell dumpsys gfxinfo $PKG reset >/dev/null; sleep 5; phase home
  adb shell 'cmd input tap 540 1150; cmd input tap 540 1150'; sleep 2.5; phase open_chat; adb exec-out screencap -p > "$OUT/$name-chat.png"; adb shell input keyevent 4; sleep 2; phase back_home
  adb shell input swipe 540 1150 540 1150 900; sleep 2.5; phase open_settings; adb exec-out screencap -p > "$OUT/$name-settings.png"
  for i in 1 2 3; do adb shell input swipe 540 1900 540 500 180; sleep 0.7; done; phase scroll; for i in 1 2; do adb shell input swipe 540 500 540 1900 180; sleep 0.7; done; adb shell input keyevent 4; sleep 2
  adb shell am start -n $PKG/.ui.MainActivity --ez missions true >/dev/null; sleep 3; phase open_command; adb shell input keyevent 4; sleep 1
}
jobs() { local name=$1; adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; adb shell settings put secure accessibility_enabled 1; sleep 3
  one() { : > /tmp/j.txt; for i in 1 2 3 4; do adb shell input keyevent 3; adb shell am force-stop com.android.settings; sleep 1.5; adb logcat -c; send "$2"; for k in $(seq 1 100); do adb logcat -d -s JarvisLive | grep -q "JarvisLive: end: " && break; sleep 0.3; done
      adb logcat -d -v epoch -s JarvisLive > /tmp/l.txt; { echo "== $1 $i"; cat /tmp/l.txt; } >> "$OUT/$name-jobs.txt"; grep -q "end: Finished" /tmp/l.txt || put "$name $1 run $i DID NOT FINISH"; awk '/JarvisLive: start/ {s=$1} /JarvisLive: end: / {print int(($1-s)*1000); exit}' /tmp/l.txt >> /tmp/j.txt; sleep 1.5; done; put "$name $1 $(sort -n /tmp/j.txt | awk '{a[NR]=$1} END {print int((a[int((NR+1)/2)]+a[int((NR+2)/2)])/2)}') ($(tr '\n' ' ' < /tmp/j.txt))"; }
  one job_words "--es live 'open the Display settings' --ez words true"; one job_thought "--es live 'open the Display settings'"; one job_planned "--es live 'open the Screen timeout page in the Display settings'"
}
round() { local name=$1; adb uninstall $PKG >/dev/null 2>&1; adb install "$2" >/dev/null || { put "$name: install failed"; return; }
  for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p; done; adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
  front; sleep 8; adb shell cmd package compile -m speed-profile -f $PKG >/dev/null; send "--es brain 10.0.2.2:8000"; send "--es voiceserver 10.0.2.2:8000"; sleep 1; adb shell am force-stop $PKG; sleep 1
  for w in $PARTS; do $w $name; done; adb logcat -d | grep -E "FATAL|AndroidRuntime" | head -20 >> "$OUT/crashes.txt"; }
round old "$1"; round new "$2"; if [ -z "${ONCE:-}" ]; then round old2 "$1"; round new2 "$2"; fi
for n in old new old2 new2; do [ -f "$OUT/$n-talk.txt" ] && python3 "$HERE/talk.py" $n "$OUT/$n-talk.txt" | tee -a "$OUT/numbers.txt"; done
kill $MOCK 2>/dev/null; exit 0
