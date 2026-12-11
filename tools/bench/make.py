#!/usr/bin/env python3
"""Build one split of the M7 knock-pattern bench.

  make.py dev  <out_dir> [--seed 7001]
  make.py test <out_dir> --seed-file <file>        (graders only; keep the seed out of the repo)

Writes <out_dir>/audio/*.wav (16 kHz mono), takes/*.wav (teaching examples), manifest.jsonl (what a
runner may read) and truth.jsonl (what only the scorer reads). See review/M7/bench/README.md.
"""

import argparse
import csv
import hashlib
import json
import math
import os
import re
import sys
from functools import lru_cache
from pathlib import Path

import numpy as np
import soundfile as sf
from scipy import signal

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "model"))
DATA = Path(os.environ.get("LF_DATA", Path.home() / "lf-data/model-data"))
RATE = 16000

# split of the source ledgers each bench split draws from. 'train' is never used here.
POOL = {"dev": "val", "test": "test"}
# Used to fit or calibrate the shipped thresholds, so not held out.
CALIBRATION_UPLOADERS = {"mark646"}
# Titles in the knock category that are not someone knocking on a door.
NOT_A_KNOCK = r"turpija|turbine|escape desperately|hammering|door bang|porta\.wav|giratoria"
REAL = {"dev": ["372230", "372231", "372232"], "test": ["186517", "413742"]}

# direct share, low-pass Hz, peak of a normal knock (dBFS), event-to-background ratio (dB)
LEVELS = {
    "near": (0.85, 7000, -6, 30),
    "hall": (0.55, 3500, -16, 20),
    "seat12": (0.35, 1450, -26, 12),
    "far20": (0.35, 1450, -32, 20),
    "far30": (0.35, 1450, -32, 30),
}
# resonances (Hz) and decay times (s) added to the recorded strike; each door shifts them a little.
DOORS = {
    "wood_hollow": ([110, 175, 260, 420], [0.060, 0.050, 0.040, 0.025]),
    "wood_solid": ([220, 390, 640, 1100], [0.025, 0.020, 0.015, 0.010]),
    "metal": ([520, 840, 1370, 2150, 3300], [0.180, 0.150, 0.120, 0.090, 0.060]),
}
PATTERNS = [
    "single", "double", "three", "four", "five", "slow3", "haircut", "repeat5", "repeat15",
    "repeat40", "soft3", "softfirst", "knock_bell", "bell1", "bell2",
]
VISITS_PER_CELL = 4
CONFUSERS = [
    "footsteps", "footsteps_walk", "door_close", "cupboard", "dishes", "table_tap", "phone_down",
    "speech", "tv", "music", "bang", "typing",
]
LEAD, TAIL = 3.0, 10.0
VISIT_LEVELS = list(LEVELS)  # quick.py narrows this
CONFUSERS_ALONE = list(CONFUSERS)  # confusers played on their own


def db(value):
    return 10 ** (value / 20)


def ledger():
    from m2_scenes import sources

    return [r for r in sources() if (DATA / "fsd50k" / (r["id"] + ".wav")).exists()]


def load(path):
    x, sr = sf.read(path, dtype="float32", always_2d=True)
    x = x.mean(axis=1)
    if sr != RATE:
        g = math.gcd(sr, RATE)
        x = signal.resample_poly(x, RATE // g, sr // g)
    return (x - x.mean()).astype(np.float64)


@lru_cache(maxsize=256)
def clip(key):
    return load(DATA / "fsd50k" / (key + ".wav"))[: RATE * 60]


@lru_cache(maxsize=256)
def strikes(key):
    """Single impacts cut out of one recording: onset to at most 250 ms, before the next one."""
    x = clip(key)
    env = np.abs(x[: len(x) // 160 * 160]).reshape(-1, 160).max(axis=1)
    if not len(env) or env.max() <= 0:
        return []
    found, _ = signal.find_peaks(
        np.r_[0, env, 0], height=0.25 * env.max(), prominence=0.15 * env.max(), distance=12
    )
    onsets = []
    for p in found - 1:
        top = env[p]
        a = max(0, (p - 5) * 160)
        seg = np.abs(x[a : (p + 1) * 160])
        above = np.flatnonzero(seg > 0.15 * top)
        if len(above):
            onsets.append(max(0, a + above[0] - 32))
    units = []
    for i, at in enumerate(onsets):
        end = min(at + 4000, onsets[i + 1] - 80 if i + 1 < len(onsets) else len(x))
        unit = x[at:end].copy()
        if len(unit) < 640:
            continue
        fade = min(320, len(unit) // 4)
        unit[-fade:] *= np.linspace(1, 0, fade)
        power = np.mean(unit[:800] ** 2)
        if power > 1e-8:
            units.append(unit / math.sqrt(power) * 0.1)
    return units


def modal(door_type, rng):
    freqs, taus = DOORS[door_type]
    t = np.arange(int(0.4 * RATE)) / RATE
    h = np.zeros(len(t))
    for f, tau in zip(freqs, taus):
        f *= rng.uniform(0.9, 1.1)
        h += rng.uniform(0.5, 1.0) * np.exp(-t / tau) * np.sin(2 * np.pi * f * t)
    return h / max(1e-9, np.linalg.norm(h))


class Door:
    """One door: the strikes of one recording coloured by one fixed set of resonances.

    With four or more strikes, teaching and visits use different ones (alternate strikes), so a
    taught profile is never tested on the very impacts it learned. Fewer than four are shared."""

    def __init__(self, name, source, door_type, rng):
        self.name, self.type, self.source = name, door_type, source
        h = modal(door_type, rng)
        self.units = []
        for u in strikes(source):
            dry = np.pad(u, (0, len(h) // 2))
            wet = signal.fftconvolve(u, h)[: len(dry)]
            wet *= np.linalg.norm(u) / max(1e-9, np.linalg.norm(wet))
            self.units.append(0.5 * dry + 0.5 * wet[: len(dry)])
        self.apart = len(self.units) >= 4
        self.teaching = self.units[0::2] if self.apart else self.units
        self.visiting = self.units[1::2] if self.apart else self.units

    def strike(self, units, j, rng):
        u = units[j % len(units)]
        # A few recordings give one clean strike only; vary it so no two knocks are identical.
        stretch = rng.uniform(0.98, 1.02)
        n = int(len(u) * stretch)
        return np.interp(np.arange(n) / stretch, np.arange(len(u)), u)


class Path_:
    """How the door reaches the phone at one level: room response, muffling, loudness."""

    def __init__(self, level, ir, rng):
        self.level = level
        direct, cut, peak, self.ebr = LEVELS[level]
        self.peak = db(peak)
        at = int(np.argmax(np.abs(ir)))
        h = ir[max(0, at - 24) : at + 8000].copy()
        h *= np.exp(-np.arange(len(h)) / 4200)
        self.h = h / max(1e-9, np.linalg.norm(h))
        self.direct = direct
        self.sos = signal.butter(2, cut * rng.uniform(0.9, 1.1), fs=RATE, output="sos")

    def __call__(self, y):
        wet = signal.fftconvolve(y, self.h)[: len(y)]
        return signal.sosfilt(self.sos, self.direct * y + (1 - self.direct) * wet)


class Beds:
    def __init__(self, split, rows, rng):
        self.rng = rng
        half = 0 if split == "dev" else 1
        self.beds = {}
        for name in ("DKITCHEN", "DLIVING"):
            x = load(DATA / "demand" / name / "ch01.wav")
            n = len(x) // 2
            self.beds[name.lower()] = x[half * n : (half + 1) * n]
        for name, key in (("fridge", "145084"), ("fan", "350288"), ("rain", "54964"), ("traffic", "251626")):
            self.beds[name] = load(DATA / "m5/audio" / (key + ".wav"))
        speech = [r["id"] for r in rows if r["category"] == "speech"]
        music = [r["id"] for r in rows if r["category"] == "music"]
        tv = []
        total = 0
        while total < RATE * 300:
            a, b = clip(speech[rng.integers(len(speech))]), clip(music[rng.integers(len(music))])
            n = max(len(a), len(b))
            mixed = np.resize(a, n) / max(1e-6, np.std(a)) + 0.5 * np.resize(b, n) / max(1e-6, np.std(b))
            tv.append(mixed)
            total += n
        self.beds["tv"] = signal.sosfilt(
            signal.butter(2, [150, 4000], btype="bandpass", fs=RATE, output="sos"), np.concatenate(tv)
        )
        self.names = sorted(self.beds)

    def take(self, n, rms, name=None, rng=None):
        rng = rng or self.rng
        name = name or self.names[rng.integers(len(self.names))]
        x = self.beds[name]
        start = rng.integers(len(x))
        y = x[(start + np.arange(n)) % len(x)]
        y = y / max(1e-9, np.sqrt(np.mean(y**2))) * rms
        return y + 1e-5 * rng.standard_normal(n), name


def burst(kind, rng):
    """Onset times (s) and per-knock force (dB) for a knock pattern."""
    even = lambda n, gap: [i * gap for i in range(n)]
    force = lambda n: list(rng.uniform(-2, 2, n))
    if kind == "single":
        return [0.0], force(1)
    if kind == "double":
        return [0.0, rng.uniform(0.15, 0.30)], force(2)
    if kind in ("three", "four", "five"):
        n = {"three": 3, "four": 4, "five": 5}[kind]
        return even(n, rng.uniform(0.22, 0.50)), force(n)
    if kind == "slow3":
        gaps = rng.uniform(1.0, 3.0, 2)
        return [0.0, gaps[0], gaps[0] + gaps[1]], force(3)
    if kind == "haircut":
        beat = rng.uniform(0.25, 0.34)
        return [beat * b for b in (0, 1, 1.5, 2, 3, 5, 6)], force(7)
    if kind.startswith("repeat"):
        wait = float(kind[6:])
        gap = rng.uniform(0.25, 0.40)
        first = even(3, gap)
        again = [first[-1] + wait + t for t in even(3, gap)]
        return first + again, force(6)
    if kind == "soft3":
        return even(3, rng.uniform(0.25, 0.50)), [v - 10 for v in force(3)]
    if kind == "softfirst":
        return even(3, rng.uniform(0.25, 0.50)), [rng.uniform(-11, -9), *force(2)]
    raise ValueError(kind)


def knock_track(door, times, forces, rng, teaching=False):
    n = int((times[-1] + 0.8) * RATE)
    y = np.zeros(n)
    units = door.teaching if teaching else door.visiting
    order = rng.permutation(len(units))
    for j, (t, f) in enumerate(zip(times, forces)):
        u = door.strike(units, order[j % len(order)], rng) * db(f)
        at = int(t * RATE)
        y[at : at + len(u)] += u[: n - at]
    return y


def bell_track(key, count, rng):
    x = clip(key)
    loud = np.flatnonzero(np.abs(x) >= 0.07 * np.abs(x).max())
    x = x[loud[0] : loud[-1] + 1][: RATE * 3]
    if count == 1:
        return x.copy(), [0.0]
    gap = np.zeros(int(rng.uniform(1.0, 2.0) * RATE))
    return np.r_[x, gap, x], [0.0, (len(x) + len(gap)) / RATE]


def attack_power(y, times, forces):
    """Mean power of the 50 ms after each knock, corrected to a normal-strength knock."""
    return float(
        np.mean([np.mean(y[int(t * RATE) : int(t * RATE) + 800] ** 2) / db(f) ** 2 for t, f in zip(times, forces)])
    )


class Writer:
    def __init__(self, out, split, seed):
        self.out, self.split = Path(out), split
        self.secret = str(seed)
        (self.out / "audio").mkdir(parents=True, exist_ok=True)
        (self.out / "takes").mkdir(exist_ok=True)
        self.manifest = open(self.out / "manifest.jsonl", "w")
        self.truth = open(self.out / "truth.jsonl", "w")
        self.seconds = 0.0

    def save(self, path, y):
        y = np.clip(y, -0.99, 0.99)
        sf.write(path, np.rint(y * 32767).astype(np.int16), RATE, subtype="PCM_16")

    def clip(self, name, y, takes, **truth):
        # Opaque ids, so a file name says nothing about what is in it.
        key = hashlib.sha256(f"{self.secret}/{name}".encode()).hexdigest()[:12]
        self.save(self.out / "audio" / (key + ".wav"), y)
        self.seconds += len(y) / RATE
        self.manifest.write(json.dumps({"id": key, "wav": f"audio/{key}.wav", "takes": takes}) + "\n")
        self.truth.write(json.dumps({"id": key, "name": name, "duration": round(len(y) / RATE, 3), **truth}) + "\n")


def split_rows(split, rows):
    mine = [r for r in rows if r["split"] == POOL[split]]
    with open(ROOT / "model/m3-door-audit.csv", encoding="utf8") as f:
        rejected = {r["id"] for r in csv.DictReader(f) if r["kind"] == "knock" and r["source_ok"] == "0"}
    knocks = [
        r
        for r in mine
        if r["category"] == "knock"
        and r["id"] not in rejected
        and r["uploader"] not in CALIBRATION_UPLOADERS
        and r["id"] not in REAL["dev"] + REAL["test"]
        and not re.search(NOT_A_KNOCK, r["title"], re.I)
        and strikes(r["id"])
    ]
    return mine, knocks


def doors_for(split, knocks, rng):
    """Door instances, taking uploaders in turn so one prolific uploader cannot dominate."""
    by_uploader = {}
    for r in knocks:
        by_uploader.setdefault(r["uploader"], []).append(r)
    for v in by_uploader.values():
        rng.shuffle(v)
        v.sort(key=lambda r: -min(4, len(strikes(r["id"]))))
    order = sorted(by_uploader)
    rng.shuffle(order)
    doors = {t: [] for t in DOORS}
    turn = 0
    for index in range(12):
        for door_type in DOORS:
            uploader = order[turn % len(order)]
            pool = by_uploader[uploader]
            source = pool[(turn // len(order)) % len(pool)]
            doors[door_type].append(Door(f"{door_type}-{index}", source["id"], door_type, rng))
            turn += 1
    return doors


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("split", choices=POOL)
    parser.add_argument("out")
    parser.add_argument("--seed", type=int)
    parser.add_argument("--seed-file")
    args = parser.parse_args()
    if args.seed_file:
        seed = int(Path(args.seed_file).read_text())
    elif args.split == "dev":
        seed = args.seed or 7001
    else:
        parser.error("the test split needs --seed-file")
    rng = np.random.default_rng(seed)
    rows, knocks = split_rows(args.split, ledger())
    doors = doors_for(args.split, knocks, rng)
    irs = [clip(r["id"]) for r in rows if r["category"] == "rir"]
    bells = [r["id"] for r in rows if r["category"] == "doorbell"]
    beds = Beds(args.split, rows, rng)
    paths = {name: [Path_(name, ir, rng) for ir in irs] for name in LEVELS}
    w = Writer(args.out, args.split, seed)

    # ---- teaching examples: three takes of three knocks, per door and level, in a quiet room ----
    taught = {}

    def takes_for(door, level):
        key = (door.name, level)
        if key not in taught:
            path = paths[level][doors[door.type].index(door) % len(irs)]
            quiet = beds.names[doors[door.type].index(door) % len(beds.names)]
            files = []
            for take in range(3):
                times, forces = burst("three", rng)
                dry = knock_track(door, times, forces, rng, teaching=True)
                y = path(np.r_[np.zeros(RATE), dry, np.zeros(RATE)])
                gain = path.peak / max(1e-9, np.abs(y).max())
                y *= gain
                power = attack_power(y[RATE:], times, forces)
                bg, _ = beds.take(len(y), math.sqrt(power) * db(-20), quiet)
                start = RATE - 1600
                end = RATE + int((times[-1] + 0.45) * RATE)
                name = hashlib.sha256(f"{seed}/take/{door.name}/{level}/{take}".encode()).hexdigest()[:12]
                w.save(w.out / "takes" / (name + ".wav"), (y + bg)[start:end])
                files.append(f"takes/{name}.wav")
            taught[key] = (files, path)
        return taught[key]

    def place(sound, level_power, bed_name=None):
        """Lay a prepared foreground into a background at the level's ratio."""
        lead = int(rng.uniform(LEAD, LEAD + 1.5) * RATE)
        y = np.r_[np.zeros(lead), sound, np.zeros(int(TAIL * RATE))]
        bg, name = beds.take(len(y), math.sqrt(level_power), bed_name)
        return y + bg, lead / RATE, name

    # ---- visits ----
    for pattern in PATTERNS:
        for level in VISIT_LEVELS:
            for door_type in DOORS:
                for n in range(VISITS_PER_CELL):
                    pool = doors[door_type]
                    door = pool[(PATTERNS.index(pattern) * VISITS_PER_CELL + n) % len(pool)]
                    takes, path = takes_for(door, level)
                    times, forces, bell_times = [], [], []
                    if pattern.startswith("bell"):
                        dry, bell_times = bell_track(bells[rng.integers(len(bells))], int(pattern[-1]), rng)
                        y = path(np.r_[dry, np.zeros(RATE // 2)])
                        y *= path.peak / max(1e-9, np.abs(y).max())
                        active = y[np.abs(y) >= 0.1 * np.abs(y).max()]
                        power = float(np.mean(active**2))
                    else:
                        times, forces = burst("three" if pattern == "knock_bell" else pattern, rng)
                        dry = knock_track(door, times, forces, rng)
                        y = path(dry)
                        # Loudness is set by what a normal-strength knock would reach.
                        normal = path(knock_track(door, [0.0], [0.0], rng))
                        gain = path.peak / max(1e-9, np.abs(normal).max())
                        y *= gain
                        power = attack_power(y, times, forces)
                        if pattern == "knock_bell":
                            ring, _ = bell_track(bells[rng.integers(len(bells))], 1, rng)
                            ring = path(np.r_[ring, np.zeros(RATE // 2)])
                            ring *= path.peak / max(1e-9, np.abs(ring).max())
                            at = int((times[-1] + rng.uniform(2.0, 4.0)) * RATE)
                            both = np.zeros(max(len(y), at + len(ring)))
                            both[: len(y)] += y
                            both[at : at + len(ring)] += ring
                            y, bell_times = both, [at / RATE]
                    audio, lead, bed = place(y, power / db(path.ebr) ** 2)
                    onsets = [round(lead + t, 3) for t in times]
                    w.clip(
                        f"visit/{pattern}/{level}/{door_type}/{n}",
                        audio,
                        takes,
                        set="visit",
                        pattern=pattern,
                        level=level,
                        door_type=door_type,
                        door=door.name,
                        source=door.source,
                        strikes_shared_with_teaching=not door.apart,
                        bed=bed,
                        onsets=onsets,
                        bell_onsets=[round(lead + t, 3) for t in bell_times],
                    )

    # ---- confusers on their own ----
    by_kind = {}
    for r in rows:
        by_kind.setdefault(r["category"], []).append(r["id"])

    def pick(*kinds):
        pool = [k for kind in kinds for k in by_kind.get(kind, [])]
        return clip(pool[rng.integers(len(pool))])

    def segment(x, seconds):
        n = int(seconds * RATE)
        if len(x) <= n:
            return x.copy()
        # The loudest stretch, so the clip holds the event and not its silence.
        power = np.convolve(x**2, np.ones(1600), "same")
        at = max(0, min(len(x) - n, int(np.argmax(power)) - n // 3))
        return x[at : at + n].copy()

    def walk():
        """Footsteps at a regular pace, growing louder: strikes from one footsteps recording."""
        pool = by_kind["footsteps"]
        for _ in range(20):
            units = strikes(pool[rng.integers(len(pool))])
            if len(units) >= 3:
                break
        pace, count = rng.uniform(0.45, 0.65), int(rng.integers(6, 13))
        y = np.zeros(int((count * pace + 0.6) * RATE))
        for j in range(count):
            u = units[rng.integers(len(units))] * db(-9 + 9 * j / count + rng.uniform(-2, 2))
            at = int((j * pace + rng.uniform(-0.03, 0.03)) * RATE)
            at = max(0, at)
            y[at : at + len(u)] += u[: len(y) - at]
        return y

    def confuser(kind):
        if kind == "footsteps":
            return segment(pick("footsteps"), 8)
        if kind == "footsteps_walk":
            return walk()
        if kind == "door_close":
            return segment(pick("door"), 6)
        if kind == "cupboard":
            return segment(pick("cupboard"), 6)
        if kind == "dishes":
            return segment(pick("cutlery", "kitchen"), 8)
        if kind == "table_tap":
            return segment(pick("surface_tap"), 6)
        if kind == "phone_down":
            return segment(pick("phone_contact"), 4)
        if kind == "speech":
            return segment(pick("speech"), 10)
        if kind == "tv":
            return beds.take(RATE * 10, 0.1, "tv")[0]
        if kind == "music":
            return segment(pick("music"), 10)
        if kind == "typing":
            return segment(pick("typing"), 8)
        if kind == "bang":
            for _ in range(20):
                pool = by_kind["door"] + by_kind["hammer"]
                units = strikes(pool[rng.integers(len(pool))])
                if units:
                    return np.pad(units[0], (0, RATE // 4))
        raise ValueError(kind)

    all_doors = [d for pool in doors.values() for d in pool]
    for kind in CONFUSERS_ALONE:
        for level in ("near", "hall", "seat12"):
            for n in range(5):
                path = paths[level][n % len(irs)]
                y = confuser(kind)
                if kind not in ("tv", "speech", "music"):
                    y = path(np.r_[y, np.zeros(RATE // 2)])
                y = y * (path.peak / max(1e-9, np.abs(y).max()))
                loud = y[np.abs(y) >= 0.2 * np.abs(y).max()]
                audio, _, bed = place(y, float(np.mean(loud**2)) / db(path.ebr) ** 2)
                door = all_doors[rng.integers(len(all_doors))]
                w.clip(
                    f"confuser/{kind}/{level}/{n}",
                    audio,
                    takes_for(door, level)[0],
                    set="confuser",
                    category=kind,
                    level=level,
                    bed=bed,
                )

    # ---- household audio: three hours, five minutes at a time ----
    mix = {
        "speech": 18, "tv": 6, "dishes": 15, "cupboard": 10, "door_close": 8, "footsteps": 7,
        "footsteps_walk": 6, "table_tap": 10, "phone_down": 6, "typing": 7, "music": 5, "bang": 2,
    }
    kinds = list(mix)
    odds = np.array([mix[k] for k in kinds], float)
    odds /= odds.sum()
    for index in range(36):
        y, bed = beds.take(RATE * 300, db(rng.uniform(-48, -32)))
        at = rng.uniform(3, 8)
        events = []
        while at < 285:
            kind = kinds[rng.choice(len(kinds), p=odds)]
            e = confuser(kind)
            path = paths[("near", "hall", "seat12")[rng.integers(3)]][rng.integers(len(irs))]
            if kind not in ("tv", "speech", "music"):
                e = path(e)
            e = e * (db(rng.uniform(-30, -3)) / max(1e-9, np.abs(e).max()))
            start = int(at * RATE)
            e = e[: len(y) - start]
            y[start : start + len(e)] += e
            events.append({"t": round(at, 2), "end": round(at + len(e) / RATE, 2), "kind": kind})
            at += len(e) / RATE + rng.uniform(3, 15)
        door = all_doors[rng.integers(len(all_doors))]
        w.clip(f"household/{index}", y, takes_for(door, "seat12")[0], set="household", bed=bed, events=events)

    # ---- real recordings made at a distance from a real door ----
    with open(ROOT / "model/metrics/m51-real-ebr.csv", encoding="utf8") as f:
        marks = {}
        for r in csv.DictReader(f):
            marks.setdefault(r["id"], []).append(int(r["start_sample"]) / RATE)
    for key in REAL[args.split]:
        x = load(DATA / "m51/reality" / (key + ".wav"))
        quiet = float(np.percentile([np.mean(x[i : i + 800] ** 2) for i in range(0, len(x) - 800, 800)], 15))
        y = np.r_[np.zeros(int(LEAD * RATE)), x, np.zeros(int(TAIL * RATE))]
        noise, _ = beds.take(len(y), math.sqrt(max(quiet, 1e-9)), "fan")
        y[: int(LEAD * RATE)] += noise[: int(LEAD * RATE)]
        y[-int(TAIL * RATE) :] += noise[-int(TAIL * RATE) :]
        times = [round(LEAD + t, 3) for t in marks[key]]
        door = all_doors[rng.integers(len(all_doors))]
        w.clip(f"real/{key}", y, [], set="real", source=key, onsets=times, bell_onsets=[])

    print(f"{args.split}: {w.seconds / 3600:.2f} h of audio, {len(knocks)} knock recordings from "
          f"{len({r['uploader'] for r in knocks})} uploaders, {len(taught)} taught door/level sets")


if __name__ == "__main__":
    main()
