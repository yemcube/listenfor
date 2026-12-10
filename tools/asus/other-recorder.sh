#!/usr/bin/env bash
# Record on a worker's emulator as a second app would, to see what happens to ours.
#   other-recorder.sh <worker> [audio source, default 7 = VOICE_COMMUNICATION] [seconds]
set -euo pipefail
here=$(dirname "$(readlink -f "$0")")
. "$here/env.sh"
serial=$(lf_serial "${1:?usage: other-recorder.sh <worker> [source] [seconds]}")
cache="$HOME/.cache/listenfor/otherrec"
if [ ! -f "$cache/rec.jar" ] || [ "$here/otherrec/OtherRec.java" -nt "$cache/rec.jar" ]; then
  mkdir -p "$cache"
  javac --release 11 -nowarn -cp "$ANDROID_SDK_ROOT/platforms/android-37.0/android.jar" -d "$cache" "$here/otherrec/OtherRec.java"
  "$ANDROID_SDK_ROOT/build-tools/37.0.0/d8" --min-api 26 --output "$cache/rec.jar" "$cache/OtherRec.class"
fi
adb -s "$serial" push "$cache/rec.jar" /data/local/tmp/otherrec.jar >/dev/null 2>&1
adb -s "$serial" shell CLASSPATH=/data/local/tmp/otherrec.jar app_process / OtherRec "${2:-7}" "${3:-8}"
