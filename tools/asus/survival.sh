#!/usr/bin/env bash
# One background-survival case: fresh listening session, apply a condition, report, test hearing.
#
#   survival.sh <worker> <name> <condition command> [cleanup command] [settle seconds]
#
# Commands run in bash with adb pointed at the worker. Needs animations off (ui.py).
set -uo pipefail
here=$(dirname "$(readlink -f "$0")")
. "$here/env.sh"
w=$1; name=$2; condition=$3; cleanup=${4:-true}; settle=${5:-15}
export ANDROID_SERIAL=$(lf_serial "$w")

state() {
  local pid rec
  pid=$(adb shell pidof "$LF_PKG" | tr -d '\r')
  rec=$(adb shell dumpsys audio | grep -E "pack:$LF_PKG -- format" | grep -oE 'silenced:(true|false)' | head -1)
  echo "  pid=${pid:-none} foreground_service=$(adb shell dumpsys activity services "$LF_PKG" | grep -c 'isForeground=true') recording=${rec:-no}"
  adb shell dumpsys notification --noredact | awk -v p="pkg=$LF_PKG" '
    /NotificationRecord\(/ { ours = index($0, p) } ours && /android\.(title|text)=/ { sub(/^ */, "  notification "); print }'
}

echo "== $name"
adb shell am force-stop "$LF_PKG"
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard >/dev/null
adb shell am start -n "$LF_PKG/.MainActivity" >/dev/null
sleep 2
python3 "$here/ui.py" "$w" tap "Start listening" >/dev/null || { echo "  could not start listening"; exit 1; }
sleep 4
echo " before:"; state
adb logcat -c
bash -c "$condition" 2>&1 | sed 's/^/  | /' | head -12
sleep "$settle"
echo " after:"; state
adb logcat -d -s ListenForMic:* AndroidRuntime:E Toast:* NotificationService:W | grep -iE "listenfor|ListenForMic|FATAL" | cut -c19-200 | head -6 | sed 's/^/  log: /'
adb logcat -c
"$here/inject.sh" "$w" "$HOME/lf-evidence/sounds/knock.wav" >/dev/null 2>&1
echo "  knock injected, consumed=$([ $? = 0 ] && echo yes || echo no)"
sleep 3
echo "  alerts_posted=$(adb logcat -d -s ListenForAlert:I | grep -c ' posted ')"
bash -c "$cleanup" >/dev/null 2>&1
exit 0
