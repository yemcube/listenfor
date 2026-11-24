"""Paired M1 sweeps with production thresholds on validation only."""

import csv
import json
import os
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from threading import local

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
os.environ.setdefault("MPLCONFIGDIR", str(ROOT / "data/matplotlib"))
import numpy as np
import matplotlib.pyplot as plt
from dataset import scene, POS, RATE
from reference.stream_detect import Scorer, Decisions, evidence, impacts, pair_weight, WINDOW, HOP

worker = local()
thresholds = json.loads((ROOT / "artifacts/settings.json").read_text())["Balanced"]
conditions = (
    [("snr", 20, s) for s in (20, 15, 10, 5, 0, -5)]
    + [("level", a, 10) for a in (0, 10, 20, 28, 40)]
    + [("close", 0, 30)]
)


def run(job):
    row, noise, ir, (axis, a, s) = job
    if not hasattr(worker, "scorer"):
        worker.scorer = Scorer("B1 event", ROOT / "artifacts/context.tflite")
    scorer = worker.scorer
    scorer.history = []
    x, meta = scene(row, noise, ir, int(row["id"]) * 877, a, s)
    x = (np.floor(x * 32768) / 32768).astype("float32")
    states = [Decisions(thresholds) for _ in range(3)]
    hits = [False] * 3
    for i in range(0, len(x) - WINDOW + 1, HOP):
        w = x[i : i + WINDOW]
        scores = scorer.run(w)
        g = evidence(w)
        for j, (gates, pair) in enumerate(
            [([True, True], None), (g, None), (g, pair_weight(impacts(w)))]
        ):
            events = states[j].update(scores, gates, i + WINDOW, pair)
            hits[j] |= any(
                e["label"] == row["category"]
                and meta["start"] <= e["sample"] <= meta["end"] + 0.48 * RATE
                for e in events
            )
    return dict(
        id=row["id"],
        kind=row["category"],
        axis=axis,
        attenuation=a,
        snr=s,
        frame=int(hits[0]),
        gate=int(hits[1]),
        verifier=int(hits[2]),
    )


if __name__ == "__main__":
    rows = [
        r
        for r in csv.DictReader((ROOT / "sources.csv").open(encoding="utf8"))
        if r["split"] == "val"
    ]
    noise = [r for r in rows if r["category"] not in (*POS, "rir")]
    ir = [r for r in rows if r["category"] == "rir"]
    rng = np.random.default_rng(608)
    chosen = []
    for k in POS:
        group = [r for r in rows if r["category"] == k]
        chosen.extend(rng.permutation(group)[:24])
    with ThreadPoolExecutor(4) as pool:
        results = list(pool.map(run, [(r, noise, ir, c) for r in chosen for c in conditions]))
    with (ROOT / "metrics/m2-diagnosis.csv").open("w", newline="") as f:
        writer = csv.DictWriter(f, results[0])
        writer.writeheader()
        writer.writerows(results)
    fig, axes = plt.subplots(2, 2, figsize=(9, 6), sharey=True)
    for i, k in enumerate(POS):
        for j, (axis, field) in enumerate([("snr", "snr"), ("level", "attenuation")]):
            sub = [r for r in results if r["kind"] == k and r["axis"] == axis]
            v = sorted({r[field] for r in sub})
            for stage in ("frame", "gate", "verifier"):
                axes[i, j].plot(
                    v,
                    [100 * np.mean([r[stage] for r in sub if r[field] == t]) for t in v],
                    "o-",
                    label=stage,
                )
            axes[i, j].set(xlabel=field + " (dB)", ylabel=k + " recall (%)", ylim=(-3, 103))
    axes[0, 0].legend()
    fig.tight_layout()
    fig.savefig(ROOT / "plots/m2-m1-diagnosis.png", dpi=155)
