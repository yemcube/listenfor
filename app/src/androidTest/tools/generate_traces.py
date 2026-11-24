"""Run with the model team's Python environment: python -B generate_traces.py."""
import hashlib
import json
import shutil
import subprocess
import sys
from pathlib import Path

sys.dont_write_bytecode = True
assets = Path(__file__).resolve().parents[1] / "assets"
model = assets.parents[3] / "model"
sys.path.insert(0, str(model))

import numpy as np
import soundfile as sf
from reference.listener_v2 import ART, HOP, WINDOW, lite, scores

reference = model / "reference"
config = json.loads((ART / "settings-v2.json").read_text())
release = json.loads((reference / "conformance-v2.json").read_text())
original = json.loads((reference / "conformance.json").read_text())
net = lite(ART / "listener-v2.tflite", waveform=True)
for fixture in (release, release["positive_fixture"]):
    wav = reference / fixture["wav"]
    assert hashlib.sha256(wav.read_bytes()).hexdigest() == fixture["sha256"]
    shutil.copyfile(wav, assets / wav.name)
    samples, rate = sf.read(wav, dtype="float32")
    assert rate == 16000 and samples.ndim == 1
    raw = net(np.lib.stride_tricks.sliding_window_view(samples, WINDOW)[::HOP])
    decisions = np.stack([scores(raw, mode, k) for k, mode in enumerate(config["modes"])], axis=1)
    trace = dict(credits=fixture.get("credits", original["credits"]), frames=[], events={})
    for i in range(len(raw)):
        trace["frames"].append(dict(end=WINDOW + i * HOP, raw=raw[i].tolist(), scores=decisions[i].tolist()))
    for sensitivity in ("Low", "Balanced", "High"):
        lines = subprocess.check_output(
            [sys.executable, "-B", "-I", str(reference / "stream_detect.py"), str(wav),
             "--version", "2", "--sensitivity", sensitivity], text=True
        )
        trace["events"][sensitivity] = [json.loads(line) for line in lines.splitlines()]
    assert [(e["label"], e["sample"]) for e in trace["events"]["Balanced"]] == [
        (e["label"], e["sample"]) for e in fixture["events"]
    ]
    (assets / wav.with_suffix(".json").name).write_text(json.dumps(trace, indent=2) + "\n")

