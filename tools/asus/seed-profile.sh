#!/usr/bin/env bash
# Give a freshly installed debug app a taught sound without tapping through Teach.
#
#   seed-profile.sh <worker> <name> <1.wav> <2.wav> <3.wav> [<name> <1> <2> <3> ...]
#
# A name containing "knock" is trained as a knock, anything else as a tone. The WAVs must be
# the app's own format (16 kHz mono PCM16, plain 44-byte header), as make-sounds.py writes.
# Replaces any sounds already taught, and marks onboarding as done. Leaves the app stopped.
set -euo pipefail
. "$(dirname "$(readlink -f "$0")")/env.sh"

w=${1:?usage: seed-profile.sh <worker> <name> <wav1> <wav2> <wav3> ...}
shift
serial=$(lf_serial "$w")
run() { adb -s "$serial" shell "run-as $LF_PKG sh -c '$1'"; }

adb -s "$serial" shell am force-stop "$LF_PKG"
run "mkdir -p files/examples shared_prefs; rm -rf files/examples/* files/profiles-5.2 files/personal-v4.json shared_prefs/profiles.xml"
while [ $# -ge 4 ]; do
  name=$1; shift
  # Same value as Java's UUID.nameUUIDFromBytes, which the app expects for the folder.
  folder=$(python3 -I -c '
import hashlib, sys, uuid
print(uuid.UUID(bytes=hashlib.md5(sys.argv[1].encode()).digest(), version=3))' "$name")
  run "mkdir -p files/examples/$folder"
  for i in 1 2 3; do
    adb -s "$serial" push "$1" /data/local/tmp/lf-take.wav >/dev/null
    run "cp /data/local/tmp/lf-take.wav files/examples/$folder/$i.wav"
    shift
  done
  printf %s "$name" | adb -s "$serial" shell "run-as $LF_PKG sh -c 'cat > files/examples/$folder/label.txt'"
  echo "seeded $name ($folder)"
done
adb -s "$serial" shell rm -f /data/local/tmp/lf-take.wav
if ! run "grep -q onboarded shared_prefs/settings.xml" >/dev/null 2>&1; then
  printf '%s\n' "<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?>" \
    "<map><boolean name=\"onboarded\" value=\"true\" /></map>" |
    adb -s "$serial" shell "run-as $LF_PKG sh -c 'cat > shared_prefs/settings.xml'"
fi
