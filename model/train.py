"""Fit only the three-class head. Leave all validation and test data untouched."""

import json
from pathlib import Path
import sys
import numpy as np
from sklearn.linear_model import LogisticRegression
from threadpoolctl import threadpool_limits

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from features import DATA, dequantize
from reference.stream_detect import LABELS


def main():
    data = np.load(DATA / "features-train.npz")
    rows = [r for r in json.loads((DATA / "scenes.json").read_text()) if r["split"] == "train"]
    y = np.repeat(
        [LABELS.index(r["kind"]) if r["role"] == "pos" else 2 for r in rows], data["lengths"]
    )
    x = dequantize(data["emb"])
    model = LogisticRegression(C=0.35, max_iter=500, random_state=74)
    # Approximate balanced exposure with extra negative weight for always-on use.
    weight = np.array([0.21, 0.14, 0.65]) * len(y) / np.bincount(y)
    with threadpool_limits(limits=2):
        model.fit(x, y, sample_weight=weight[y])
    np.savez(
        DATA / "head.npz",
        coef=model.coef_.astype("float32"),
        bias=model.intercept_.astype("float32"),
    )
    print("training windows", np.bincount(y), "iterations", model.n_iter_)


if __name__ == "__main__":
    main()
