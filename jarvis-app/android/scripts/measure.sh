#!/usr/bin/env bash
# The same measurements on the same test phone for two versions: how fast it opens, what it costs at rest,
# how long a job takes. Usage: measure.sh <old apk> <new apk> <out-dir>
set -u
PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd); OUT=$3; mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd)
ADB=$(command -v adb); adb() { timeout 120 "$ADB" "$@"; }
send() { adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >/dev/null 2>&1; }
median() { sort -n | awk '{a[NR]=$1} END {if (NR) print (NR%2 ? a[(NR+1)/2] : int((a[NR/2]+a[NR/2+1])/2)); else print "?"}'; }
put() { echo "$1" | tee -a "$OUT/numbers.txt"; }
ticks() { adb shell cat /proc/$(adb shell pidof $PKG | tr -d '\r')/stat | awk '{print $14+$15}'; }
# Five times the same job, and the middle one of the five.
jobs() {
  local what="${2:-open the Display settings}" more="${3:-}"; rm -f /tmp/first /tmp/gaps; for i in 1 2 3 4 5; do adb shell input keyevent 3; adb shell am force-stop com.android.settings; sleep 2; adb logcat -c; t=$(date +%s%3N); send "--es live '$what' $more"
    for k in $(seq 1 240); do adb logcat -d -s JarvisLive | grep -q "JarvisLive: end: " && break; sleep 0.1; done; echo $(( $(date +%s%3N) - t )); adb logcat -d -s JarvisLive | grep -q "end: Finished" || echo "$name $1 run $i did not finish" >> "$OUT/unfinished.txt"; adb logcat -d -s JarvisLive | grep -E 'look' | cut -c40- >> "$OUT/raw.txt"
    # From the start of the job to its first step, and from each step to the next.
    adb logcat -d -v epoch -s JarvisLive | awk '/JarvisLive: start/ {s=$1*1000; p=0} /JarvisLive: step [0-9]+: / {t=$1*1000; if (!p) print int(t-s) >> "/tmp/first"; else print int(t-p) >> "/tmp/gaps"; p=t}'; sleep 3; done | tee -a "$OUT/raw.txt" | median > /tmp/job; put "$name $1 $(cat /tmp/job)"; put "$name $1_first $(cat /tmp/first 2>/dev/null | median)"; put "$name $1_between $(cat /tmp/gaps 2>/dev/null | median)"
}
# 3.3 can leave airplane mode on, and then no job after it reaches its brain: it goes off before anything is timed.
calm_air() { adb shell cmd connectivity airplane-mode disable; sleep 6; adb shell settings get global airplane_mode_on | grep -q 0 || put "$name airplane mode STILL ON"; }
# A switch, said and done: from the words to the moment it has been checked.
switches() { for i in 1 2 3 4 5 6; do w=$([ $((i%2)) = 1 ] && echo on || echo off); adb shell input keyevent 3; sleep 2; adb logcat -c; t=$(date +%s%3N); send "--es ask 'turn $w airplane mode'"; for k in $(seq 1 150); do adb logcat -d -s JarvisSwitch | grep -q "airplane mode $w" && break; sleep 0.1; done; echo $(( $(date +%s%3N) - t )); sleep 4; done | tee -a "$OUT/raw.txt" | median > /tmp/sw; put "$name switch_ms $(cat /tmp/sw)"; }
opens() { for i in $(seq 1 $1); do adb shell am force-stop $PKG; sleep 2; adb shell am start -W -n $PKG/.ui.MainActivity | grep -oE "TotalTime: [0-9]+" | cut -d' ' -f2; sleep 2; done | tee -a "$OUT/raw.txt" | median; }
MOCK_THINK=1 python3 "$HERE/mock-openjarvis.py" 8000 > "$OUT/mock.txt" 2>&1 & MOCK=$!
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; adb shell settings put global hide_error_dialogs 1; adb shell settings put global stay_on_while_plugged_in 7
round() { local name=$1 apk=$2
  adb uninstall $PKG >/dev/null 2>&1; adb install "$apk" >/dev/null || { put "$name: install failed"; return; }
  for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p; done; adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
  put "$name apk_bytes $(stat -c %s "$apk")"
  adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 12
  adb shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE $PKG/androidx.profileinstaller.ProfileInstallReceiver >/dev/null; sleep 4
  adb shell cmd package compile -m speed-profile -f $PKG | tail -1 >> "$OUT/raw.txt"
  opens 3 >/dev/null; adb logcat -c; put "$name open_ms $(opens 9)"; adb logcat -d -s JarvisStart | grep JarvisStart: | cut -c40- | tail -4 >> "$OUT/raw.txt"
  adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; adb shell settings put secure accessibility_enabled 1; sleep 3
  send "--es brain 10.0.2.2:8000"; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 12
  # At rest on its own home page, then behind the phone's home screen.
  a=$(ticks); sleep 30; b=$(ticks); put "$name front_cpu_pct $(awk "BEGIN{printf \"%.1f\", ($b-$a)/30}")"
  adb shell input keyevent 3; sleep 8; a=$(ticks); sleep 45; b=$(ticks); put "$name rest_cpu_pct $(awk "BEGIN{printf \"%.2f\", ($b-$a)/45}")"
  put "$name rest_mem_kb $(adb shell dumpsys meminfo $PKG | grep -m1 -E "TOTAL PSS|TOTAL" | grep -oE "[0-9]+" | head -1)"
  calm_air; jobs job_ms; jobs long_job_ms "open the Screen timeout page in the Display settings"; switches; calm_air
  # The new one again with "Show me working" off, to tell the light's cost from the work's.
  case $name in new*) jobs job_words_ms "open the Display settings" "--ez words true"; send "--es light off"; sleep 1; jobs job_plain_ms; send "--es light on";; esac
}
# Both signed alike, so the new one can go over the old one, as on the owner's phone.
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1); rm -f /tmp/m.p12; keytool -genkeypair -keystore /tmp/m.p12 -storetype PKCS12 -storepass testtest -keypass testtest -alias t -keyalg RSA -keysize 2048 -validity 30 -dname "CN=test" 2>/dev/null
"$BT/apksigner" sign --ks /tmp/m.p12 --ks-pass pass:testtest --out /tmp/old.apk "$1"; "$BT/apksigner" sign --ks /tmp/m.p12 --ks-pass pass:testtest --out /tmp/new.apk "$2"
# First: what the last version kept (keys, a lesson) is still there after the update.
adb install /tmp/old.apk >/dev/null; for p in RECORD_AUDIO POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p; done; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 12
send "--es brain 10.0.2.2:8000"; send "--es astrabase http://10.0.2.2:8000/v1"; sleep 1; send "--es ask 'when I say reading time, set the brightness to 5 percent'"; sleep 6
adb install -r /tmp/new.apk | tail -1; adb logcat -c; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 10; send "--ez kept true"; sleep 2; adb shell am force-stop $PKG; sleep 1; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 8; send "--ez kept true"; sleep 2
adb logcat -d -s JarvisStore | grep kept | tee "$OUT/kept.txt"; adb exec-out screencap -p > "$OUT/after-update.png"
[ "$(grep -c "openai=true brain=true lessons=[1-9]" "$OUT/kept.txt")" = 2 ] && put "update keeps_everything yes" || put "update keeps_everything NO"

round old "$1"; round new "$2"; round old2 "$1"; round new2 "$2"
kill $MOCK 2>/dev/null; exit 0
