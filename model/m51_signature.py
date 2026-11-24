"""Second iteration: fine resonances, transient envelope and one-to-one burst persistence."""

import sys
from functools import lru_cache

import numpy as np

from m51_grid import enrollment
from m51_traces import run, profiles_for
from m5_scenes import waveform, BY_ID
from reference.v5_1.signature import extract, teach, similarity, paired


@lru_cache(None)
def ref(name, level, kind):
    if name == "generic":
        rows = [r for r in BY_ID.values() if r["split"] == "train" and r["category"] == "knock"]
        ids = np.random.default_rng(511).choice(len(rows), size=24, replace=False)
        banks = [
            teach([waveform(rows[i]["id"]) for i in ids[j : j + 3]], "knock")
            for j in range(0, 24, 3)
        ]
        return np.concatenate(banks)[::3]
    return teach(enrollment(name, level)[0], kind)


def evaluate(m, x):
    ev = extract(x)
    for name, level, kind in profiles_for(m):
        hit = kind != "tonal"
        mask = ev.impact == hit
        h, v = ev.hop[mask], ev.vector[mask]
        bank = ref(name, level, kind)
        s = similarity(v, bank)
        yield name, level, "fingerprint", 512 + h * 160, s
        yield name, level, "paired", 512 + h * 160, paired(h, v, s, hit)


if __name__ == "__main__":
    run(sys.argv[1], "signature", evaluate)
