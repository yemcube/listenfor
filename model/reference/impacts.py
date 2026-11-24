"""Describe repeated attacks using their onset strength, decay, spectrum and spacing."""

import numpy as np

HANN = np.hanning(256)
BANDS = np.array([1, 3, 5, 8, 12, 18, 27, 40, 61, 90, 129])
FLOOR = 1e-12


def impacts(x):
    frames = np.lib.stride_tricks.sliding_window_view(x, 256)[::80]
    spec = np.abs(np.fft.rfft(frames * HANN)) ** 2
    bands = np.add.reduceat(spec, BANDS[:-1], axis=1)
    # 62.5--1687.5 Hz emphasizes the modes excited by a hand on a panel.
    envelope = np.sqrt(bands[:, :6].sum(axis=1) + FLOOR)
    pad = np.pad(envelope, (12, 14), mode="edge")
    neigh = np.lib.stride_tricks.sliding_window_view(pad, 27)
    peaks = np.flatnonzero(
        (envelope >= np.max(neigh[:, 9:16], axis=1))
        & (envelope > 2 * np.median(neigh[:, :8], axis=1))
        & (envelope > 0.065 * envelope.max())
    )
    peaks = peaks[(peaks >= 12) & (peaks < len(envelope) - 10)]
    if len(peaks) < 2:
        return np.zeros(9, np.float32)
    # Collapse onset shoulders within 70 ms to the strongest local peak.
    ordered = sorted(peaks, key=lambda i: -envelope[i])
    kept = []
    for p in ordered:
        if all(abs(p - q) >= 14 for q in kept):
            kept.append(p)
        if len(kept) == 10:
            break
    kept.sort()
    best = None
    best_quality = -1.0
    for i, j in zip(kept, kept[1:]):
        if not 20 <= j - i <= 140 or j < 76:
            continue

        def shape(p):
            prior = bands[p - 12 : p - 5].mean(axis=0)
            power = np.maximum(bands[p - 1 : p + 4].mean(axis=0) - prior, 0)
            distribution = np.sqrt(power / (power.sum() + FLOOR))
            low = power[:5].sum() / (power.sum() + FLOOR)
            att = envelope[p] / (np.median(envelope[p - 12 : p - 4]) + 1e-6)
            decay = envelope[p] / (np.mean(envelope[p + 5 : p + 10]) + 1e-6)
            return distribution, low, att, decay

        u, lo1, a1, d1 = shape(i)
        v, lo2, a2, d2 = shape(j)
        sim = np.clip(u @ v, 0.0, 1.0)
        balance = min(envelope[i], envelope[j]) / max(envelope[i], envelope[j])
        low = min(lo1, lo2)
        attack = np.clip(np.log2(max(min(a1, a2), 1.0)) / 5, 0, 1)
        decay = np.clip(np.log2(max(min(d1, d2), 1.0)) / 4, 0, 1)
        count = sum(20 <= q - p <= 140 for p, q in zip(kept, kept[1:]))
        spacing = min((j - i) / 100, 1.0)

        # A 40-ms normalized waveform match measures shared resonances of a surface.
        # Align attacks within +/-10 ms. Downsample after a 5-sample box average.
        def pulse(p):
            z = x[80 * p - 32 : 80 * p + 608].reshape(128, 5).mean(axis=1)
            return z - z.mean()

        u1, v1 = pulse(i), pulse(j)
        energy = np.linalg.norm(u1) * np.linalg.norm(v1)
        corr = float(np.max(np.abs(np.correlate(u1, v1, "full")[95:160])) / (energy + 1e-12))
        f = [
            sim,
            low,
            attack,
            decay,
            balance,
            min(count / 4, 1),
            spacing,
            min(envelope[i], envelope[j]) / envelope.max(),
            min(1.0, corr),
        ]
        quality = (0.1 + corr) * (sim**4) * np.sqrt(low * balance) * (0.1 + attack) * (0.2 + decay)
        if quality > best_quality:
            best_quality, best = quality, f
    return np.zeros(9, np.float32) if best is None else np.asarray(best, np.float32)


def structural_score(semantic, f, powers):
    base, match, bass, edge, tail, cor = powers
    return (
        semantic**base
        * f[..., 0] ** match
        * f[..., 1] ** bass
        * (0.15 + 0.85 * f[..., 2]) ** edge
        * (0.25 + 0.75 * f[..., 3]) ** tail
        * f[..., 8] ** cor
    )
