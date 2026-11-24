"""Check LiteRT/eager parity, profile state transitions, and warmed host timing."""

import hashlib
import json
import platform
from pathlib import Path
from time import perf_counter_ns, thread_time_ns

import numpy as np
from m3_export import build_graph, student, tf
from reference.listener_v3 import (
    ART,
    Network,
    empty_profile,
    update,
    example,
    pcm,
    decision_values,
    save_profile,
)
from reference.listener_v2 import WINDOW, HOP, RATE
from reference.stream_detect import detect

ROOT = Path(__file__).resolve().parent


def verify():
    ref = ROOT / "reference"
    wav = ref / "conformance-v2-alerts.wav"
    x = pcm(wav)
    net = Network()
    eager = build_graph(student(hybrid=True), personal=True)
    windows = [np.zeros(WINDOW, np.float32)] + [
        x[i : i + WINDOW] for i in range(0, len(x) - WINDOW + 1, HOP)
    ]
    rng = np.random.default_rng(998)
    for level in np.geomspace(1e-6, 0.2, 24):
        windows.append((rng.normal(size=WINDOW) * level).astype(np.float32))
    errors, fixtures = [], []
    for n, w in enumerate(windows):
        raw, z = net.run(w)
        a, b = eager(tf.constant(w))
        assert np.isfinite(raw).all() and np.isfinite(z).all() and abs(np.linalg.norm(z) - 1) < 1e-4
        errors.append([np.max(abs(raw - a.numpy()[0])), np.max(abs(z - b.numpy()[0]))])
        if n in {0, 1 + (25952 - WINDOW) // HOP, 1 + (125792 - WINDOW) // HOP}:
            fixtures.append(
                dict(
                    silence=n == 0,
                    start=None if n == 0 else (n - 1) * HOP,
                    raw=raw.tolist(),
                    embedding=z.tolist(),
                )
            )
    worst = np.max(errors, 0)
    assert max(worst) < 0.005, worst
    p = empty_profile()
    z = example(net, x, 125792)
    update(p, "doorbell", "teach", z)
    profile_path = ROOT / "data/m3/verify-profile.json"
    save_profile(profile_path, p)
    teach_events = list(detect(wav, version=3, profile=profile_path))
    s = p["labels"]["doorbell"]
    initial = float(decision_values(0, z, s, 0.9, 0.95))
    update(p, "doorbell", "no", z, "wrong1")
    update(p, "doorbell", "no", z, "wrong1")
    assert len(s["wrong"]) == 1 and s["offset"] == 1
    save_profile(profile_path, p)
    wrong_events = list(detect(wav, version=3, profile=profile_path))
    after = float(decision_values(0, z, s, 0.9, 0.95))
    assert after < 1 < initial
    for i in range(8):
        update(p, "doorbell", "no", z)
    assert len(s["wrong"]) == 5 and s["offset"] == 4
    update(p, "doorbell", "yes", z)
    assert s["offset"] == 3 and np.allclose(s["yes"], z)
    for i in range(12):
        update(p, "doorbell", "missed", z)
    assert s["offset"] == -4 and np.allclose(s["yes"], z)
    events = list(detect(wav, version=3))
    fixture = dict(
        wav=wav.name,
        window_checks=fixtures,
        alerts=events,
        profile_test=dict(
            enroll_end=125792,
            teach_vector=z.tolist(),
            same_clip_ratio=initial,
            after_no_ratio=after,
            teach_alerts=teach_events,
            after_no_alerts=wrong_events,
        ),
    )
    (ref / "conformance-v3.json").write_text(json.dumps(fixture, indent=2) + "\n")

    def benchmark(path):
        model = Network(path)
        durations = []
        for i in range(420):
            if i == 20:
                cpu_start = thread_time_ns()
            start = perf_counter_ns()
            model.run(windows[1 + i % (len(windows) - 1)])
            if i >= 20:
                durations.append((perf_counter_ns() - start) / 1e6)
        cpu_ms = (thread_time_ns() - cpu_start) / 1e6 / len(durations)
        data = path.read_bytes()
        return dict(
            bytes=len(data),
            sha256=hashlib.sha256(data).hexdigest(),
            runtime_samples=len(durations),
            median_ms=float(np.median(durations)),
            p95_ms=float(np.percentile(durations, 95)),
            mean_thread_cpu_ms=cpu_ms,
        )

    metrics = benchmark(ART / "listener-v3.tflite")
    metrics.update(
        windows=len(errors),
        parity_max_score=float(worst[0]),
        parity_max_embedding=float(worst[1]),
        cpu=platform.processor(),
        threads=1,
        compact=benchmark(ROOT / "data/m3/compact.tflite"),
    )
    (ROOT / "metrics/m3-runtime.json").write_text(json.dumps(metrics, indent=2) + "\n")
    deployment = dict(
        version=3,
        file="listener-v3.tflite",
        sha256=metrics["sha256"],
        bytes=metrics["bytes"],
        settings="settings-v3.json",
        settings_sha256=hashlib.sha256((ART / "settings-v3.json").read_bytes()).hexdigest(),
        sample_rate_hz=RATE,
        window_samples=WINDOW,
        hop_samples=HOP,
        labels=["knock", "doorbell"],
        output_shapes=[[1, 10], [1, 128]],
        profile_version=3,
    )
    (ART / "deployment-v3.json").write_text(json.dumps(deployment, indent=2) + "\n")


if __name__ == "__main__":
    verify()
