"""Learn pair-level knock evidence, with held-out uploader loss for early stopping."""

import json

import numpy as np
import soundfile as sf
from sklearn.ensemble import HistGradientBoostingClassifier
from sklearn.metrics import log_loss

from m51_grid import CACHE, DATA, ROOT
from m5_scenes import BY_ID, knock_source, mix
from reference.v5_1.signature import extract
from reference.v5_1.burst import describe, predict


def dataset(split):
    path = CACHE / f"{split}-pairs.npz"
    if path.exists():
        with np.load(path) as a:
            return a["x"], a["y"]
    xs = []
    ys = []

    def add(x, marks):
        h, f, ij = describe(extract(x))
        if not len(f):
            return
        if len(marks):
            # Associate each decision with the nearest attack at the expected 90-100 ms delay.
            delta = (h[:, None] * 160 + 512) - np.asarray(marks)
            nearest = abs(delta - 1440).argmin(1)
            eligible = abs(delta[np.arange(len(h)), nearest] - 1440) <= 800
            i, j = ij.T
            y = eligible[i] & eligible[j] & (nearest[i] != nearest[j])
        else:
            y = np.zeros(len(f), bool)
        xs.append(f.astype("float32"))
        ys.append(y)

    for r in json.loads((DATA / f"m2/{split}.json").read_text()):
        if r["role"] not in ("neg", "extra") and not (r["role"] == "pos" and r["kind"] == "knock"):
            continue
        if split == "val" and any(
            BY_ID[k]["uploader"] in ("Adam_N", "Ligidium")
            for k in [r["id"], *(d[0] for d in r.get("donors", []))]
            if k in BY_ID
        ):
            continue
        x, _ = sf.read(DATA / r["path"])
        add(x, r["marks"] if r["role"] == "pos" else [])
    rng = np.random.default_rng(8191)
    for k, r in BY_ID.items():
        if (
            r["split"] != split
            or r["category"] != "knock"
            or r["uploader"] in ("Adam_N", "Ligidium")
        ):
            continue
        for j in range(36 if split == "train" else 6):
            st = knock_source(
                k, 2 + j % 5, "irregular" if j % 2 else str(rng.uniform(0.1, 1.2)), rng
            )
            x = mix(
                st,
                "knock",
                (0, 18, 35)[j % 3],
                (0, 3, 6, 12, 18, 30)[j % 6],
                "teach-fan",
                int(rng.integers(2**31)),
            )
            add(x, st[1])
    x, y = np.concatenate(xs), np.concatenate(ys)
    np.savez(path, x=x, y=y)
    return x, y


def main():
    x, y = dataset("train")
    v, t = dataset("val")
    model = HistGradientBoostingClassifier(
        max_iter=240,
        learning_rate=0.07,
        max_leaf_nodes=23,
        l2_regularization=3,
        min_samples_leaf=32,
        early_stopping=False,
        random_state=511,
    )
    model.fit(x, y, sample_weight=np.where(y, 0.5 / y.mean(), 0.5 / (1 - y.mean())))
    curve = [
        float(log_loss(t, s, sample_weight=np.where(t, 0.5 / t.mean(), 0.5 / (1 - t.mean()))))
        for s in model.staged_predict_proba(v)
    ]
    best = int(np.argmin(curve)) + 1
    trees = []
    for layer in model._predictors[:best]:
        nodes = layer[0].nodes
        tree = np.zeros((45, 5))
        for j, n in enumerate(nodes):
            tree[j] = [
                n["value"],
                -1 if n["is_leaf"] else n["feature_idx"],
                n["num_threshold"],
                n["left"],
                n["right"],
            ]
        trees.append(tree.tolist())
    bias = float(model._baseline_prediction.ravel()[0])
    test = predict(v[:1000].astype(float), bias, np.asarray(trees))
    expected = list(model.staged_predict_proba(v[:1000]))[best - 1][:, 1]
    assert np.max(abs(test - expected)) < 1e-10
    (ROOT / "artifacts/v5_1-burst.json").write_text(
        json.dumps(dict(bias=bias, trees=trees), separators=(",", ":")) + "\n"
    )
    (ROOT / "metrics/m51-burst-fit.json").write_text(
        json.dumps(
            dict(
                train=[int(y.sum()), int((~y).sum())],
                val=[int(t.sum()), int((~t).sum())],
                best=best,
                loss=curve,
            ),
            indent=2,
        )
        + "\n"
    )
    print(len(x), len(v), best, min(curve))


if __name__ == "__main__":
    main()
