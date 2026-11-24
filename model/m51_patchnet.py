"""Hard-negative CNN, burst verifier, and taught waveform verification at the same decision time."""

import sys
import numpy as np
from m51_traces import run, profiles_for
from m51_learned import ref
from reference.v5_1.patchnet import patches, predict as cnn
from reference.v5_1.burst import describe, predict, ensemble
from reference.v5_1.signature import extract, paired
from reference.v5_1.matcher import baseband, atoms, evidence


def evaluate(m, x):
    if not m["negative"] and m["kind"] == "tonal":
        return
    h, patch = patches(x)
    ev = extract(x)
    v = ev.vector[ev.impact][np.searchsorted(ev.hop[ev.impact], h)]
    prob = (
        np.concatenate([cnn(a) for a in np.array_split(patch, max(1, (len(patch) + 255) // 256))])
        if len(patch)
        else np.empty(0)
    )
    rows = atoms(baseband(x), h, True)
    full, f, ij = describe(ev)
    tree = predict(f, *ensemble())
    membership = np.zeros(len(full))
    membership[np.searchsorted(full, h)] = prob
    together = tree * np.minimum(membership[ij[:, 0]], membership[ij[:, 1]])
    joint = np.zeros(len(full))
    np.maximum.at(joint, ij[:, 0], np.sqrt(together))
    ends = 512 + (h + 19) * 160
    for name, l, kind in profiles_for(m):
        if kind == "tonal":
            continue
        if kind == "generic":
            yield name, l, "patch-cnn", ends, prob
            yield name, l, "cnn-pair", ends, paired(h, v, prob, True)
            yield name, l, "cnn-tree", ends, joint[np.searchsorted(full, h)]
        else:
            _, personal, _ = evidence(v, rows, ref(name, l, kind), True, prob)
            yield name, l, "cnn-taught", ends, paired(h, v, personal * (0.3 + 0.7 * prob), True)


if __name__ == "__main__":
    run(sys.argv[1], "patchnet", evaluate)
