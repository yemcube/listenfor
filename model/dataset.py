"""Build all 16-kHz lab waveforms and their event/source index from locked recordings."""

import csv
import itertools
import json
import math
from collections import defaultdict
from functools import lru_cache
from pathlib import Path
import sys

import numpy as np
from scipy import signal
import soundfile as sf

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from reference.stream_detect import RATE, WINDOW, HOP

DATA = ROOT / "data"
BUILD = DATA / "scenes"
BINS = {"clean": (0, 30), "across": (15, 20), "far": (28, 5), "very_far": (40, -5)}
POS = ("knock", "doorbell")
N = 4 * RATE


@lru_cache(maxsize=384)
def clip(key):
    x, sr = sf.read(DATA / "fsd50k" / (key + ".wav"), dtype="float32", always_2d=True)
    x = x.mean(axis=1)
    g = math.gcd(sr, RATE)
    x = signal.resample_poly(x, RATE // g, sr // g)
    x -= x.mean()
    return x


def normalized(x):
    return x / max(1e-7, np.max(np.abs(x)))


def fragment(x, n, rng):
    if len(x) >= n:
        start = rng.integers(0, len(x) - n + 1)
        return x[start : start + n].copy()
    return np.resize(x, n)


def filter_at(x, freq, kind):
    return signal.sosfilt(signal.butter(2, freq, fs=RATE, btype=kind, output="sos"), x)


def room(x, ir, rng):
    # Align clap measurement to its direct path and remove most of its noise tail.
    peak = np.argmax(np.abs(ir))
    h = ir[max(0, peak - 24) : peak + 8000].astype(float)
    h *= np.exp(-np.arange(len(h)) / 4200)
    h /= max(1e-8, np.linalg.norm(h))
    direct = rng.uniform(0.25, 0.65)
    wet = signal.fftconvolve(x, h)[: len(x)]
    y = direct * x + (1 - direct) * wet
    y = filter_at(y, rng.uniform(500, 2400), "lowpass")
    b, a = signal.iirpeak(rng.uniform(110, 340), rng.uniform(1.2, 3.2), fs=RATE)
    return y + rng.uniform(0.3, 1.6) * signal.lfilter(b, a, y)


def phone(x, rng):
    y = filter_at(x, rng.uniform(55, 175), "highpass")
    y = filter_at(y, rng.uniform(3500, 7300), "lowpass")
    # Envelope follower at 10 ms; bounded gain varies over the recording.
    blocks = np.array_split(y, max(1, len(y) // 160))
    rms = np.array([np.sqrt(np.mean(b * b)) for b in blocks])
    env = signal.lfilter([0.12], [1, -0.88], rms)
    base = rng.uniform(0.65, 2.2)
    agc = np.clip((0.065 / (0.018 + env)) ** rng.uniform(0.1, 0.5), 0.65, 2.0)
    y *= base * np.interp(np.arange(len(y)), np.linspace(0, len(y) - 1, len(agc)), agc)
    return np.clip(y, -0.98, 0.98).astype("float32")


def target(x, kind, rng):
    """Known impact schedule for knock scenes. Keep continuous chime timbre/envelope."""
    peak = np.argmax(np.abs(x))
    if kind == "knock":
        # Take one recorded attack. Locate its leading edge within a 90-ms search.
        beg = max(0, peak - 1440)
        active = np.flatnonzero(np.abs(x[beg : peak + 1]) > 0.10 * abs(x[peak]))
        start = beg + int(active[0]) if len(active) else peak
        unit = normalized(x[start : start + int(rng.uniform(0.08, 0.15) * RATE)].copy())
        unit *= np.minimum(1, np.arange(len(unit))[::-1] / 160)
        marks = [int(rng.uniform(0.85, 1.45) * RATE)]
        for _ in range(rng.integers(1, 5)):
            marks.append(marks[-1] + int(rng.uniform(0.13, 0.55) * RATE))
        y = np.zeros(N)
        for t in marks:
            length = min(len(unit), N - t)
            y[t : t + length] += rng.uniform(0.65, 1) * unit[:length]
        return y, marks[0], min(N, marks[-1] + len(unit)), marks
    # Center a bounded search around the loudest chime and trim leading quiet.
    beg = max(0, peak - int(0.65 * RATE))
    excerpt = normalized(x[beg : beg + 2 * RATE])
    active = np.flatnonzero(np.abs(excerpt) > 0.04)
    if not len(active):
        raise ValueError("silent positive")
    excerpt = excerpt[active[0] : active[-1] + 1]
    start = int(rng.uniform(0.85, 1.45) * RATE)
    y = np.zeros(N)
    y[start : start + len(excerpt)] = excerpt
    return y, start, start + len(excerpt), [start]


def scene(row, noise_rows, ir_rows, seed, attenuation, snr):
    rng = np.random.default_rng(seed)
    y, start, end, marks = target(clip(row["id"]), row["category"], rng)
    bg = noise_rows[rng.integers(len(noise_rows))]["id"]
    ir = ir_rows[rng.integers(len(ir_rows))]["id"]
    wet = room(y, clip(ir), rng)
    y = y if attenuation == 0 else wet
    y = normalized(y) * rng.uniform(0.35, 0.85) * 10 ** (-attenuation / 20)
    mask = np.abs(y) >= 0.04 * np.max(np.abs(y))
    rms = np.sqrt(np.mean(y[mask] ** 2))
    noise = fragment(clip(bg), N, rng)
    noise *= rms * 10 ** (-snr / 20) / max(1e-7, np.sqrt(np.mean(noise**2)))
    return phone(y + noise, rng), dict(
        start=start, end=end, marks=marks, bg=bg, rir=ir, attenuation=attenuation, snr=snr
    )


def main():
    BUILD.mkdir(parents=True, exist_ok=True)
    with (ROOT / "sources.csv").open(encoding="utf8") as f:
        rows = list(csv.DictReader(f))
    for field in ("id", "uploader", "sha256"):
        groups = defaultdict(set)
        for row in rows:
            groups[row[field]].add(row["split"])
        if any(len(s) > 1 for s in groups.values()):
            raise ValueError(f"Cross-split overlap in {field}")
    index = []

    def write(x, split, role, key, kind, bin_name, **meta):
        name = f"{len(index):06d}.wav"
        sf.write(BUILD / name, x, RATE, subtype="PCM_16")
        index.append(
            dict(
                path=name, split=split, role=role, id=key, kind=kind, bin=bin_name, n=len(x), **meta
            )
        )

    for s, split in enumerate(("train", "val", "test")):
        subset = [r for r in rows if r["split"] == split]
        noise = [r for r in subset if r["category"] not in (*POS, "rir")]
        ir = [r for r in subset if r["category"] == "rir"]
        rng = np.random.default_rng(501 + s)
        for row in subset:
            key, kind = row["id"], row["category"]
            if kind not in POS:
                continue
            views = (16 if kind == "doorbell" else 10) if split == "train" else 2
            for rep in range(views):
                seed = int(key) * 877 + rep
                if split == "train":
                    bins = [
                        (
                            "train",
                            (0, 30) if rep % 5 == 0 else (rng.uniform(15, 40), rng.uniform(-5, 20)),
                        )
                    ]
                else:
                    bins = BINS.items()
                for name, (att, snr) in bins:
                    x, meta = scene(row, noise, ir, seed, att, snr)
                    write(x, split, "pos", key, kind, name, **meta)
            # Secondary check on intact source recordings, including singleton knocks.
            if split != "train":
                x = clip(key)
                write(
                    np.pad(x, (RATE, RATE)),
                    split,
                    "native",
                    key,
                    kind,
                    "native",
                    start=RATE,
                    end=RATE + len(x),
                    marks=[],
                )
        if split == "train":
            for r in noise:
                for j in range(4):
                    n = 2 * RATE
                    x = normalized(fragment(clip(r["id"]), n, rng))
                    if j % 2:
                        x = normalized(room(x, clip(ir[rng.integers(len(ir))]["id"]), rng))
                    bg = noise[rng.integers(len(noise))]["id"]
                    b = normalized(fragment(clip(bg), n, rng))
                    x = phone((x + rng.uniform(0.01, 0.5) * b) * 10 ** rng.uniform(-2.8, -0.2), rng)
                    write(x, split, "negative_train", r["id"], r["category"], "train", bg=bg)
        else:
            # Continuous tracks with short fades at joins. Cycle through shuffled sources.
            # 10-minute files, reset across files only. Half/sixth etc. are actual wall time.
            cycles = itertools.chain.from_iterable(
                rng.permutation(len(noise)) for _ in itertools.count()
            )
            for reel in range(12 if split == "test" else 6):
                n = 600 * RATE
                x = np.zeros(n, np.float32)
                k = 0
                segments = []
                while k < n:
                    r = noise[next(cycles)]
                    part = normalized(clip(r["id"])).copy()
                    distant = rng.random() < 0.4
                    if distant:
                        part = filter_at(part, rng.uniform(650, 2600), "lowpass")
                    part *= 10 ** rng.uniform(-2.6, -0.22)
                    f = min(320, len(part) // 2)
                    if f:
                        ramp = np.linspace(0, 1, f)
                        part[:f] *= ramp
                        part[-f:] *= ramp[::-1]
                    length = min(n - k, len(part))
                    x[k : k + length] = part[:length]
                    segments.append([k, r["id"], distant])
                    k += length
                write(x, split, "reel", "reel" + str(reel), "other", "stitch", segments=segments)
        print(split, len(index), flush=True)
    for name in ["DKITCHEN", "DLIVING"]:
        x, sr = sf.read(DATA / "demand" / name / "ch01.wav", dtype="float32")
        assert sr == RATE
        write(x, "test", "field", name, "other", "field")
    (DATA / "scenes.json").write_text(json.dumps(index), encoding="utf8")


if __name__ == "__main__":
    main()
