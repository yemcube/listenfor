"""50-ms received knock energy relative to room tone, using author-described perspectives."""

import hashlib
import json
import math
from urllib.request import urlopen

import numpy as np
import soundfile as sf
from scipy.signal import resample_poly
from m5_acquire import BASE
from m5_evaluate import write
from m51_grid import CACHE, DATA

# Coarse crest times read from the waveform. Each is refined to its leading edge.
# Quiet spans exclude knocks and their obvious reverberation. The three 'Mixed'
# recordings have trimmed or fading tails. Their inter-strike minima are conservative
# background proxies and are kept separate from the physical-distance series.
LABELS = {
    "186517": (
        [
            0.15,
            0.32,
            0.50,
            0.68,
            2.82,
            3.08,
            3.30,
            3.54,
            3.82,
            5.72,
            6.03,
            6.20,
            8.18,
            8.46,
            8.60,
            8.88,
            10.68,
            10.94,
            11.05,
            11.32,
            13.18,
            13.4,
            13.61,
            13.8,
            13.98,
            14.14,
            14.32,
            16.20,
            16.38,
            16.58,
            16.76,
            16.90,
            17.08,
            17.30,
            19.26,
            19.51,
            19.78,
            20.04,
            20.30,
            20.58,
            20.81,
        ],
        [
            (1.3, 2.5),
            (4.4, 5.4),
            (6.8, 7.9),
            (9.45, 10.4),
            (11.9, 12.7),
            (15.0, 15.9),
            (18.0, 19.0),
            (21.6, 23.4),
        ],
        "about 10 metres (author estimate)",
    ),
    "413742": (
        [0.01, 0.26, 0.48, 0.74],
        [(0.19, 0.24), (0.40, 0.45), (0.65, 0.70), (0.90, 0.95)],
        "other side of office door",
    ),
    "372230": (
        [0.10, 0.36, 0.57, 0.78, 0.99, 1.20, 1.42, 1.66],
        [(0.25, 0.30), (0.50, 0.55), (0.90, 0.95), (1.55, 1.60)],
        "inside room, away from door, mixed",
    ),
    "372231": (
        [0.06, 0.30, 0.50, 0.73, 0.94, 1.18, 1.39],
        [(0.40, 0.45), (0.65, 0.70), (0.85, 0.90), (1.10, 1.15)],
        "inside room, away from door, mixed",
    ),
    "372232": (
        [0.11, 0.34, 0.55, 0.78, 1.00, 1.20],
        [(0.25, 0.30), (0.50, 0.55), (0.70, 0.75), (1.10, 1.15)],
        "inside room, away from door, mixed",
    ),
}


def ebr(power, background):
    return round(10 * np.log10(max(1e-16, (power - background) / background)), 3)


def main():
    metadata = json.loads((DATA / "sources/eval_clips_info_FSD50K.json").read_text(encoding="utf8"))
    rows = []
    bursts = []
    for key, (crests, quiet, perspective) in LABELS.items():
        info = metadata[key]
        assert "/by/" in info["license"] or "/zero/" in info["license"]
        p = CACHE / "reality" / (key + ".wav")
        p.parent.mkdir(exist_ok=True)
        url = f"{BASE}/clips/eval/{key}.wav"
        if not p.exists():
            p.write_bytes(urlopen(url, timeout=90).read())
        x, sr = sf.read(p, always_2d=True)
        g = math.gcd(sr, 16000)
        x = resample_poly(x.mean(1), 16000 // g, sr // g)
        ref = []
        for a, b in quiet:
            for i in range(round(16000 * a), round(16000 * b) - 799, 800):
                ref.append(np.mean(x[i : i + 800] ** 2))
        starts = []
        for crest in crests:
            a = max(0, round((crest - 0.045) * 16000))
            b = min(len(x), round((crest + 0.025) * 16000))
            section = abs(x[a:b])
            # Last quiet 2 ms cell preceding the strongest local deflection.
            j = section.argmax()
            env = np.convolve(section**2, np.ones(32) / 32, "full")[: len(section)]
            low = np.flatnonzero(env[:j] < max(np.median(ref) * 3, env[j] * 0.015))
            start = a + (int(low[-1]) + 1 if len(low) else 0)
            pwr = np.mean(x[start : start + 800] ** 2)
            starts.append(start)

            rows.append(
                dict(
                    id=key,
                    title=info["title"],
                    author=info["uploader"],
                    license=info["license"],
                    perspective=perspective,
                    page=f"https://freesound.org/s/{key}/",
                    url=url,
                    sha256=hashlib.sha256(p.read_bytes()).hexdigest(),
                    start_sample=start,
                    ebr_db=ebr(pwr, np.median(ref)),
                    ebr_high_bg_db=ebr(pwr, np.percentile(ref, 75)),
                    ebr_low_bg_db=ebr(pwr, np.percentile(ref, 25)),
                )
            )
        v = [r["ebr_db"] for r in rows if r["id"] == key]
        print(key, len(v), np.percentile(v, [0, 10, 50, 90, 100]).round(1))
        for j, group in enumerate(np.split(starts, np.flatnonzero(np.diff(starts) > 24000) + 1)):
            mask = np.zeros(len(x), bool)
            for t in group:
                mask[t : t + 800] = True
            pwr = float(np.mean(x[mask] ** 2))
            bursts.append(
                dict(
                    id=key,
                    burst=j + 1,
                    attacks=len(group),
                    start_sample=int(group[0]),
                    ebr_db=ebr(pwr, np.median(ref)),
                    ebr_high_bg_db=ebr(pwr, np.percentile(ref, 75)),
                    ebr_low_bg_db=ebr(pwr, np.percentile(ref, 25)),
                )
            )
    write("m51-real-ebr.csv", rows)
    write("m51-real-burst-ebr.csv", bursts)


if __name__ == "__main__":
    main()
