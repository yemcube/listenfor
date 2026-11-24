"""Bounded burst classification on pairs of distinct gain-relative transient candidates."""

import json
from functools import lru_cache
from pathlib import Path

import numpy as np
from numba import njit
from reference.v5_1.signature import BINS
from reference.v5_1.matcher import semantic


@njit(cache=True)
def pairs(h, v, p, energy):
    # At most nineteen preceding candidates under the 80 ms refractory.
    data = np.zeros((len(h) * 20, 36))
    indices = np.empty((len(data), 2), np.int64)
    n = 0
    for i in range(len(h)):
        j = i - 1
        while j >= 0 and h[i] - h[j] <= 150:
            f = data[n]
            f[0] = p[i]
            f[1] = p[j]
            f[2] = min(p[i], p[j])
            f[3] = h[i] - h[j]
            f[4] = np.log((energy[i] + 1e-14) / (energy[j] + 1e-14))
            f[5] = np.dot(v[i, :BINS], v[j, :BINS])
            f[6] = np.dot(v[i, BINS : 2 * BINS], v[j, BINS : 2 * BINS])
            f[7] = i - j
            f[8] = min(201, h[j] - h[j - 1]) if j else 201
            for k in range(6):
                f[9 + k] = v[i, 2 * BINS + k]
                f[15 + k] = v[j, 2 * BINS + k]
            for k in range(4):
                a = (0, 8, 24, 64)[k]
                b = (8, 24, 64, 128)[k]
                f[21 + k] = np.dot(v[i, a:b], v[i, a:b])
                f[25 + k] = np.dot(v[j, a:b], v[j, a:b])
            f[29] = v[i, BINS : 2 * BINS].max()
            f[30] = v[j, BINS : 2 * BINS].max()
            f[31] = np.argmax(v[i, BINS : 2 * BINS])
            f[32] = np.argmax(v[j, BINS : 2 * BINS])
            f[33] = np.mean(np.abs(v[i, 2 * BINS :] - v[j, 2 * BINS :]))
            # Count preceding impacts in a fixed 1.5 s horizon, independent of capture age.
            prior = 0
            avg = 0.0
            for l in range(j - 1, -1, -1):
                if h[j] - h[l] > 150:
                    break
                prior += 1
                avg += p[l]
            f[34] = prior
            f[35] = avg / max(1, prior)
            indices[n, 0] = i
            indices[n, 1] = j
            n += 1
            j -= 1
    return data[:n], indices[:n]


def describe(ev):
    mask = ev.impact
    h = ev.hop[mask]
    v = ev.vector[mask]
    f, ij = pairs(h, v, semantic(v), ev.strength[mask])
    return h, f, ij


@lru_cache(None)
def ensemble():
    p = Path(__file__).resolve().parents[2] / "artifacts/v5_1-burst.json"
    obj = json.loads(p.read_text())
    return float(obj["bias"]), np.asarray(obj["trees"], float)


@njit(cache=True)
def predict(features, bias, trees):
    out = np.zeros(len(features))
    for i, row in enumerate(features):
        logit = bias
        for tree in trees:
            j = 0
            while tree[j, 1] >= 0:
                feat = int(tree[j, 1])
                j = int(tree[j, 3] if row[feat] <= tree[j, 2] else tree[j, 4])
            logit += tree[j, 0]
        out[i] = 1 / (1 + np.exp(-max(-30.0, min(30.0, logit))))
    return out
