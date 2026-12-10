#!/usr/bin/env bash
# Print what a worker's emulator microphone hears, per second, in dBFS.
#
#   mic-probe.sh <worker> [seconds]
#
# Needs the debug and androidTest APKs installed:
#   tools/asus/gradle.sh installDebug installDebugAndroidTest   (with ANDROID_SERIAL set)
set -euo pipefail
. "$(dirname "$(readlink -f "$0")")/env.sh"

w=${1:?usage: mic-probe.sh <worker> [seconds]}
secs=${2:-8}
adb -s "$(lf_serial "$w")" shell am instrument -w -r \
  -e class com.littyl.listenfor.MicProbe -e probeSeconds "$secs" \
  com.littyl.listenfor.test/androidx.test.runner.AndroidJUnitRunner |
  stdbuf -oL tr -d '\r' | grep --line-buffered -E '^(INSTRUMENTATION_STATUS: stream=)?probe:|FAIL|Exception|Error' |
  sed -u 's/^INSTRUMENTATION_STATUS: stream=//'
