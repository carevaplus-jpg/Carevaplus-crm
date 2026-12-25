#!/usr/bin/env bash
# JARVIS 3.5.0 on a test phone with a stand-in Google TV: pairing with a TV that already knows another
# phone, titles by name, the phone's own song sent over, the TV's assistant, the buttons after it, and the TV page.
# Usage: emulator-test-35.sh <apk> <out-dir>
set -u
APK=$1; OUT=$2; PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd); fail=0
ADB=$(command -v adb); adb() { timeout 90 "$ADB" "$@"; }
look() { rm -f /tmp/ui.xml; for i in 1 2 3; do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 && return; done; echo "<hierarchy/>" > /tmp/ui.xml; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
miss() { echo "MISSING: $1" | tee -a "$OUT/problems.txt"; fail=1; }
note() { echo "$1" | tee -a "$OUT/notes.txt"; }
tap() { for i in 1 2 3; do look; if pos=$(python3 "$HERE/ui.py" /tmp/ui.xml "$1"); then adb shell input tap $pos; echo "tapped '$1'"; return 0; fi; sleep 2; done; miss "tap target '$1'"; cp /tmp/ui.xml "$OUT/no-$(echo "$1" | tr -c 'a-zA-Z0-9' '-').xml"; return 1; }
expect() { for i in 1 2 3; do look; grep -qiE -- "$1" /tmp/ui.xml && { echo "seen: $1"; return 0; }; sleep 2; done; miss "$1"; cp /tmp/ui.xml "$OUT/not-seen-$(echo "$1" | tr -c 'a-zA-Z0-9' '-' | cut -c1-40).xml"; return 1; }
wait_log() { for i in $(seq 1 $2); do adb logcat -d | grep -qE -- "$1" && { echo "log seen after ${i}s: $1"; return 0; }; sleep 1; done; miss "log: $1"; return 1; }
G="$OUT/gtv.txt"
# Waits for a new line from the TV, after the ones already there.
mark() { M=$(wc -l < "$G"); }
tv() { for i in $(seq 1 $(($2*4))); do tail -n +$((M+1)) "$G" | grep -qE -- "$1" && { echo "the TV got: $1"; return 0; }; sleep 0.25; done; miss "the TV: $1"; return 1; }
send() { adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >> "$OUT/test-wake.txt" 2>&1; }
ask() { echo "ask: $1"; mark; send "--es ask '$1'"; }
read W H < <(adb shell wm size | tail -1 | sed -E 's/.*: ([0-9]+)x([0-9]+).*/\1 \2/')
down() { adb shell input swipe $((W/2)) $((H*75/100)) $((W/2)) $((H*35/100)) 350; sleep 1; }

: > "$G"; rm -f /tmp/tv.p12
for n in tv other; do keytool -genkeypair -keystore /tmp/tv.p12 -storetype PKCS12 -storepass testtest -keypass testtest -alias $n -keyalg RSA -keysize 2048 -validity 30 -dname "CN=$n" 2>/dev/null; done
java "$HERE/MockGoogleTv.java" /tmp/tv.p12 "$OUT" > "$OUT/gtv-errors.txt" 2>&1 & GTV=$!
python3 "$HERE/mock-simple-ip.py" 20060 > "$OUT/tv.txt" 2>&1 & TV=$!
for i in $(seq 1 30); do grep -q ready "$G" && break; sleep 1; done

adb shell settings put global hide_error_dialogs 1
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; exit 1; }
for p in RECORD_AUDIO POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell cmd notification allow_listener $PKG/$PKG.services.NotificationReader
adb logcat -G 16M >/dev/null 2>&1; adb logcat -c
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 9
for i in 1 2 3 4 5 6; do look; grep -q "Missions" /tmp/ui.xml && break; sleep 5; done; sleep 3
send "--es ytbase http://10.0.2.2:8095 --es ytkey test-key"

# 1. Pairing with a TV that knows another phone already.
mark; send "--es tvsetup 10.0.2.2"; tv "shows " 40; sleep 2; shot 01-code; CODE=$(cat "$OUT/code.txt" 2>/dev/null)
ask "$CODE"; tv "code right" 15; wait_log "JarvisTv: Paired" 15; sleep 3

# 2. A title by name: the exact video, and how long it took.
ask "play Naa Ready on the TV"; tv "opens https://www.youtube.com/watch\?v=naareadyvid" 15; wait_log "ok .NOTHING.: Playing .*Naa Ready" 15; sleep 1; shot 02-playing
ask "pause"; tv "key 127" 10; ask "play"; tv "key 126" 10; ask "next song"; tv "key 87" 10; ask "again"; tv "opens .*naareadyvid" 10; sleep 2
for i in 1 2 3; do ask "play Hukum on the TV"; tv "opens .*hukumhukum1" 10; sleep 2; ask "TV la Naa Ready paattu podu"; tv "opens .*naareadyvid" 10; sleep 2; done

# 3. What the phone is playing goes on on the TV, and the phone stops.
send "--es phoneplays 'LEO - Naa Ready Lyric Video | Thalapathy Vijay'"; sleep 2; ask "play this on the TV"; tv "opens .*naareadyvid" 15; wait_log "the phone was paused" 10; sleep 2

# 4. A paid app, through the TV's own assistant, or its page when this phone has no voice.
ask "play Stranger Things on Netflix on the TV"; for i in $(seq 1 100); do tail -n +$((M+1)) "$G" | grep -qE "heard |opens .*netflix" && break; sleep 0.25; done
tail -n +$((M+1)) "$G" | tee -a "$OUT/notes.txt"; tail -n +$((M+1)) "$G" | grep -qE "heard [0-9]{5,}" || note "no voice on this test phone: the assistant wasn't spoken to"
tail -n +$((M+1)) "$G" | grep -qE "heard |opens .*netflix" || miss "Netflix by some way"; sleep 8; shot 03-netflix
# Inside Netflix the TV's own buttons are used.
ask "pause"; for i in $(seq 1 40); do grep -q "SCIRCC0*84" "$OUT/tv.txt" && break; sleep 0.25; done; grep -q "SCIRCC0*84" "$OUT/tv.txt" || miss "pause in Netflix over Simple IP"; sleep 2

# 5. The TV page: typing a title, how it went, the key's box, the test.
adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 2; tap "content-desc:Your TV"; sleep 3; shot 04-tv-page
tap "content-desc:Play on the TV"; sleep 1; adb shell input text "Hukum"; mark; adb shell input keyevent 111; sleep 1; tap "Play"; tv "opens .*hukumhukum1" 15; sleep 2; tap "How it went"; sleep 2; shot 05-how; expect "Found: JAILER"
for i in 1 2 3; do look; grep -q "Test my TV" /tmp/ui.xml && break; down; done; tap "Test my TV"; wait_log "check GOOD: Playing what you name" 45; sleep 4; down; shot 06-test
for i in 1 2 3 4 5 6; do look; grep -q "YouTube key" /tmp/ui.xml && break; down; done; shot 07-key; expect "YouTube key"

adb logcat -d | grep -E "Jarvis(Tv|Later|Apps|Live|Brain)" > "$OUT/log.txt"; adb logcat -d -b crash > "$OUT/crashes.txt"
grep -q "Process: $PKG" "$OUT/crashes.txt" && miss "no crash (see crashes.txt)"
grep -E "play [0-9.]+ s  (Sent it to the TV|Heard|YouTube is in front)" "$OUT/log.txt" | sed 's/.*JarvisTv: //' | tee "$OUT/times.txt"
kill $GTV $TV 2>/dev/null
[ $fail = 0 ] && echo "ALL SEEN" | tee "$OUT/RESULT.txt" || { echo "PROBLEMS" | tee "$OUT/RESULT.txt"; cat "$OUT/problems.txt"; }
exit $fail
