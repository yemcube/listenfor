"""Cross-check deployment scores against frozen experimental traces on development recordings."""

import json
import sqlite3
import zlib
from time import process_time, perf_counter

import numpy as np
import soundfile as sf

from m51_grid import ROOT, CACHE, DATA, enrollment, queries, negatives
from reference.v5_1.detector import Detector, train, policy
from reference.v5_1.cfar import Room


def reference(profiles, x):
    det = Detector(profiles)
    rows = {k: [] for k in profiles}
    for i in range(0, len(x), 40000):
        out = det.push(x[i : i + 40000])
        for k, (v, _) in out.items():
            rows[k].extend(v)
    return {k: np.asarray(v) for k, v in rows.items()}


def check():
    families = {"knock": "matched", "tonal": "fusion", "generic": "matched"}
    tables = {k: sqlite3.connect(CACHE / f"dev-{f}.db") for k, f in families.items()}
    prof = {}

    def trained(n, l, k):
        if (n, l) not in prof:
            prof[n, l] = train(enrollment(n, l)[0], k)
        return prof[n, l]

    worst = 0.0
    checks = 0

    def compare(idx, x, groups):
        nonlocal worst, checks
        profiles = {n: (None if n == "generic" else trained(n, l, k)) for n, l, k in groups}
        v = reference(profiles, x)
        for n, l, k in groups:
            a = (
                tables[k]
                .execute(
                    "select data from trace where scene=? and name=? and level=? and model=?",
                    (idx, n, l, policy()[k]["model"]),
                )
                .fetchone()
            )
            buf = np.frombuffer(zlib.decompress(a[0]), np.int32).reshape(-1, 2)
            expected = np.zeros(len(v[n]))
            h = (buf[:, 0] - 512) // 160
            valid = h < len(expected)
            np.maximum.at(expected, h[valid], buf[:, 1].view(np.float32)[valid])
            err = float(abs(expected - v[n]).max(initial=0))
            assert err <= 1e-7, (idx, n, l, err)
            worst = max(worst, err)
            checks += 1

    chosen = {0, 31, 126, 333, 615, 782, 936, 1133, 1234, 1650, 2195, 3132, 3610}
    for idx, (m, x) in enumerate(queries("dev")):
        if idx not in chosen:
            continue
        groups = []
        if m["name"] != "generic-only":
            groups.append((m["name"], m["loss"], m["kind"]))
        if m["kind"] == "knock":
            groups.append(("generic", 0, "generic"))
        compare(idx, x, groups)
    path = DATA / negatives("dev")[0]["path"]
    x, _ = sf.read(path, frames=60 * 16000)
    groups = [("generic", 0, "generic"), ("Adam_N", 35, "knock"), ("lever", 35, "tonal")]
    compare(-1, x, groups)
    timing = {}
    for names in (["generic"], ["generic", "Adam_N"], ["generic", "Adam_N", "lever"]):
        profiles = {k: (None if k == "generic" else prof[k, 35]) for k in names}
        times = []
        for _ in range(3):
            det = Detector(profiles)
            start = process_time()
            for i in range(0, len(x), 2560):
                det.push(x[i : i + 2560])
            times.append(process_time() - start)
        timing["+".join(names)] = float(np.median(times)) * 60
    info = dict(comparisons=checks, max_score_error=worst, host_cpu_seconds_per_audio_hour=timing)
    (ROOT / "metrics/m51-reference-check.json").write_text(json.dumps(info, indent=2) + "\n")
    print(info)


if __name__ == "__main__":
    check()
