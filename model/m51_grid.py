"""Frozen source partition, profile enrollment and common query schedule for all M5.1 systems."""

import json
from functools import lru_cache

import numpy as np
import soundfile as sf

from m5_scenes import (
    DATA,
    ROOT,
    BEDS,
    LOSSES,
    RATE,
    series,
    teaching,
    knock_source,
    tonal_source,
    mix,
    audited_knocks,
    additional,
    waveform,
    BY_ID,
)
from reference.v5.trainer import train
from reference import listener_v4 as v4

GRID = (0, 3, 6, 12, 18)
CACHE = DATA / "m51"
CACHE.mkdir(exist_ok=True)


@lru_cache(None)
def enrollment(name, loss):
    all_series = series()
    kind, keys = all_series[name]
    path = 164887 + list(all_series).index(name) % 2
    takes = teaching(keys[:3], kind, loss, path)
    return takes, train(takes, kind), [v4.template(x, kind == "knock") for x in takes]


def negatives(split, include_speech=True):
    src = "val" if split == "dev" else "test"
    rows = [
        r
        for r in json.loads((DATA / f"m2/{src}.json").read_text())
        if r["role"] in ("reel", "extra", "field")
    ]
    if split == "dev" and include_speech:
        rows.extend(json.loads((CACHE / "speech.json").read_text()))
    elif split == "test":
        rows.extend(
            r
            for r in json.loads((DATA / "m2/tv.json").read_text())
            if r["id"].split("_")[2] > "220110"
        )
    if split == "test":
        for name, ids in (
            ("other-doors", ["151088", "151889", "413270", "318614", "389798", "419089"]),
            ("keys-chair", ["146335", "151892"]),
            ("handling", ["223505", "223506", "343426", "428634"]),
        ):
            parts = []
            for i, k in enumerate(ids):
                if name == "other-doors":
                    parts.append(
                        mix(
                            knock_source(k, 3, "irregular", np.random.default_rng(i)),
                            "knock",
                            35,
                            6,
                            "fridge",
                            i,
                        )
                    )
                elif name == "keys-chair":
                    parts.append(additional(k))
                else:
                    parts.append(waveform(k))
            path = CACHE / (name + ".wav")
            if not path.exists():
                sf.write(path, np.concatenate(parts), RATE, subtype="FLOAT")
            offsets = np.cumsum([0] + [len(part) for part in parts[:-1]])
            rows.append(
                dict(
                    path=str(path.relative_to(DATA)),
                    role=name,
                    n=sum(map(len, parts)),
                    segments=[[int(offset), k, False] for offset, k in zip(offsets, ids)],
                    id=name,
                )
            )
    return rows


def queries(split, ebrs=GRID, single_only=False):
    # A held-out take belongs to one partition across every rendition and enrollment.
    # The 4-take mark646 series has only one query, reserved for final test.
    groups = series()
    used = {k for _, ks in groups.values() for k in ks}
    extra = [k for k in audited_knocks() if k not in used]
    for i, (name, (kind, keys)) in enumerate([*groups.items(), ("generic-only", ("knock", extra))]):
        if single_only and (kind != "knock" or name == "generic-only"):
            continue
        for q, key in enumerate(keys if name == "generic-only" else keys[3:]):
            if ("test" if q % 2 == 0 else "dev") != split:
                continue
            if kind == "knock":
                variants = ["1"] if single_only else ["matched", "2", "3", "4", "5", "6"]
            elif name == "lever":
                variants = ["single", "double", "held", "cut"]
            else:
                variants = [["single", "double", "held", "cut"][(q // 2 + i) % 4]]
            for j, variant in enumerate(variants):
                # Cross all paths for the small door/bell series; balance alarm paths by take.
                losses = LOSSES if not name.startswith("alarm-") else [LOSSES[(q // 2 + i) % 3]]
                for loss in losses:
                    di = LOSSES.index(loss)
                    seed = 510000 + i * 10000 + q * 120 + j * 4 + di
                    rng = np.random.default_rng(seed)
                    if kind == "knock":
                        count = 3 if variant == "matched" else int(variant)
                        gap = (
                            "0.30"
                            if variant == "matched"
                            else ["0.10", "0.30", "0.65", "1.20", "irregular"][(q + j + di) % 5]
                        )
                        force = 0 if variant == "matched" else [-10, 10, None][(q + j + di) % 3]
                        st = knock_source(key, count, gap, rng, force)
                    else:
                        st = tonal_source(key, variant)
                        gap, force = "", ""
                    bed = BEDS[(i + q + j + di) % 5]
                    for ebr in ebrs:
                        x = mix(st, kind, loss, ebr, bed, seed, 164887 + i % 2)
                        meta = dict(
                            name=name,
                            kind=kind,
                            source=key,
                            variant=variant,
                            loss=loss,
                            ebr=ebr,
                            gap=gap,
                            force=force,
                            bed=bed,
                            n=len(x),
                            start=int(st[1][1 if kind == "knock" and not single_only else 0]),
                            end=min(len(x), int(st[2] + 1.9 * RATE)),
                        )
                        yield meta, x


def audit():
    dev, test = negatives("dev"), negatives("test")

    def sources(rows):
        return {s[1] for r in rows for s in r.get("segments", [])}

    assert not sources(dev).intersection(sources(test))
    assert not {r["path"] for r in dev}.intersection(r["path"] for r in test)
    rows = [
        dict(split=s, path=r["path"], role=r["role"], samples=r["n"])
        for s, reels in [("dev", dev), ("test", test)]
        for r in reels
    ]
    from m5_evaluate import write

    write("m51-negative-partition.csv", rows)
    for s, reels in [("dev", dev), ("test", test)]:
        print(s, len(reels), sum(r["n"] for r in reels) / RATE / 3600)


if __name__ == "__main__":
    audit()
