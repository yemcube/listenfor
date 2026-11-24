"""Compare waveform export against independent DSP and measure full one-thread CPU cost."""

import csv
import hashlib
import json
import os
import platform
import sys
from pathlib import Path
from time import perf_counter_ns

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "2")
import numpy as np
import soundfile as sf
from threadpoolctl import threadpool_limits
from reference.listener_v2 import LAB
from reference.listener_v2 import (
    ART,
    WINDOW,
    HOP,
    Alerts,
    load_models,
    score_block,
    lite,
    scores,
    detect,
)
from m2_evaluate import event_indices, DATA, MET
from m2_scenes import sources


def positive_fixture(validation):
    """Join two CC0 validation originals on hop boundaries for an Android alert check."""
    source_by_id = {r["id"]: r for r in sources()}
    clips = []
    credits = []
    for key in ("347944", "331569"):
        row = next(r for r in validation if r["id"] == key and r["condition"] == "original")
        source = source_by_id[key]
        assert "publicdomain/zero" in source["license"]
        x, sr = sf.read(DATA / row["path"], dtype="int16")
        assert sr == 16000
        clips.extend([x, np.zeros((-len(x)) % HOP + 16 * HOP, np.int16)])
        credits.append({k: source[k] for k in ("id", "title", "uploader", "license", "source")})
    path = ROOT / "reference/conformance-v2-alerts.wav"
    sf.write(path, np.concatenate(clips), 16000, subtype="PCM_16")
    events = list(detect(path))
    assert {e["label"] for e in events} == {"doorbell", "knock"}
    return dict(
        wav=path.name,
        sha256=hashlib.sha256(path.read_bytes()).hexdigest(),
        credits=credits,
        events=events,
    )


def main():
    cfg = json.loads((ART / "settings-v2.json").read_text())
    graph = ART / "listener-v2.tflite"
    net = lite(graph, waveform=True)
    nets = load_models()
    bank = np.load(LAB / "v2-mel.npy")
    val = json.loads((DATA / "m2/val.json").read_text())
    rng = np.random.default_rng(187)
    windows = [np.zeros(WINDOW, np.float32)]
    pool = [r for r in val if r["role"] in {"pos", "reel", "extra"} and r["n"] >= WINDOW]
    for i in rng.choice(len(pool), 160, replace=False):
        r = pool[i]
        with sf.SoundFile(DATA / r["path"]) as f:
            f.seek(int(rng.integers(len(f) - WINDOW + 1)))
            windows.append(f.read(WINDOW, dtype="float32"))
    expected = np.concatenate([score_block(w, bank, nets) for w in windows])
    actual = net(windows)
    if not np.isfinite(actual).all():
        raise ValueError("non-finite PCM graph output")
    diff = np.abs(expected - actual)
    print(
        "p99/max by channel",
        np.round(np.quantile(diff, 0.99, axis=0), 5),
        np.round(diff.max(0), 5),
        flush=True,
    )
    # A boolean change in one of the twelve tonal-support frames is 1/12.
    if (
        np.max(diff[:, [0, 1, 3, 4, 5, 6]]) > 0.025
        or diff[:, 2].max() > 0.084
        or np.max(diff[:, 7:]) > 0.12
    ):
        raise ValueError("waveform graph/DSP deviation")
    # Compare streaming rearm with vector scoring under randomized borderline crossings.
    values = rng.choice([0.1, 0.39, 0.4, 0.42, 0.8, 0.99, 1.0], (5000, 2))
    state = Alerts()
    event = [[], []]
    for i, v in enumerate(values):
        for a in state.step(WINDOW + i * HOP, v, [1.0, 1.0]):
            event[("knock", "doorbell").index(a["label"])].append(i)
    assert event == [list(event_indices(values[:, k], 1.0, True)) for k in range(2)]
    with sf.SoundFile(DATA / next(r["path"] for r in val if r["role"] == "reel")) as f:
        x = f.read(WINDOW + HOP * 349, dtype="float32")
    rolling = np.lib.stride_tricks.sliding_window_view(x, WINDOW)[::HOP]
    state = Alerts()
    history = []
    cost = []
    decision = []
    for i, w in enumerate(rolling):
        start = perf_counter_ns()
        raw = net([w])[0]
        end = perf_counter_ns()
        history = (history + [raw])[-13:]
        v = [scores(np.asarray(history), cfg["modes"][k], k)[-1] for k in range(2)]
        state.step(WINDOW + i * HOP, v, cfg["Balanced"])
        done = perf_counter_ns()
        if i >= 50:
            cost.append((end - start) / 1e6)
            decision.append((done - start) / 1e6)
    fixture = ROOT / "reference/conformance.wav"
    x, sr = sf.read(fixture, dtype="float32")
    frames = np.lib.stride_tricks.sliding_window_view(x, WINDOW)[::HOP]
    raw = net(frames)
    events = list(detect(fixture))
    v = np.stack([scores(raw, cfg["modes"][k], k) for k in range(2)], 1)
    predicted = sorted(
        (int(WINDOW + i * HOP), k)
        for k in range(2)
        for i in event_indices(v[:, k], cfg["Balanced"][k], True)
    )
    assert predicted == [(e["sample"], ("knock", "doorbell").index(e["label"])) for e in events]
    (ROOT / "reference/conformance-v2.json").write_text(
        json.dumps(
            dict(
                wav=fixture.name,
                sha256=hashlib.sha256(fixture.read_bytes()).hexdigest(),
                events=events,
                positive_fixture=positive_fixture(val),
                hops=[
                    dict(sample=WINDOW + i * HOP, raw=a.tolist(), balanced=b.tolist())
                    for i, (a, b) in enumerate(zip(raw, v))
                ],
            ),
            indent=2,
        )
        + "\n"
    )
    # The ledger and CLI must agree on both labels, including a real hit wherever present.
    ledger = [r for r in csv.DictReader((MET / "m2-test.csv").open()) if r["model"] == "Balanced"]
    checks = []
    for kind in ("knock", "doorbell"):
        for hit in ("1", "0"):
            r = next(
                (
                    r
                    for r in ledger
                    if r["role"] == "pos"
                    and r["condition"] == "snr"
                    and r["kind"] == kind
                    and r["hit"] == hit
                ),
                None,
            )
            if r:
                events = list(detect(DATA / r["path"]))
                for k in ("knock", "doorbell"):
                    assert sum(e["label"] == k for e in events) == int(r[k])
                checks.append(dict(path=r["path"], kind=kind, hit=int(hit), events=events))
    detail = dict(
        file=graph.name,
        bytes=graph.stat().st_size,
        sha256=hashlib.sha256(graph.read_bytes()).hexdigest(),
        cpu=platform.processor(),
        threads=1,
        warmup=50,
        measured=len(cost),
        graph_ms_p50_p95=np.percentile(cost, [50, 95]).tolist(),
        full_ms_p50_p95=np.percentile(decision, [50, 95]).tolist(),
        hop_ms=1000 * HOP / 16000,
        parity_windows=len(actual),
        max_abs_by_channel=diff.max(0).tolist(),
        p99_abs_by_channel=np.quantile(diff, 0.99, axis=0).tolist(),
        cli_checks=checks,
    )
    (MET / "m2-runtime.json").write_text(json.dumps(detail, indent=2) + "\n")
    deployment = dict(
        version=2,
        file=graph.name,
        sha256=detail["sha256"],
        bytes=detail["bytes"],
        settings="settings-v2.json",
        settings_sha256=hashlib.sha256((ART / "settings-v2.json").read_bytes()).hexdigest(),
        sample_rate_hz=16000,
        window_samples=WINDOW,
        hop_samples=HOP,
        labels=["knock", "doorbell"],
    )
    (ART / "deployment-v2.json").write_text(json.dumps(deployment, indent=2) + "\n")
    print(detail["graph_ms_p50_p95"], detail["full_ms_p50_p95"], flush=True)


if __name__ == "__main__":
    with threadpool_limits(limits=1):
        main()
