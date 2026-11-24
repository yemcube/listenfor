"""Reference Android signal path. All decision times are end-of-window sample indices."""

import argparse
import json
import sys
from pathlib import Path

import numpy as np
import soundfile as sf
import os

os.environ.setdefault("KERAS_HOME", str(Path(__file__).resolve().parents[1] / "data" / "keras"))
os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "2")

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from reference.mel import mel
from reference.impacts import impacts

RATE, WINDOW, HOP = 16000, 15600, 3840
LABELS = ("knock", "doorbell", "other")
COOLDOWN = 32000
HANN = np.hanning(400).astype("float32")


def gain(x):
    return x * min(256.0, 0.65 / max(float(np.max(np.abs(x))), 1e-8))


def evidence(x):
    """Compute both gates from the current window only."""
    cells = x[:15520].reshape(97, 160)
    rms = np.sqrt(np.mean(cells * cells, axis=1) + 1e-12)
    past = np.lib.stride_tricks.sliding_window_view(rms, 6)
    floor = np.median(past[:, :4], axis=1)
    # Mark a steep rise relative to the preceding 20-50 ms and the window peak.
    candidates = np.flatnonzero((past[:, 5] > 1.65 * floor) & (past[:, 5] >= 0.09 * rms.max())) + 5
    peaks = []
    for p in candidates:
        if not peaks or p - last_candidate > 1:
            if not peaks or p - peaks[-1] >= 8:
                peaks.append(p)
        last_candidate = p
    groups = []
    for p in peaks:
        if not groups or not 10 <= p - groups[-1][-1] <= 70:
            groups.append([])
        groups[-1].append(p)
    knocks = any(2 <= len(g) <= 5 and g[-1] >= 48 for g in groups)

    frames = np.lib.stride_tricks.sliding_window_view(x, 400)[::160]
    power = np.abs(np.fft.rfft(frames * HANN, n=512)) ** 2
    band = power[:, 8:113]
    tonal = (band.max(axis=1) > 0.17 * (power.sum(axis=1) + 1e-14)) & (
        band.sum(axis=1) > 0.02 * (power.sum(axis=1).max() + 1e-14)
    )
    sustained = np.convolve(tonal.astype(int), np.ones(15, dtype=int), "valid")[32:]
    return knocks, bool(sustained.max() >= 11)


class Network:
    def __init__(self, path):
        from tensorflow.lite.python.interpreter import Interpreter

        self.net = Interpreter(model_path=str(path), num_threads=1)
        self.net.allocate_tensors()
        self.inputs = [t["index"] for t in self.net.get_input_details()]
        self.outputs = [t["index"] for t in self.net.get_output_details()]

    def run(self, *args):
        for i, x in zip(self.inputs, args, strict=True):
            self.net.set_tensor(i, np.ascontiguousarray(x, dtype=np.float32))
        self.net.invoke()
        return [self.net.get_tensor(i).ravel() for i in self.outputs]


class Scorer:
    def __init__(self, model, filename):
        self.model = model
        self.net = Network(filename)
        self.history = []

    def run(self, x):
        w = gain(x)
        if self.model in ("B1 context", "B1 event"):
            if not self.history:
                _, first, _ = self.net.run(w, np.zeros((1, 1, 1, 1024), np.float32))
                self.history = [first] * 5
            bg = (self.history[0] + self.history[1] + self.history[2]) / 3
            scores, current, linear = self.net.run(w, bg.reshape(1, 1, 1, 1024))
            self.history = self.history[1:] + [current]
            if self.model == "B1 event":
                scores = fuse(scores, linear)
        else:
            tensor = mel(w)[None, ..., None] if self.model == "B2" else w
            (scores,) = self.net.run(tensor)
        return scores


def fuse(contextual, linear):
    knock = contextual[..., 0] ** np.float32(0.67) * linear[..., 0] ** np.float32(0.33)
    return np.stack([knock, linear[..., 1]], axis=-1).astype("float32")


def pair_weight(f):
    return f[..., 0] ** np.float32(16) * f[..., 8]


class Decisions:
    def __init__(self, thresholds):
        self.thresholds = np.array(thresholds)
        self.previous = None
        self.knock_history = []
        self.last = np.full(2, -COOLDOWN, dtype=np.int64)

    def update(self, scores, gates, end, pair=None):
        current = np.asarray(scores[:2])
        smoothed = current if self.previous is None else 0.8 * current + 0.2 * self.previous
        self.previous = current.copy()
        if pair is not None:
            semantic = float(smoothed[0])
            if not self.knock_history:
                self.knock_history = [semantic] * 5
            prior = min(self.knock_history[0], self.knock_history[2])
            smoothed = smoothed.copy()
            smoothed[0] = (
                np.float32(semantic) * (np.float32(1) - np.float32(prior)) * np.float32(pair)
            )
            self.knock_history = self.knock_history[1:] + [semantic]
        found = []
        for k in range(2):
            if smoothed[k] >= self.thresholds[k] and gates[k] and end - self.last[k] >= COOLDOWN:
                self.last[k] = end
                found.append(
                    dict(
                        label=LABELS[k],
                        sample=int(end),
                        seconds=end / RATE,
                        score=float(smoothed[k]),
                    )
                )
        return found


def detect(path, sensitivity="Balanced", version=1, profile=None):
    if version == 3:
        from reference.listener_v3 import detect as detect_v3

        yield from detect_v3(path, sensitivity, profile)
        return
    if profile is not None:
        raise ValueError("Profiles require contract v3")
    if version == 2:
        from reference.listener_v2 import detect as detect_v2

        yield from detect_v2(path, sensitivity)
        return
    if version != 1:
        raise ValueError("Expected contract version 1, 2 or 3")
    thresholds = json.loads((ROOT / "artifacts/settings.json").read_text())[sensitivity]
    deployment = json.loads((ROOT / "artifacts/deployment.json").read_text())
    scorer = Scorer(deployment["model"], ROOT / "artifacts" / deployment["file"])
    state = Decisions(thresholds)
    with sf.SoundFile(path) as f:
        if f.samplerate != RATE or f.channels != 1:
            raise ValueError("Expected mono PCM at 16000 Hz")
        x = f.read(WINDOW, dtype="float32")
        end = WINDOW
        while len(x) == WINDOW:
            scores = scorer.run(x)
            pair = pair_weight(impacts(x)) if deployment["model"] == "B1 event" else None
            yield from state.update(scores, evidence(x), end, pair)
            tail = f.read(HOP, dtype="float32")
            if len(tail) < HOP:
                break
            x = np.concatenate([x[HOP:], tail])
            end += HOP


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("wav")
    parser.add_argument("--sensitivity", choices=("Low", "Balanced", "High"), default="Balanced")
    parser.add_argument("--version", type=int, choices=(1, 2, 3), default=1)
    parser.add_argument("--profile", type=Path)
    parser.add_argument("--feedback", choices=("teach", "yes", "no", "missed"))
    parser.add_argument("--label", choices=("knock", "doorbell"))
    parser.add_argument("--sample", type=int, help="Exclusive alert end in the provided WAV")
    parser.add_argument("--feedback-id", help="Idempotency key for this profile update")
    opt = parser.parse_args()
    if opt.feedback:
        if opt.version != 3 or not opt.profile or not opt.label:
            parser.error("Feedback requires --version 3, --profile and --label")
        from reference.listener_v3 import Network, example, load_profile, pcm, profile_writer, save_profile, update
        embedding = example(Network(), pcm(opt.wav), opt.sample)
        with profile_writer(opt.profile):
            profile = load_profile(opt.profile)
            update(profile, opt.label, opt.feedback, embedding, opt.feedback_id)
            save_profile(opt.profile, profile)
    else:
        for event in detect(opt.wav, opt.sensitivity, opt.version, opt.profile):
            print(json.dumps(event))
