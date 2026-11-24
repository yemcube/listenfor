"""Original and refitted M5 event heads and their isolated score components."""

import sys

import numpy as np

from m51_grid import enrollment
from m51_traces import run, profiles_for
from reference.v5.detector import generic_scores, Scorer
from reference.v5.frontend import extract
from reference.v5_1.heads import fixed, probability


def evaluate(m, x):
    ev = extract(x)
    g0, g = generic_scores(ev), probability(ev)
    ends = ev.hop * 160 + 512
    for name, level, kind in profiles_for(m):
        p = None if kind == "generic" else enrollment(name, level)[1]
        old, _ = Scorer(p, threshold=2).score(ev, probability=g0)
        yield name, level, "v5", ends, old
        yield name, level, "fixed", ends, fixed(p, ev, g)
        v = ev.vector
        if p:
            keep = ev.impact == (kind == "knock")
            # Chunk dot products on long recordings.
            proto = np.asarray(p["prototypes"])
            shape = np.zeros(len(v))
            if len(proto) and np.any(keep):
                shape[keep] = (v[keep, :16] @ proto[:, :16].T).max(1).clip(0, 1)
            w = np.asarray(p["weights"])
            local = np.where(keep, 1 / (1 + np.exp(-np.clip(v @ w[:-1] + w[-1], -30, 30))), 0)
            yield name, level, "shape", ends, shape
            yield name, level, "local", ends, local
        else:
            yield name, level, "head", ends, g


if __name__ == "__main__":
    run(sys.argv[1], "acoustic", evaluate)
