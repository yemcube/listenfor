"""Fourth iteration: classify the pair rather than averaging two isolated attack probabilities."""

import sys
import numpy as np
from m51_grid import enrollment
from m51_traces import run, profiles_for
from m51_signature import ref
from reference.v5_1.signature import extract, similarity
from reference.v5_1.burst import describe, predict, ensemble


def evaluate(m, x):
    if not m["negative"] and m["kind"] == "tonal":
        return
    ev = extract(x)
    h, f, ij = describe(ev)
    logits = predict(f, *ensemble())
    v = ev.vector[ev.impact]
    for name, level, kind in profiles_for(m):
        if kind == "tonal":
            continue
        prob = logits
        if kind == "knock":
            s = similarity(v, ref(name, level, kind))
            prob = logits * (0.3 + 0.7 * np.minimum(s[ij[:, 0]], s[ij[:, 1]]))
        out = np.zeros(len(h))
        np.maximum.at(out, ij[:, 0], prob)
        yield name, level, "burst-tree", 512 + h * 160, out


if __name__ == "__main__":
    run(sys.argv[1], "burst", evaluate)
