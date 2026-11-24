"""B2 training, fp16 export, and deployed-precision evaluation cache."""

import argparse
from pathlib import Path
import json
import sys
import os

ROOT = Path(__file__).resolve().parent
DATA = ROOT / "data"
sys.path.insert(0, str(ROOT))
os.environ.setdefault("KERAS_HOME", str(DATA / "keras"))
os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "2")
os.environ.setdefault("TF_ENABLE_ONEDNN_OPTS", "1")
os.environ.setdefault("TF_NUM_INTEROP_THREADS", "1")
os.environ.setdefault("TF_NUM_INTRAOP_THREADS", "5")
import numpy as np
import soundfile as sf
import tensorflow as tf
from tensorflow.python.framework.convert_to_constants import convert_variables_to_constants_v2
from threadpoolctl import threadpool_limits
from dataset import clip, filter_at, normalized
from features import frames
from reference.stream_detect import RATE, HOP, WINDOW, Network, gain, LABELS
from reference.mel import mel

ART = ROOT / "artifacts"


def training_set(rows):
    import csv

    rng = np.random.default_rng(402)
    batch = []
    labels = []
    with (ROOT / "sources.csv").open(encoding="utf8") as f:
        src = [r for r in csv.DictReader(f) if r["split"] == "train"]
    for r in rows:
        x, _ = sf.read(DATA / "scenes" / r["path"], dtype="float32")
        win = np.stack([gain(x[i : i + WINDOW]) for i in frames(r)])
        batch.append(mel(win))
        labels.extend([LABELS.index(r["kind"]) if r["role"] == "pos" else 2] * len(win))
    # Unaltered timing and attack variation supplement programmed knock strings.
    for r in src:
        if r["category"] not in LABELS[:2]:
            continue
        x = clip(r["id"])
        peak = np.abs(x).argmax()
        x = np.pad(x, (WINDOW, WINDOW))
        for j in range(12):
            start = WINDOW + peak - int(rng.uniform(0.12, 0.85) * RATE)
            w = x[start : start + WINDOW]
            if j % 2:
                w = filter_at(w, rng.uniform(650, 2600), "lowpass")
            batch.append(mel(gain(w.astype("float32")))[None])
            labels.append(LABELS.index(r["category"]))
    # Real joins, recording levels and the model's ordinary sliding alignment.
    neg = [r for r in src if r["category"] not in (*LABELS[:2], "rir")]
    for rep in range(3):
        x = []
        for i in rng.permutation(len(neg)):
            w = normalized(clip(neg[i]["id"])).copy()
            if rng.random() < 0.4:
                w = filter_at(w, rng.uniform(650, 2600), "lowpass")
            fade = min(320, len(w) // 2)
            if fade:
                ramp = np.linspace(0, 1, fade)
                w[:fade] *= ramp
                w[-fade:] *= ramp[::-1]
            x.append((w * 10 ** rng.uniform(-2.6, -0.22)).astype("float32"))
        reel = np.concatenate(x)
        for begin in range(0, len(reel) - WINDOW, 6 * HOP):
            batch.append(mel(gain(reel[begin : begin + WINDOW]))[None])
            labels.append(2)
    return np.concatenate(batch)[..., None], np.array(labels)


def train(rows):
    tf.keras.utils.set_random_seed(402)
    x, y = training_set(rows)
    print("B2 training", x.shape, np.bincount(y), flush=True)
    inp = tf.keras.Input((96, 32, 1))
    z = inp
    for channels in [12, 24, 32]:
        z = tf.keras.layers.Conv2D(channels, 3, padding="same", use_bias=False)(z)
        z = tf.keras.layers.BatchNormalization()(z)
        z = tf.keras.layers.ReLU()(z)
        z = tf.keras.layers.MaxPooling2D(2)(z)
    # Retain coarse frequency and temporal structure of successive attacks.
    z = tf.keras.layers.AveragePooling2D((3, 1))(z)
    z = tf.keras.layers.Flatten()(z)
    z = tf.keras.layers.Dense(48, activation="relu")(z)
    z = tf.keras.layers.Dropout(0.25)(z)
    out = tf.keras.layers.Dense(3, activation="softmax")(z)
    model = tf.keras.Model(inp, out)
    model.compile(optimizer=tf.keras.optimizers.Adam(0.001), loss="sparse_categorical_crossentropy")
    rng = np.random.default_rng(402)
    ids = [np.flatnonzero(y == k) for k in range(3)]
    # Weighted sampling keeps bells in each minibatch.
    for epoch in range(18):
        if epoch in (10, 15):
            model.optimizer.learning_rate.assign(model.optimizer.learning_rate * 0.4)
        for _ in range(100):
            ix = np.concatenate([rng.choice(ids[k], n) for k, n in enumerate([20, 15, 45])])
            a = x[ix].copy()
            # Move crop a few frames, avoid exact dependence on query alignment.
            shift = rng.integers(-5, 6)
            a = np.roll(a, shift, axis=1)
            if shift > 0:
                a[:, :shift] = a[:, shift : shift + 1]
            if shift < 0:
                a[:, shift:] = a[:, shift - 1 : shift]
            model.train_on_batch(a, y[ix])
        print("epoch", epoch + 1, flush=True)
    model.save(DATA / "compact.keras")
    compile_model(model)


def compile_model(model):
    @tf.function(
        input_signature=[tf.TensorSpec((1, 96, 32, 1), tf.float32, name="relative_log_mel")]
    )
    def run(x):
        return model(x, training=False)

    concrete = convert_variables_to_constants_v2(run.get_concrete_function())
    for precision, path in [
        ("fp32", DATA / "compact-fp32.tflite"),
        ("fp16", ART / "compact.tflite"),
    ]:
        converter = tf.lite.TFLiteConverter.from_concrete_functions([concrete])
        if precision == "fp16":
            converter.optimizations = [tf.lite.Optimize.DEFAULT]
            converter.target_spec.supported_types = [tf.float16]
        path.write_bytes(converter.convert())


def cache(rows, split):
    net = Network(ART / "compact.tflite")
    fp32 = Network(DATA / "compact-fp32.tflite") if split == "val" else None
    scores = []
    max_error, arg_changes, n = 0.0, 0, 0
    for row in rows:
        x, _ = sf.read(DATA / "scenes" / row["path"], dtype="float32")
        starts = frames(row)
        for group in range(0, len(starts), 64):
            ix = starts[group : group + 64]
            tensors = mel(np.stack([gain(x[i : i + WINDOW]) for i in ix]))[..., None]
            for w in tensors:
                (output,) = net.run(w[None])
                scores.append(output)
                if fp32:
                    (ref,) = fp32.run(w[None])
                    max_error = max(max_error, float(np.max(np.abs(output - ref))))
                    arg_changes += int(output.argmax() != ref.argmax())
                    n += 1
    np.save(DATA / f"compact-{split}.npy", np.stack(scores))
    if fp32:
        (DATA / "quantization.json").write_text(
            json.dumps(dict(max_abs=max_error, changed=arg_changes, n=n))
        )
    print(split, "B2 windows", len(scores), flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("step", choices=["train", "export", "val", "test"])
    step = parser.parse_args().step
    rows = json.loads((DATA / "scenes.json").read_text())
    with threadpool_limits(limits=1, user_api="blas"):
        if step == "train":
            train([r for r in rows if r["split"] == "train"])
        elif step == "export":
            compile_model(tf.keras.models.load_model(DATA / "compact.keras", compile=False))
        else:
            cache([r for r in rows if r["split"] == step], step)
