"""Compute the optional paired-attack features on the same streaming windows."""

import json
from pathlib import Path
import sys
import numpy as np
import soundfile as sf

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from reference.impacts import impacts
from features import DATA, frames, WINDOW


def compute(split):
    rows = [r for r in json.loads((DATA / "scenes.json").read_text()) if r["split"] == split]
    vals = []
    for r in rows:
        x, _ = sf.read(DATA / "scenes" / r["path"], dtype="float32")
        for t in frames(r):
            vals.append(impacts(x[t : t + WINDOW]))
    np.save(DATA / f"impacts-{split}.npy", np.stack(vals))
    print(split, len(vals), flush=True)


if __name__ == "__main__":
    compute(sys.argv[1])
