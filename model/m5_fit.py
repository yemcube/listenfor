"""Build the distributable v5 heads using only M2's licensed training scenes."""

import json
from pathlib import Path

import numpy as np
import soundfile as sf
from sklearn.neural_network import MLPClassifier

from reference.v5.frontend import extract, FFT, HOP
from reference.v5.trainer import ART

ROOT = Path(__file__).resolve().parent


def main():
    rows = json.loads((ROOT / "data/m2/train.json").read_text())
    positive, negative, negative_impacts = [], [], []
    for r in rows:
        if r["role"] != "neg" and not (r["kind"] == "knock" and r["role"] == "pos"):
            continue
        x, rate = sf.read(ROOT / "data" / r["path"])
        assert r["split"] == "train" and rate == 16000
        ev = extract(x)
        if r["role"] == "neg":
            negative.extend(ev.vector[:12])
            negative_impacts.extend(ev.vector[ev.impact][:12])
        else:
            delta = FFT + ev.hop[:, None] * HOP - np.array(r["marks"])
            matched = ((delta >= 640) & (delta <= 2240)).any(axis=1)
            positive.extend(ev.vector[ev.impact & matched])
    # The generic negative distribution uses exactly the same feature space
    # as the local head. Store a fixed, evenly spaced subset for the phone.
    n = np.asarray(negative)
    bank = n[np.linspace(0, len(n) - 1, 192, dtype=int)].round(6)
    pos, neg = np.asarray(positive), np.asarray(negative_impacts)
    rng = np.random.default_rng(5001)
    x = np.vstack([pos[rng.integers(len(pos), size=len(neg))], neg])
    mean, scale = x.mean(0), x.std(0).clip(0.035)
    head = MLPClassifier(hidden_layer_sizes=(24,), max_iter=100, random_state=5001)
    head.fit((x - mean) / scale, np.arange(len(x)) < len(neg))
    kernel = head.coefs_[0] / scale[:, None]
    result = dict(
        version=5,
        train_events=[len(pos), len(neg)],
        negative_bank=bank.tolist(),
        kernel=kernel.tolist(),
        bias=(head.intercepts_[0] - mean @ kernel).tolist(),
        generic_weights=np.r_[head.coefs_[1].ravel(), head.intercepts_[1]].tolist(),
    )
    ART.write_text(json.dumps(result, separators=(",", ":")) + "\n")
    print(result["train_events"], ART.stat().st_size)


if __name__ == "__main__":
    main()
