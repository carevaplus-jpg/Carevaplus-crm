#!/usr/bin/env bash
# JARVIS 3.3.0 on a test phone: several steps on one thought, the named app opened first, the breath before sending,
# the owner's hand coming first, a word typed on the panel, quicker and slower.
# Usage: emulator-test-33.sh <apk> <out-dir>
set -u
APK=$1; OUT=$2; PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd); fail=0
ADB=$(command -v adb); adb() { timeout 90 "$ADB" "$@"; }
calm() { grep -q "isn.t responding" /tmp/ui.xml && { p=$(python3 "$HERE/ui.py" /tmp/ui.xml "Wait") && adb shell input tap $p; sleep 2; }; }
dump() { look; calm && look; }
look() { rm -f /tmp/ui.xml; for i in 1 2 3; do adb shell "rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml" >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 && return; done; echo "<hierarchy/>" > /tmp/ui.xml; }
# Reading the screen this way switches Screen access off for a moment, so nothing is read while JARVIS watches or repeats a job.
where() { dump; python3 "$HERE/ui.py" /tmp/ui.xml "$1"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
miss() { echo "MISSING: $1" | tee -a "$OUT/problems.txt"; fail=1; }
note() { echo "$1" | tee -a "$OUT/notes.txt"; }
tap() { for i in 1 2 3; do dump; if pos=$(python3 "$HERE/ui.py" /tmp/ui.xml "$1"); then adb shell input tap $pos; echo "tapped '$1'"; return 0; fi; sleep 2; done; miss "tap target '$1'"; cp /tmp/ui.xml "$OUT/no-$(echo "$1" | tr -c 'a-zA-Z0-9' '-').xml"; return 1; }
expect() { for i in 1 2 3; do dump; grep -qiE -- "$1" /tmp/ui.xml && { echo "seen: $1"; return 0; }; sleep 2; done; miss "$1"; cp /tmp/ui.xml "$OUT/not-seen-$(echo "$1" | tr -c 'a-zA-Z0-9' '-' | cut -c1-40).xml"; return 1; }
wait_log() { for i in $(seq 1 $2); do adb logcat -d | grep -qE -- "$1" && { echo "log seen after ${i}s: $1"; return 0; }; sleep 1; done; miss "log: $1"; return 1; }
wait_file() { for i in $(seq 1 $3); do grep -qE -- "$1" "$2" && { echo "stand-in got after ${i}s: $1"; return 0; }; sleep 1; done; miss "stand-in: $1"; return 1; }
send() { adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >> "$OUT/test-wake.txt" 2>&1; }
ask() { echo "ask: $1"; send "--es ask '$1'"; }
home() { adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 2; for i in 1 2 3; do dump; grep -q 'content-desc="Your TV"' /tmp/ui.xml && break; adb shell input keyevent 4; sleep 2; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 2; done; sleep 2; }
read W H < <(adb shell wm size | tail -1 | sed -E 's/.*: ([0-9]+)x([0-9]+).*/\1 \2/')
down() { adb shell input swipe $((W/2)) $((H*75/100)) $((W/2)) $((H*35/100)) 350; sleep 1; }
find_tap() { for i in $(seq 1 14); do dump; python3 "$HERE/ui.py" /tmp/ui.xml "$1" >/dev/null && { tap "$1"; return 0; }; down; done; miss "after scrolling: $1"; return 1; }
said() { for i in $(seq 1 ${2:-12}); do dump; grep -qiE -- "$1" /tmp/ui.xml && { echo "said: $1"; return 0; }; sleep 1; done; miss "said: $1"; cp /tmp/ui.xml "$OUT/not-said-$(echo "$1" | tr -c 'a-zA-Z0-9' '-' | cut -c1-40).xml"; return 1; }
bright() { adb shell settings get system screen_brightness | tr -d '\r'; }
front() { adb shell dumpsys activity activities | grep -m1 -E "ResumedActivity"; }

python3 "$HERE/mock-openai.py" 8097 10.0.2.2 > "$OUT/openai.txt" 2>&1 & OAI=$!
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
adb shell "echo 'chrome --disable-fre --no-default-browser-check --no-first-run --disable-features=PaintPreviewShowOnStartup' > /data/local/tmp/chrome-command-line"; adb shell am set-debug-app --persistent com.android.chrome
adb shell settings put global hide_error_dialogs 1
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; exit 1; }
for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow || true
adb logcat -G 16M >/dev/null 2>&1; adb logcat -c
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 12
# A test phone that has only just started can put its home screen over the app. What happened is written down, and the app is opened again.
front | grep -q "$PKG" || { note "in front after the first opening: $(front)"; adb logcat -d | grep -E "ActivityTaskManager|ActivityManager: (Start proc|Process|Killing)" | tail -40 >> "$OUT/first-opening.txt"; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 6; front | grep -q "$PKG" || miss "JARVIS opens"; }
clear() { adb logcat -d | grep -E 'Jarvis(Stage|Live|Brain|Needs)|AndroidRuntime' >> "$OUT/log.txt"; adb logcat -c; }
M=http://10.0.2.2:8097
film() { adb shell "rm -f /sdcard/$1.mp4"; timeout 100 "$ADB" shell "screenrecord --size 540x1200 --bit-rate 8000000 --time-limit $2 /sdcard/$1.mp4" & FILM=$!; sleep 1; }
cut_film() { adb shell pkill -INT screenrecord; wait $FILM 2>/dev/null; sleep 2; adb pull "/sdcard/$1.mp4" "$OUT/$1.mp4" >/dev/null; }
access() { adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; adb shell settings put secure accessibility_enabled 1; sleep 2; }
access; send "--es planbase $M"
# The plan's sign-in, as in the test for 3.2, so there's a brain.
tap "content-desc:Connections"; sleep 3; find_tap "ChatGPT"; sleep 2; find_tap "Continue with ChatGPT"
# A test phone that has only just started can take most of a minute to bring Chrome's first page.
for i in $(seq 1 14); do sleep 3; grep -q "authorize" "$OUT/openai.txt" && break; dump; [ $i = 12 ] && shot 05-browser; for w in "Use without an account" "Accept & continue" "No thanks" "No, thanks" "Not now"; do q=$(python3 "$HERE/ui.py" /tmp/ui.xml "$w") && { adb shell input tap $q; sleep 2; break; }; done; done
wait_log "plan sign-in: true" 30; sleep 2
chat() { adb shell am start -a android.intent.action.VIEW -d "$M/chat?$1" com.android.chrome >/dev/null; sleep 7; dump; cp /tmp/ui.xml "$OUT/chat.xml"; grep -q "start at six" /tmp/ui.xml || { for w in "Use without an account" "Accept & continue" "No thanks" "Not now" "Got it"; do q=$(python3 "$HERE/ui.py" /tmp/ui.xml "$w") && { adb shell input tap $q; sleep 3; }; done; }; access; clear; }

# 1. Write and send, all on one thought: the text bar, the frame, the breath, the tap.
chat 1; film chat 40; send "--es live 'tell Ravi I am running late'"; for i in 1 2 3 4 5 6 7 8 9 10 11 12; do shot 10-chat-$i; adb logcat -d | grep -q "JarvisLive: end" && break; done
wait_log "JarvisLive: breath" 30; wait_log "JarvisLive: end: Finished: .*told Ravi" 40; wait_log "[2-9] steps ahead" 5; sleep 2; cut_film chat; shot 11-chat-sent
n=$(grep -c '"action": "type"' "$OUT/openai.txt"); [ "$n" = 1 ] || miss "one thought for writing and sending (it took $n)"
dump; grep -q "start without me" /tmp/ui.xml || miss "the message is on the page"
# 2. The same again, with a hand on the screen while it takes its breath: nothing goes.
# The phone itself waits for the breath and taps at once: it lasts a second, less than a look from here can take.
chat 2; adb shell "logcat -T 1 -s JarvisLive | while read l; do case \"\$l\" in *'JarvisLive: breath'*) input tap $((W/2)) $((H*30/100)); break;; esac; done" & HAND=$!; sleep 1
send "--es live 'tell Ravi I am running late'"; wait_log "JarvisLive: breath" 40; wait_log "JarvisLive: yours" 5; shot 12-yours; wait_log "JarvisLive: end: Finished: .*held it back" 40; kill $HAND 2>/dev/null; sleep 1; dump; [ "$(grep -o "start without me" /tmp/ui.xml | wc -l)" -le 2 ] || miss "a held message isn't sent"; grep -E 'class="android.view.View".*start without me|text="I.m running late, start without me".*TextView' /tmp/ui.xml | head -2 >> "$OUT/notes.txt"

# 3. The app named in the words is opened before the brain has said anything.
adb shell input keyevent 3; adb shell am force-stop com.android.settings; access; clear; : > "$OUT/mark.txt"; a=$(grep -c "plan model" "$OUT/openai.txt"); film job 45
send "--es live 'open Settings and open Display'"; for i in 1 2 3 4 5 6 7 8 9 10; do shot 20-job-$i; adb logcat -d | grep -q "JarvisLive: end" && break; done
wait_log "JarvisLive: end: Finished" 40; adb logcat -d | grep -m1 "step 1: open Settings" || miss "opened Settings first"; b=$(grep -c "plan model" "$OUT/openai.txt"); note "thoughts for the Display job: $((b-a))"; [ $((b-a)) -le 4 ] || miss "at most four thoughts (it took $((b-a)))"; sleep 2; cut_film job

# 4. A hand on the screen in the middle of a job: it gives way, then goes on. Then a word typed on the panel, and the speed.
adb shell input keyevent 3; adb shell am force-stop com.android.settings; access; clear; film hand 45; send "--es live 'scroll through the settings forever'"; wait_log "JarvisLive: step 3" 40
adb shell input swipe $((W*30/100)) $((H*70/100)) $((W*30/100)) $((H*55/100)) 300; wait_log "JarvisLive: yours" 5; shot 30-yours; wait_log "JarvisLive: mine again" 10; clear; wait_log "JarvisLive: step" 15; shot 31-back
A=$(cat "$OUT/log.txt" <(adb logcat -d) | grep -oE "panel: Aa at [0-9]+ [0-9]+" | tail -1 | grep -oE "[0-9]+ [0-9]+$"); note "Aa at ${A:-?}"
adb shell input tap ${A:-780 208}; sleep 2; shot 32-panel-open; wait_log "JarvisLive: typing line open" 3; adb shell input text "%s"; sleep 1; adb shell input text "go%sfaster"; sleep 1; shot 33-panel-typed; adb shell input keyevent 66; sleep 2; shot 34-panel-sent
adb logcat -d | grep -E "reflex Speed" || miss "a word typed on the panel"
ask "slow down"; wait_log "reflex Speed" 5; ask "stop"; wait_log "JarvisStage: light off" 6; sleep 1; shot 35-stopped; cut_film hand
adb logcat -d | grep -E "JarvisStage|JarvisLive" | tail -60 >> "$OUT/notes.txt"

# 5. The settings for it.
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 3; home; tap "content-desc:Settings"; sleep 3; for i in $(seq 1 25); do dump; grep -q "How quickly I work" /tmp/ui.xml && break; down; done; down; shot 40-settings; expect "Steady"; expect "A breath before I send"

adb logcat -d | grep -E "Jarvis(Stage|Live|Brain)" >> "$OUT/log.txt"; adb logcat -d -b crash > "$OUT/crashes.txt"
grep -q "Process: $PKG" "$OUT/crashes.txt" && miss "no crash (see crashes.txt)"
adb logcat -d | grep "ANR in $PKG" | tee -a "$OUT/crashes.txt" | grep -q . && miss "JARVIS never stalls"
kill $OAI 2>/dev/null
[ $fail = 0 ] && echo "ALL SEEN" | tee "$OUT/RESULT.txt" || { echo "PROBLEMS" | tee "$OUT/RESULT.txt"; cat "$OUT/problems.txt"; }
exit $fail
