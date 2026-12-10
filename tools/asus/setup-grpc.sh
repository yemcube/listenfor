#!/usr/bin/env bash
# One-off: the Python environment grpc_inject.py runs under, with the emulator's gRPC stubs.
set -euo pipefail
. "$(dirname "$(readlink -f "$0")")/env.sh"
venv="$HOME/tools/lf-venv"
[ -x "$venv/bin/python" ] || python3 -m venv "$venv"
"$venv/bin/pip" install -q grpcio==1.86.0 grpcio-tools==1.86.0
mkdir -p "$venv/emu_proto"
"$venv/bin/python" -m grpc_tools.protoc -I "$ANDROID_SDK_ROOT/emulator/lib" -I "$venv/lib"/python*/site-packages/grpc_tools/_proto \
  --python_out="$venv/emu_proto" --grpc_python_out="$venv/emu_proto" \
  "$ANDROID_SDK_ROOT/emulator/lib/emulator_controller.proto"
echo "gRPC stubs ready in $venv/emu_proto"
