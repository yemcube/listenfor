#!/usr/bin/env bash
# Record the main screens and the health-card fixes on lf_w2.
#
#   journeys.sh <screens|health> <out.mp4>
#
# Needs the debug and benchmark builds. Taps are found by what is on screen where the screen is still,
# and by position (Pixel 8, 1080 x 2400) where it is animating.
set -euo pipefail
here=$(dirname "$(readlink -f "$0")")
root="$here/../../.."
. "$root/tools/asus/env.sh"
export ANDROID_SERIAL=$(lf_serial w2)
pkg=$LF_PKG
which=$1
out=$2

seed() { # skipped-steps
  adb uninstall $pkg >/dev/null 2>&1 || true
  adb install "$root/app/build/outputs/apk/debug/app-debug.apk" >/dev/null
  adb shell run-as $pkg mkdir -p shared_prefs
  printf '%s' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><boolean name=\"onboarded\" value=\"true\" />$1</map>" |
    adb shell "run-as $pkg sh -c 'cat > shared_prefs/settings.xml'"
  adb install -r "$root/app/build/outputs/apk/benchmark/app-benchmark.apk" >/dev/null
  adb shell cmd package compile -m speed -f $pkg >/dev/null
}
at() { adb shell input tap "$1" "$2" </dev/null; sleep "${3:-1.6}"; }
tap() { "$root/tools/asus/ui.py" w2 tap "$1" >/dev/null; sleep "${2:-1.6}"; }
scales() {
  for k in window_animation_scale transition_animation_scale animator_duration_scale; do
    adb shell settings put global $k "$1" </dev/null
  done
}
back() { adb shell input keyevent BACK </dev/null; sleep 1.4; }
edge() { adb shell input swipe 4 1200 520 1200 900 </dev/null; sleep 1.4; }
up() { adb shell input swipe 540 1900 540 700 400 </dev/null; sleep 1.2; }
down() { adb shell input swipe 540 700 540 1900 400 </dev/null; sleep 1.2; }
record() {
  "$root/tools/asus/record.sh" w2 "$out" "$1" >/dev/null &
  rec=$!
  sleep 1
}

if [ "$which" = screens ]; then
  seed ""
  adb shell pm grant $pkg android.permission.RECORD_AUDIO
  adb shell pm grant $pkg android.permission.POST_NOTIFICATIONS
  # Find the buttons while nothing moves, then record with motion on.
  scales 0
  adb shell am start -W -n $pkg/.MainActivity >/dev/null
  sleep 3
  seen=$("$root/tools/asus/ui.py" w2 texts)
  find() { awk -v want="$1" '{ x=$1; y=$2; $1=""; $2=""; sub(/^ +/, ""); if ($0 == want) { print x " " y; exit } }' <<<"$seen"; }
  start=$(find "Start listening")
  hearing=$(find "Hearing check")
  seat=$(find "Train at your seat")
  teach=$(find "Teach a sound")
  adb shell am force-stop $pkg
  scales 1
  adb shell am start -W -n $pkg/.MainActivity >/dev/null
  sleep 3
  record 70
  at $hearing 2            # Hearing check
  edge                     # predictive back
  at $seat 2               # Train at your seat
  back
  at $teach 2              # Teach a sound
  edge
  at $start 4              # Start listening
  "$root/tools/asus/inject.sh" w2 "$HOME/lf-evidence/sounds/knock.wav" </dev/null
  sleep 3
  at 540 2288 2            # History, with the visit
  at 886 2288              # Settings
  up; up; down; down
  at 194 2288 2            # Home
  at 540 750 1.5           # the door: a knock to see and feel
else
  seed '<set name="setup-skipped"><string>Microphone</string><string>Notifications</string><string>Teach</string><string>Battery</string></set>'
  adb shell am start -W -n $pkg/.MainActivity >/dev/null
  sleep 3
  record 75
  tap "Allow microphone" 2
  tap "While using the app" 2.5
  tap "Turn on notifications" 2
  tap "Allow" 2.5
  tap "Fix battery setting" 2.5
  tap "Open settings" 3
  back
  tap "1 more" 2
  up
  tap "Teach my door" 3
  back
fi
wait "$rec"
echo recorded
