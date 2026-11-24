"""Freeze Balanced on validation, then audit deployed TFLite event scores on test."""

import argparse
import csv
import json
import os
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from threading import local

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
os.environ.setdefault("KERAS_HOME", str(ROOT / "data/keras"))
os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "2")
import numpy as np
import soundfile as sf
from threadpoolctl import threadpool_limits
from reference.listener_v2 import ART, HOP, WINDOW, RATE, lite, scores
from m2_scenes import sources

DATA = ROOT / "data"
MET = ROOT / "metrics"
NEG = {"reel", "field", "extra", "tv"}
MODES = ("frame", "physical", "mobile", "combined", "group", "temporal")
THREAD = local()


def rows_for(split):
    rows = json.loads((DATA / f"m2/{split}.json").read_text())
    if split == "test":
        rows += json.loads((DATA / "m2/tv.json").read_text())
        for r in json.loads((DATA / "scenes.json").read_text()):
            if r["split"] == "test" and r["role"] == "pos":
                rows.append(
                    dict(r, path=str(Path("scenes") / r["path"]), condition="M1-" + r["bin"])
                )
    return rows


def inference(r):
    if not hasattr(THREAD, "net"):
        THREAD.net = lite(ART / "listener-v2.tflite", waveform=True)
    blocks = []
    with sf.SoundFile(DATA / r["path"]) as f:
        assert f.samplerate == RATE and f.channels == 1
        for start in range(0, len(f) - WINDOW + 1, HOP * 128):
            f.seek(start)
            x = f.read(WINDOW + HOP * 127, dtype="float32")
            windows = np.lib.stride_tricks.sliding_window_view(x, WINDOW)[::HOP]
            blocks.append(THREAD.net(windows))
    return np.concatenate(blocks) if blocks else np.empty((0, 10), np.float32)


def cache(split):
    rows = rows_for(split)
    with ThreadPoolExecutor(4) as pool:
        outputs = []
        for i, a in enumerate(pool.map(inference, rows)):
            outputs.append(a)
            if (i + 1) % 500 == 0:
                print(split, i + 1, "/", len(rows), flush=True)
    np.savez(
        DATA / f"m2/cache-{split}.npz",
        raw=np.concatenate(outputs),
        lengths=[len(a) for a in outputs],
    )


def cached(split):
    rows = rows_for(split)
    d = np.load(DATA / f"m2/cache-{split}.npz")
    pieces = np.split(d["raw"], np.cumsum(d["lengths"])[:-1])
    for r, raw in zip(rows, pieces, strict=True):
        r["raw"] = raw
    return rows


def event_indices(values, threshold, rearm):
    # Equivalent to Alerts.step for one label. Search only high-score times.
    last = -32000
    earliest = 0
    # Alerts.step converts the model score to a Python float before both comparisons.
    values = values.astype("float64", copy=False)
    low = np.flatnonzero(values < 0.4 * threshold)
    quiet = low[2:][(np.diff(low)[1:] == 1) & (np.diff(low)[:-1] == 1)]
    for i in np.flatnonzero(values >= threshold):
        end = WINDOW + i * HOP
        if end - last >= 32000 and i >= earliest:
            yield i
            last = end
            if rearm:
                q = np.searchsorted(quiet, i + 3)
                earliest = quiet[q] + 1 if q < len(quiet) else len(values)


def calibrate(rows, k, mode):
    negative = [scores(r["raw"], mode, k) for r in rows if r["role"] in NEG]
    hours = sum(r["n"] for r in rows if r["role"] in NEG) / RATE / 3600
    budget = int(0.25 * hours)
    values = np.unique(np.concatenate(negative))
    levels = np.unique(np.r_[np.float32(0.0001), np.nextafter(values, np.float32(np.inf))])
    if budget == 0:
        return float(levels[-1])
    # Count monotonically at zero budget. For other budgets sweep downward
    # from the tail; a higher threshold can delay a rearm.
    for t in levels[::-1]:
        if sum(sum(1 for _ in event_indices(v, t, True)) for v in negative) > budget:
            return float(levels[min(len(levels) - 1, np.searchsorted(levels, t) + 1)])
    return float(levels[0])


def evaluate(rows, modes, thresholds, name, source_info, rearm=True):
    records = []
    false = []
    for r in rows:
        found = []
        for k in range(2):
            values = scores(r["raw"], modes[k], k)
            found.append(
                [
                    (int(WINDOW + HOP * i), float(values[i]))
                    for i in event_indices(values, thresholds[k], rearm)
                ]
            )
        hit = None
        if r["role"] in {"pos", "native"}:
            k = ("knock", "doorbell").index(r["kind"])
            hit = next((t for t, s in found[k] if r["start"] <= t <= r["end"] + 0.48 * RATE), None)
        elif r["role"] in NEG:
            segments = r.get("segments", [])
            offsets = [v[0] for v in segments]
            for k in range(2):
                for t, s in found[k]:
                    key = r["id"]
                    cross = False
                    if segments:
                        seg = max(0, np.searchsorted(offsets, t - 1, side="right") - 1)
                        key = segments[seg][1]
                        cross = seg > 0 and segments[seg][0] > t - WINDOW
                    cause = source_info.get(key, r["kind"] if r["role"] != "field" else r["id"])
                    false.append(
                        dict(
                            model=name,
                            path=r["path"],
                            sample=t,
                            alert=("knock", "doorbell")[k],
                            cause=cause,
                            id=key,
                            crosses_join=int(cross),
                            score=s,
                        )
                    )
        records.append(
            dict(
                model=name,
                path=r["path"],
                role=r["role"],
                id=r["id"],
                kind=r["kind"],
                condition=r["condition"],
                snr=r.get("snr", ""),
                attenuation=r.get("attenuation", ""),
                duration=r["n"] / RATE,
                hit=int(hit is not None),
                latency="" if hit is None else (hit - r["start"]) / RATE,
                knock=len(found[0]),
                doorbell=len(found[1]),
            )
        )
    return records, false


def csvwrite(path, rows, fields=None):
    with path.open("w", newline="", encoding="utf8") as f:
        w = csv.DictWriter(f, fields or rows[0])
        w.writeheader()
        w.writerows(rows)


def score(split):
    rows = cached(split)
    causes = {r["id"]: r["category"] for r in sources()}
    path = ART / "settings-v2.json"
    if split == "val":
        cuts = {mode: [calibrate(rows, k, mode) for k in range(2)] for mode in MODES}
        utility = [{}, {}]
        for mode in MODES:
            records, _ = evaluate(rows, [mode] * 2, cuts[mode], mode, causes)
            for k, kind in enumerate(("knock", "doorbell")):
                # Equal source weighting per SNR bin, with a secondary original-timing control.
                vals = []
                for cond, s, weight in [
                    ("snr", 10, 0.35),
                    ("snr", 5, 0.45),
                    ("original", None, 0.20),
                ]:
                    group = [
                        r["hit"]
                        for r in records
                        if r["kind"] == kind
                        and r["condition"] == cond
                        and (s is None or r["snr"] == s)
                    ]
                    vals.append(weight * np.mean(group))
                utility[k][mode] = float(sum(vals))
        # The single-impact/tonal "frame" setting is an ablation, ineligible for event deployment.
        modes = [max(MODES[1:], key=lambda m: u[m]) for u in utility]
        balanced = [cuts[m][k] for k, m in enumerate(modes)]
        cfg = dict(
            modes=modes,
            Balanced=balanced,
            Low=[t + 0.4 * max(0, 1 - t) for t in balanced],
            High=[0.94 * t for t in balanced],
            ablation=cuts,
            validation_utility=utility,
        )
        path.write_text(json.dumps(cfg, indent=2) + "\n")
    else:
        cfg = json.loads(path.read_text())
    records = []
    alerts = []
    for mode in MODES:
        r, _ = evaluate(rows, [mode] * 2, cfg["ablation"][mode], mode, causes)
        records.extend(r)
    for mode in ("frame", "mobile", "group"):
        r, _ = evaluate(rows, [mode] * 2, [0.5, 0.5], mode + " at 0.5", causes)
        records.extend(r)
    chosen = cfg["modes"]
    for name, modes, thresholds, rearm in [
        ("Balanced", chosen, cfg["Balanced"], True),
        ("no rearm", chosen, cfg["Balanced"], False),
        (
            "gate bypass",
            ["frame" if v == "physical" else "mobile" for v in chosen],
            cfg["Balanced"],
            True,
        ),
    ]:
        r, a = evaluate(rows, modes, thresholds, name, causes, rearm)
        records.extend(r)
        if name == "Balanced":
            alerts = a
    csvwrite(MET / f"m2-{split}.csv", records)
    csvwrite(
        MET / f"m2-{split}-alerts.csv",
        alerts,
        ["model", "path", "sample", "alert", "cause", "id", "crosses_join", "score"],
    )
    print(split, cfg["modes"], cfg["Balanced"], len(alerts), "false alerts", flush=True)


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("split", choices=["val", "test"])
    p.add_argument("--cached", action="store_true")
    args = p.parse_args()
    with threadpool_limits(limits=1):
        if not args.cached:
            cache(args.split)
        score(args.split)
