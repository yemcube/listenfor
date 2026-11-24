"""Cache frozen int8 embeddings, upstream scores and the causal gates."""

import argparse
import concurrent.futures
import json
from pathlib import Path
import sys
import threading

import numpy as np
import soundfile as sf

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from export import feature_graph
from reference.stream_detect import HOP, WINDOW, Network, evidence, gain
from ai_edge_litert import schema_py_generated as schema

DATA = ROOT / "data"
LOCAL = threading.local()
# Knock, Doorbell/Ding-dong, Tap/Thump, Chime respectively.
RAW_INDICES = [353, 349, 350, 354, 454, 200]


def frames(row):
    offsets = np.arange(0, row["n"] - WINDOW + 1, HOP)
    if row["split"] != "train":
        return offsets
    if row["role"] == "pos":
        marks = np.array(row["marks"])
        if row["kind"] == "knock":
            counts = ((offsets[:, None] <= marks) & (marks < offsets[:, None] + WINDOW)).sum(axis=1)
            valid = offsets[counts >= min(2, counts.max())]
        else:
            overlap = np.minimum(offsets + WINDOW, row["end"]) - np.maximum(offsets, row["start"])
            valid = offsets[overlap >= min(2560, overlap.max())]
    else:
        valid = offsets
    rng = np.random.default_rng(int(row["path"].split(".")[0]) + 3701)
    return np.sort(rng.choice(valid, min(len(valid), 3), replace=False))


def extract(row):
    if not hasattr(LOCAL, "net"):
        LOCAL.net = Network(DATA / "features.tflite")
    path = DATA / "scenes" / row["path"]
    x, sr = sf.read(path, dtype="float32")
    starts = frames(row)
    embs = np.empty((len(starts), 1024), np.int8)
    baseline = np.zeros((len(starts), 2, 6), np.float32)
    gates = np.ones((len(starts), 2), bool)
    for i, start in enumerate(starts):
        w = x[start : start + WINDOW]
        boosted, embs[i] = LOCAL.net.run(gain(w))
        if row["split"] != "train":
            raw, _ = LOCAL.net.run(w)
            baseline[i] = [raw[RAW_INDICES], boosted[RAW_INDICES]]
            gates[i] = evidence(w)
    return starts, embs, baseline, gates


def main():
    feature_graph()
    rows = json.loads((DATA / "scenes.json").read_text())
    for split in ("train", "val", "test"):
        selected = [r for r in rows if r["split"] == split]
        items = []
        with concurrent.futures.ThreadPoolExecutor(8) as pool:
            for item in pool.map(extract, selected):
                items.append(item)
        lengths = np.array([len(i[0]) for i in items])
        starts, emb, base, gate = map(np.concatenate, zip(*items))
        np.savez(
            DATA / f"features-{split}.npz",
            lengths=lengths,
            starts=starts,
            emb=emb,
            base=base,
            gate=gate,
        )
        print(split, len(starts), flush=True)


def dequantize(emb):
    buf = (DATA / "features.tflite").read_bytes()
    q = schema.Model.GetRootAsModel(buf, 0).Subgraphs(0).Tensors(115).Quantization()
    return (emb.astype("float32") - q.ZeroPoint(0)) * q.Scale(0)


if __name__ == "__main__":
    main()
