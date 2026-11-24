"""Causal short-time spectral signatures and paired evidence for taught events."""

from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path
import json

import numpy as np
from numba import njit
from scipy.signal import lfilter
from reference.v5.frontend import HANN

# Fine shape keeps door resonances. Local spectral contrast reduces dependence on wall tilt.
BINS = 128
WIDTH = 2 * BINS + 6


@njit(cache=True)
def frame_rows(power, first, floor, ring, energy, rise, last):
    count = len(power)
    hops = np.empty(count * 2, np.int64)
    impact = np.empty(count * 2, np.bool_)
    vectors = np.zeros((count * 2, WIDTH))
    strength = np.zeros(count * 2)
    n = 0
    for offset in range(count):
        h = first + offset
        i = h % 24
        p = power[offset, 2 : 2 + BINS]
        if h == 0:
            floor[:] = p
        floor += 0.025 * (p - floor)
        ring[i] = np.maximum(0.0, p - 0.8 * floor)
        energy[i] = np.log(1e-15 + p.sum())
        # A grouped band can rise even if fan energy dominates the full band.
        r = 0.0
        for a, b in ((0, 8), (8, 24), (24, 64), (64, 128)):
            r = max(r, np.log((1e-13 + p[a:b].sum()) / (1e-13 + floor[a:b].sum())))
        rise[i] = r
        if h < 15:
            continue
        for hit in (True, False):
            c = h - 7 if hit else h - 2
            if hit:
                if (
                    c - last < 8
                    or rise[c % 24] < 0.55
                    or rise[c % 24] < rise[(c - 1) % 24]
                    or rise[c % 24] <= rise[(c + 1) % 24]
                    or energy[c % 24] - min(energy[(c - 3) % 24], energy[(c - 4) % 24]) < 0.32
                ):
                    continue
                last = c
            elif h % 4 or rise[c % 24] < 0.08:
                continue
            q = ring[c % 24] + ring[(c + 1) % 24] + ring[(c + 2) % 24]
            total = q.sum()
            if total <= 1e-15:
                continue
            if not hit and q.max() < 0.08 * total:
                continue
            row = vectors[n]
            # Fourth-root compression retains the harmonics of quiet or filtered recordings.
            for j in range(BINS):
                row[j] = (q[j] / total) ** 0.35
                local = q[max(0, j - 4) : min(BINS, j + 5)].mean()
                row[BINS + j] = (max(0.0, q[j] - 0.72 * local) / total) ** 0.45
            for start in (0, BINS):
                band = row[start : start + BINS]
                band /= max(1e-10, np.sqrt((band * band).sum()))
            for j, d in enumerate((-4, -2, 0, 2, 4, 7)):
                row[2 * BINS + j] = min(
                    1.0,
                    max(
                        -1.0, (energy[(c + d if hit else min(h, c + d)) % 24] - energy[c % 24]) / 6
                    ),
                )
            hops[n] = h
            impact[n] = hit
            strength[n] = total
            n += 1
    return hops[:n], impact[:n], vectors[:n], strength[:n], last


@dataclass
class Candidates:
    hop: np.ndarray
    impact: np.ndarray
    vector: np.ndarray
    strength: np.ndarray


class Front:
    def __init__(self):
        self.tail = np.empty(0)
        self.floor = np.zeros(BINS)
        self.ring = np.zeros((24, BINS))
        self.energy = np.zeros(24)
        self.rise = np.zeros(24)
        self.frames = 0
        self.last = -100

    def push(self, x):
        x = np.r_[self.tail, x]
        n = max(0, 1 + (len(x) - 512) // 160)
        self.tail = x[n * 160 :].copy()
        p = (
            abs(np.fft.rfft(np.lib.stride_tricks.sliding_window_view(x, 512)[::160] * HANN)) ** 2
            if n
            else np.empty((0, 257))
        )
        h, k, v, s, self.last = frame_rows(
            p, self.frames, self.floor, self.ring, self.energy, self.rise, self.last
        )
        self.frames += n
        return Candidates(h, k, v, s)


def extract(x):
    f = Front()
    parts = [f.push(x[i : i + 160000]) for i in range(0, max(1, len(x)), 160000)]
    return Candidates(*(np.concatenate([getattr(p, k) for p in parts]) for k in vars(parts[0])))


def teach(takes, kind):
    if len(takes) < 3:
        raise ValueError("Three enrollment recordings required")
    bank = []
    for x in takes[:12]:
        for audio in (x, lfilter([0.2], [1, -0.8], x)):
            ev = extract(np.pad(audio, (3200, 1600)))
            ids = np.flatnonzero(ev.impact == (kind == "knock"))
            if len(ids):
                ids = ids[np.argsort(-ev.strength[ids], kind="stable")]
                kept = []
                for j in ids:
                    if ev.strength[j] < 0.03 * ev.strength[ids[0]]:
                        break
                    # Retain distinct stages of a press without weighting a long tail repeatedly.
                    if all(abs(ev.hop[i] - ev.hop[j]) >= 8 for i in kept):
                        kept.append(j)
                    if len(kept) == 8:
                        break
                bank.extend(ev.vector[kept])
    if not bank:
        raise ValueError("No enrollment events")
    return np.stack(bank)


def similarity(v, ref):
    if not len(v):
        return np.empty(0)
    broad = v[:, :BINS] @ ref[:, :BINS].T
    narrow = v[:, BINS : 2 * BINS] @ ref[:, BINS : 2 * BINS].T
    shape = 0.32 * broad + 0.68 * narrow
    env = np.zeros_like(shape)
    for j in range(2 * BINS, WIDTH):
        env += abs(v[:, j, None] - ref[None, :, j])
    return (shape * np.exp(-0.38 * env / 6)).max(1).clip(0, 1)


@njit(cache=True)
def paired(h, v, e, knock):
    out = np.zeros(len(h))
    for i in range(len(h)):
        j = i - 1
        while j >= 0 and h[i] - h[j] <= (150 if knock else 16):
            if h[i] - h[j] >= (8 if knock else 4):
                consistent = np.dot(v[i, BINS : 2 * BINS], v[j, BINS : 2 * BINS])
                out[i] = max(out[i], min(e[i], e[j]) * (0.78 + 0.22 * consistent))
            j -= 1
    return out
