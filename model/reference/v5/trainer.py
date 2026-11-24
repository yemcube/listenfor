"""Seeded enrollment, compact logistic heads and labelled-window calibration."""

import json
from pathlib import Path
from functools import lru_cache

import numpy as np
from scipy.signal import lfilter

from .frontend import extract, FFT, HOP, RATE

ART = Path(__file__).resolve().parents[2] / "artifacts/v5.json"
CUT = {"knock": 0.84, "tonal": 0.90, "generic": 0.82}


@lru_cache(maxsize=1)
def cuts():
    return json.loads(ART.with_name("v5-cuts.json").read_text())


@lru_cache(maxsize=1)
def assets():
    return json.loads(ART.read_text())


class Random:
    def __init__(self, seed):
        self.state = int(seed) & 0xFFFFFFFF

    def draw(self):
        self.state = (1664525 * self.state + 1013904223) & 0xFFFFFFFF
        return self.state / 4294967296

    def index(self, n):
        return int(self.draw() * n)


def fit(positive, negative, steps=100):
    """Equal weight per class. An intercept is the last coefficient."""
    x = np.vstack((positive, negative))
    x = np.c_[x, np.ones(len(x))]
    y = np.arange(len(x)) < len(positive)
    mass = np.where(y, 0.5 / len(positive), 0.5 / len(negative))
    w = np.zeros(x.shape[1])
    for _ in range(steps):
        p = 1 / (1 + np.exp(-np.clip(x @ w, -30, 30)))
        w += 2 * (x.T @ ((y - p) * mass) - 0.003 * np.r_[w[:-1], 0])
    return w


def candidates(x, kind, limit):
    # Prefix allows a take trimmed to its first striking sample.
    pad = 3200
    ev = extract(np.pad(x, (pad, 1600)))
    ev = ev.select(ev.impact == (kind == "knock"))
    if not len(ev.hop):
        return ev, []
    order = np.argsort(-ev.strength, kind="stable")
    order = order[ev.strength[order] >= 0.025 * ev.strength[order[0]]][:limit]
    ev = ev.select(order)
    width = 1600 if kind == "knock" else 4800
    units = []
    for h in ev.hop:
        start = max(0, int((h - (7 if kind == "knock" else 4)) * HOP) - pad)
        units.append(x[start : start + width])
    return ev, units


def train(takes, kind, backgrounds=(), wrong=(), seed=5, threshold=None, confusers=()):
    if kind not in ("knock", "tonal") or len(takes) < 3:
        raise ValueError("Teach requires three or more takes and a known kind")
    rng = Random(seed)
    vectors, peaks, units = [], [], []
    for take in takes[:12]:
        ev, parts = candidates(np.asarray(take, dtype=float), kind, 8)
        if len(ev.hop):
            vectors.extend(ev.vector)
            peaks.extend(ev.peaks)
            units.extend(parts)
    if not units:
        raise ValueError("No eligible events in taught takes")
    positives = list(vectors)
    # Default room bed is the quietest 100 ms in each take.
    beds = []
    for take in takes[:12]:
        blocks = np.asarray(take[: len(take) // 1600 * 1600]).reshape(-1, 1600)
        if len(blocks):
            beds.append(blocks[np.argmin(np.mean(blocks**2, axis=1))])
    beds = [np.asarray(b) for b in backgrounds if len(b)] or beds or [np.zeros(1600)]
    negatives = list(assets()["negative_bank"])
    for audio in [*beds[:8], *wrong[-5:], *confusers[:8]]:
        ev, _ = candidates(np.asarray(audio)[: RATE * 20], kind, 16)
        negatives.extend(ev.vector)
    for j in range(18):
        count = 1 + (j % 6 if kind == "knock" else j % 2)
        delay = 0.1 + 1.1 * rng.draw()
        spacing = [
            int((delay if j % 2 == 0 else 0.1 + 1.1 * rng.draw()) * RATE) for _ in range(count - 1)
        ]
        starts = np.cumsum([3200, *spacing])
        sig = np.zeros(starts[-1] + 6400)
        gain = 10 ** ((-30 + 36 * rng.draw()) / 20)
        pole = 0.12 + 0.80 * rng.draw()
        echo = 160 + rng.index(640)
        for start in starts:
            unit = units[rng.index(len(units))]
            z = lfilter([1 - pole], [1, -pole], unit) * gain * 10 ** ((-10 + 20 * rng.draw()) / 20)
            sig[start : start + len(z)] += z
            sig[start + echo : start + echo + len(z)] += 0.25 * z
        bed = beds[rng.index(len(beds))]
        pos = rng.index(len(bed))
        sig += np.resize(np.roll(bed, -pos), len(sig))
        ev = extract(np.clip(sig, -1, 1))
        # Only labelled synthetic foreground contributes positive vectors.
        end = FFT + ev.hop * HOP
        near = np.any(
            (end[:, None] >= starts)
            & (end[:, None] <= starts + (2400 if kind == "knock" else 5200)),
            axis=1,
        )
        positives.extend(ev.vector[near & (ev.impact == (kind == "knock"))])
    return dict(
        version=5,
        kind=kind,
        threshold=cuts()[kind] if threshold is None else threshold,
        seed=int(seed),
        weights=fit(positives, negatives).tolist(),
        prototypes=np.asarray(vectors).tolist(),
        landmarks=np.asarray(peaks).tolist(),
    )


def calibrate(positive_max, negative_max, default):
    """Thresholds compare inclusively. Explicitly report infeasible sessions."""
    if not positive_max or not negative_max:
        return dict(threshold=default, status="insufficient")
    lower, upper = max(negative_max), min(positive_max)
    if lower < upper:
        return dict(threshold=(lower + upper) / 2, status="separated")
    return dict(threshold=default, status="overlap")
