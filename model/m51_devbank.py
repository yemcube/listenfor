"""Build enrollment reference events from the licensed operating-point recordings."""

import gzip
import struct
import sys
from functools import lru_cache

import numpy as np
import soundfile as sf

from m51_grid import DATA, BY_ID, negatives, enrollment
from m51_traces import run, profiles_for
from reference.v5.frontend import extract
from reference.v5_1.heads import fixed, probability
from reference.v5_1.background import BANK_DIR, RECORD, bank_peak, centered


def build():
    parts = {"knock": [], "tonal": []}
    offset = 0
    sources = set()
    for r in negatives("dev"):
        assert r["role"] in ("extra", "reel", "read-speech")
        if r["role"] != "read-speech":
            sources.update(k for _, k, _ in r["segments"])
        x, _ = sf.read(DATA / r["path"])
        e = extract(x)
        for name in parts:
            k = e.impact == (name == "knock")
            a = np.empty(int(k.sum()), dtype=RECORD)
            a["hop"] = e.hop[k] + offset
            a["vector"] = e.vector[k]
            a["peaks"] = e.peaks[k]
            parts[name].append(a)
        offset += len(x) // 160 + 200
    for name, v in parts.items():
        a = np.concatenate(v).astype(RECORD, copy=False)
        blob = b"LFB1" + struct.pack(">I", len(a)) + a.tobytes()
        (BANK_DIR / f"v5_1-dev-{name}.gz").write_bytes(gzip.compress(blob, compresslevel=9, mtime=0))
        print(name, len(a), len(blob))
    from m5_evaluate import write

    write(
        "m51-devbank-credits.csv",
        [
            {k: BY_ID[s][k] for k in ("id", "title", "uploader", "license", "source")}
            for s in sorted(sources)
        ],
    )


@lru_cache(None)
def peak(name, l):
    return bank_peak(enrollment(name, l)[1])


def evaluate(m, x):
    e = extract(x)
    g = probability(e)
    for name, l, kind in profiles_for(m):
        if kind == "generic":
            continue
        s = fixed(enrollment(name, l)[1], e, g)
        yield name, l, "bank-centered", 512 + 160 * e.hop, centered(s, peak(name, l))


if __name__ == "__main__":
    if sys.argv[1] == "build":
        build()
    else:
        run(sys.argv[1], "devbank", evaluate)
