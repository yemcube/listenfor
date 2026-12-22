#!/usr/bin/env bash
# Per-worker virtual audio devices. No longer used to start emulators (they run with no host audio);
# emu-stop.sh calls "down" to remove devices left by the first version of emu-start.sh.
#
#   audio.sh up|down|status <worker>
#
# Each worker gets two PipeWire loopbacks, each a process that lives until "down":
#   lf_<w>_sink  ->  lf_<w>        the emulator host mic reads lf_<w>, so it never hears the PC mic
#                                  (inject.sh uses gRPC instead and does not touch these)
#   lf_<w>_out   ->  lf_<w>_outmon the emulator speaker goes here (silent on the PC), recordable
set -euo pipefail
. "$(dirname "$(readlink -f "$0")")/env.sh"

cmd=${1:?usage: audio.sh up|down|status <worker>}
w=${2:?worker}
lf_port "$w" >/dev/null
dir="$XDG_RUNTIME_DIR/lf/$w"
mkdir -p "$dir"

node_exists() { pw-cli info "$1" 2>/dev/null | grep -q "node.name = \"$1\""; }

start_pair() { # <sink-name> <source-name> <pidfile>
  local sink=$1 source=$2 pidfile=$3
  if node_exists "$sink" && node_exists "$source"; then return 0; fi
  [ -f "$pidfile" ] && kill "$(cat "$pidfile")" 2>/dev/null || true
  # priority.* = 0: the desktop must never pick these as its default speaker or mic.
  setsid nohup pw-loopback \
    -c 1 -m '[ MONO ]' \
    --capture-props="{ media.class=Audio/Sink node.name=$sink node.description=$sink priority.session=0 priority.driver=0 }" \
    --playback-props="{ media.class=Audio/Source node.name=$source node.description=$source priority.session=0 priority.driver=0 }" \
    >"$dir/$sink.log" 2>&1 </dev/null &
  echo $! >"$pidfile"
  for _ in $(seq 1 50); do
    if node_exists "$sink" && node_exists "$source"; then return 0; fi
    sleep 0.1
  done
  echo "audio device $sink/$source did not appear; see $dir/$sink.log" >&2
  return 1
}

case "$cmd" in
  up)
    start_pair "lf_${w}_sink" "lf_${w}" "$dir/mic.pid"
    start_pair "lf_${w}_out" "lf_${w}_outmon" "$dir/out.pid"
    ;;
  down)
    for f in "$dir/mic.pid" "$dir/out.pid"; do
      [ -f "$f" ] && kill "$(cat "$f")" 2>/dev/null || true
      rm -f "$f"
    done
    ;;
  status)
    for n in "lf_${w}_sink" "lf_${w}" "lf_${w}_out" "lf_${w}_outmon"; do
      if node_exists "$n"; then echo "$n up"; else echo "$n missing"; fi
    done
    ;;
  *) echo "usage: audio.sh up|down|status <worker>" >&2; exit 2 ;;
esac
