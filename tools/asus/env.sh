# Environment for Listen For work on the Asus. Source it; every tools/asus script does.
export JAVA_HOME="$HOME/tools/jdk-21"
export ANDROID_SDK_ROOT="$HOME/Android/Sdk"
export ANDROID_HOME="$ANDROID_SDK_ROOT"
export PATH="$JAVA_HOME/bin:$ANDROID_SDK_ROOT/platform-tools:$ANDROID_SDK_ROOT/emulator:$ANDROID_SDK_ROOT/cmdline-tools/latest/bin:$PATH"
# SSH shells have no runtime dir; PipeWire and its Pulse socket live there.
export XDG_RUNTIME_DIR="${XDG_RUNTIME_DIR:-/run/user/$(id -u)}"

LF_PKG=com.littyl.listenfor

# Fixed console port per worker, so adb serials never collide: emulator-<port>.
lf_port() {
  case "$1" in
    w0) echo 5560 ;;
    w1) echo 5562 ;;
    w2) echo 5564 ;;
    w3) echo 5566 ;;
    *) echo "unknown worker '$1' (use w0, w1, w2 or w3)" >&2; return 1 ;;
  esac
}
lf_serial() { echo "emulator-$(lf_port "$1")"; }

# gRPC port of a worker's emulator (used to inject microphone audio).
lf_grpc() { local p; p=$(lf_port "$1") || return 1; echo $((p + 3000)); }
