#!/usr/bin/env bash
# JARVIS 3.0.0 on a test phone: orders done without the brain and without asking, a TV that moved to
# another address, an order for later, real calls and messages, the calendar, a connected service, a
# brain that makes excuses, what JARVIS learns, and every new page.
# Usage: emulator-test-3.sh <apk> <out-dir>
set -u
APK=$1; OUT=$2; PKG=com.jithish.jarvis; HERE=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd); fail=0
ADB=$(command -v adb); adb() { timeout 90 "$ADB" "$@"; }
calm() { grep -q "isn.t responding" /tmp/ui.xml && { p=$(python3 "$HERE/ui.py" /tmp/ui.xml "Wait") && adb shell input tap $p; sleep 2; }; }
dump() { look; calm && look; }
look() { rm -f /tmp/ui.xml; for i in 1 2 3; do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 && return; done; echo "<hierarchy/>" > /tmp/ui.xml; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
miss() { echo "MISSING: $1" | tee -a "$OUT/problems.txt"; fail=1; }
note() { echo "$1" | tee -a "$OUT/notes.txt"; }
tap() { for i in 1 2 3; do dump; if pos=$(python3 "$HERE/ui.py" /tmp/ui.xml "$1"); then adb shell input tap $pos; echo "tapped '$1'"; return 0; fi; sleep 2; done; miss "tap target '$1'"; cp /tmp/ui.xml "$OUT/no-$(echo "$1" | tr -c 'a-zA-Z0-9' '-').xml"; return 1; }
expect() { for i in 1 2 3; do dump; grep -qiE -- "$1" /tmp/ui.xml && { echo "seen: $1"; return 0; }; sleep 2; done; miss "$1"; cp /tmp/ui.xml "$OUT/not-seen-$(echo "$1" | tr -c 'a-zA-Z0-9' '-' | cut -c1-40).xml"; return 1; }
wait_log() { for i in $(seq 1 $2); do adb logcat -d | grep -qE -- "$1" && { echo "log seen after ${i}s: $1"; return 0; }; sleep 1; done; miss "log: $1"; return 1; }
wait_file() { for i in $(seq 1 $3); do grep -qE -- "$1" "$2" && { echo "stand-in got after ${i}s: $1"; return 0; }; sleep 1; done; miss "stand-in: $1"; return 1; }
send() { adb shell "am broadcast -a com.jithish.jarvis.TEST_WAKE $1 -n $PKG/.services.WakeTestReceiver" >> "$OUT/test-wake.txt" 2>&1; }
ask() { echo "ask: $1"; send "--es ask '$1'"; }
home() { adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 2; }
read W H < <(adb shell wm size | tail -1 | sed -E 's/.*: ([0-9]+)x([0-9]+).*/\1 \2/')
down() { adb shell input swipe $((W/2)) $((H*75/100)) $((W/2)) $((H*35/100)) 350; sleep 1; }
# Types into a field and looks that it's there: on a slow test phone the words can come before the field is ready.
fill() { for k in 1 2 3; do find_tap "$1"; sleep $((k*2)); [ $k -gt 1 ] && { adb shell input keycombination 113 29; adb shell input keyevent 67; }; adb shell input text "$2"; adb shell input keyevent 111; sleep 1; dump; grep -qF "${3:-$2}" /tmp/ui.xml && return 0; done; miss "typed into $1"; return 1; }
find_tap() { for i in $(seq 1 14); do dump; python3 "$HERE/ui.py" /tmp/ui.xml "$1" >/dev/null && { tap "$1"; return 0; }; down; done; miss "after scrolling: $1"; return 1; }

python3 "$HERE/mock-openjarvis.py" 8000 > "$OUT/mock-server.txt" 2>&1 & MOCK=$!
python3 "$HERE/mock-simple-ip.py" 20060 > "$OUT/tv.txt" 2>&1 & TV=$!
python3 "$HERE/mock-mcp.py" 8090 > "$OUT/mcp.txt" 2>&1 & MCP=$!

# A person and a calendar on the phone.
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
adb shell content insert --uri content://com.android.contacts/raw_contacts --bind account_type:n: --bind account_name:n:
adb shell "content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:1 --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:'Ravi Kumar'"
adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:1 --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:5550123 --bind data2:i:2
adb shell "content insert --uri 'content://com.android.calendar/calendars?caller_is_syncadapter=true&account_name=test&account_type=LOCAL' --bind account_name:s:test --bind account_type:s:LOCAL --bind name:s:Test --bind calendar_displayName:s:Test --bind calendar_color:i:255 --bind calendar_access_level:i:700 --bind visible:i:1 --bind sync_events:i:1 --bind ownerAccount:s:test"

# The test phone's own launcher sometimes stalls; its dialog would cover the app. JARVIS's own crashes are still read from the log.
adb shell settings put global hide_error_dialogs 1
adb install -r "$APK" || { echo "install failed" > "$OUT/problems.txt"; exit 1; }
adb shell cmd package resolve-activity -c android.intent.category.LAUNCHER $PKG > "$OUT/launcher.txt" 2>&1
for p in RECORD_AUDIO POST_NOTIFICATIONS READ_CONTACTS CALL_PHONE READ_CALENDAR WRITE_CALENDAR; do adb shell pm grant $PKG android.permission.$p || true; done
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow || true; adb shell appops set $PKG WRITE_SETTINGS allow || true
adb logcat -G 16M >/dev/null 2>&1; adb logcat -c
adb shell am start -n $PKG/.ui.MainActivity > /tmp/start.txt 2>&1; sleep 9
# If it isn't in front after its very first opening, everything that says why is kept.
adb shell dumpsys activity activities | grep -m1 ResumedActivity | grep -q "$PKG" || { cat /tmp/start.txt; adb shell dumpsys activity exit-info $PKG | head -60; adb logcat -d -b main,system,events,crash | grep -E "jithish|jarvis|am_anr|ANR in|am_kill|am_low_memory" | tail -300; } > "$OUT/first-opening.txt" 2>&1
for i in 1 2 3 4 5 6; do dump; grep -q "Command" /tmp/ui.xml && break; sleep 5; done; sleep 4
shot 01-home; expect "Your TV"; expect "Connections"; expect "Check-up"

# 1. The check-up says what's missing, before Screen access is on.
tap "content-desc:Check-up"; sleep 3; shot 02-checkup; expect "Screen access"; down; down; shot 03-checkup-more; expect "Paying"; adb shell input keyevent 4; sleep 2
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.services.JarvisAccessibility; adb shell settings put secure accessibility_enabled 1; sleep 6

# 2. The TV: found, set up, worked by voice in English and Tamil, with no brain connected at all.
send "--es tvsetup 10.0.2.2"; wait_log "JarvisTv: Your TV is set up" 40
ask "turn up the TV volume"; wait_file "SCVOLU0*23" "$OUT/tv.txt" 15; sleep 3; shot 04-tv-volume
ask "TV sound konjam kammi pannu"; wait_file "SCVOLU0*20" "$OUT/tv.txt" 15; sleep 3
ask "go to the home screen on the TV"; wait_file "SCIRCC0*6$" "$OUT/tv.txt" 15; sleep 3
ask "set the TV volume to 12 and mute it"; wait_file "SCVOLU0*12" "$OUT/tv.txt" 15; wait_file "SCAMUT0*1" "$OUT/tv.txt" 15; sleep 3
home; tap "content-desc:Your TV"; sleep 3; shot 05-tv-page; expect "Test my TV"; tap "content-desc:TV volume up"; wait_file "SCVOLU0*15" "$OUT/tv.txt" 15
tap "Test my TV"; wait_log "JarvisTv: check .*: " 40; sleep 8; down; shot 06-tv-test; expect "The test"
adb shell input keyevent 4; sleep 2
# The TV got a new address from the router: JARVIS finds it again by itself.
send "--es tvaddr 10.0.2.77"; sleep 1; ask "turn the TV volume to 25"; wait_file "SCVOLU0*25" "$OUT/tv.txt" 90; sleep 2; shot 07-tv-moved
# Later, by itself.
ask "turn off the TV in 1 minute"; sleep 4; shot 08-later; wait_log "JarvisLater: set: " 5
wait_file "SCPOWR0*0$" "$OUT/tv.txt" 100
ask "turn on the TV"; wait_file "SCPOWR0*1$" "$OUT/tv.txt" 40; sleep 2
# The TV is gone: the real reason, and never "I'm afraid".
kill $TV; sleep 1; ask "mute the TV"; for i in $(seq 1 60); do adb logcat -d | grep -q "JarvisTv: .*not done" && break; sleep 1; done; sleep 3; shot 09-tv-gone; adb logcat -d | grep "JarvisTv: .*not done" | tail -1 | tee -a "$OUT/notes.txt"

# 3. The phone itself, at once.
ask "set the brightness to 30 percent"; sleep 5; b=$(adb shell settings get system screen_brightness | tr -d '\r'); note "brightness: $b"; [ "${b:-255}" -lt 90 ] || miss "brightness changed ($b)"
ask "put the phone on vibrate"; sleep 5; adb shell dumpsys audio | grep -m1 -i "ringer mode" | tee -a "$OUT/notes.txt"; adb shell settings get global mode_ringer | tr -d '\r' | grep -q 1 || miss "vibrate mode"
ask "open the calculator"; sleep 5; adb shell dumpsys activity activities | grep -m1 -E "ResumedActivity" | tee -a "$OUT/notes.txt"; shot 10-app

# 4. A call and a message, done when asked, with no question first.
adb shell input keyevent 3; ask "call Ravi"; sleep 8; shot 11-call; adb shell dumpsys telecom | grep -iE "state: |mCallState|DIALING|ACTIVE" | head -5 | tee -a "$OUT/notes.txt"
adb shell dumpsys telephony.registry | grep -m1 "mCallState" | grep -q "=2" && echo "it rings" || miss "a real call"
adb shell input keyevent 6; sleep 4
home; ask "SMS Ravi I will be ten minutes late"; sleep 25; shot 12-message
adb shell content query --uri content://sms --projection address:body:type | tee "$OUT/sms.txt"; adb logcat -d | grep "JarvisSend" | tee -a "$OUT/notes.txt"
grep -q "ten minutes late" "$OUT/sms.txt" && echo "sent" || note "SMS: not sent on this test phone (see 12-message)"

# 5. The calendar, straight from words.
home; ask "add lunch with Ravi to my calendar tomorrow at 1 pm"; sleep 8; shot 13-calendar; expect "Lunch with Ravi"
adb shell content query --uri content://com.android.calendar/events --projection title:dtstart | tee "$OUT/calendar.txt"; grep -qi "lunch with Ravi" "$OUT/calendar.txt" || miss "lunch in the calendar"
ask "what is on my calendar tomorrow"; sleep 5; shot 13b-calendar-read; expect "1:00 PM"

# 6. A service connected on the Connections page, and a brain that says it can't until JARVIS insists.
send "--es brain 10.0.2.2:8000"; sleep 1
home; tap "content-desc:Connections"; sleep 3; shot 14-connections; expect "Google Calendar|Calendar"; expect "Gemini"; down; shot 15-connections-more; expect "Canva|Figma|Adobe"
fill "content-desc:Its name" "Stickies"
fill "content-desc:MCP address" "http://10.0.2.2:8090/mcp"
find_tap "content-desc:Key, if it gave you one"; sleep 1; adb shell input text "test-key-3"; adb shell input keyevent 111; sleep 1
find_tap "Add it"; wait_log "JarvisApps: check stickies: ok" 25; sleep 2; shot 16-added
adb shell input keyevent 4; sleep 2
ask "make a note in Stickies to buy milk"; wait_file "add_note.*buy milk" "$OUT/mcp.txt" 40; sleep 4; shot 17-insisted
ask "delete the milk note in Stickies"; sleep 8; shot 18-one-quick-yes; grep -q '"name": "delete_note"' "$OUT/mcp.txt" && miss "deleting waits for a yes"
expect "Delete|for good|Yes"; send "--es ask yes"; wait_file 'delete_note' "$OUT/mcp.txt" 20; sleep 3

# 7. Getting to know the owner, from ordinary talk.
ask "I like filter coffee without sugar"; wait_log "JarvisKnow: learnt" 15; sleep 2; shot 19-learnt; sleep 6
ask "my sister Priya lives in Salem"; sleep 8
ask "what do you know about me"; sleep 6; shot 20-know-said; expect "filter coffee"; shot 21-know-page; expect "filter coffee"; down; shot 22-know-more; expect "Priya"
adb shell input keyevent 4; sleep 2; adb shell am force-stop $PKG; sleep 1; adb shell am start -n $PKG/.ui.MainActivity >/dev/null; sleep 8
tap "content-desc:What I know about you"; sleep 3; expect "filter coffee"; tap "Forget: "; sleep 2; shot 23-forgotten; adb shell input keyevent 4; sleep 2

# 8. Settings with the new doors, then the icon among the phone's own.
tap "content-desc:Settings"; sleep 3; for i in 1 2 3 4 5 6 7 8; do dump; grep -qi "what I can do" /tmp/ui.xml && break; down; done; shot 24-settings; adb shell input keyevent 4; sleep 1
adb shell input keyevent 3; sleep 2; adb shell input swipe $((W/2)) $((H*85/100)) $((W/2)) $((H*20/100)) 300; sleep 3; shot 25-app-drawer

adb logcat -d | grep -E "Jarvis(Tv|Later|Apps|Know|Send|Needs|Live|Brain|Switch|Apps)" > "$OUT/log.txt"
adb logcat -d -b crash > "$OUT/crashes.txt"
grep -q "Process: $PKG" "$OUT/crashes.txt" && miss "no crash (see crashes.txt)"
kill $MOCK $MCP 2>/dev/null
[ $fail = 0 ] && echo "ALL SEEN" | tee "$OUT/RESULT.txt" || { echo "PROBLEMS" | tee "$OUT/RESULT.txt"; cat "$OUT/problems.txt"; }
exit $fail
