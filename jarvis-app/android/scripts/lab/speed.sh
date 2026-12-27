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
adb install -r "$3" >/dev/null; adb shell pm grant com.jithish.ear android.permission.RECORD_AUDIO; adb shell appops set com.jithish.ear RECORD_AUDIO allow; adb shell settings put secure voice_recognition_service com.jithish.ear/.Ear
# Three in the afternoon, so no morning report comes in between.
adb shell cmd alarm set-timezone Etc/GMT$(python3 -c "import time;h=(time.gmtime().tm_hour-15)%24;h=h-24 if h>12 else h;print('%+d'%h)") >/dev/null 2>&1

# Without the character: this phone paints it in software, half a second a picture, and everything else would wait for that.
talk() { local name=$1; send "--ez personon false"; small; front; sleep 6; : > "$OUT/$name-talk.txt"
  while IFS= read -r said; do
    adb shell settings put global jarvis_ear "'$said'"; adb logcat -c
    adb shell 'log -t LabTap down; cmd input tap 270 575'
    for k in $(seq 1 40); do adb logcat -d -s JarvisVoice | grep -q "first sound" && break; sleep 0.25; done
    [ -f "$OUT/$name-first.txt" ] || { adb exec-out screencap -p > "$OUT/$name-talk.png"; adb logcat -d -v time | grep -vE "chatty|audit|GnssHAL|wificond" | tail -1500 > "$OUT/$name-first.txt"; }
    adb shell settings put global jarvis_ear "''"; sleep 1.2; adb logcat -d -v epoch -s LabTap Ear JarvisVoice JarvisTurn RecognitionService SpeechRecognizer >> "$OUT/$name-talk.txt"; echo "== $said" >> "$OUT/$name-talk.txt"
    adb shell am force-stop $PKG; front; sleep 7
  done <<'S'
what is the capital of France
turn on the torch
why is the sky blue in the morning
who wrote the epic Silappathikaram
turn off the torch
S
  big; send "--ez personon true"
}
# The test phone paints in software, so its screen is made four times smaller: the time per picture is then the app's, not the painter's.
small() { adb shell wm size 540x1200; adb shell wm density 210; sleep 2; }
big() { adb shell wm size reset; adb shell wm density reset; sleep 2; }
smooth() { local name=$1; small; front; sleep 9
  phase() { adb shell dumpsys gfxinfo $PKG framestats > /tmp/g.txt; python3 "$HERE/frames.py" "$name" "$1" /tmp/g.txt | tee -a "$OUT/numbers.txt"; adb shell dumpsys gfxinfo $PKG reset >/dev/null; }
  chat() { adb shell 'cmd input tap 270 575; cmd input tap 270 575'; }; back() { adb shell input keyevent 4; }; hold() { adb shell input swipe 270 575 270 575 900; }; up() { adb shell input swipe 270 950 270 250 180; }; down() { adb shell input swipe 270 250 270 950 180; }; command() { adb shell am start -n $PKG/.ui.MainActivity --ez missions true >/dev/null; }
  adb shell dumpsys gfxinfo $PKG reset >/dev/null; sleep 5; phase home
  chat; sleep 2.5; phase open_chat; adb exec-out screencap -p > "$OUT/$name-chat.png"; back; sleep 2; phase back_home; adb exec-out screencap -p > "$OUT/$name-home.png"
  hold; sleep 2.5; phase open_settings; adb exec-out screencap -p > "$OUT/$name-settings.png"
  for i in 1 2 3; do up; sleep 0.7; done; phase scroll; for i in 1 2; do down; sleep 0.7; done; back; sleep 2
  command; sleep 3; phase open_command; back; sleep 2; adb shell dumpsys gfxinfo $PKG reset >/dev/null
  # Once more, now that every page has been seen.
  chat; sleep 2; phase again_chat; back; sleep 1.5; hold; sleep 2; phase again_settings; back; sleep 1.5; command; sleep 2.5; phase again_command; back; sleep 1; big
}
# Where the time goes when a page opens, for the new version only.
trace() { local name=$1; case $name in new) ;; *) return;; esac; small; front; sleep 10; P=$(adb shell pidof $PKG | tr -d '\r'); adb shell setprop security.perf_harden 0; adb shell 'echo -1 > /proc/sys/kernel/perf_event_paranoid; echo 0 > /proc/sys/kernel/kptr_restrict'; adb shell mkdir -p /data/local/tmp/sp
  rec() { adb shell "cd /data/local/tmp/sp; rm -f p.data; simpleperf record -p $P -e $1 -c 500000 $2 -o p.data --duration 3 > rec.txt 2>&1 & sleep 0.9; $3; wait; cat /data/local/tmp/sp/rec.txt"; }
  one() { echo "pid $P" > "$OUT/record-$1.txt"; rec task-clock "--call-graph fp" "$2" >> "$OUT/record-$1.txt" 2>&1; adb shell "ls /data/local/tmp/sp/p.data" >/dev/null 2>&1 || rec cpu-clock "" "true" >> "$OUT/record-$1.txt" 2>&1
    adb shell "cd /data/local/tmp/sp; simpleperf report -i p.data --children --tids $P --sort symbol --percent-limit 0.7" > "$OUT/trace-$1.txt" 2>&1; adb shell "cd /data/local/tmp/sp; simpleperf report -i p.data --sort comm,dso --percent-limit 0.5" > "$OUT/threads-$1.txt" 2>&1; }
  one home "true"; one chat "cmd input tap 270 575; cmd input tap 270 575"; adb shell input keyevent 4; sleep 2; one settings "cmd input swipe 270 575 270 575 700"; adb shell input keyevent 4; sleep 2; one command "am start -n $PKG/.ui.MainActivity --ez missions true"; adb shell input keyevent 4; sleep 2
  # From a tap through a sentence of ten words, where words, loudness and drawing all want the same thread.
  adb shell settings put global jarvis_ear "'what is the best way from Salem to Chennai by train'"; adb shell am force-stop $PKG; front; sleep 7; P=$(adb shell pidof $PKG | tr -d '\r'); one listen "cmd input tap 270 575"; adb shell settings put global jarvis_ear "''"
  adb shell "cd /data/local/tmp/sp; simpleperf report -i p.data --tids $P --sort symbol -g caller --max-stack 60 --percent-limit 3" > "$OUT/tree-listen.txt" 2>&1; big
}
jobs() { local name=$1; small; adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; adb shell settings put secure accessibility_enabled 1; sleep 3
  one() { : > /tmp/j.txt; for i in 1 2 3 4; do adb shell input keyevent 3; adb shell am force-stop com.android.settings; sleep 1.5; adb logcat -c; send "$2"; for k in $(seq 1 100); do adb logcat -d -s JarvisLive | grep -q "JarvisLive: end: " && break; sleep 0.3; done
      adb logcat -d -v epoch -s JarvisLive > /tmp/l.txt; { echo "== $1 $i"; cat /tmp/l.txt; } >> "$OUT/$name-jobs.txt"; grep -q "end: Finished" /tmp/l.txt || { put "$name $1 run $i DID NOT FINISH"; adb logcat -d -v epoch -s JarvisLive:W AndroidRuntime | tail -40 >> "$OUT/$name-broke.txt"; }; awk '/JarvisLive: start/ {s=$1} /JarvisLive: end: / {print int(($1-s)*1000); exit}' /tmp/l.txt >> /tmp/j.txt; sleep 1.5; done; put "$name $1 $(sort -n /tmp/j.txt | awk '{a[NR]=$1} END {print int((a[int((NR+1)/2)]+a[int((NR+2)/2)])/2)}') ($(tr '\n' ' ' < /tmp/j.txt))"; }
  one job_words "--es live 'open the Display settings' --ez words true"; one job_thought "--es live 'open the Display settings'"; one job_planned "--es live 'open the Screen timeout page in the Display settings'"
  # The same kind of job with no door of its own: every step has to be found and pressed, as in any app.
  one job_steps "--es live 'open Settings, tap Display, then tap Screen timeout' --ez words true"; big
}
# Put on fresh and opened, again and again: it has to be in front every time, and the thread that listens to the owner must not be held up for long.
# What happened otherwise is kept whole.
starts() { local name=$1 ok=0 bad=0 worst=""; for i in $(seq 1 10); do adb shell input keyevent 3; adb uninstall $PKG >/dev/null 2>&1; adb logcat -c; adb install "$APK" >/dev/null; for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p; done; adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
    adb shell am start -n $PKG/.ui.MainActivity > /tmp/start.txt 2>&1; sleep 14; f=$(adb shell dumpsys activity activities | grep -m1 ResumedActivity); P=$(adb shell pidof $PKG | tr -d '\r'); adb logcat -d -b main,system,events,crash > /tmp/all.txt
    w=$(grep -oE "Skipped [0-9]+ frames" /tmp/all.txt | grep -oE "[0-9]+" | sort -n | tail -1); worst="$worst $(( ${w:-0} * 1000 / 60 ))"
    if echo "$f" | grep -q "$PKG"; then ok=$((ok+1)); else bad=$((bad+1)); { echo "== $name $i: $f"; cat /tmp/start.txt; echo "pid $P"; adb shell dumpsys activity exit-info $PKG | head -40; } >> "$OUT/$name-starts.txt"; cp /tmp/all.txt "$OUT/$name-start-$i.txt"; adb shell "cat /data/anr/anr_* 2>/dev/null | head -400" > "$OUT/$name-anr-$i.txt"; fi
    [ $i = 1 ] && cp /tmp/all.txt "$OUT/$name-first.txt"; done; put "$name starts: $ok in front, $bad not; held up at worst (ms):$worst"; }
round() { local name=$1; APK=$2; [ "$PARTS" = starts ] && { starts $name; return; }; adb uninstall $PKG >/dev/null 2>&1; adb install "$2" >/dev/null || { put "$name: install failed"; return; }
  for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p; done; adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
  front; sleep 8; adb shell cmd package compile -m speed-profile -f $PKG >/dev/null; send "--es brain 10.0.2.2:8000"; send "--es voiceserver 10.0.2.2:8000"; sleep 1; adb shell am force-stop $PKG; sleep 1
  for w in $PARTS; do $w $name; done; adb logcat -d | grep -E "FATAL|AndroidRuntime" | head -20 >> "$OUT/crashes.txt"; }
case "$PARTS" in starts-new) PARTS=starts; round new "$2"; round old "$1"; ONCE=1;; starts*) PARTS=starts; round old "$1"; round new "$2"; ONCE=1;; *) round old "$1"; round new "$2";; esac; if [ -z "${ONCE:-}" ]; then round old2 "$1"; round new2 "$2"; fi
for n in old new old2 new2; do [ -f "$OUT/$n-talk.txt" ] && python3 "$HERE/talk.py" $n "$OUT/$n-talk.txt" | tee -a "$OUT/numbers.txt"; done
kill $MOCK 2>/dev/null; exit 0
