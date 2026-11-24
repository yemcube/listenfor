"""Frozen M5 evaluation. Writes trial-level and continuous-replay ledgers, never modifies heads."""

import argparse
import csv
import json
from time import perf_counter, process_time
import numpy as np
import soundfile as sf

from m5_scenes import (
    ROOT,
    DATA,
    series,
    teaching,
    knock_source,
    tonal_source,
    mix,
    BEDS,
    LOSSES,
    EBRS,
    audited_knocks,
    additional,
    waveform,
    RATE,
)
from reference.v5.detector import Scorer, generic_scores
from reference.v5.frontend import Frontend, extract
from reference.v5.trainer import train


def profiles():
    result, times = {}, {}
    for i, (name, (kind, ids)) in enumerate(series().items()):
        path = 164887 + i % 2
        for loss in LOSSES:
            takes = teaching(ids[:3], kind, loss, path)
            start = perf_counter()
            result[name, loss] = train(takes, kind)
            times[name, loss] = perf_counter() - start
    return result, times


def write(name, rows):
    with (ROOT / "metrics" / name).open("w", newline="", encoding="utf8") as f:
        writer = csv.DictWriter(f, fieldnames=rows[0].keys())
        writer.writeheader()
        writer.writerows(rows)


def trial(prof, ev, g, start, end, last, single=False):
    values, alerts = Scorer(prof, single).score(ev, probability=g)
    hits = [a for a in alerts if start <= a <= end + int(1.9 * RATE)]
    return (
        int(bool(hits)),
        round((hits[0] - last) / RATE, 4) if hits else "",
        round(float(values.max(initial=0)), 6),
    )


def positives(bank):
    rows = []
    for i, (name, (kind, ids)) in enumerate(series().items()):
        for q, key in enumerate(ids[3:]):
            variants = (
                ["matched", "1", "2", "3", "4", "5", "6"]
                if kind == "knock"
                else (
                    ["single", "double", "held", "cut"]
                    if name == "lever"
                    else [["single", "double", "held", "cut"][q % 4]]
                )
            )
            for j, variant in enumerate(variants):
                for di, loss in enumerate(LOSSES):
                    for si, ebr in enumerate(EBRS):
                        # Each EBR receives the same sound, path, background segment and force pattern.
                        seed = 50000 * i + 1000 * q + 20 * j + di
                        rng = np.random.default_rng(seed)
                        count, gap, force = 0, "", ""
                        if kind == "knock":
                            count = 3 if variant == "matched" else int(variant)
                            gap = (
                                "0.30"
                                if variant == "matched"
                                else ["0.10", "0.30", "0.65", "1.20", "irregular"][(q + di + j) % 5]
                            )
                            force = 0 if variant == "matched" else [-10, 10, None][(q + di + j) % 3]
                            st = knock_source(key, count, gap, rng, force)
                        else:
                            st = tonal_source(key, variant)
                        bed = BEDS[(q + j + di + i) % len(BEDS)]
                        x = mix(st, kind, loss, ebr, bed, seed, 164887 + i % 2)
                        ev = extract(x)
                        prob = generic_scores(ev)
                        _, marks, end = st
                        for enroll, level in [("near", 0), ("seat", loss)]:
                            start = marks[1] if count >= 2 else marks[0]
                            hit, lat, peak = trial(
                                bank[name, level],
                                ev,
                                prob,
                                start,
                                end,
                                marks[-1] if count else end,
                                single=count == 1,
                            )
                            rows.append(
                                dict(
                                    profile=name,
                                    query=key.split("/")[-1],
                                    enroll=enroll,
                                    kind=kind,
                                    variant=variant,
                                    count=count,
                                    gap=gap,
                                    force="mixed" if force is None else force,
                                    loss=loss,
                                    ebr=ebr,
                                    bed=bed,
                                    hit=hit,
                                    delay_s=lat,
                                    peak=peak,
                                )
                            )
    write("m5-personal.csv", rows)


def generic():
    rows = []
    for i, key in enumerate(audited_knocks()):
        for j, count in enumerate((2, 3, 4, 5, 6)):
            gap = ["0.10", "0.30", "0.65", "1.20", "irregular"][(i + j) % 5]
            st = knock_source(key, count, gap, np.random.default_rng(1300 + i * 7 + j))
            for di, loss in enumerate(LOSSES):
                for ebr in EBRS:
                    x = mix(
                        st, "knock", loss, ebr, BEDS[(i + j + di) % 5], 17 * i + j, 164887 + i % 2
                    )
                    ev = extract(x)
                    hit, lat, peak = trial(None, ev, generic_scores(ev), st[1][1], st[2], st[1][-1])
                    rows.append(
                        dict(
                            query=key,
                            count=count,
                            gap=gap,
                            loss=loss,
                            ebr=ebr,
                            hit=hit,
                            delay_s=lat,
                            peak=peak,
                        )
                    )
    write("m5-generic.csv", rows)


def streams():
    base = json.loads((DATA / "m2/test.json").read_text()) + json.loads(
        (DATA / "m2/tv.json").read_text()
    )
    for r in base:
        if r["role"] in ("reel", "field", "extra", "tv"):
            with sf.SoundFile(DATA / r["path"]) as f:
                yield r["path"], f.blocks(blocksize=160000)
    # A different uploader/door from every enrollment. Motion data is unavailable.
    extra = []
    for i, key in enumerate(("151088", "151889", "413270", "318614", "389798", "419089")):
        st = knock_source(key, 3, "irregular", np.random.default_rng(i))
        extra.append(mix(st, "knock", 35, 6, "fridge", i))
    yield "other doors through wall", [np.concatenate(extra)]
    yield "keys on wooden table and chair", [
        np.concatenate([additional("146335"), np.zeros(RATE), additional("151892")])
    ]
    yield "handled and tapped phones", [
        np.concatenate([waveform(k) for k in ("223505", "223506", "343426", "428634")])
    ]


def negatives(bank):
    rows, n, impacts, tones, elapsed = [], 0, 0, 0, 0.0
    for label, blocks in streams():
        front = Frontend()
        heads = {("generic", 0): Scorer(), **{k: Scorer(v) for k, v in bank.items()}}
        counts = dict.fromkeys(heads, 0)
        samples = 0
        for x in blocks:
            start = process_time()
            ev = front.push(x)
            g = generic_scores(ev)
            for k, head in heads.items():
                _, alerts = head.score(ev, probability=g)
                counts[k] += len(alerts)
                if k == ("generic", 0):
                    elapsed += process_time() - start
            samples += len(x)
            impacts += int(ev.impact.sum())
            tones += int((~ev.impact).sum())
        n += samples
        for (name, loss), count in counts.items():
            rows.append(
                dict(stream=label, profile=name, teach_loss=loss, samples=samples, alerts=count)
            )
    write("m5-negative.csv", rows)
    print(
        "negative audio samples, candidates, generic+front CPU seconds",
        n,
        impacts,
        tones,
        elapsed,
        flush=True,
    )
    (ROOT / "metrics/m5-compute.json").write_text(
        json.dumps(dict(samples=n, impacts=impacts, tonal=tones, cpu_s=elapsed), indent=2) + "\n"
    )


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("part", choices=["personal", "generic", "negative"])
    part = ap.parse_args().part
    if part == "generic":
        generic()
    else:
        bank, times = profiles()
        if part == "personal":
            write(
                "m5-training-time.csv",
                [dict(profile=k, loss=l, seconds=t) for (k, l), t in times.items()],
            )
            positives(bank)
        else:
            negatives(bank)
