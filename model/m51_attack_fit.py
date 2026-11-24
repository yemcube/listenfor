"""Train a portable classifier on gain-relative spectral patches and their time envelope."""

import copy
import json

import numpy as np
import soundfile as sf
from sklearn.neural_network import MLPClassifier
from sklearn.metrics import log_loss

from m51_grid import ROOT, DATA, CACHE
from m5_scenes import BY_ID, knock_source, mix
from reference.v5_1.signature import extract


def dataset(split):
    path = CACHE / (split + "-signature-training.npz")
    if path.exists():
        with np.load(path) as d:
            return d["x"], d["y"]
    rows = json.loads((DATA / f"m2/{split}.json").read_text())
    xs = []
    ys = []

    def append(x, marks):
        e = extract(x)
        d = (512 + 160 * e.hop[e.impact, None]) - np.array(marks)
        y = ((d >= 640) & (d <= 2400)).any(1)
        xs.append(e.vector[e.impact].astype("float32"))
        ys.append(y)

    for r in rows:
        if r["role"] not in ("neg", "extra") and not (r["role"] == "pos" and r["kind"] == "knock"):
            continue
        if split == "val" and any(
            BY_ID[k]["uploader"] in ("Adam_N", "Ligidium")
            for k in [r["id"], *(d[0] for d in r.get("donors", []))]
            if k in BY_ID
        ):
            continue
        x, _ = sf.read(DATA / r["path"])
        append(x, r["marks"] if r["role"] == "pos" else [])
    rng = np.random.default_rng(819)
    for k, r in BY_ID.items():
        if (
            r["split"] != split
            or r["category"] != "knock"
            or r["uploader"] in ("Adam_N", "Ligidium")
        ):
            continue
        for j in range(24 if split == "train" else 6):
            st = knock_source(k, 2 + j % 5, "irregular", rng)
            x = mix(
                st,
                "knock",
                (0, 18, 35)[j % 3],
                (0, 3, 6, 12, 18, 30)[j % 6],
                "teach-fan",
                int(rng.integers(2**31)),
            )
            append(x, st[1])
    x, y = np.concatenate(xs), np.concatenate(ys)
    np.savez(path, x=x, y=y)
    return x, y


def main():
    x, y = dataset("train")
    v, t = dataset("val")
    mean = x.mean(0)
    std = x.std(0).clip(0.024)
    x = (x - mean) / std
    v = (v - mean) / std
    pos, neg = np.flatnonzero(y), np.flatnonzero(~y)
    model = MLPClassifier(hidden_layer_sizes=(48, 16), batch_size=256, random_state=813)
    rng = np.random.default_rng(813)
    best = 1e9
    epoch = 0
    curve = []
    while len(curve) - epoch < 18:
        ix = rng.permutation(np.r_[rng.choice(pos, len(neg)), neg])
        model.partial_fit(x[ix], y[ix], classes=[False, True])
        s = model.predict_proba(v)[:, 1]
        loss = log_loss(t, s, sample_weight=np.where(t, 0.5 / t.mean(), 0.5 / (1 - t.mean())))
        curve.append(float(loss))
        if loss < best - 0.0001:
            best, epoch, saved = loss, len(curve), copy.deepcopy(model)
    kernels, bias = saved.coefs_, saved.intercepts_
    kernels[0] = kernels[0].astype(float) / std[:, None]
    bias[0] = bias[0] - mean @ kernels[0]
    out = dict(kernels=[k.tolist() for k in kernels], bias=[b.tolist() for b in bias])
    (ROOT / "artifacts/v5_1-signature-head.json").write_text(
        json.dumps(out, separators=(",", ":")) + "\n"
    )
    info = dict(
        training=[len(pos), len(neg)],
        validation=[int(t.sum()), int((~t).sum())],
        best_epoch=epoch,
        loss=curve,
    )
    (ROOT / "metrics/m51-signature-fit.json").write_text(json.dumps(info, indent=2) + "\n")
    print(info)


if __name__ == "__main__":
    main()
