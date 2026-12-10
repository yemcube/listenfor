#!/usr/bin/env bash
# Boot a worker's windowless emulator and print its adb serial (last line of stdout).
#
#   emu-start.sh <worker> [api] [--no-anim] [--wipe]
#
# api is 37 (default) or 29. Sound reaches the guest's microphone only through inject.sh (gRPC, API 37);
# the emulator has no host audio at all.
# LF_GPU overrides the renderer (host | swiftshader_indirect); LF_EMU_ARGS adds emulator flags.
set -euo pipefail
here=$(dirname "$(readlink -f "$0")")
. "$here/env.sh"

w=""; api=37; no_anim=0; wipe=""
for a in "$@"; do
  case "$a" in
    --no-anim) no_anim=1 ;;
    --wipe) wipe="-wipe-data" ;;
    29|37) api=$a ;;
    w*) w=$a ;;
    *) echo "unknown argument $a" >&2; exit 2 ;;
  esac
done
[ -n "$w" ] || { echo "usage: emu-start.sh <worker> [api] [--no-anim] [--wipe]" >&2; exit 2; }
port=$(lf_port "$w"); serial="emulator-$port"
dir="$XDG_RUNTIME_DIR/lf/$w"; logdir="$HOME/.cache/listenfor/$w"
mkdir -p "$dir" "$logdir"

adb start-server >&2

if adb -s "$serial" get-state >/dev/null 2>&1; then
  echo "$serial already running" >&2
else
  avd=$("$here/avd-create.sh" "$w" "$api")
  # One emulator per worker, and only with 6 GB free to spare (shared machine rule).
  for i in $(seq 1 60); do
    free_kb=$(awk '/MemAvailable/{print $2}' /proc/meminfo)
    [ "$free_kb" -ge $((6 * 1024 * 1024)) ] && break
    [ "$i" = 1 ] && echo "waiting for 6 GB free memory..." >&2
    [ "$i" = 60 ] && { echo "not enough free memory after 10 minutes" >&2; exit 1; }
    sleep 10
  done
  # Runs on the desktop session (Xwayland) with its window hidden, so it can render on the GPU.
  gpu=${LF_GPU:-host}
  export DISPLAY="${DISPLAY:-:0}"
  if [ -z "${XAUTHORITY:-}" ]; then
    XAUTHORITY=$(ls "$XDG_RUNTIME_DIR"/.mutter-Xwaylandauth.* 2>/dev/null | head -1 || true)
    [ -n "$XAUTHORITY" ] && export XAUTHORITY
  fi
  # No host audio at all. The PulseAudio backend leaked file descriptors in the desktop's
  # pipewire-pulse until it ran out, and then fed the guest audio faster than real time.
  QEMU_AUDIO_DRV=none \
  setsid nohup "${LF_EMULATOR:-emulator}" -avd "$avd" -port "$port" -memory 2048 \
    -qt-hide-window -no-boot-anim -no-snapshot -allow-host-audio -gpu "$gpu" \
    -grpc "$(lf_grpc "$w")" -grpc-use-token $wipe ${LF_EMU_ARGS:-} \
    >"$logdir/emulator.log" 2>&1 </dev/null &
  echo $! >"$dir/emulator.pid"
  echo "$api" >"$dir/api"
fi

mic_on=0
for i in $(seq 1 150); do
  # Host audio input starts switched off. Turn it on as early as the console answers, before
  # Android first opens the capture stream.
  if [ "$mic_on" = 0 ] && adb -s "$serial" emu avd hostmicon 2>/dev/null | grep -q '^OK'; then
    mic_on=1
  fi
  if [ "$(adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] &&
     adb -s "$serial" shell pm path android >/dev/null 2>&1; then
    break
  fi
  if [ -f "$dir/emulator.pid" ] && ! kill -0 "$(cat "$dir/emulator.pid")" 2>/dev/null; then
    echo "emulator exited during boot; see $logdir/emulator.log" >&2; tail -20 "$logdir/emulator.log" >&2; exit 1
  fi
  [ "$i" = 150 ] && { echo "boot timed out; see $logdir/emulator.log" >&2; exit 1; }
  sleep 2
done

# The scales persist on the AVD, so set them either way.
scale=1; [ "$no_anim" = 1 ] && scale=0
for k in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb -s "$serial" shell settings put global "$k" "$scale" >/dev/null
done
adb -s "$serial" shell input keyevent KEYCODE_WAKEUP >/dev/null
adb -s "$serial" shell wm dismiss-keyguard >/dev/null
# A recording opened in the first moments after boot never receives injected audio, and stays
# silent for as long as it runs. Hold the serial back until the guest has settled. Do the same
# after `adb reboot`.
if [ "$api" = 37 ]; then
  until [ "$(adb -s "$serial" shell cat /proc/uptime | cut -d. -f1)" -ge "${LF_SETTLE:-90}" ]; do sleep 5; done
fi
echo "$serial"
