"""Prepare supervised onsets/windows and fit the short-impact and tonal classifiers."""

import json
import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
os.environ.setdefault("KERAS_HOME", str(ROOT / "data/keras"))
os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "2")
import numpy as np
import soundfile as sf
from threadpoolctl import threadpool_limits
from reference.listener_v2 import LAB
from reference.listener_v2 import ART, CELL, WINDOW, describe, group_features

DATA = ROOT / "data"


def prepare():
    weights = np.load(DATA / "m2-panns.npz")
    bank = weights["logmel_extractor.melW"][:257].copy()
    np.save(LAB / "v2-mel.npy", bank)
    rng = np.random.default_rng(3127)
    windows, tonal, groups, labels, patches, targets = [], [], [], [], [], []
    rows = json.loads((DATA / "m2/train.json").read_text())
    for r in rows:
        x, sr = sf.read(DATA / r["path"], dtype="float32")
        if len(x) < WINDOW:
            continue
        p, patch, starts, mobile, tone, _ = describe(x, bank)
        group = group_features(p, patch, starts, mobile, tone)
        pt = p * CELL + 256
        end = starts * CELL + WINDOW
        k = {"knock": 0, "wood_impact": 0, "doorbell": 1}.get(r["kind"], 2)
        role = r["role"]
        y = np.full(len(starts), 2)
        if role == "native":
            # Source tags are weak. Restrict supervision to windows covering the loudest passage.
            crest = np.argmax(np.abs(x))
            y[(end > crest) & (end - WINDOW <= crest)] = k
        elif role == "pos":
            marks = np.array(r["marks"])
            if k == 0:
                count = ((end[:, None] - WINDOW <= marks) & (end[:, None] > marks + 480)).sum(
                    axis=1
                )
                y[count >= 1] = 0
            else:
                overlap = np.minimum(end, r["end"]) - np.maximum(end - WINDOW, r["start"])
                y[overlap >= min(2400, (r["end"] - r["start"]) * 0.65)] = 1
        for label in np.unique(y):
            if role == "native" and label == 2:
                continue
            indices = np.flatnonzero(y == label)
            cap = 6 if role == "neg" or label != 2 else 1
            ix = rng.choice(indices, size=min(cap, len(indices)), replace=False)
            windows.append(mobile[ix].astype("float16"))
            tonal.append(tone[ix])
            groups.append(group[ix])
            labels.extend(y[ix])
        if role == "native":
            continue
        correct = np.zeros(len(p), bool)
        if role == "pos" and k == 0:
            delta = pt[:, None] - np.array(r["marks"])
            correct = ((delta >= -320) & (delta <= 960)).any(axis=1)
        for v in (False, True):
            ix = np.flatnonzero(correct == v)
            ix = rng.choice(ix, min(len(ix), 12), replace=False)
            if len(ix):
                patches.append(patch[ix])
                targets.extend([int(v)] * len(ix))
    np.save(DATA / "m2/window-train.npy", np.concatenate(windows))
    np.savez(
        DATA / "m2/train-features.npz",
        patch=np.concatenate(patches),
        hit=targets,
        tonal=np.concatenate(tonal),
        group=np.concatenate(groups),
        label=labels,
    )
    print("training labels", np.bincount(labels), "onsets", np.bincount(targets), flush=True)


def fit():
    from sklearn.neural_network import MLPClassifier
    import tensorflow as tf

    d = np.load(DATA / "m2/train-features.npz")
    for name, x, y in [("impact", d["patch"], d["hit"]), ("tonal", d["tonal"], d["label"] == 1)]:
        rng = np.random.default_rng(719)
        pos = np.flatnonzero(y)
        neg = np.flatnonzero(y == 0)
        ix = np.r_[rng.choice(pos, max(len(pos), len(neg) // 2), replace=True), neg]
        net = MLPClassifier(
            hidden_layer_sizes=(64, 24),
            max_iter=60,
            early_stopping=True,
            n_iter_no_change=6,
            alpha=0.4,
            batch_size=192,
            random_state=309,
        )
        net.fit(x[ix], y[ix])
        np.savez(
            DATA / f"m2/{name}-weights.npz",
            **{f"w{i}": w for i, w in enumerate(net.coefs_)},
            **{f"b{i}": b for i, b in enumerate(net.intercepts_)},
        )

        @tf.function(input_signature=[tf.TensorSpec([1, x.shape[1]], tf.float32)])
        def forward(a):
            for w, b in zip(net.coefs_[:-1], net.intercepts_[:-1]):
                a = tf.nn.relu(tf.matmul(a, w) + b)
            return tf.sigmoid(tf.matmul(a, net.coefs_[-1]) + net.intercepts_[-1])

        conv = tf.lite.TFLiteConverter.from_concrete_functions([forward.get_concrete_function()])
        (LAB / f"v2-{name}.tflite").write_bytes(conv.convert())
        print(name, net.n_iter_, flush=True)
    from sklearn.ensemble import HistGradientBoostingClassifier

    x = d["group"]
    y = d["label"]
    tree = HistGradientBoostingClassifier(
        max_iter=110,
        max_leaf_nodes=15,
        max_depth=4,
        l2_regularization=3,
        min_samples_leaf=38,
        random_state=811,
        early_stopping=False,
    )
    tree.fit(x, y, sample_weight=(np.array([0.3, 0.25, 0.45]) * len(y) / np.bincount(y))[y])
    # Flatten fixed-depth padded trees into one parallel table traversal per window.
    forest = [p.nodes for iteration in tree._predictors for p in iteration]
    width = max(map(len, forest))
    shape = (len(forest), width)
    feature = np.zeros(shape, np.int32)
    cut = np.zeros(shape, np.float32)
    left = np.zeros(shape, np.int32)
    right = left.copy()
    value = np.zeros(shape, np.float32)
    for i, nodes in enumerate(forest):
        ix = np.arange(len(nodes))
        feature[i, ix] = nodes["feature_idx"]
        cut[i, ix] = nodes["num_threshold"]
        left[i, ix] = i * width + np.where(nodes["is_leaf"], ix, nodes["left"])
        right[i, ix] = i * width + np.where(nodes["is_leaf"], ix, nodes["right"])
        value[i, ix] = nodes["value"]
    np.savez(
        DATA / "m2/group-weights.npz",
        feature=feature,
        cut=cut,
        left=left,
        right=right,
        value=value,
        bias=tree._baseline_prediction.astype("float32"),
    )

    @tf.function(input_signature=[tf.TensorSpec([1, x.shape[1]], tf.float32)])
    def group_head(a):
        ix = tf.constant(np.arange(len(forest), dtype=np.int32) * width)
        for _ in range(4):
            observed = tf.gather(a[0], tf.gather(feature.ravel(), ix))
            ix = tf.where(
                observed <= tf.gather(cut.ravel(), ix),
                tf.gather(left.ravel(), ix),
                tf.gather(right.ravel(), ix),
            )
        leaves = tf.reshape(tf.gather(value.ravel(), ix), (-1, 3))
        return tf.nn.softmax(
            tf.reduce_sum(leaves, axis=0, keepdims=True)
            + tree._baseline_prediction.astype("float32")
        )

    conv = tf.lite.TFLiteConverter.from_concrete_functions([group_head.get_concrete_function()])
    path = LAB / "v2-group.tflite"
    path.write_bytes(conv.convert())
    from reference.listener_v2 import lite

    test = x[::57]
    if np.max(np.abs(lite(path)(test) - tree.predict_proba(test))) > 0.001:
        raise ValueError("group verifier export")


if __name__ == "__main__":
    with threadpool_limits(limits=1):
        if sys.argv[-1] == "prepare":
            prepare()
        else:
            fit()
