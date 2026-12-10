#!/usr/bin/env bash
# Screenshot every onboarding step, light and dark, on the lf_w2 emulator.
# Each shot starts from cleared data with the step written into the app's settings,
# so it also shows that setup resumes where it was left.
#
#   review/M6/W2/storyboard.sh            # all steps, both themes
#   review/M6/W2/storyboard.sh Welcome    # one step, both themes
set -euo pipefail
here=$(dirname "$(readlink -f "$0")")
root="$here/../../.."
. "$root/tools/asus/env.sh"
export ANDROID_SERIAL=$(lf_serial w2)
pkg=$LF_PKG
out="$here/storyboard"
mkdir -p "$out"

# number name step strong permissions
shots="00 welcome Welcome false none
01 how How false none
02 microphone Microphone false none
02b microphone-allowed Microphone false mic
03 notifications Notifications false mic
04 headphones Headphones false both
05 spot Spot false both
06 teach Teach false both
07 alerts Alerts false both
08 full-screen FullScreen true both
09 background Battery false both
10 try-it TryIt false both
11 done Done false both
09s background-strong Battery true both
10s try-it-strong TryIt true both
11s done-strong Done true both
12 home-reminders Home false none"

state() { # dark step strong permissions
  adb shell am force-stop $pkg
  adb shell pm clear $pkg >/dev/null
  local onboarded=false skipped=""
  if [ "$2" = Home ]; then
    onboarded=true
    skipped='<set name="setup-skipped"><string>Microphone</string><string>Notifications</string><string>Teach</string><string>Battery</string></set>'
  fi
  case "$4" in
    mic) adb shell pm grant $pkg android.permission.RECORD_AUDIO ;;
    both)
      adb shell pm grant $pkg android.permission.RECORD_AUDIO
      adb shell pm grant $pkg android.permission.POST_NOTIFICATIONS ;;
  esac
  adb shell run-as $pkg mkdir -p shared_prefs
  printf '%s' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><boolean name=\"onboarded\" value=\"$onboarded\" /><boolean name=\"dark\" value=\"$1\" /><boolean name=\"strong\" value=\"$3\" /><string name=\"setup-step\">$2</string>$skipped</map>" |
    adb shell "run-as $pkg sh -c 'cat > shared_prefs/settings.xml'"
}

# A clean, steady status bar.
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
demo enter
demo clock -e hhmm 2100
demo battery -e level 80 -e plugged false
demo notifications -e visible false
demo network -e satellite hide

only=${1:-}
for theme in light dark; do
  dark=false; [ $theme = dark ] && dark=true
  while read -r n name step strong perms; do
    [ -n "$only" ] && [ "$only" != "$step" ] && continue
    state $dark "$step" "$strong" "$perms" </dev/null
    adb shell am start -W -n $pkg/.MainActivity </dev/null >/dev/null
    sleep 4
    adb exec-out screencap -p </dev/null >"$out/$theme-$n-$name.png"
    echo "$theme-$n-$name"
  done <<<"$shots"
  # Try it, live: tap Start listening, then play a knock into the emulator's microphone.
  if [ -z "$only" ] || [ "$only" = TryIt ]; then
    state $dark TryIt false both
    adb shell am start -W -n $pkg/.MainActivity >/dev/null
    sleep 3
    adb shell input tap 540 2055
    sleep 5
    adb exec-out screencap -p >"$out/$theme-10b-try-it-listening.png"
    # A clap is heard but isn't a knock.
    "$root/tools/asus/inject.sh" w2 "$HOME/lf-evidence/sounds/confuser_clap.wav" </dev/null
    sleep 2
    adb exec-out screencap -p >"$out/$theme-10c-try-it-not-a-knock.png"
    sleep 1
    "$root/tools/asus/inject.sh" w2 "$HOME/lf-evidence/sounds/knock.wav" </dev/null
    sleep 2
    adb exec-out screencap -p >"$out/$theme-10d-try-it-heard.png"
  fi
done
demo exit
