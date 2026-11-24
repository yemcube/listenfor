"""In-domain supervised readout of the offline MN40 teacher. Fit without benchmark identities."""

import json
import sys
from functools import lru_cache

import numpy as np
import soundfile as sf
import torch
import torchaudio
from sklearn.decomposition import PCA
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import log_loss

from m51_embeddings import N, DEVICE, nets, windows
from m51_grid import ROOT, DATA, CACHE, BY_ID
from m51_traces import run, profiles_for


@torch.inference_mode()
def encode(w):
    rows = []
    model = nets()
    for j in range(0, len(w), 32):
        x = torch.tensor(w[j : j + 32], device=DEVICE)
        x = torchaudio.functional.resample(x, 16000, 32000)
        _, z = model.net(model.mel(x)[:, None])
        rows.append(z.cpu().numpy())
    return np.concatenate(rows)


def training(split):
    path = CACHE / f"{split}-mn40-fit.npz"
    if path.exists():
        with np.load(path) as f:
            return f["x"], f["y"]
    xs = []
    ys = []
    batch = []
    rng = np.random.default_rng(610)
    for r in json.loads((DATA / f"m2/{split}.json").read_text()):
        if r["role"] not in ("pos", "extra", "neg"):
            continue
        if r.get("synthetic_bell") or r["kind"] == "wood_impact":
            continue
        if split == "val" and any(
            BY_ID[k]["uploader"] in ("Adam_N", "Ligidium")
            for k in [r["id"], *(d[0] for d in r.get("donors", []))]
            if k in BY_ID
        ):
            continue
        x, _ = sf.read(DATA / r["path"], dtype="float32")
        if r["role"] == "pos":
            if r["kind"] not in ("knock", "doorbell"):
                continue
            centers = rng.choice(r["marks"], min(2, len(r["marks"])), replace=False) + rng.integers(
                -2400, 2401
            )
            label = int(r["kind"] == "doorbell")
        else:
            centers = rng.integers(
                N // 2,
                max(N // 2 + 1, len(x) - N // 2),
                size=2 if split == "train" else min(90, len(x) // N),
            )
            label = 2
        padded = np.pad(x, (N, N))
        for center in centers:
            center = int(np.clip(center, 0, len(x)))
            batch.append(padded[N // 2 + center : N // 2 + center + N])
            ys.append(label)
        if len(batch) >= 64:
            xs.append(encode(np.stack(batch)))
            batch = []
    if batch:
        xs.append(encode(np.stack(batch)))
    x, y = np.concatenate(xs), np.asarray(ys)
    np.savez(path, x=x, y=y)
    return x, y


def fit():
    x, y = training("train")
    v, t = training("val")
    pca = PCA(n_components=128, whiten=True, svd_solver="randomized", random_state=610)
    z = pca.fit_transform(x)
    u = pca.transform(v)
    best = 1e9
    curve = {}
    for c in (0.0003, 0.003, 0.03, 0.3, 3):
        model = LogisticRegression(C=c, class_weight="balanced", max_iter=400)
        model.fit(z, y)
        loss = log_loss(t, model.predict_proba(u), sample_weight=1 / np.bincount(t)[t])
        curve[str(c)] = loss
        if loss < best:
            best, sel, readout = loss, c, model
    # Fold centering, projection and readout into a single matrix.
    w = (pca.components_.T / np.sqrt(pca.explained_variance_)) @ readout.coef_.T
    b = readout.intercept_ - pca.mean_ @ w
    np.savez(CACHE / "mn40-readout.npz", w=w, b=b)
    info = dict(
        train=np.bincount(y).tolist(), validation=np.bincount(t).tolist(), selected=sel, loss=curve
    )
    (ROOT / "metrics/m51-teacher-fit.json").write_text(json.dumps(info, indent=2) + "\n")
    print(info)


@lru_cache(None)
def readout():
    with np.load(CACHE / "mn40-readout.npz") as f:
        return f["w"], f["b"]


def evaluate(m, x):
    ends, _, w = windows(x)
    if len(w):
        coef, b = readout()
        logits = encode(w) @ coef + b
        p = np.exp(logits - logits.max(1, keepdims=True))
        p /= p.sum(1, keepdims=True)
    else:
        p = np.zeros((0, 3))
    for n, l, kind in profiles_for(m):
        yield n, l, "adapted-mn40", ends, p[:, int(kind == "tonal")]


if __name__ == "__main__":
    if sys.argv[1] == "fit":
        fit()
    else:
        run(sys.argv[1], "adapted", evaluate)
