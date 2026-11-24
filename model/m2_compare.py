"""Run frozen M1 on the identical M2 held-out waveforms."""

import json
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from threading import local

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
import numpy as np
import soundfile as sf
from m2_evaluate import DATA, MET, csvwrite, rows_for
from reference.stream_detect import (
    RATE,
    WINDOW,
    HOP,
    Scorer,
    Decisions,
    evidence,
    impacts,
    pair_weight,
)

LOCAL = local()
THR = json.loads((ROOT / "artifacts/settings.json").read_text())["Balanced"]


def compare(r):
    if not hasattr(LOCAL, "scorer"):
        LOCAL.scorer = Scorer("B1 event", ROOT / "artifacts/context.tflite")
    net = LOCAL.scorer
    net.history = []
    state = Decisions(THR)
    counts = {"knock": 0, "doorbell": 0}
    hit = None
    x, sr = sf.read(DATA / r["path"], dtype="float32")
    for i in range(0, len(x) - WINDOW + 1, HOP):
        w = x[i : i + WINDOW]
        raw = net.run(w)
        sm = raw if state.previous is None else 0.8 * raw + 0.2 * state.previous
        # Both M1 postmultipliers are bounded by one. Preserve the semantic
        # history on every frame even when neither threshold can be reached.
        gates = evidence(w) if np.any(sm >= THR) else (False, False)
        pair = pair_weight(impacts(w)) if gates[0] and sm[0] >= THR[0] else np.float32(0)
        for e in state.update(raw, gates, i + WINDOW, pair):
            counts[e["label"]] += 1
            if (
                hit is None
                and e["label"] == r["kind"]
                and r["role"] in {"pos", "native"}
                and r["start"] <= e["sample"] <= r["end"] + 0.48 * RATE
            ):
                hit = e["sample"]
    return dict(
        model="M1",
        path=r["path"],
        role=r["role"],
        id=r["id"],
        kind=r["kind"],
        condition=r["condition"],
        snr=r.get("snr", ""),
        attenuation=r.get("attenuation", ""),
        duration=len(x) / RATE,
        hit=int(hit is not None),
        latency="" if hit is None else (hit - r["start"]) / RATE,
        **counts
    )


if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser()
    parser.add_argument("split", nargs="?", default="test", choices=("val", "test"))
    split = parser.parse_args().split
    rows = [r for r in rows_for(split) if not r["condition"].startswith("M1-")]
    with ThreadPoolExecutor(4) as pool:
        results = list(pool.map(compare, rows))
    csvwrite(MET / ("m2-matched-m1.csv" if split == "test" else "m2-val-m1.csv"), results)
