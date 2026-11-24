"""Capture timed Chrome playback and injected microphone QA on the E: emulator workspace."""

import argparse
import json
import os
from pathlib import Path
import subprocess
import time
import urllib.request
import wave
import re
import xml.etree.ElementTree as ET
import websocket


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("work", type=Path)
    parser.add_argument("fixture", type=Path)
    parser.add_argument("name")
    parser.add_argument("--duration", type=int, default=13)
    parser.add_argument("--motion", action="store_true")
    parser.add_argument(
        "--mux-only",
        action="store_true",
        help="Finish a saved capture after the emulator releases its WAV",
    )
    args = parser.parse_args()
    q = args.work.resolve()
    if q.drive.upper() != "E:":
        parser.error("Use an E: emulator workspace")
    if args.mux_only:
        report = json.loads((q / (args.name + ".json")).read_text())
        mux(q, args.name, Path(report["output_file"]), *report["output_bytes"])
        return
    adb = ["adb", "-s", os.environ["ANDROID_SERIAL"]]

    def run(*cmd):
        return subprocess.check_output(
            adb + list(cmd), text=True, encoding="utf-8", errors="replace"
        ).strip()

    def shell(*cmd):
        return run("shell", *cmd)

    tabs = json.load(
        urllib.request.urlopen("http://127.0.0.1:9258/json/list", timeout=3)
    )
    tab = max(
        (t for t in tabs if "8149/player.html" in t["url"]), key=lambda t: int(t["id"])
    )
    ws = websocket.create_connection(
        tab["webSocketDebuggerUrl"], suppress_origin=True, timeout=5
    )

    def js(code):
        ws.send(
            json.dumps(
                dict(
                    id=1,
                    method="Runtime.evaluate",
                    params=dict(expression=code, returnByValue=True, userGesture=True),
                )
            )
        )
        while True:
            msg = json.loads(ws.recv())
            if msg.get("id") == 1:
                return msg.get("result", {}).get("result", {}).get("value")

    pkg = "com.littyl.listenfor"
    shell("am", "force-stop", pkg)
    shell("am", "start", "-n", pkg + "/.MainActivity")
    data = args.fixture.read_bytes()
    for attempt in range(30):
        try:
            with (q / "input.wav").open("r+b") as f:
                f.write(data)
                f.truncate()
            break
        except PermissionError:
            if attempt == 29:
                raise
            time.sleep(0.2)
    for _ in range(6):
        shell("uiautomator", "dump", "/data/local/tmp/m5b-ui.xml")
        tree = ET.fromstring(run("exec-out", "cat", "/data/local/tmp/m5b-ui.xml"))
        button = next(
            (v for v in tree.iter("node") if v.attrib.get("text") == "Start listening"),
            None,
        )
        if button is not None:
            x, y, r, b = map(int, re.findall(r"\d+", button.attrib["bounds"]))
            shell("input", "tap", str((x + r) // 2), str((y + b) // 2))
            break
    time.sleep(0.8)
    shell("am", "start", "-n", "com.android.chrome/com.google.android.apps.chrome.Main")
    urllib.request.urlopen(
        "http://127.0.0.1:9258/json/activate/" + tab["id"], timeout=3
    ).read()
    time.sleep(0.6)
    js("document.querySelector('video').play().catch(()=>{})")
    clock = "(()=>{let v=document.querySelector('video');return [v.paused,v.currentTime,document.visibilityState]})()"
    assert js(clock)[0] is False, "Chrome must be playing"
    if "SessionService" not in shell(
        "dumpsys", "activity", "services", "com.littyl.listenfor"
    ):
        raise RuntimeError("Start Listen For before running the capture")
    guest = "/sdcard/" + args.name + ".mp4"
    rec = subprocess.Popen(
        adb
        + [
            "shell",
            "screenrecord",
            "--size",
            "720x1600",
            "--bit-rate",
            "2000000",
            guest,
        ]
    )
    start = float(shell("date", "+%s.%N"))
    output = Path(os.environ.get("QEMU_WAV_DAC_PATH", q / "output.wav"))
    first = output.stat().st_size
    wall = time.monotonic()
    observations = []
    run("emu", "avd", "rewindaudio")
    try:
        while time.monotonic() - wall < args.duration:
            t = time.monotonic() - wall
            if args.motion and 2.8 < t < 6:
                run(
                    "emu",
                    "sensor",
                    "set",
                    "acceleration",
                    "4:6:4" if len(observations) % 2 else "-4:8:2",
                )
            observations.append([round(t, 3), js(clock), output.stat().st_size])
            time.sleep(0.15 if args.motion else 0.45)
    finally:
        if args.motion:
            run("emu", "sensor", "set", "acceleration", "0:9.81:0")
        shell("cmd", "statusbar", "expand-notifications")
        time.sleep(1.4)
        shell("pkill", "-2", "-x", "screenrecord")
        rec.wait(timeout=12)
        last = output.stat().st_size
        run("pull", guest, str(q / (args.name + "-screen.mp4")))
        shell("cmd", "statusbar", "collapse")
        ws.close()
    logs = run(
        "logcat",
        "-d",
        "-v",
        "epoch",
        "-s",
        "ListenForEvent:I",
        "ListenForAlert:I",
        "ListenForMic:I",
    )
    lines = [
        l
        for l in logs.splitlines()
        if l.strip() and l.split()[0][0].isdigit() and float(l.split()[0]) >= start
    ]
    report = dict(
        fixture=args.fixture.name,
        observations=observations,
        events=lines,
        output_file=str(output),
        output_bytes=[first, last],
    )
    (q / (args.name + ".json")).write_text(json.dumps(report, indent=2))
    print(lines, flush=True)
    mux(q, args.name, output, first, last)


def mux(q, name, output, first, last):
    # The emulator writes stereo PCM16 at 44.1 kHz. Use its own output for the movie and cue audio.
    try:
        source = output.open("rb")
    except PermissionError:
        print(
            "Emulator owns the output WAV. Mux the saved byte range after emulator shutdown."
        )
        return
    with source as f:
        f.seek(first)
        captured = f.read(last - first)
    wav = q / (name + "-output.wav")
    with wave.open(str(wav), "wb") as f:
        f.setparams((2, 2, 44100, 0, "NONE", "not compressed"))
        f.writeframes(captured)
    subprocess.run(
        [
            "ffmpeg",
            "-y",
            "-loglevel",
            "error",
            "-i",
            str(q / (name + "-screen.mp4")),
            "-i",
            str(wav),
            "-map",
            "0:v",
            "-map",
            "1:a",
            "-c:v",
            "copy",
            "-c:a",
            "aac",
            "-movflags",
            "+faststart",
            str(q / (name + ".mp4")),
        ],
        check=True,
    )


if __name__ == "__main__":
    main()
