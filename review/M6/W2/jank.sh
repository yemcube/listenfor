#!/usr/bin/env bash
# Frame timing for scripted journeys on lf_w2, with animations on.
#
#   jank.sh <debug.apk> <benchmark.apk> <outdir>
#
# The debug build is only there to seed settings (run-as); the benchmark build, installed over it, is
# what gets measured. Writes one gfxinfo dump per journey and a summary.txt.
set -euo pipefail
here=$(dirname "$(readlink -f "$0")")
root="$here/../../.."
. "$root/tools/asus/env.sh"
export ANDROID_SERIAL=$(lf_serial w2)
pkg=$LF_PKG

scales() {
  for k in window_animation_scale transition_animation_scale animator_duration_scale; do
    adb shell settings put global $k "$1" </dev/null
  done
}
tap() { adb shell input tap $1 $2 </dev/null; sleep 1.2; }
back() { adb shell input keyevent BACK </dev/null; sleep 1.2; }
swipe() { adb shell input swipe 540 $1 540 $2 250 </dev/null; sleep 0.8; }

journey() {
  . "$LF_COORDS"
  case "$1" in
    tabs) for i in 1 2 3 4; do tap $history; tap $settings; tap $home; done ;;
    hearing) for i in 1 2 3 4; do tap $hearing; back; done ;;
    # LF_SEAT_BACKS: how many Backs reach Home again. The old build goes up through
    # Room checks, Field test and Settings (4); now it returns straight to Home (1).
    seat) for i in 1 2 3 4; do tap $seat; for j in $(seq "${LF_SEAT_BACKS:-1}"); do back; done; done ;;
    teach) for i in 1 2 3 4; do tap $teach; back; done ;;
    home-scroll) for i in 1 2 3 4; do swipe 1900 700; swipe 700 1900; done ;;
    settings-scroll) for i in 1 2 3 4; do swipe 1900 700; swipe 700 1900; done ;;
    listening) sleep 10 ;;
  esac
}
if [ "${1:-}" = run ]; then journey "$2"; exit; fi

debug=$1; bench=$2; out=$3
mkdir -p "$out"
export LF_COORDS="$out/coords.sh"

adb install -r "$debug" >/dev/null
adb shell pm clear $pkg >/dev/null
adb shell run-as $pkg mkdir -p shared_prefs
printf '%s' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><boolean name=\"onboarded\" value=\"true\" /></map>" |
  adb shell "run-as $pkg sh -c 'cat > shared_prefs/settings.xml'"
adb install -r "$bench" >/dev/null
adb shell pm grant $pkg android.permission.RECORD_AUDIO
adb shell pm grant $pkg android.permission.POST_NOTIFICATIONS
adb shell cmd package compile -m speed -f $pkg >/dev/null

# Find where things are while nothing moves (uiautomator can't read an animating screen).
scales 0
adb shell am start -W -n $pkg/.MainActivity >/dev/null
sleep 3
seen=$("$root/tools/asus/ui.py" w2 texts)
at() { awk -v want="$1" '{ x=$1; y=$2; $1=""; $2=""; sub(/^ +/, ""); if ($0 == want) { print x " " y; exit } }' <<<"$seen"; }
{
  for pair in "home=Home" "history=History" "settings=Settings" "hearing=Hearing check" "seat=Train at your seat" "teach=Teach a sound"; do
    xy=$(at "${pair#*=}")
    [ -n "$xy" ] || { echo "not on screen: ${pair#*=}" >&2; exit 1; }
    echo "${pair%%=*}=\"$xy\""
  done
} >"$LF_COORDS"
scales 1

: >"$out/summary.txt"
measure() {
  adb shell am force-stop $pkg
  adb shell am start -W -n $pkg/.MainActivity >/dev/null
  sleep 3
  . "$LF_COORDS"
  case "$1" in
    settings-scroll) tap $settings ;;
    listening) # Start listening sits where it sits; find it with the screen still.
      scales 0; sleep 1
      xy=$("$root/tools/asus/ui.py" w2 texts | awk '/Start listening$/ {print $1 " " $2; exit}')
      scales 1; sleep 1; tap $xy; sleep 3 ;;
  esac
  "$root/tools/asus/gfx.sh" w2 "$1" "$out/$1.txt" -- "$here/jank.sh" run "$1" | tee -a "$out/summary.txt"
}
for j in ${LF_JOURNEYS:-tabs hearing seat teach home-scroll settings-scroll listening}; do measure $j; done
adb shell am force-stop $pkg
