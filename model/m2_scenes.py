"""Receiver-referenced mixtures with distinct source attacks and disjoint uploaders."""

import csv
import json
import math
import re
import sys
from functools import lru_cache
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
import numpy as np
import soundfile as sf
from scipy import signal
from dataset import DATA, RATE, POS, N, normalized, filter_at, fragment, room, target


def sources():
    rows = []
    for name in (
        "sources.csv",
        "sources-m2.csv",
        "sources-m2-catalog.csv",
        "sources-m2-kaggle.csv",
    ):
        with (ROOT / name).open(encoding="utf8") as f:
            rows.extend(csv.DictReader(f))
    for field in ("id", "uploader", "sha256"):
        split = {}
        for r in rows:
            key = r[field].casefold()
            if split.setdefault(key, r["split"]) != r["split"]:
                raise ValueError("split overlap in " + field)
    with (ROOT / "m2-label-review.csv").open(encoding="utf8") as f:
        corrections = {r["id"]: r["category"] for r in csv.DictReader(f)}
    for r in rows:
        kind = corrections.get(r["id"], r["category"])
        if kind == "wood_impact":
            for pattern, category in [
                (r"marimba|maraca|cymbal|snare|tambourine|drumstick|braaaam", "music"),
                (
                    r"hammer|axe |chopping|woodcutting|wood cutting|gavel|striking a nail|impact_drill",
                    "hammer",
                ),
                (r"fork|saucepan|sauacepan|spoon|knife|besteck", "kitchen"),
                (r"desk|table|bench|glass|bottle|key on wood", "surface_tap"),
                (r"handles|door open|chest hitting", "door"),
                (r"scuttling", "footsteps"),
                (r"water sounds", "water"),
                (r"punching a door|doorhit", "knock"),
            ]:
                if re.search(pattern, r["title"], re.I):
                    kind = category
                    break
        r["category"] = kind
    return [r for r in rows if r["category"] != "exclude"]


@lru_cache(maxsize=192)
def audio(key, filename=None):
    path = DATA / "m2/audio" / filename if filename else DATA / "fsd50k" / (key + ".wav")
    with sf.SoundFile(path) as f:
        sr = f.samplerate
        x = f.read(min(len(f), 120 * sr), dtype="float32", always_2d=True).mean(axis=1)
    g = math.gcd(sr, RATE)
    y = signal.resample_poly(x, RATE // g, sr // g)
    return y - y.mean()


def read(r):
    return audio(r["id"], r.get("filename"))


@lru_cache(maxsize=500)
def attacks(key, filename):
    x = audio(key, filename)
    e = np.max(np.abs(np.pad(x, (160, 160 - len(x) % 160))).reshape(-1, 160), axis=1)
    peaks = (
        signal.find_peaks(
            np.r_[0, e, 0], height=0.13 * e.max(), prominence=0.08 * e.max(), distance=12
        )[0]
        - 1
    )
    units = []
    for p in peaks[np.argsort(-e[peaks])[:16]]:
        crest = max(0, (p - 1) * 160)
        start = max(0, crest - 800)
        quiet = np.flatnonzero(np.abs(x[start : crest + 1]) < 0.07 * e[p])
        start += int(quiet[-1]) if len(quiet) else 0
        # Walk forward from the quiet sample to the leading edge.
        above = np.flatnonzero(np.abs(x[start : crest + 320]) > 0.09 * e[p])
        if len(above):
            start += int(above[0])
        units.append((start, normalized(x[start : start + 1920].copy())))
    return units


def mixture(row, rows, seed, attenuation, snr, fixed_noise=False, intact=False, synthetic=False):
    rng = np.random.default_rng(seed)
    kind = row["category"]
    subset = [r for r in rows if r["split"] == row["split"]]
    bgrows = [r for r in subset if r["category"] not in (*POS, "rir", "wood_impact")]
    irrows = [r for r in subset if r["category"] == "rir"]
    donors = []
    if intact:
        source = normalized(read(row))
        active = np.flatnonzero(np.abs(source) > 0.04)
        source = source[active[0] : active[-1] + 1]
        start = RATE
        end = start + len(source)
        y = np.pad(source, (start, RATE))
        marks = [start]
    elif kind == "doorbell":
        if synthetic:
            f = rng.uniform(340, 1450)
            notes = [f] if rng.random() < 0.25 else [f, f * rng.choice([0.75, 0.8, 0.84, 0.89])]
            chime = np.zeros(2 * RATE)
            offset = 0
            for freq in notes:
                t = np.arange(len(chime) - offset) / RATE
                for ratio in (
                    1,
                    rng.uniform(1.8, 2.6),
                    rng.uniform(2.8, 4.6),
                    rng.uniform(4.6, 6.1),
                ):
                    chime[offset:] += (
                        np.sin(2 * np.pi * freq * ratio * t + rng.uniform(-np.pi, np.pi))
                        * np.exp(-t * rng.uniform(2, 9) * ratio)
                        / ratio
                    )
                offset += int(rng.uniform(0.25, 0.62) * RATE)
            source = normalized(chime)
        else:
            source = read(row)
            if row["split"] == "train":
                speed = round(rng.uniform(0.83, 1.18) * 100)
                source = signal.resample_poly(source, 100, speed)
        y, start, end, marks = target(source, kind, rng)
    else:
        count = int(rng.integers(2, 6))
        anchor = attacks(row["id"], row.get("filename"))
        units = [(row["id"], *anchor[i]) for i in rng.permutation(len(anchor))[:count]]
        # Prefer different actual hits on the same door. Fill short recordings
        # without replacement using distinct recordings in the same partition.
        pool = [r for r in subset if r["category"] == "knock" and r["id"] != row["id"]]
        if len(units) < count:
            for idx in rng.permutation(len(pool)):
                r = pool[idx]
                options = attacks(r["id"], r.get("filename"))
                if options:
                    units.append((r["id"], *options[rng.integers(len(options))]))
                if len(units) == count:
                    break
        if row["split"] == "train" and len(units) >= 3 and rng.random() < 0.22:
            wood = [r for r in subset if r["category"] == "wood_impact"]
            r = wood[rng.integers(len(wood))]
            choices = attacks(r["id"], r.get("filename"))
            if choices:
                units[-1] = (r["id"], *choices[rng.integers(len(choices))])
        y = np.zeros(N)
        start = int(rng.uniform(0.8, 1.45) * RATE)
        t = start
        tempo = rng.uniform(0.16, 0.43)
        marks = []
        for key, offset, u in units:
            if t >= N:
                break
            u = u[: N - t]
            marks.append(t)
            donors.append([key, int(offset)])
            gain = rng.uniform(0.42, 1)
            taper = np.minimum(1, np.arange(len(u))[::-1] / 160)
            y[t : t + len(u)] += gain * u * taper
            end = t + len(u)
            t += int(RATE * np.clip(tempo * rng.lognormal(0, 0.27), 0.105, 0.64))
    bg = bgrows[rng.integers(len(bgrows))]
    ir = irrows[rng.integers(len(irrows))]
    wet = room(y, read(ir), rng)
    # Direct and room paths are held fixed throughout both sweeps. Dry close
    # is an independent control. One linear phone response acts on both stems.
    fg = y if attenuation == 0 and not fixed_noise else wet
    hp, lp = rng.uniform(65, 130), rng.uniform(4800, 7200)

    def mic(z):
        return filter_at(filter_at(z, hp, "highpass"), lp, "lowpass")

    fg = normalized(mic(fg)) * 10 ** (-attenuation / 20) * 0.55
    noise = mic(fragment(read(bg), len(fg), rng))
    # Keep an ambient floor in silent stretches of intermittent confusers.
    floor = rng.normal(0, 1, len(fg))
    noise += floor * max(1e-5, 0.06 * np.sqrt(np.mean(noise**2)))
    if intact:
        mask = np.abs(fg) > 0.04 * np.max(np.abs(fg))
    else:
        mask = np.zeros(len(fg), bool)
        width = 800 if kind != "doorbell" else min(8000, end - start)
        for t in marks:
            mask[t : t + width] = True
    power = np.mean(fg[mask] ** 2)
    actual_snr = snr + (20 - attenuation if fixed_noise else 0)
    noise *= np.sqrt(power / max(1e-20, np.mean(noise[mask] ** 2))) * 10 ** (-actual_snr / 20)
    measured = 10 * np.log10(power / max(1e-20, np.mean(noise[mask] ** 2)))
    mix = fg + noise
    mix *= min(1, 0.94 / max(1e-10, np.max(np.abs(mix))))
    x = (np.floor(mix * 32768) / 32768).astype("float32")
    return x, dict(
        start=start,
        end=end,
        marks=marks,
        donors=donors,
        bg=bg["id"],
        rir=ir["id"],
        measured_snr=round(float(measured), 5),
    )


def build(split):
    rows = sources()
    folder = DATA / "m2" / split
    folder.mkdir(parents=True, exist_ok=True)
    index = []

    def write(x, r, role, condition, a=None, s=None, **meta):
        path = folder / f"{len(index):06}.wav"
        sf.write(path, x, RATE, subtype="PCM_16")
        index.append(
            dict(
                path=str(path.relative_to(DATA)),
                split=split,
                role=role,
                kind=r["category"],
                id=r["id"],
                condition=condition,
                attenuation=a,
                snr=s,
                n=len(x),
                **meta,
            )
        )

    for r in rows:
        if r["split"] != split:
            continue
        kind = r["category"]
        if kind not in POS:
            if split == "train" and kind not in {"rir", "wood_impact"}:
                x = read(r)
                rng = np.random.default_rng(int(r["id"]))
                for i in range(2):
                    y = normalized(fragment(x, N, rng)) * 10 ** rng.uniform(-2.2, -0.2)
                    if i:
                        noise_rows = [
                            v
                            for v in rows
                            if v["split"] == split
                            and v["category"] not in (*POS, "wood_impact", "rir")
                        ]
                        ir_rows = [
                            v for v in rows if v["split"] == split and v["category"] == "rir"
                        ]
                        y = room(y, read(ir_rows[rng.integers(len(ir_rows))]), rng)
                        noise = normalized(
                            fragment(read(noise_rows[rng.integers(len(noise_rows))]), N, rng)
                        )
                        y += rng.uniform(0.05, 0.5) * np.max(np.abs(y)) * noise
                        y = normalized(y) * 10 ** rng.uniform(-2.1, -0.2)
                    write(y, r, "neg", "source")
            continue
        seed = int(r["id"]) * 8011
        if split == "train":
            rng = np.random.default_rng(seed)
            count = {"knock": 8, "doorbell": 24, "wood_impact": 1}[kind]
            configs = [("train", 0, 30, 0)] + [
                ("train", rng.uniform(7, 35), rng.uniform(-6, 24), i + 1) for i in range(count)
            ]
        elif split == "val":
            configs = [("close", 0, 30, 0), ("snr", 20, 10, 0), ("snr", 20, 5, 0)]
        else:
            configs = (
                [("close", 0, 30, 0)]
                + [("snr", 20, s, 0) for s in [20, 15, 10, 5, 0, -5]]
                + [("level", a, 10, 0) for a in [0, 10, 20, 28, 40]]
            )
        for condition, a, s, i in configs:
            synth = split == "train" and kind == "doorbell" and i % 6 == 5
            x, meta = mixture(r, rows, seed + i, a, s, condition == "level", synthetic=synth)
            meta["synthetic_bell"] = synth
            write(x, r, "pos", condition, a, s, **meta)
        if kind in POS:
            x = read(r)
            write(
                np.pad(x, (RATE, RATE)),
                r,
                "native",
                "original",
                start=RATE,
                end=RATE + len(x),
                marks=[],
            )
            if split != "train":
                x, meta = mixture(r, rows, seed, 20, 5, intact=True)
                write(x, r, "pos", "intact", 20, 5, **meta)
    # Same M1 long negatives. Also use all newly acquired negative recordings
    # in unmodified source order, carrying cooldown across joins per category.
    if split != "train":
        for r in json.loads((DATA / "scenes.json").read_text()):
            if r["split"] == split and r["role"] in {"reel", "field"}:
                index.append(dict(r, path=str(Path("scenes") / r["path"]), condition=r["role"]))
        for kind in sorted({r["category"] for r in rows} - set((*POS, "rir", "wood_impact"))):
            reviewed = set()
            with (ROOT / "m2-label-review.csv").open(encoding="utf8") as f:
                reviewed.update(r["id"] for r in csv.DictReader(f))
            extra = [
                r
                for r in rows
                if r["split"] == split
                and ("filename" in r or r["id"] in reviewed)
                and r["category"] == kind
            ]
            if extra:
                chunks = [read(r) for r in extra]
                offsets = np.cumsum([0] + [len(x) for x in chunks[:-1]])
                write(
                    np.clip(np.concatenate(chunks), -0.999, 0.999),
                    dict(category=kind, id=kind),
                    "extra",
                    "extra",
                    segments=[[int(t), r["id"], False] for t, r in zip(offsets, extra)],
                )
    (DATA / f"m2/{split}.json").write_text(json.dumps(index), encoding="utf8")
    print(split, len(index), flush=True)


if __name__ == "__main__":
    for split in sys.argv[1:] or ["train", "val", "test"]:
        build(split)
