#!/usr/bin/env bash
# The whole first run on lf_w2, driven by taps, with a knock played into the emulator's mic.
#
#   walk.sh <light|dark> [out.mp4]     records the walk when a file is given
#
# Needs the benchmark and debug builds. LF_ANIM=0 turns Remove animations on. Tap positions are for
# the Pixel 8 emulator (1080 x 2400).
set -euo pipefail
here=$(dirname "$(readlink -f "$0")")
root="$here/../../.."
. "$root/tools/asus/env.sh"
export ANDROID_SERIAL=$(lf_serial w2)
pkg=$LF_PKG
theme=${1:-light}
out=${2:-}
dark=false
[ "$theme" = dark ] && dark=true

adb uninstall $pkg >/dev/null 2>&1 || true
adb install "$root/app/build/outputs/apk/debug/app-debug.apk" >/dev/null
adb shell run-as $pkg mkdir -p shared_prefs
printf '%s' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><boolean name=\"dark\" value=\"$dark\" /></map>" |
  adb shell "run-as $pkg sh -c 'cat > shared_prefs/settings.xml'"
adb install -r "$root/app/build/outputs/apk/benchmark/app-benchmark.apk" >/dev/null
adb shell cmd package compile -m speed -f $pkg >/dev/null
for k in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global $k "${LF_ANIM:-1}"
done

tap() { adb shell input tap 540 "$1" </dev/null; sleep "${2:-2}"; }
play() { "$root/tools/asus/inject.sh" w2 "$HOME/lf-evidence/sounds/$1.wav" </dev/null; }

rec=
if [ -n "$out" ]; then
  "$root/tools/asus/record.sh" w2 "$out" "${LF_SECONDS:-60}" >/dev/null &
  rec=$!
  sleep 1
fi
adb shell am start -W -n $pkg/.MainActivity >/dev/null
sleep 2.5
tap 2055 2              # Get started
tap 2200 1              # How it works → Next
tap 2055 1.2            # Allow microphone
tap 1266 1              # While using the app
[ "${LF_ANIM:-1}" = 0 ] || play knock   # the mic rings follow it (they stay still without motion)
tap 2200 1              # Next
tap 2055 1.2            # Allow notifications
tap 1340 1.2            # Allow
tap 2200 1              # Next
tap 2055 1.2            # Play a test tick
tap 2200 1              # Next
tap 1512 1              # Bed
# Predictive back: drag from the edge, then let it go through.
adb shell input swipe 4 1200 520 1200 900 </dev/null
sleep 1
tap 2200 1              # Headphones → Next, back to the room
tap 2200 1.2            # Spot → Next
tap 1978 1.2            # Use built-in knock for now
tap 2200 1.2            # Alert style → Next
tap 2200 1.2            # Background → Skip for now
tap 2055 2              # Try it → Start listening
play knock
sleep 2
tap 2200 2              # Next
tap 2200 3              # Done → Go to Home
[ -n "$rec" ] && wait "$rec"
echo walked
