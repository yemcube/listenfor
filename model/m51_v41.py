"""Greedy-free, one-to-one anchor assignment to distinct rising onsets."""

import sys
from functools import lru_cache

import numpy as np
from numba import njit

from m2_evaluate import cached
from m51_grid import enrollment, RATE, CACHE, negatives
from m51_traces import run, profiles_for
from m5_diagnose import generic_v4
from reference import listener_v4 as v4
from reference.listener_v2 import scores, lite, ART, HOP, WINDOW


@njit(cache=True)
def free(t, f, g):
    sim = np.zeros((len(f), len(t)))
    onsets = []
    for i in range(2, len(f)):
        if f[i, 0] >= 0.00018 and f[i, 0] >= 1.5 * min(f[i - 1, 0], f[i - 2, 0]):
            if len(onsets) == 0 or i - onsets[-1] >= 4:
                onsets.append(i)
                for j, a in enumerate(t):
                    sim[i, j] = min(1.0, max(0.0, (np.dot(a[5:13], f[i, 4:12]) - 0.72) / 0.28))
    out = np.zeros(len(g))
    if len(t) < 2:
        return out
    marks = np.asarray(onsets, dtype=np.int64)
    for h in range(len(g)):
        last = h * 8 + 47
        lo, hi = np.searchsorted(marks, last - 75), np.searchsorted(marks, last + 1)
        if hi - lo < 2:
            continue
        dp = np.full(1 << len(t), -1.0e5)
        dp[0] = 0.0
        for i in marks[lo:hi]:
            for mask in range(len(dp) - 1, 0, -1):
                for j in range(len(t)):
                    if mask & (1 << j):
                        dp[mask] = max(dp[mask], dp[mask ^ (1 << j)] + sim[i, j])
        out[h] = dp.max() / len(t)
    return out


@lru_cache(None)
def oldneg():
    return {
        r["path"]: scores(r["raw"], "temporal", 0)
        for split in ["val", "test"]
        for r in cached(split)
        if r["role"] in ("extra", "reel", "tv", "field")
    }


@lru_cache(None)
def net():
    return lite(ART / "listener-v2.tflite", waveform=True)


def evaluate(m, x):
    n = max(0, 1 + (len(x) - WINDOW) // HOP)
    if m["negative"] and m["source"] in oldneg():
        g = oldneg()[m["source"]]
    elif m.get("role") == "read-speech":
        g = np.load(CACHE / (m["source"].replace("\\", "/").split("/")[-1] + ".v2.npy"))
    elif m.get("kind") == "tonal":
        g = np.zeros(n)
    else:
        g = generic_v4(x, net())
    f = np.concatenate(
        [v4.features(x[i : i + 8192 * 320 + 192]) for i in range(0, len(x), 8192 * 320)]
    )
    ends = WINDOW + np.arange(n) * HOP
    for name, level, kind in profiles_for(m):
        if kind == "generic":
            yield name, level, "v41", ends, g
            continue
        ts = enrollment(name, level)[2]
        if kind == "tonal":
            val = np.maximum.reduce([v4.stream_scores(t, f, g, False) for t in ts])
            yield name, level, "v41", ends, val
        else:
            orig = np.maximum.reduce([v4.stream_scores(t, f, g, True) for t in ts])
            shape = np.maximum.reduce([free(t[0], f, g) for t in ts])
            for k, s in [
                ("v4", orig),
                ("free", shape),
                ("v41", shape * (0.85 + 0.15 * np.minimum(1, g / 0.65))),
            ]:
                yield name, level, k, ends, s


if __name__ == "__main__":
    if sys.argv[1] == "dev-speech":
        from concurrent.futures import ThreadPoolExecutor
        from m2_evaluate import inference
        from pathlib import Path

        def cache_gate(r):
            p = CACHE / (Path(r["path"]).name + ".v2.npy")
            if not p.exists():
                np.save(p, scores(inference(r), "temporal", 0))

        with ThreadPoolExecutor(5) as workers:
            list(
                workers.map(cache_gate, [r for r in negatives("dev") if r["role"] == "read-speech"])
            )
    run(sys.argv[1], "v41", evaluate)
