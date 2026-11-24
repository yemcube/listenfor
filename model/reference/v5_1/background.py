"""Read the portable development-event bank. Each record is a score input, never PCM."""

import gzip
import struct
from functools import lru_cache
from pathlib import Path
import numpy as np
from reference.v5.frontend import Events
from reference.v5_1.heads import probability, fixed

BANK_DIR = Path(__file__).resolve().parents[2] / "data" / "m51"
RECORD = np.dtype([("hop", ">i4"), ("vector", ">f4", (20,)), ("peaks", ">f4", (2,))])


@lru_cache(None)
def load(kind):
    with gzip.open(BANK_DIR / f"v5_1-dev-{kind}.gz", "rb") as f:
        if f.read(4) != b"LFB1":
            raise ValueError("Wrong development bank")
        n = struct.unpack(">I", f.read(4))[0]
        a = np.frombuffer(f.read(), RECORD)
        if len(a) != n:
            raise ValueError("Short development bank")
    impact = np.full(n, kind == "knock")
    ev = Events(
        a["hop"].astype(np.int64),
        impact,
        a["vector"].astype(float),
        a["peaks"].astype(float),
        np.zeros(n),
    )
    return ev, probability(ev)


def bank_peak(profile):
    ev, g = load(profile["kind"])
    return float(fixed(profile, ev, g).max(initial=0))


def centered(s, peak):
    # Keep structural zeros ineligible. The 0.5 decision is the maximum observed bank score.
    return np.where(s > 0, 0.5 + 0.5 * (s - peak), 0.0)
