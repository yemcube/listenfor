"""Measure the actual selected streaming path and compare CLI events to scored traces."""

import csv
import hashlib
import json
import subprocess
import sys
import time
from pathlib import Path

import numpy as np
import soundfile as sf
from threadpoolctl import threadpool_limits

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from reference.stream_detect import (
    Network,
    Scorer,
    Decisions,
    WINDOW,
    HOP,
    RATE,
    evidence,
    gain,
    impacts,
    pair_weight,
)
from reference.mel import mel


def summarize(samples):
    return {"median_ms": float(np.median(samples)), "p95_ms": float(np.percentile(samples, 95))}


def main():
    art = ROOT / "artifacts"
    cfg = json.loads((art / "deployment.json").read_text())
    settings = json.loads((art / "settings.json").read_text())
    model, file = cfg["model"], art / cfg["file"]
    net = Network(file)
    sp = Scorer(model, file)
    state = Decisions(settings["Balanced"])
    rows = json.loads((ROOT / "data/scenes.json").read_text())
    pick = next(r for r in rows if r["split"] == "test" and r["role"] == "reel")
    audio, _ = sf.read(ROOT / "data/scenes" / pick["path"], dtype="float32")
    model_ms = []
    end_ms = []
    for i in range(330):
        x = audio[i * HOP : i * HOP + WINDOW]
        w = gain(x)
        args = (mel(w)[None, ..., None],) if model == "B2" else (w,)
        if model in ("B1 context", "B1 event"):
            args = (w, np.zeros((1, 1, 1, 1024), np.float32))
        start = time.perf_counter_ns()
        net.run(*args)
        elapsed = (time.perf_counter_ns() - start) / 1e6
        start = time.perf_counter_ns()
        score = sp.run(x)
        state.update(
            score,
            evidence(x),
            WINDOW + i * HOP,
            pair_weight(impacts(x)) if model == "B1 event" else None,
        )
        total = (time.perf_counter_ns() - start) / 1e6
        if i >= 30:
            model_ms.append(elapsed)
            end_ms.append(total)
    meta = {}
    for which, getter in [
        ("inputs", net.net.get_input_details),
        ("outputs", net.net.get_output_details),
    ]:
        meta[which] = [
            dict(name=t["name"], shape=t["shape"].tolist(), dtype=np.dtype(t["dtype"]).name)
            for t in getter()
        ]
    bench = dict(
        model=model,
        file=file.name,
        size=file.stat().st_size,
        sha256=hashlib.sha256(file.read_bytes()).hexdigest(),
        model_timing=summarize(model_ms),
        hop_timing=summarize(end_ms),
        **meta,
    )
    scored = [
        r
        for r in csv.DictReader((ROOT / "metrics/test-events.csv").open())
        if r["model"] == model and r["stage"] == "gated" and r["sensitivity"] == "Balanced"
    ]
    checked = []
    for pred in [
        next(
            (r for r in scored if r["kind"] == k and int(r["hit"]) == 1),
            next(r for r in scored if r["kind"] == k),
        )
        for k in ["knock", "doorbell"]
    ] + [next(r for r in scored if r["role"] == "field")]:
        path = ROOT / "data/scenes" / pred["path"]
        proc = subprocess.run(
            [sys.executable, "-I", str(ROOT / "reference/stream_detect.py"), str(path)],
            capture_output=True,
            text=True,
            check=True,
        )
        ev = [json.loads(line) for line in proc.stdout.splitlines() if line.strip()]
        for k, col in [("knock", "knock_events"), ("doorbell", "bell_events")]:
            assert sum(e["label"] == k for e in ev) == int(pred[col]), (pred, ev)
        if int(pred["hit"]):
            row = next(r for r in rows if r["path"] == pred["path"])
            when = row["start"] + round(float(pred["latency"]) * RATE)
            assert any(e["label"] == row["kind"] and e["sample"] == when for e in ev)
        checked.append(dict(path=pred["path"], events=ev))
    bench["cli_checks"] = checked
    (ROOT / "metrics/verification.json").write_text(json.dumps(bench, indent=2) + "\n")
    print(json.dumps(bench))


if __name__ == "__main__":
    with threadpool_limits(limits=1, user_api="blas"):
        main()
