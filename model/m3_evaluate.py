"""Validation-only selection; replay the frozen flatbuffer on every full-length stream."""

import json
import hashlib
import os
import sys
from concurrent.futures import ProcessPoolExecutor
from functools import partial
from pathlib import Path
from threading import local

import numpy as np
import soundfile as sf
from threadpoolctl import threadpool_limits
from m2_evaluate import rows_for, calibrate, evaluate, csvwrite, NEG, DATA, MET
from m2_scenes import sources
from reference.listener_v3 import Network
from reference.listener_v2 import WINDOW, HOP, ART

LAB = DATA / "m3"
THREAD = local()
MODES = ("physical", "mobile", "semantic temporal", "group", "temporal")


def rows(split):
    return [
        r
        for r in rows_for(split)
        if not r["condition"].startswith("M1-") and r["condition"] != "level"
    ]


def infer(x, net):
    result = [net.run(x[i : i + WINDOW]) for i in range(0, len(x) - WINDOW + 1, HOP)]
    if not result:
        return np.empty((0, 10), np.float32), np.empty((0, 128), np.float32)
    return tuple(map(np.stack, zip(*result)))


def one(job, compact=False):
    r, start, count, output = job
    if output.exists():
        return output
    if not hasattr(THREAD, "net"):
        THREAD.net = Network(LAB / "compact.tflite" if compact else None)
    x, sr = sf.read(
        DATA / r["path"], start=start * HOP, frames=WINDOW + (count - 1) * HOP, dtype="float32"
    )
    assert sr == 16000 and x.ndim == 1
    raw, emb = infer(x, THREAD.net)
    assert len(raw) == count
    tmp = output.with_suffix(".part.npz")
    np.savez(tmp, raw=raw, emb=emb)
    tmp.replace(output)
    return output


def cache_path(split, compact):
    return LAB / (("compact-" if compact else "scores-") + split + ".npz")


def cache(split, compact=False):
    path = LAB / "compact.tflite" if compact else ART / "listener-v3.tflite"
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    folder = LAB / digest / split
    folder.mkdir(parents=True, exist_ok=True)
    jobs, lengths = [], []
    for i, r in enumerate(rows(split)):
        count = max(0, 1 + (r["n"] - WINDOW) // HOP)
        lengths.append(count)
        for start in range(0, count, 384):
            jobs.append((r, start, min(384, count - start), folder / f"{i}-{start}.npz"))
    workers = int(os.environ.get("M3_WORKERS", "3"))
    with ProcessPoolExecutor(workers) as pool:
        for i, _ in enumerate(pool.map(partial(one, compact=compact), jobs)):
            if i % 200 == 0:
                print(split, i, len(jobs), flush=True)
    raw = np.empty((sum(lengths), 10), np.float32)
    emb = np.empty((sum(lengths), 128), np.float32)
    offset = 0
    for _, _, count, out in jobs:
        with np.load(out) as d:
            raw[offset : offset + count] = d["raw"]
            emb[offset : offset + count] = d["emb"]
        offset += count
    np.savez(cache_path(split, compact), raw=raw, emb=emb, lengths=lengths, sha256=digest)


def cached(split, compact=False):
    rs = rows(split)
    with np.load(cache_path(split, compact)) as d:
        boundaries = np.cumsum(d["lengths"])[:-1]
        for r, raw, emb in zip(
            rs, np.split(d["raw"], boundaries), np.split(d["emb"], boundaries), strict=True
        ):
            r.update(raw=raw, emb=emb)
    return rs


def score(split, compact=False):
    rs = cached(split, compact)
    cfg_path = MET / "m3-compact-settings.json" if compact else ART / "settings-v3.json"
    prefix = "m3-compact" if compact else "m3"
    causes = {r["id"]: r["category"] for r in sources()}
    if split == "val":
        cuts = {m: [calibrate(rs, k, m) for k in range(2)] for m in MODES}
        utility = [{}, {}]
        for m in MODES:
            ev, _ = evaluate(rs, [m, m], cuts[m], m, causes)
            for k, kind in enumerate(("knock", "doorbell")):
                utility[k][m] = sum(
                    w
                    * np.mean(
                        [
                            r["hit"]
                            for r in ev
                            if r["kind"] == kind
                            and r["condition"] == c
                            and (s is None or r["snr"] == s)
                        ]
                    )
                    for c, s, w in [("snr", 10, 0.35), ("snr", 5, 0.45), ("original", None, 0.2)]
                )
        modes = [max(u, key=u.get) for u in utility]
        thresholds = [cuts[m][k] for k, m in enumerate(modes)]
        cfg = dict(
            modes=modes,
            Balanced=thresholds,
            Low=[t + 0.4 * max(0, 1 - t) for t in thresholds],
            High=[0.94 * t for t in thresholds],
            personal_cut=0.95,
            ablation=cuts,
            validation_utility=utility,
        )
        cfg_path.write_text(json.dumps(cfg, indent=2) + "\n")
    cfg = json.loads(cfg_path.read_text())
    ledger = []
    for name, modes, cut in [(m, [m, m], cfg["ablation"][m]) for m in MODES] + [
        ("Balanced", cfg["modes"], cfg["Balanced"])
    ]:
        events, fa = evaluate(rs, modes, cut, name, causes)
        ledger.extend(events)
        if name == "Balanced":
            csvwrite(
                MET / f"{prefix}-{split}-alerts.csv",
                fa,
                ["model", "path", "sample", "alert", "cause", "id", "crosses_join", "score"],
            )
    csvwrite(MET / f"{prefix}-{split}.csv", ledger)


def ablations():
    validation, test = cached("val"), cached("test")
    ledger = []
    for mode in ("temporal without physical", "temporal without group"):
        cut = [calibrate(validation,k,mode) for k in range(2)]
        events,_ = evaluate(test,[mode,mode],cut,mode,{})
        for r in events:
            r.update(knock_cut=cut[0],bell_cut=cut[1])
        ledger.extend(events)
    csvwrite(MET/"m3-ablations.csv",ledger)


if __name__ == "__main__":
    with threadpool_limits(limits=1):
        split = sys.argv[1]
        if split == "ablations":
            ablations()
            sys.exit(0)
        compact = "--compact" in sys.argv
        if "--cached" not in sys.argv:
            cache(split, compact)
        if "--cache-only" not in sys.argv:
            score(split, compact)
