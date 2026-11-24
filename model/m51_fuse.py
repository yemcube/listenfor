"""Replay two streams on their actual decision clocks, keeping support for 240 ms."""

import json
import sqlite3
import sys
import zlib

import numpy as np
from numba import njit
from m51_grid import CACHE
from m51_traces import Store

# First member is the row's profile; 'generic:' explicitly requests the shared generic stream.
RECIPES = {
    "generic": [
        ("tree-fixed", "burst", "burst-tree", "acoustic", "fixed"),
        ("tree-teacher", "burst", "burst-tree", "pretrained", "teacher"),
    ],
    "knock": [
        ("tree-wave", "burst", "burst-tree", "matched", "wave-burst"),
        ("fixed-wave", "acoustic", "fixed", "matched", "wave-burst"),
        ("bank-wave", "devbank", "bank-centered", "matched", "wave-burst"),
    ],
    "tonal": [
        ("fixed-wave", "acoustic", "fixed", "matched", "wave-shape"),
        ("bank-wave", "devbank", "bank-centered", "matched", "wave-shape"),
        ("landmark-wave", "v41", "v41", "matched", "wave-shape"),
    ],
}


@njit(cache=True)
def support(ends, values, t):
    out = np.zeros(len(t))
    for i, h in enumerate(t):
        a, b = np.searchsorted(ends, h - 3840), np.searchsorted(ends, h, side="right")
        for j in range(a, b):
            out[i] = max(out[i], values[j])
    return out


def combine(t, s, u, v):
    ends = np.union1d(t, u)
    return ends, np.sqrt(support(t, s, ends) * support(u, v, ends))


def main(split):
    store = Store(split, "fusion")
    names = {f for recipes in RECIPES.values() for _, f, _, _, _ in recipes}
    names.update(f for recipes in RECIPES.values() for _, _, _, f, _ in recipes)
    inputs = {f: sqlite3.connect(CACHE / f"{split}-{f}.db") for f in names}
    done = {r[0] for r in store.db.execute("select id from scene")}
    for idx, m in inputs["acoustic"].execute("select id,meta from scene"):
        meta = json.loads(m)
        if idx in done or (split == "dev" and meta.get("role") == "tv"):
            continue
        cache = {}

        def trace(f, name, l, alg):
            key = (f, name, l, alg)
            if key not in cache:
                row = (
                    inputs[f]
                    .execute(
                        "select data from trace where scene=? and name=? and level=? and model=?",
                        (idx, name, l, alg),
                    )
                    .fetchone()
                )
                if row is None:
                    raise ValueError(f"Missing {split} {idx} {key}")
                a = np.frombuffer(zlib.decompress(row[0]), np.int32).reshape(-1, 2)
                cache[key] = a[:, 0], a[:, 1].view(np.float32)
            return cache[key]

        from m51_traces import profiles_for

        for n, l, kind in profiles_for(meta):
            for out, f, a, g, b in RECIPES[kind]:
                ends, vals = combine(*trace(f, n, l, a), *trace(g, n, l, b))
                store.put(idx, n, l, out, ends, vals)
        store.done(idx, meta)
    print(split, "fusion complete")


if __name__ == "__main__":
    main(sys.argv[1])
