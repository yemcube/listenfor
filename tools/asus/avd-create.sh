#!/usr/bin/env bash
# Create a worker's AVD if it is missing and print its name.
#
#   avd-create.sh <worker> [api]      lf_<worker> (API 37) or lf_<worker>_api29
set -euo pipefail
. "$(dirname "$(readlink -f "$0")")/env.sh"

w=${1:?usage: avd-create.sh <worker> [api]}
api=${2:-37}
lf_port "$w" >/dev/null
case "$api" in
  37) name="lf_$w"; image="system-images;android-37.0;google_apis;x86_64" ;;
  29) name="lf_${w}_api29"; image="system-images;android-29;google_apis;x86_64" ;;
  *) echo "api must be 37 or 29" >&2; exit 2 ;;
esac

config="$HOME/.android/avd/$name.avd/config.ini"
if [ ! -f "$config" ]; then
  echo no | avdmanager create avd -n "$name" -k "$image" -d pixel_8 >&2
  set_key() { sed -i "/^$1[ =]/d" "$config"; echo "$1=$2" >>"$config"; }
  set_key hw.ramSize 2048
  set_key disk.dataPartition.size 4G
  set_key hw.audioInput yes
  set_key hw.audioOutput yes
  set_key hw.keyboard yes
  set_key hw.gpu.enabled yes
  set_key vm.heapSize 512
fi
echo "$name"
