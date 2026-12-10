#!/usr/bin/env bash
# The short survival cases on the merged build, including what the app itself shows and its Resume button.
#   merged.sh <worker> <debug.apk> > merged-results.txt        screenshots land in merged/
cd "$(git -C "$(dirname "$(readlink -f "$0")")" rev-parse --show-toplevel)" || exit 1
. tools/asus/env.sh
w=$1 apk=$2
export ANDROID_SERIAL=$(lf_serial "$w")
out=review/M6/W1/survival/merged
mkdir -p "$out"
adb root >/dev/null; adb wait-for-device
case_() { tools/asus/survival.sh "$w" "$@"; }
ui() { python3 tools/asus/ui.py "$w" "$@"; }
shot() { adb exec-out screencap -p >"$out/$1.png"; echo "  screenshot $out/$1.png"; }
screen() { echo "  on screen: $(ui texts 2>/dev/null | awk '{$1="";$2="";print}' | sed 's/^ *//' | head -9 | tr '\n' '|')"; }
notice() { adb shell dumpsys notification --noredact | awk '/NotificationRecord\(/{o=index($0,"pkg=com.littyl.listenfor")} o&&/android\.(title|text)=/{sub(/^ */,"  notification ");print}'; }
heard() {
  adb logcat -c
  tools/asus/inject.sh "$w" ~/lf-evidence/sounds/knock.wav >/dev/null 2>&1
  local ok=$?
  sleep 4
  echo "  knock injected consumed=$([ $ok = 0 ] && echo yes || echo no) alerts_posted=$(adb logcat -d -s ListenForAlert:I | grep -c ' posted ')"
}
open_app() { adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard >/dev/null; adb shell am start -W -n com.littyl.listenfor/.MainActivity >/dev/null; sleep 4; }
listen() { open_app; ui tap "Start listening" >/dev/null; sleep 4; }

adb uninstall com.littyl.listenfor >/dev/null 2>&1
adb install -g "$apk" >/dev/null
tools/asus/seed-profile.sh "$w" knock ~/lf-evidence/sounds/teach_knock_{1,2,3}.wav chime ~/lf-evidence/sounds/teach_chime_{1,2,3}.wav >/dev/null 2>&1
for s in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $s 0; done
adb logcat -c; adb logcat -G 16M

case_ "incoming call rings 8 s, never answered" \
  'adb emu gsm call 5551234; sleep 4; adb shell dumpsys notification --noredact | grep -E "android.title=" | grep -iE "pause|listen|hear"; sleep 4; adb emu gsm cancel 5551234'
case_ "call answered, then ended" \
  'adb emu gsm call 5551234; sleep 3; adb shell input keyevent KEYCODE_CALL; sleep 8; adb shell input keyevent KEYCODE_ENDCALL; adb emu gsm cancel 5551234' 'adb shell input keyevent KEYCODE_HOME'
case_ "second recorder VOICE_COMMUNICATION 8 s" "tools/asus/other-recorder.sh $w 7 8"

echo "== mic taken, with the app on screen"
adb shell am force-stop com.littyl.listenfor; listen
tools/asus/other-recorder.sh "$w" 7 45 >/dev/null 2>&1 &
other=$!
sleep 6
screen; shot mic-taken; notice
wait $other; sleep 6
echo "  after the other recorder ends:"; screen; notice; heard

echo "== process killed (kill -9), then Resume in the app"
adb shell am force-stop com.littyl.listenfor; listen
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell 'kill -9 $(pidof com.littyl.listenfor)'; sleep 20
notice; open_app; screen; shot killed
ui tap "Resume" | sed 's/^/  /'; sleep 5; screen; heard

echo "== microphone permission revoked, then granted and Resume"
adb shell am force-stop com.littyl.listenfor; listen
adb shell input keyevent KEYCODE_HOME; sleep 2
adb shell pm revoke com.littyl.listenfor android.permission.RECORD_AUDIO; sleep 15
notice; open_app; screen; shot revoked
adb shell pm grant com.littyl.listenfor android.permission.RECORD_AUDIO
adb shell input keyevent KEYCODE_HOME; open_app; screen
ui tap "Resume" | sed 's/^/  /'; sleep 5; screen; heard

echo "== reboot, then Resume"
adb shell am force-stop com.littyl.listenfor; listen
adb reboot; adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 5; done
until [ "$(adb shell cut -d. -f1 /proc/uptime | tr -d '\r')" -ge 95 ]; do sleep 5; done
adb root >/dev/null; adb wait-for-device
echo "  service after boot: $(adb shell dumpsys activity services com.littyl.listenfor | grep -c isForeground=true)"
notice; open_app; screen; shot rebooted
ui tap "Resume" | sed 's/^/  /'; sleep 5; screen; heard

echo "== crashes and pace guard"
adb shell cat /data/data/com.littyl.listenfor/files/crashes/events.log 2>/dev/null
echo "  crash reports: $(adb shell ls /data/data/com.littyl.listenfor/files/crashes 2>/dev/null | grep -cv events.log)"
echo "  pace guard fired (since boot): $(adb logcat -d | grep -c 'real time for a minute')"
for s in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $s 1; done
