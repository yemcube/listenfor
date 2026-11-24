"""Fit balanced attack logits and stop on source-disjoint validation log loss."""

import copy
import json
from pathlib import Path

import numpy as np
import soundfile as sf
from sklearn.metrics import log_loss
from sklearn.neural_network import MLPClassifier

from m5_scenes import DATA, ROOT, BY_ID, knock_source, mix
from reference.v5.frontend import extract, FFT, HOP

CACHE = DATA / "m51"
CACHE.mkdir(exist_ok=True)


def collect(split):
    cache = CACHE / (split + ("-independent" if split == "val" else "") + "-head.npz")
    if cache.exists():
        with np.load(cache) as f:
            return f["x"], f["y"]
    rows = json.loads((DATA / f"m2/{split}.json").read_text())
    xs, ys = [], []

    def add(x, marks):
        ev = extract(x)
        v = ev.vector[ev.impact]
        if not len(v):
            return
        times = (FFT + ev.hop[ev.impact] * HOP)[:, None]
        delta = times - np.asarray(marks, dtype=int)
        match = ((delta >= 640) & (delta <= 2240)).any(1)
        xs.append(v)
        ys.append(match)

    for r in rows:
        if (
            split == "val"
            and r["role"] == "pos"
            and any(
                BY_ID[k]["uploader"] in ("Adam_N", "Ligidium")
                for k in [r["id"], *(d[0] for d in r.get("donors", []))]
                if k in BY_ID
            )
        ):
            continue
        if r["role"] in ("neg", "extra") or (r["kind"] == "knock" and r["role"] == "pos"):
            x, _ = sf.read(DATA / r["path"])
            add(x, r.get("marks", []) if r["role"] == "pos" else [])
    # Independent artificial fan and per-take RIR/gain/force variants add quiet far impacts.
    rng = np.random.default_rng(5151)
    for key, r in BY_ID.items():
        if split == "val" and r["uploader"] in ("Adam_N", "Ligidium"):
            continue
        if r["split"] != split or r["category"] != "knock":
            continue
        for j in range(30 if split == "train" else 4):
            stim = knock_source(key, 2 + j % 5, "irregular", rng)
            x = mix(
                stim,
                "knock",
                (0, 18, 35)[j % 3],
                (0, 3, 6, 12, 18)[j % 5],
                "teach-fan",
                int(rng.integers(2**31)),
                164887,
            )
            add(x, stim[1])
    x, y = np.vstack(xs), np.concatenate(ys)
    np.savez(cache, x=x, y=y)
    return x, y


def main():
    x, y = collect("train")
    v, t = collect("val")
    rng = np.random.default_rng(5179)
    mean, std = x.mean(0), x.std(0).clip(0.035)
    x, v = (x - mean) / std, (v - mean) / std
    pos, neg = (np.flatnonzero(y == k) for k in (True, False))
    weights = np.where(t, 0.5 / t.mean(), 0.5 / (1 - t.mean()))
    head = MLPClassifier(hidden_layer_sizes=(32,), random_state=5179, batch_size=256)
    curve, best, best_epoch = [], np.inf, 0
    while len(curve) - best_epoch < 24:
        ix = rng.permutation(np.r_[rng.choice(pos, len(neg)), neg])
        head.partial_fit(x[ix], y[ix], classes=[False, True])
        loss = log_loss(t, head.predict_proba(v), sample_weight=weights)
        curve.append(float(loss))
        if loss < best - 0.0001:
            best, best_epoch, saved = loss, len(curve), copy.deepcopy(head)
    kernel = saved.coefs_[0] / std[:, None]
    out = dict(
        kernel=kernel.tolist(),
        bias=(saved.intercepts_[0] - mean @ kernel).tolist(),
        out=np.r_[saved.coefs_[1].ravel(), saved.intercepts_[1]].tolist(),
    )
    (ROOT / "artifacts/v5_1-head.json").write_text(json.dumps(out, separators=(",", ":")) + "\n")
    info = dict(
        training=[int(y.sum()), int((~y).sum())],
        validation=[int(t.sum()), int((~t).sum())],
        best_epoch=best_epoch,
        loss=curve,
    )
    (ROOT / "metrics/m51-fit.json").write_text(json.dumps(info, indent=2) + "\n")
    print(info["training"], info["validation"], best_epoch, best, len(curve))


if __name__ == "__main__":
    main()
