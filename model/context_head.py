"""Train the causal embedding head on foreground changes across adjacent windows."""

import argparse
import csv
import json
from pathlib import Path
import sys
import os
import concurrent.futures
import threading
import numpy as np
import soundfile as sf

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from dataset import clip, normalized, fragment, room, phone, filter_at
from features import DATA, dequantize
from reference.stream_detect import Network, gain, WINDOW, HOP, RATE, LABELS
from threadpoolctl import threadpool_limits

LOCAL = threading.local()


def history(v):
    """Average the three most recent windows ending 0.72--1.20 seconds earlier."""
    pad = np.pad(v, ((5, 0), (0, 0)), mode="edge")
    return (pad[: len(v)] + pad[1 : 1 + len(v)] + pad[2 : 2 + len(v)]) / 3


def train_scene(job):
    row, index, noise, ir = job
    rng = np.random.default_rng(42022 + index)
    y = -1
    if isinstance(row, str):
        # Continuous rehearsal tracks of independent negative recordings.
        parts = []
        while sum(map(len, parts)) < 32 * RATE:
            n = noise[rng.integers(len(noise))]
            w = normalized(clip(n["id"])).copy()
            if rng.random() < 0.5:
                w = filter_at(w, rng.uniform(600, 3000), "lowpass")
            f = min(320, len(w) // 2)
            if f:
                w[:f] *= np.linspace(0, 1, f)
                w[-f:] *= np.linspace(1, 0, f)
            parts.append(w * 10 ** rng.uniform(-2.6, -0.22))
        x = np.concatenate(parts)[: 32 * RATE]
    elif "path" in row:
        x, _ = sf.read(DATA / "scenes" / row["path"], dtype="float32")
        y = LABELS.index(row["kind"]) if row["role"] == "pos" else -1
        if y >= 0:
            start, end = row["start"], row["end"]
            marks = row["marks"]
    else:
        # Uninterrupted source excerpt on a continuous, same-fold negative bed.
        y = LABELS.index(row["category"]) if row["category"] in LABELS[:2] else -1
        length = 6 * RATE
        src = clip(row["id"])
        peak = int(np.abs(src).argmax())
        begin = max(0, peak - int(rng.uniform(0.25, 1.2) * RATE))
        seg = normalized(src[begin : begin + 2 * RATE])
        start = int(rng.uniform(0.8, 3.2) * RATE)
        end = start + len(seg)
        w = np.zeros(length)
        w[start:end] = seg
        marks = None
        if rng.random() < 0.8:
            w = room(w, clip(ir[rng.integers(len(ir))]["id"]), rng)
        w = (
            normalized(w)
            * rng.uniform(0.4, 0.9)
            * 10 ** (-rng.choice([0, 15, 25, 30, 35, 40]) / 20)
        )
        bg = fragment(clip(noise[rng.integers(len(noise))]["id"]), length, rng)
        mask = np.abs(w) > np.abs(w).max() * 0.04
        rms = np.sqrt(np.mean(w[mask] ** 2)) if mask.any() else 0
        bg *= rms * 10 ** (-rng.uniform(-5, 25) / 20) / max(np.sqrt(np.mean(bg * bg)), 1e-7)
        x = phone(w + bg, rng)
    if not hasattr(LOCAL, "net"):
        LOCAL.net = Network(DATA / "features.tflite")
    starts = np.arange(0, len(x) - WINDOW + 1, HOP)
    emb = np.stack([LOCAL.net.run(gain(x[t : t + WINDOW]))[1] for t in starts])
    # Preserve the quantized scale in storage, compute history from dequantized values later.
    labels = np.full(len(starts), 2)
    if y >= 0:
        overlap = np.minimum(starts + WINDOW, end) - np.maximum(starts, start)
        positive = overlap >= min(2000, max(1, overlap.max()))
        if marks and y == 0:
            count = ((starts[:, None] <= marks) & (np.array(marks) < starts[:, None] + WINDOW)).sum(
                axis=1
            )
            positive = count >= min(2, int(count.max()))
        labels[(overlap > 0) & ~positive] = -1
        labels[positive] = y
    return emb, labels


def prepare():
    rows = json.loads((DATA / "scenes.json").read_text())
    src = [
        r
        for r in csv.DictReader((ROOT / "sources.csv").open(encoding="utf8"))
        if r["split"] == "train"
    ]
    noise = [r for r in src if r["category"] not in (*LABELS[:2], "rir")]
    ir = [r for r in src if r["category"] == "rir"]
    jobs = [r for r in rows if r["split"] == "train"]
    jobs += list(noise) * 2 + [r for r in src if r["category"] in LABELS[:2]] * 12 + ["reel"] * 120
    with concurrent.futures.ThreadPoolExecutor(8) as pool:
        data = list(pool.map(train_scene, ((r, i, noise, ir) for i, r in enumerate(jobs))))
    np.savez(
        DATA / "context-train.npz",
        emb=np.concatenate([v for v, _ in data]),
        y=np.concatenate([y for _, y in data]),
        lengths=[len(y) for _, y in data],
    )
    print("context windows", sum(len(y) for _, y in data), flush=True)


def train():
    import tensorflow as tf
    from tensorflow.python.framework.convert_to_constants import convert_variables_to_constants_v2

    tf.keras.utils.set_random_seed(756)
    z = np.load(DATA / "context-train.npz")
    # One set of cached vectors. Compute background in each small minibatch.
    q = z["emb"]
    y = z["y"]
    ends = z["lengths"].cumsum()
    first = np.repeat(np.r_[0, ends[:-1]], z["lengths"])

    def vectors(ix):
        cur = deq(q[ix])
        bg = sum(deq(q[np.maximum(ix - lag, first[ix])]) for lag in (3, 4, 5)) / 3
        return [cur, bg]

    zero = dequantize(np.array([0], np.int8))[0]
    scale = dequantize(np.array([1], np.int8))[0] - zero

    def deq(v):
        return v.astype("float32") * scale + zero

    a = tf.keras.Input((1024,), name="current")
    b = tf.keras.Input((1024,), name="background")
    diff = tf.keras.layers.Subtract()([a, b])
    merged = tf.keras.layers.Concatenate()([a, diff])
    h = tf.keras.layers.Dense(
        96, activation="relu", kernel_regularizer=tf.keras.regularizers.l2(0.0001)
    )(merged)
    h = tf.keras.layers.Dropout(0.30)(h)
    logits = tf.keras.layers.Dense(3, activation="softmax")(h)
    model = tf.keras.Model([a, b], logits)
    model.compile(
        optimizer=tf.keras.optimizers.Adam(0.0007), loss="sparse_categorical_crossentropy"
    )
    ids = [np.flatnonzero(y == k) for k in range(3)]
    rng = np.random.default_rng(756)
    for epoch in range(22):
        if epoch in (12, 18):
            model.optimizer.learning_rate.assign(model.optimizer.learning_rate * 0.4)
        for _ in range(85):
            ix = np.concatenate([rng.choice(ids[k], n) for k, n in enumerate([48, 32, 144])])
            model.train_on_batch(vectors(ix), y[ix])
    dense = [l for l in model.layers if isinstance(l, tf.keras.layers.Dense)]
    w, bias = dense[0].get_weights()
    w2, bias2 = dense[1].get_weights()
    np.savez(DATA / "context-weights.npz", w=w, b=bias, w2=w2, b2=bias2)
    print("trained contextual head", flush=True)


def predict(split):
    from scipy.special import softmax

    z = np.load(DATA / f"features-{split}.npz")
    e = dequantize(z["emb"])
    wt = np.load(DATA / "context-weights.npz")
    scores = []
    for v in np.split(e, np.cumsum(z["lengths"])[:-1]):
        a = np.concatenate([v, v - history(v)], axis=1)
        h = np.maximum(0, a @ wt["w"] + wt["b"])
        scores.append(softmax(h @ wt["w2"] + wt["b2"], axis=1))
    np.save(DATA / f"context-{split}.npy", np.concatenate(scores))


if __name__ == "__main__":
    step = sys.argv[1]
    with threadpool_limits(limits=2, user_api="blas"):
        if step == "prepare":
            prepare()
        elif step == "train":
            train()
        else:
            predict(step)
