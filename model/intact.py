"""Independent check retaining original impact spacing and dynamics under distance simulation."""

import csv
import json
from pathlib import Path
import sys
import numpy as np
from threadpoolctl import threadpool_limits

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from dataset import clip, normalized, fragment, phone, room, BINS
from reference.stream_detect import (
    Network,
    Decisions,
    Scorer,
    fuse,
    impacts,
    pair_weight,
    gain,
    evidence,
    WINDOW,
    HOP,
    RATE,
)
from reference.mel import mel


def main():
    rows = list(csv.DictReader((ROOT / "sources.csv").open(encoding="utf8")))
    test = [r for r in rows if r["split"] == "test"]
    neg = [r for r in test if r["category"] not in ("knock", "doorbell", "rir")]
    ir = [r for r in test if r["category"] == "rir"]
    calibration = json.loads((ROOT / "artifacts/calibration.json").read_text())
    yam = Network(ROOT / "data/sources/yamnet.tflite")
    b1 = Network(ROOT / "artifacts/listen_for.tflite")
    b2 = Network(ROOT / "artifacts/compact.tflite")
    output = []
    for r in test:
        if r["category"] not in ("knock", "doorbell"):
            continue
        original = clip(r["id"])
        fg = np.pad(normalized(original), (RATE, RATE))
        for name, (att, snr) in BINS.items():
            rng = np.random.default_rng(493 + int(r["id"]))
            bg = neg[rng.integers(len(neg))]["id"]
            impulse = ir[rng.integers(len(ir))]["id"]
            wet = room(fg, clip(impulse), rng)
            y = normalized(wet if att else fg) * 0.65 * 10 ** (-att / 20)
            mask = np.abs(y) > 0.04 * np.max(np.abs(y))
            noise = fragment(clip(bg), len(y), rng)
            noise *= (
                np.sqrt(np.mean(y[mask] ** 2))
                * 10 ** (-snr / 20)
                / max(1e-7, np.sqrt(np.mean(noise**2)))
            )
            x = phone(y + noise, rng)
            contextual = Scorer("B1 context", ROOT / "artifacts/context.tflite")
            states = {m: Decisions(calibration[m]["gated"]["Balanced"]) for m in calibration}
            hit = {m: False for m in states}
            for t in range(WINDOW, len(x) + 1, HOP):
                w = x[t - WINDOW : t]
                boosted = gain(w)
                (raw,) = yam.run(w)
                (same,) = yam.run(boosted)
                (one,) = b1.run(boosted)
                (two,) = b2.run(mel(boosted)[None, ..., None])
                scores = {
                    "B0 raw": [raw[353], max(raw[349], raw[350])],
                    "B0 matched": [
                        max(same[353], 0.35 * max(same[354], same[454])),
                        max(same[349], same[350], 0.35 * same[200]),
                    ],
                    "B1": one,
                    "B2": two,
                    "B1 context": contextual.run(w),
                }
                scores["B1 event"] = fuse(scores["B1 context"], one)
                pair = pair_weight(impacts(w))
                gates = evidence(w)
                for m, state in states.items():
                    for event in state.update(
                        np.asarray(scores[m], dtype="float32"),
                        gates,
                        t,
                        pair if m == "B1 event" else None,
                    ):
                        if (
                            event["label"] == r["category"]
                            and RATE <= t <= RATE + len(original) + 0.48 * RATE
                        ):
                            hit[m] = True
            for m, h in hit.items():
                output.append(
                    dict(
                        model=m,
                        kind=r["category"],
                        bin=name,
                        id=r["id"],
                        hit=int(h),
                        bg=bg,
                        rir=impulse,
                    )
                )
    with (ROOT / "metrics/intact-test.csv").open("w", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=output[0])
        writer.writeheader()
        writer.writerows(output)


if __name__ == "__main__":
    with threadpool_limits(limits=1, user_api="blas"):
        main()
