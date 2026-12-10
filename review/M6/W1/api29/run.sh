#!/usr/bin/env bash
# Survival cases on an Android 10 emulator, where the app may restart the microphone by itself.
# Google's hotword recorder on this image holds the microphone, which makes Android silence the app and
# keeps injected sound from reaching it, so it is disabled for these cases.
#   run.sh <worker> <debug.apk> > results.txt
cd "$(git -C "$(dirname "$(readlink -f "$0")")" rev-parse --show-toplevel)" || exit 1
. tools/asus/env.sh
w=$1 apk=$2
export ANDROID_SERIAL=$(lf_serial "$w")
out=review/M6/W1/api29
adb root >/dev/null; adb wait-for-device
ui() { python3 tools/asus/ui.py "$w" "$@"; }
state() {
  local rec
  rec=$(adb shell dumpsys audio | grep -E "pack:com.littyl.listenfor -- format" | grep -oE 'silenced:(true|false)' | head -1)
  echo "  pid=$(adb shell pidof com.littyl.listenfor | tr -d '\r') foreground_service=$(adb shell dumpsys activity services com.littyl.listenfor | grep -c isForeground=true) recording=${rec:-no}"
  adb shell dumpsys notification --noredact | awk '/NotificationRecord\(/{o=index($0,"pkg=com.littyl.listenfor")} o&&/android\.(title|text)=/{sub(/^ */,"  notification ");print}'
}
heard() {
  adb logcat -c
  timeout 40 tools/asus/inject.sh "$w" ~/lf-evidence/sounds/knock.wav >/dev/null 2>&1
  local ok=$?
  sleep 4
  echo "  knock injected consumed=$([ $ok = 0 ] && echo yes || echo no) alerts_posted=$(adb logcat -d -s ListenForAlert:I | grep -c ' posted ')"
}
screen() { echo "  on screen: $(ui texts 2>/dev/null | awk '{$1="";$2="";print}' | sed 's/^ *//' | head -9 | tr '\n' '|')"; }
open_app() { adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard >/dev/null; adb shell am start -W -n com.littyl.listenfor/.MainActivity >/dev/null; sleep 4; }
# After a force stop the app resumes by itself on this Android, so the button may already read Stop.
listen() { adb shell am force-stop com.littyl.listenfor; open_app; ui tap "Start listening" >/dev/null 2>&1; sleep 4; adb shell input keyevent KEYCODE_HOME; sleep 2; }

adb uninstall com.littyl.listenfor >/dev/null 2>&1
adb install -g "$apk" >/dev/null
tools/asus/seed-profile.sh "$w" knock ~/lf-evidence/sounds/teach_knock_{1,2,3}.wav chime ~/lf-evidence/sounds/teach_chime_{1,2,3}.wav >/dev/null 2>&1
adb shell pm disable-user --user 0 com.google.android.googlequicksearchbox >/dev/null
adb logcat -c; adb logcat -G 16M

echo "== listening, app in the background"; listen; state; heard
echo "== process killed (kill -9)"; listen; adb shell 'kill -9 $(pidof com.littyl.listenfor)'; sleep 40; state; heard
echo "== call ringing, then ended"; listen; adb emu gsm call 5551234 >/dev/null; sleep 5; echo " during:"; state; adb emu gsm cancel 5551234 >/dev/null; sleep 12; echo " after:"; state; heard
echo "== screen off and deep Doze forced"; listen
adb shell input keyevent KEYCODE_SLEEP; adb shell dumpsys battery unplug; adb shell dumpsys deviceidle force-idle deep >/dev/null; sleep 30; state; heard
adb shell dumpsys deviceidle unforce >/dev/null; adb shell dumpsys battery reset; adb shell input keyevent KEYCODE_WAKEUP
echo "== microphone permission revoked"; listen; adb shell pm revoke com.littyl.listenfor android.permission.RECORD_AUDIO; sleep 20; state; open_app; screen; adb exec-out screencap -p >$out/revoked.png
adb shell pm grant com.littyl.listenfor android.permission.RECORD_AUDIO
echo "== reboot"; listen; adb reboot; adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 5; done
sleep 60; adb root >/dev/null; adb wait-for-device
state; adb exec-out screencap -p >$out/rebooted.png; heard
echo "== crashes"
adb shell cat /data/data/com.littyl.listenfor/files/crashes/events.log 2>/dev/null
adb shell pm enable com.google.android.googlequicksearchbox >/dev/null
echo "  crash reports: $(adb shell ls /data/data/com.littyl.listenfor/files/crashes 2>/dev/null | grep -cv events.log)"
