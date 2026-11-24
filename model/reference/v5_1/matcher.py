"""Event-gated signed waveform matching and trained transient classifier."""

import json
from functools import lru_cache
from pathlib import Path

import numpy as np
from scipy.signal import lfilter
from reference.v5_1.signature import extract, similarity, paired

ART = Path(__file__).resolve().parents[2] / "artifacts"


@lru_cache(None)
def weights():
    d = json.loads((ART / "v5_1-signature-head.json").read_text())
    return [(np.array(k), np.array(b)) for k, b in zip(d["kernels"], d["bias"])]


def semantic(v):
    h = v
    for k, b in weights()[:-1]:
        h = np.maximum(0, h @ k + b)
    k, b = weights()[-1]
    return 1 / (1 + np.exp(-np.clip((h @ k + b).ravel(), -30, 30)))


def baseband(x):
    a = x[: len(x) // 4 * 4].reshape(-1, 4) @ np.array([0.125, 0.375, 0.375, 0.125])
    return np.diff(a, prepend=0) + 0.12 * a


def atoms(audio, hops, knock):
    # Every row is available at the frame end. At capture start, missing samples are zero.
    a = np.pad(audio, (600, 0))
    rows = []
    for h in hops:
        if knock:
            center = 600 + (h - 7) * 40
            center += int(np.argmax(abs(a[center : center + 160])))
            start = center - 24
            width = 192
        else:
            width = 384
            start = 600 + h * 40 + 128 - width - 24
        rows.append(a[start : start + width + 24])
    return np.stack(rows) if rows else np.empty((0, 216 if knock else 408))


def normalize(rows):
    zero = rows - rows.mean(axis=-1, keepdims=True)
    return zero / np.maximum(np.linalg.norm(zero, axis=-1, keepdims=True), 1e-12)


def teach_wave(takes, kind):
    refs = []
    shapes = []
    for x in takes[:12]:
        for y in (x, lfilter([0.20], [1, -0.80], x)):
            y = np.pad(y, (3200, 1600))
            ev = extract(y)
            hit = kind == "knock"
            ids = np.flatnonzero(ev.impact == hit)
            if not len(ids):
                continue
            ids = ids[np.argsort(-ev.strength[ids], kind="stable")]
            kept = []
            for j in ids:
                if ev.strength[j] < ev.strength[ids[0]] * 0.03:
                    break
                if all(abs(ev.hop[j] - ev.hop[i]) >= 8 for i in kept):
                    kept.append(j)
                if len(kept) == 6:
                    break
            rows = atoms(baseband(y), ev.hop[kept], hit)
            refs.extend(normalize(rows[:, 12:-12]))
            shapes.extend(ev.vector[kept])
    if not refs:
        raise ValueError("No enrollment events")
    return np.stack(refs), np.stack(shapes)


def wave_score(rows, ref):
    # FFT-free signed correlation, allowing either pressure polarity and +/-3 ms alignment.
    width = ref.shape[1]
    out = np.zeros(len(rows))
    for start in range(0, len(rows), 256):
        block = rows[start : start + 256]
        shifts = np.lib.stride_tricks.sliding_window_view(block, width, axis=1)
        query = normalize(shifts).reshape(-1, width)
        out[start : start + len(block)] = (
            np.abs(query @ ref.T).reshape(len(block), 25, -1).max((1, 2))
        )
    return out.clip(0, 1)


def evidence(v, rows, ref, knock, g):
    w, p = ref
    match = wave_score(rows, w)
    shape = similarity(v, p)
    # Require both waveform coherence and a compatible short-time spectrum.
    personal = match**0.60 * shape**0.40
    fused = personal * (0.50 + 0.50 * g) if knock else personal
    return match, personal, fused
