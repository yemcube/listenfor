"""M5 held-out stimulus generator. Scene construction is independent of model scores."""

import csv
import io
import json
import math
import zipfile
from collections import defaultdict
from functools import lru_cache
from pathlib import Path

import numpy as np
import soundfile as sf
from scipy import signal

from m2_scenes import sources, read, attacks, DATA
from reference.v5.frontend import RATE

ROOT = Path(__file__).resolve().parent
BY_ID = {r["id"]: r for r in sources()}
BEDS = ("fridge", "fan", "traffic", "rain", "wall-tv")
LOSSES = (0, 18, 35)
EBRS = (0, 3, 6, 12)


def norm(x):
    return x / max(1e-10, np.max(abs(x)))


def series():
    # Ligidium is a reserved supplemental source series. Its positives were never used for cuts.
    out = {
        "mark646": ("knock", list(map(str, range(209220, 209224)))),
        "Adam_N": ("knock", list(map(str, range(349284, 349292)))),
        "Ligidium": ("knock", list(map(str, range(193826, 193838)))),
        "lever": ("tonal", list(map(str, [196368, *range(196370, 196381)]))),
    }
    with zipfile.ZipFile(DATA / "m3/visualfy.zip") as z:
        groups = defaultdict(list)
        for name in sorted(z.namelist()):
            if name.endswith(".wav") and "/unwanted_sounds/" not in name:
                groups[name.split("/")[-2]].append(name)
    out.update({"alarm-" + k: ("tonal", v) for k, v in groups.items()})
    return out


@lru_cache(maxsize=160)
def waveform(key):
    if key in BY_ID:
        return read(BY_ID[key])
    with zipfile.ZipFile(DATA / "m3/visualfy.zip") as z:
        x, sr = sf.read(io.BytesIO(z.read(key)), always_2d=True)
    g = math.gcd(RATE, sr)
    return signal.resample_poly(x.mean(1), RATE // g, sr // g)


def knock_source(key, count, spacing, rng, forces=None):
    r = BY_ID[key]
    units = attacks(key, r.get("filename"))
    if not units:
        raise ValueError("No annotated donor attack: " + key)
    gaps = (
        rng.uniform(0.1, 1.2, count - 1)
        if spacing == "irregular"
        else [float(spacing)] * (count - 1)
    )
    marks = np.cumsum([RATE, *np.rint(np.asarray(gaps) * RATE).astype(int)])
    y = np.zeros(marks[-1] + RATE * 2)
    force = np.linspace(-10, 10, count) if forces is None else np.full(count, forces)
    rng.shuffle(force)
    permutation = rng.permutation(len(units))
    for j, (t, db) in enumerate(zip(marks, force)):
        u = units[permutation[j % len(units)]][1][:1600]
        y[t : t + len(u)] += (
            0.12 * 10 ** (db / 20) * u * np.minimum(1, np.arange(len(u))[::-1] / 80)
        )
    return y, marks, int(marks[-1] + 1600)


def tonal_source(key, variant):
    x = norm(waveform(key))
    active = np.flatnonzero(abs(x) >= 0.07)
    x = x[active[0] : active[-1] + 1][: RATE * 3] * 0.22
    if variant == "cut":
        x = x[: max(1920, len(x) // 3)]
    if variant == "double":
        x = np.r_[x, np.zeros(3200), x]
    if variant == "held":
        # Repeat a short steady portion with 10 ms crossfades; an approximation to a held actuation.
        width = min(3200, len(x) // 2)
        mid = np.argmax(np.convolve(x * x, np.ones(min(160, len(x))), "same"))
        st = min(max(0, mid - width // 2), len(x) - width)
        unit = x[st : st + width]
        fade = min(160, width // 3)
        if fade:
            win = np.linspace(0, 1, fade)
            bridge = (1 - win) * unit[-fade:] + win * unit[:fade]
            x = np.r_[x[:st], np.tile(np.r_[unit[:-fade], bridge][fade:], 4), x[st:]]
    return np.pad(x, (RATE, RATE * 2)), np.array([RATE]), RATE + len(x)


@lru_cache(maxsize=2)
def bed_audio():
    tv = json.loads((DATA / "m2/tv.json").read_text())[0]
    return sf.read(DATA / tv["path"], frames=RATE * 60)[0]


@lru_cache(maxsize=8)
def additional(key):
    x, sr = sf.read(DATA / f"m5/audio/{key}.wav", always_2d=True)
    g = math.gcd(sr, RATE)
    return signal.resample_poly(x.mean(1), RATE // g, sr // g)


def background(name, n, rng):
    keys = {"fridge": "145084", "fan": "350288", "traffic": "251626", "rain": "54964"}
    if name in keys:
        x = additional(keys[name])
        start = rng.integers(len(x))
        return x[(start + np.arange(n)) % len(x)] + 0.00001 * rng.standard_normal(n)
    noise = rng.standard_normal(n)
    t = np.arange(n) / RATE
    if name == "teach-fan":
        return signal.lfilter([0.1], [1, -0.9], noise) * (1 + 0.2 * np.sin(2 * np.pi * 22 * t))
    start = rng.integers(0, len(bed_audio()) - n)
    return signal.lfilter([0.09], [1, -0.91], bed_audio()[start : start + n]) + 0.0001 * noise


@lru_cache(maxsize=8)
def response(path):
    ir = waveform(str(path))
    peak = np.argmax(abs(ir))
    h = ir[peak : peak + 4000].astype(float) * np.exp(
        -np.arange(len(ir[peak : peak + 4000])) / 1700
    )
    h /= max(1e-9, np.linalg.norm(h))
    h *= 0.52
    h[0] += 0.48
    return h


def receiver(y, loss, path):
    if loss == 0:
        return y.copy()
    wet = signal.fftconvolve(y, response(path))[: len(y)]
    wet = signal.sosfilt(signal.butter(2, 1450, fs=RATE, output="sos"), wet)
    return wet * (np.linalg.norm(y) / max(1e-12, np.linalg.norm(wet))) * 10 ** (-loss / 20)


def mix(stim, kind, loss, ebr, bed, seed, path=164887):
    y, marks, end = stim
    fg = receiver(y, loss, path)
    mask = np.zeros(len(y), bool)
    if kind == "knock":
        for t in marks:
            mask[t : t + 800] = True
    else:
        mask[marks[0] : end] = abs(fg[marks[0] : end]) >= 0.1 * np.max(abs(fg[marks[0] : end]))
    bg = background(bed, len(y), np.random.default_rng(seed))
    bg *= np.sqrt(np.mean(fg[mask] ** 2) / max(1e-20, np.mean(bg[mask] ** 2))) * 10 ** (-ebr / 20)
    mixed = fg + bg
    gain = min(1, 0.96 / max(1e-12, np.max(abs(mixed))))
    return np.rint(mixed * (gain * 32768)).astype(np.int16).astype(float) / 32768


def teaching(keys, kind, loss, path):
    takes = []
    for j, key in enumerate(keys):
        rng = np.random.default_rng(100 + j)
        st = (
            knock_source(key, 3, "0.30", rng, 0) if kind == "knock" else tonal_source(key, "single")
        )
        takes.append(mix(st, kind, loss, 20, "teach-fan", 510 + j, path))
    return takes


def audited_knocks():
    with (ROOT / "m3-door-audit.csv").open(encoding="utf8") as f:
        return [
            r["id"] for r in csv.DictReader(f) if r["kind"] == "knock" and r["source_ok"] == "1"
        ]
