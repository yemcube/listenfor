"""M3 streaming inference, Teach examples, and bounded per-home feedback."""

import json
import os
import tempfile
from contextlib import contextmanager
from pathlib import Path

import numpy as np
import soundfile as sf
from reference.listener_v2 import ART, RATE, WINDOW, HOP, Alerts, scores

LABELS = ("knock", "doorbell")
DIM = 128


class Network:
    def __init__(self, path=None):
        from ai_edge_litert.interpreter import Interpreter

        self.net = Interpreter(model_path=str(path or ART / "listener-v3.tflite"), num_threads=1)
        self.net.allocate_tensors()
        self.input = self.net.get_input_details()[0]["index"]
        outputs = {int(t["shape"][-1]): t["index"] for t in self.net.get_output_details()}
        self.raw, self.embedding = outputs[10], outputs[DIM]

    def run(self, window):
        self.net.set_tensor(self.input, np.ascontiguousarray(window, dtype=np.float32))
        self.net.invoke()
        return self.net.get_tensor(self.raw)[0], self.net.get_tensor(self.embedding)[0]


def empty_profile():
    return dict(
        version=3,
        labels={k: dict(teach=[], yes=None, wrong=[], offset=0) for k in LABELS},
        feedback_ids=[],
    )


def unit(x):
    x = np.asarray(x, dtype=np.float32)
    if x.shape != (DIM,) or not np.isfinite(x).all() or np.linalg.norm(x) < 1e-6:
        raise ValueError("Invalid embedding")
    return x / np.linalg.norm(x)


def load_profile(path):
    if path is None or not Path(path).exists():
        return empty_profile()
    p = json.loads(Path(path).read_text())
    if p["version"] != 3 or set(p["labels"]) != set(LABELS):
        raise ValueError("Expected a v3 profile")
    for s in p["labels"].values():
        if (
            len(s["teach"]) > 3
            or len(s["wrong"]) > 5
            or not isinstance(s["offset"], int)
            or abs(s["offset"]) > 4
        ):
            raise ValueError("Profile exceeds bounds")
        for z in s["teach"] + s["wrong"] + ([s["yes"]] if s["yes"] is not None else []):
            unit(z)
    return p


def save_profile(path, p):
    path = Path(path)
    with tempfile.NamedTemporaryFile(mode="w", dir=path.parent, delete=False, encoding="utf8") as f:
        name = f.name
        json.dump(p, f, allow_nan=False)
    try:
        os.replace(name, path)
    finally:
        Path(name).unlink(missing_ok=True)


@contextmanager
def profile_writer(path):
    # Keep a stable lock inode across atomic JSON replacements.
    with Path(str(path) + ".lock").open("a+b") as lock:
        lock.seek(0, 2)
        if not lock.tell():
            lock.write(b"0")
            lock.flush()
        lock.seek(0)
        if os.name == "nt":
            import msvcrt

            msvcrt.locking(lock.fileno(), msvcrt.LK_LOCK, 1)
            try:
                yield
            finally:
                lock.seek(0)
                msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
        else:
            import fcntl

            fcntl.flock(lock, fcntl.LOCK_EX)
            try:
                yield
            finally:
                fcntl.flock(lock, fcntl.LOCK_UN)


def pcm(path):
    with sf.SoundFile(path) as f:
        if f.samplerate != RATE or f.channels != 1:
            raise ValueError("Expected 16 kHz mono PCM")
        return f.read(dtype="float32")


def example(net, x, sample=None):
    if not len(x) or np.max(np.abs(x)) < 1e-5:
        raise ValueError("A Teach or feedback clip must contain audible samples")
    if sample is not None:
        if not WINDOW <= sample <= len(x):
            raise ValueError("Event window outside clip")
        w = x[sample - WINDOW : sample]
    else:
        # Find the strongest 50 ms cell, then center a window on its midpoint.
        energy = np.add.reduceat(x * x, np.arange(0, len(x), 800))
        mid = int(energy.argmax()) * 800 + 400
        start = np.clip(mid - WINDOW // 2, 0, max(0, len(x) - WINDOW))
        w = np.pad(x[start : start + WINDOW], (0, max(0, WINDOW - len(x))))
    return unit(net.run(w)[1])


def update(p, label, action, z, feedback_id=None):
    if feedback_id and feedback_id in p["feedback_ids"]:
        return
    z = unit(z)
    state = p["labels"][label]
    if action == "teach":
        state["teach"] = (state["teach"] + [z.tolist()])[-3:]
    elif action == "no":
        state["wrong"] = (state["wrong"] + [z.tolist()])[-5:]
        state["offset"] = min(4, state["offset"] + 1)
    elif action in {"yes", "missed"}:
        old = state["yes"]
        state["yes"] = (z if old is None else unit(0.8 * np.asarray(old) + 0.2 * z)).tolist()
        if action == "missed":
            state["offset"] = max(-4, state["offset"] - 1)
        elif state["offset"] > 0:
            state["offset"] -= 1
    else:
        raise ValueError("Unknown feedback")
    if feedback_id:
        p["feedback_ids"] = (p["feedback_ids"] + [feedback_id])[-64:]


def decision_values(generic, emb, state, cut, personal_cut):
    delta = 0.01 * state["offset"]
    values = np.asarray(generic, dtype=np.float64) / max(1e-6, cut + delta)
    anchors = state["teach"] + ([state["yes"]] if state["yes"] is not None else [])
    if not anchors:
        return values
    proto = unit(np.sum(anchors, axis=0))
    sim = emb @ proto
    if state["wrong"]:
        nearest = (emb @ np.asarray(state["wrong"], dtype=np.float32).T).max(axis=-1)
        sim = sim - np.maximum(0, nearest - 0.80)
    # Anchor 0.76 maps to zero evidence, enabling the shared quiet rearm.
    personal = np.maximum(0, sim - 0.76) / max(1e-6, personal_cut + delta - 0.76)
    return np.maximum(values, personal)


def detect(path, sensitivity="Balanced", profile=None):
    cfg = json.loads((ART / "settings-v3.json").read_text())
    p = load_profile(profile)
    net, alerts, history = Network(), Alerts(), []
    with sf.SoundFile(path) as f:
        if f.samplerate != RATE or f.channels != 1:
            raise ValueError("Expected 16 kHz mono PCM")
        x = f.read(WINDOW, dtype="float32")
        end = WINDOW
        while len(x) == WINDOW:
            raw, z = net.run(x)
            history = (history + [raw])[-13:]
            vals = [
                decision_values(
                    scores(np.asarray(history), cfg["modes"][k], k)[-1],
                    z,
                    p["labels"][label],
                    cfg[sensitivity][k],
                    cfg["personal_cut"],
                )
                for k, label in enumerate(LABELS)
            ]
            yield from alerts.step(end, vals, [1.0, 1.0])
            tail = f.read(HOP, dtype="float32")
            if len(tail) < HOP:
                break
            x = np.concatenate([x[HOP:], tail])
            end += HOP
