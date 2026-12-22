#!/usr/bin/env python3
"""Stream 16-bit mono 48 kHz PCM from stdin into one emulator's microphone over gRPC.

  grpc_inject.py <grpc_port>

Runs under the venv that setup-grpc.sh makes; use inject.sh rather than calling this.
"""

import glob
import os
import sys

sys.path.insert(0, os.path.expanduser("~/tools/lf-venv/emu_proto"))
import emulator_controller_pb2 as pb
import emulator_controller_pb2_grpc as rpc
import grpc

RATE = 48000
PACKET = RATE // 50 * 2  # 20 ms of 16-bit mono


def token(port):
    runtime = os.environ.get("XDG_RUNTIME_DIR") or f"/run/user/{os.getuid()}"
    for path in glob.glob(f"{runtime}/avd/running/pid_*.ini"):
        with open(path) as f:
            info = dict(line.strip().split("=", 1) for line in f if "=" in line)
        if info.get("grpc.port") == port and os.path.exists(f"/proc/{path.split('_')[-1][:-4]}"):
            return info["grpc.token"]
    raise SystemExit(f"no running emulator with gRPC port {port}; start it with emu-start.sh")


def main():
    port = sys.argv[1]
    audio = sys.stdin.buffer.read()
    style = pb.AudioFormat(samplingRate=RATE, channels=pb.AudioFormat.Mono, format=pb.AudioFormat.AUD_FMT_S16)

    def packets():
        for i in range(0, len(audio), PACKET):
            yield pb.AudioPacket(format=style, audio=audio[i : i + PACKET])

    stub = rpc.EmulatorControllerStub(grpc.insecure_channel(f"127.0.0.1:{port}"))
    try:
        stub.injectAudio(packets(), metadata=[("authorization", "Bearer " + token(port))], timeout=len(audio) / (2 * RATE) + 30)
    except grpc.RpcError as e:
        raise SystemExit(f"injectAudio failed: {e.code().name}: {e.details()}")


if __name__ == "__main__":
    main()
