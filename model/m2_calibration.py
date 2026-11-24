"""Measure M1's realized onset SNR after the shared phone gain and clipping."""

import csv
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
import numpy as np
from scipy import signal
from dataset import RATE, N, POS, clip, filter_at, fragment, normalized, phone, room, target


def main():
    rows = [
        r
        for r in csv.DictReader((ROOT / "sources.csv").open(encoding="utf8"))
        if r["split"] == "val"
    ]
    noise = [r for r in rows if r["category"] not in (*POS, "rir")]
    responses = [r for r in rows if r["category"] == "rir"]
    records = []
    for row in rows:
        kind = row["category"]
        if kind not in POS:
            continue
        for att, snr in [(28, 5), (40, -5)]:
            rng = np.random.default_rng(int(row["id"]) * 877)
            y, start, end, marks = target(clip(row["id"]), kind, rng)
            bg = clip(noise[rng.integers(len(noise))]["id"])
            ir = clip(responses[rng.integers(len(responses))]["id"])
            y = normalized(room(y, ir, rng)) * rng.uniform(0.35, 0.85) * 10 ** (-att / 20)
            mask = np.abs(y) >= 0.04 * np.max(np.abs(y))
            b = fragment(bg, N, rng)
            b *= (
                np.sqrt(np.mean(y[mask] ** 2))
                * 10 ** (-snr / 20)
                / max(1e-7, np.sqrt(np.mean(b * b)))
            )
            backup = rng.bit_generator.state
            check = phone(y + b, rng)
            rng.bit_generator.state = backup
            hp, lp = rng.uniform(55, 175), rng.uniform(3500, 7300)

            def filt(s):
                return filter_at(filter_at(s, hp, "highpass"), lp, "lowpass")

            fg, bk = filt(y), filt(b)
            mix = fg + bk
            rms = np.sqrt((mix.reshape(-1, 160) ** 2).mean(1))
            env = signal.lfilter([0.12], [1, -0.88], rms)
            base = rng.uniform(0.65, 2.2)
            agc = np.clip((0.065 / (0.018 + env)) ** rng.uniform(0.1, 0.5), 0.65, 2.0)
            gain = base * np.interp(np.arange(N), np.linspace(0, N - 1, len(agc)), agc)
            gain *= np.minimum(1, 0.98 / np.maximum(np.abs(mix * gain), 1e-12))
            if np.max(np.abs(check - mix * gain)) > 1e-5:
                raise ValueError("M1 signal mismatch")
            active = np.zeros(N, bool)
            width = 800 if kind == "knock" else min(8000, end - start)
            for t in marks:
                active[t : t + width] = True
            power = lambda s: np.mean((s[active] * gain[active]) ** 2)
            measured = 10 * np.log10(power(fg) / max(power(bk), 1e-20))
            records.append(
                dict(id=row["id"], kind=kind, nominal_db=snr, attenuation=att, receiver_db=measured)
            )
    with (ROOT / "metrics/m2-m1-receiver.csv").open("w", newline="") as f:
        w = csv.DictWriter(f, records[0])
        w.writeheader()
        w.writerows(records)
    for k in POS:
        for s in [5, -5]:
            a = [r["receiver_db"] for r in records if r["kind"] == k and r["nominal_db"] == s]
            print(k, s, np.round(np.percentile(a, [10, 50, 90]), 1))


if __name__ == "__main__":
    main()
