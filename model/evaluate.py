"""Calibrate on validation, freeze operating points, and score held-out events."""

import argparse
import csv
import json
from pathlib import Path
import sys
from collections import defaultdict

import numpy as np
from scipy.special import softmax
from threadpoolctl import threadpool_limits

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from features import DATA, dequantize
from reference.stream_detect import RATE, WINDOW, COOLDOWN, LABELS, fuse, pair_weight

MODELS = ("B0 raw", "B0 matched", "B1", "B2", "B1 context", "B1 event")
SENS = ("Low", "Balanced", "High")


def load(split):
    x = np.load(DATA / f"features-{split}.npz")
    rows = [r for r in json.loads((DATA / "scenes.json").read_text()) if r["split"] == split]
    pairs = np.load(DATA / f"impacts-{split}.npy")
    n = 0
    head = np.load(DATA / "head.npz")
    with threadpool_limits(limits=2):
        fitted = softmax(dequantize(x["emb"]) @ head["coef"].T + head["bias"], axis=1)
    compact = np.load(DATA / f"compact-{split}.npy")
    deployed = np.load(DATA / f"deployed-{split}.npy")
    if np.max(np.abs(fitted - deployed[:, 0])) > 0.001:
        raise ValueError("B1 export parity")
    fitted, ctx = deployed[:, 0], deployed[:, 1]
    assert len(compact) == len(fitted) == len(ctx)
    base = x["base"]
    gate, starts = x["gate"], x["starts"]
    for i, (r, count) in enumerate(zip(rows, x["lengths"], strict=True)):
        sl = slice(n, n + count)
        r["gate"] = gate[sl]
        r["times"] = starts[sl] + WINDOW

        def upstream(idx, related):
            v = base[sl, idx]
            knock = v[:, 0]
            bell = v[:, 1:3].max(axis=1)
            if related:
                knock = np.maximum(knock, 0.35 * v[:, 3:5].max(axis=1))
                bell = np.maximum(bell, 0.35 * v[:, 5])
            return np.column_stack([knock, bell])

        scores = [
            upstream(0, False),
            upstream(1, True),
            fitted[sl, :2],
            compact[sl, :2],
            ctx[sl, :2],
            fuse(ctx[sl], fitted[sl]),
        ]
        r["scores"] = {}
        for name, v in zip(MODELS, scores):
            v = v.copy()
            v[1:] = 0.8 * v[1:] + 0.2 * v[:-1]
            r["scores"][name] = v
        v = r["scores"]["B1 event"][:, 0]
        prior = np.pad(v, (5, 0), mode="edge")
        r["paired"] = (
            v * (1 - np.minimum(prior[: len(v)], prior[2 : len(v) + 2])) * pair_weight(pairs[sl])
        )
        n += count
    return rows


def eligible(r, model, k, gated):
    score = r["scores"][model][:, k]
    if model == "B1 event" and gated and k == 0:
        score = r["paired"]
    return np.where(r["gate"][:, k], score, -1.0) if gated else score


def events(times, scores, threshold):
    indexes = np.flatnonzero(scores.astype(np.float64) >= threshold)
    last = -COOLDOWN
    for i in indexes:
        t = int(times[i])
        if t - last >= COOLDOWN:
            yield t
            last = t


def calibrate(rows, model, gated, k, budget):
    negatives = [(r["times"], eligible(r, model, k, gated)) for r in rows if r["role"] == "reel"]
    # Binary-search exact empirical score boundaries under per-label cooldown.
    candidates = np.unique(np.concatenate([s[s >= 0.0] for _, s in negatives]))
    thresholds = np.r_[np.float32(0.001), np.nextafter(candidates, np.float32(np.inf))]
    thresholds = np.unique(thresholds[thresholds >= 0.001])
    left, right = 0, len(thresholds) - 1
    while left < right:
        mid = (left + right) // 2
        count = sum(sum(1 for _ in events(t, s, thresholds[mid])) for t, s in negatives)
        if count <= budget:
            right = mid
        else:
            left = mid + 1
    return float(thresholds[left])


def freeze():
    val = load("val")
    settings = {}
    for model in MODELS:
        settings[model] = {}
        for gated in (False, True):
            label = "gated" if gated else "scores"
            # Balanced permits zero false alerts per label in one hour of validation.
            # High permits two per label. Low adds a fixed margin in remaining odds.
            balanced = [calibrate(val, model, gated, k, 0) for k in range(2)]
            low = [float(t + (1 - t) * 0.50) if t < 1 else t for t in balanced]
            high = [calibrate(val, model, gated, k, 2) for k in range(2)]
            settings[model][label] = dict(zip(SENS, [low, balanced, high]))
    (ROOT / "artifacts/calibration.json").write_text(json.dumps(settings, indent=2) + "\n")

    return settings


def score(rows, model, stage, threshold, sensitivity):
    gated = stage == "gated"
    records = []
    for r in rows:
        accumulated = [
            list(events(r["times"], eligible(r, model, k, gated), threshold[k])) for k in range(2)
        ]
        hit = None
        kind = r["kind"]
        if r["role"] in ("native", "pos"):
            hit = next(
                (
                    t
                    for t in accumulated[LABELS.index(kind)]
                    if r["start"] <= t <= r["end"] + 0.48 * RATE
                ),
                None,
            )
        records.append(
            dict(
                model=model,
                stage=stage,
                sensitivity=sensitivity,
                path=r["path"],
                role=r["role"],
                source=r["id"],
                kind=kind,
                bin=r["bin"],
                duration=r["n"] / RATE,
                hit=int(hit is not None),
                latency="" if hit is None else (hit - r["start"]) / RATE,
                knock_events=len(accumulated[0]),
                bell_events=len(accumulated[1]),
            )
        )
    return records


def evaluate(split, settings):
    rows = load(split)
    records = []
    for model in MODELS:
        for stage, config in [("scores", "scores"), ("gated", "gated"), ("gate bypassed", "gated")]:
            for sensitivity in (
                SENS
                if model in {"B1", "B2", "B1 context", "B1 event"} and stage == "gated"
                else ["Balanced"]
            ):
                records += score(
                    rows, model, stage, settings[model][config][sensitivity], sensitivity
                )
    folder = ROOT / "metrics"
    folder.mkdir(exist_ok=True)
    with (folder / f"{split}-events.csv").open("w", newline="") as f:
        w = csv.DictWriter(f, fieldnames=records[0].keys())
        w.writeheader()
        w.writerows(records)
    for model in MODELS:
        pick = [
            r
            for r in records
            if r["model"] == model and r["stage"] == "gated" and r["sensitivity"] == "Balanced"
        ]
        pos = [
            r
            for r in pick
            if r["role"] == "pos" and r["kind"] == "knock" and r["bin"] in {"far", "very_far"}
        ]
        neg = [r for r in pick if r["role"] in {"reel", "field"}]
        print(
            split,
            model,
            "far+very far knock",
            sum(r["hit"] for r in pos),
            len(pos),
            "FA/h",
            sum(r["knock_events"] + r["bell_events"] for r in neg)
            / (sum(r["duration"] for r in neg) / 3600),
            flush=True,
        )


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("split", choices=["val", "test"])
    split = parser.parse_args().split
    settings = (
        freeze()
        if split == "val"
        else json.loads((ROOT / "artifacts/calibration.json").read_text())
    )
    evaluate(split, settings)
