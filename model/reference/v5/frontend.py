"""Bounded streaming feature extractor. All times are exclusive sample ends at 16 kHz."""

from dataclasses import dataclass

import numpy as np
from numba import njit
from numpy.lib.stride_tricks import sliding_window_view

RATE, HOP, FFT = 16000, 160, 512
HANN = np.hanning(FFT)
edges = 700 * np.expm1(np.linspace(np.log1p(50 / 700), np.log1p(7600 / 700), 66))
freq = np.fft.rfftfreq(FFT, 1 / RATE)[:, None]
MEL = np.maximum(
    0,
    np.minimum((freq - edges[:-2]) / np.diff(edges)[:-1], (edges[2:] - freq) / np.diff(edges)[1:]),
)


@njit
def adapt(energy, floor, previous, initialized):
    rows = np.empty((len(energy), 83))
    for i, e in enumerate(energy):
        if not initialized and i == 0:
            floor[:] = e
        floor += 0.025 * (e - floor)
        pcen = np.sqrt(2 + e / (1e-9 + floor) ** 0.85) - np.sqrt(2.0)
        rows[i, :64] = pcen
        residual = np.maximum(0.0, e - 0.6 * floor)
        rows[i, 64:80] = residual.reshape((16, 4)).sum(axis=1)
        rows[i, 80] = np.maximum(0.0, pcen - previous).mean()
        rows[i, 81] = np.log(max(1e-14, e.sum()))
        rows[i, 82] = e.sum() / max(1e-14, floor.sum())
        previous[:] = pcen
    return rows


@dataclass
class Events:
    hop: np.ndarray  # zero-based FFT frame available to the caller
    impact: np.ndarray
    vector: np.ndarray  # 16 resonance bands then four transient features
    peaks: np.ndarray  # two fractional FFT bins, strongest first
    strength: np.ndarray  # candidate ranking for enrollment only

    def select(self, mask):
        return Events(*(a[mask] for a in vars(self).values()))


class Frontend:
    def __init__(self):
        self.tail = np.empty(0)
        self.history = np.empty((0, 83))
        self.floor = np.zeros(64)
        self.previous = np.zeros(64)
        self.frames = 0
        self.last_impact = -100

    def push(self, pcm):
        x = np.concatenate((self.tail, np.asarray(pcm, dtype=float)))
        n = max(0, 1 + (len(x) - FFT) // HOP)
        self.tail = x[n * HOP :].copy()
        if not n:
            return empty()
        frames = sliding_window_view(x, FFT)[::HOP]
        power = abs(np.fft.rfft(frames * HANN)) ** 2
        rows = adapt(power @ MEL, self.floor, self.previous, self.frames > 0)
        a = np.concatenate((self.history, rows))
        h = np.arange(self.frames, self.frames + n)
        offset = len(self.history) - self.frames
        valid = h[h >= 10]
        center = valid + offset - 6
        flux = a[:, 80]
        # Confirm a flux maximum using the six following frames for decay.
        mask = (
            (flux[center] > 0.045)
            & (flux[center] > flux[center - 1])
            & (flux[center] >= flux[center + 1])
            & (a[center + 1, 81] - a[center - 3, 81] > 0.45)
        )
        impacts = []
        for k in valid[mask]:
            if k - self.last_impact >= 8:
                impacts.append(k)
                self.last_impact = k
        # Track resolved peaks on a separate clock, even when the attack was missed.
        band = power[:, 4:224]
        share = band.max(axis=1) / np.maximum(1e-14, band.sum(axis=1))
        tones = h[(h >= 10) & (h % 4 == 0) & (share >= 0.12) & (rows[:, 82] > 0.90)]
        times = np.r_[np.array(impacts, dtype=int), tones]
        is_hit = np.arange(len(times)) < len(impacts)
        order = np.argsort(times, kind="stable")
        times, is_hit = times[order], is_hit[order]
        i = times + offset - np.where(is_hit, 6, 2)
        powers = sum(a[i + j, 64:80] for j in (0, 1, 2))
        shape = np.sqrt(powers / np.maximum(1e-14, powers.sum(1, keepdims=True)))
        rise = a[i + 1, 81] - a[i - 3, 81]
        decay = a[i + 1, 81] - a[i + np.where(is_hit, 6, 2), 81]
        local = times - self.frames
        vec = np.c_[
            shape,
            np.clip(rise / 6, -1, 1),
            np.clip(decay / 6, -1, 1),
            share[local],
            np.minimum(1.0, flux[i] * 3),
        ]
        # Landmark interpolation in log power, with the second distinct local maximum.
        p = power[local]
        local_peaks = np.zeros_like(p)
        local_peaks[:, 4:224] = p[:, 4:224] * (
            (p[:, 4:224] > p[:, 3:223]) & (p[:, 4:224] >= p[:, 5:225])
        )
        codes = []
        r = np.arange(len(p))
        for _ in range(2):
            k = np.maximum(1, local_peaks.argmax(1))
            l, m, u = [np.log(np.maximum(1e-24, p[r, k + j])) for j in (-1, 0, 1)]
            delta = np.clip(0.5 * (l - u) / np.minimum(-1e-12, l - 2 * m + u), -0.5, 0.5)
            codes.append(np.where(local_peaks[r, k] > 0.03 * band[local].sum(1), k + delta, 0))
            local_peaks[r, k] = 0
        self.frames += n
        self.history = a[-10:].copy()
        return Events(times, is_hit, vec, np.stack(codes, axis=1), np.exp(a[i + 1, 81]))


def empty():
    return Events(
        np.empty(0, int), np.empty(0, bool), np.empty((0, 20)), np.empty((0, 2)), np.empty(0)
    )


def extract(pcm):
    front = Frontend()
    parts = [front.push(pcm[i : i + 160000]) for i in range(0, len(pcm), 160000)]
    if not parts:
        return empty()
    return Events(*(np.concatenate([getattr(p, k) for p in parts]) for k in vars(parts[0])))
