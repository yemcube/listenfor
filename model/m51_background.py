"""Compact licensed training-negative events for the enrollment-time background reference."""

import json

import numpy as np
import soundfile as sf
from m51_grid import CACHE, DATA
from reference.v5.frontend import extract, Events
from m5_scenes import BY_ID

PATH = CACHE / "v5_1-background.npz"


def build():
    rows = [r for r in json.loads((DATA / "m2/train.json").read_text()) if r["role"] == "neg"]
    # One unmodified scene per source. Sample across categories, independently of evaluation profiles.
    selected = {}
    for r in rows:
        selected.setdefault(r["id"], r)
    rng = np.random.default_rng(5103)
    rows = list(selected.values())
    rng.shuffle(rows)
    out = []
    offset = 0
    credits = []
    for r in rows[:720]:
        src = BY_ID[r["id"]]
        x, _ = sf.read(DATA / r["path"])
        e = extract(x)
        out.append((e.hop + offset, e.impact, e.vector, e.peaks))
        offset += len(x) // 160 + 200
        credits.append({k: src[k] for k in ("id", "title", "uploader", "license", "source")})
    h, k, v, p = (np.concatenate(parts) for parts in zip(*out))
    np.savez_compressed(
        PATH,
        hop=h.astype(np.int32),
        impact=k,
        vector=v.astype(np.float32),
        peaks=p.astype(np.float32),
    )
    from m5_evaluate import write

    write("m51-bank-credits.csv", credits)
    print(len(rows[:720]), len(h), PATH.stat().st_size)


def events():
    with np.load(PATH) as a:
        return Events(
            a["hop"].astype(np.int64),
            a["impact"],
            a["vector"].astype(float),
            a["peaks"].astype(float),
            np.zeros(len(a["hop"])),
        )


if __name__ == "__main__":
    build()
