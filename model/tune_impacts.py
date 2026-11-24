"""Select a structural score on validation. Its inputs never include absolute amplitude."""

import json
import itertools
from pathlib import Path
import sys
import numpy as np

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from evaluate import load, DATA
from reference.impacts import structural_score


def fit():
    rows = load("val")
    source = np.load(DATA / "impacts-val.npy")
    base = np.concatenate([r["scores"]["B1"][:, 0] for r in rows])
    gate = np.concatenate([r["gate"][:, 0] for r in rows])
    neg = np.concatenate([np.full(len(r["times"]), r["role"] == "reel") for r in rows])
    groups = {name: [] for name in ("clean", "far", "very_far", "native")}
    offset = 0
    for r in rows:
        if r["kind"] == "knock" and r["bin"] in groups:
            t = r["times"]
            ix = np.flatnonzero((t >= r["start"]) & (t <= r["end"] + 0.48 * 16000))
            groups[r["bin"]].append(offset + ix)
        offset += len(r["times"])
    results = []
    # Small prespecified grid, including timbre-only, impact-envelope and joint rules.
    for powers in itertools.product([0.5, 1.0], [2, 16], [0.5, 2], [0, 1], [0, 1], [0, 1, 3]):
        scores = structural_score(base, source, powers)
        scores = np.where(gate, scores, 0)
        threshold = scores[neg].max()
        hit = {
            k: float(np.mean([np.max(scores[ix], initial=0) > threshold for ix in g]))
            for k, g in groups.items()
        }
        merit = (
            0.25 * hit["native"] + 0.15 * hit["clean"] + 0.35 * hit["far"] + 0.25 * hit["very_far"]
        )
        results.append((merit, powers, hit))
    results.sort(key=lambda v: v[0], reverse=True)
    print(results[:3])
    (ROOT / "metrics/exploratory-pair.json").write_text(
        json.dumps(dict(powers=results[0][1], validation=results[0][2]), indent=2) + "\n"
    )


if __name__ == "__main__":
    fit()
