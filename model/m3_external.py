"""External eval only. Keep ESC provenance and anonymized alarm patterns explicit."""

import csv
import hashlib
import io
import json
import math
import re
import sys
import zipfile
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.parse import unquote

import numpy as np
import soundfile as sf
from scipy import signal
from threadpoolctl import threadpool_limits
from m2_evaluate import csvwrite, event_indices
from m2_scenes import sources, DATA
from m3_evaluate import infer
from reference.listener_v2 import WINDOW, HOP, RATE, scores
from reference.listener_v3 import (
    ART,
    Network,
    example,
    empty_profile,
    update,
    decision_values,
)

ROOT = Path(__file__).resolve().parent
LAB = DATA / "m3"


def audio(data):
    x, sr = sf.read(io.BytesIO(data), dtype="float32", always_2d=True)
    x = x.mean(1)
    gcd = math.gcd(RATE, sr)
    return signal.resample_poly(x, RATE // gcd, sr // gcd).astype("float32")


def run():
    net = Network()
    cfg = json.loads((ART / "settings-v3.json").read_text())
    digest = hashlib.sha256((ART / "listener-v3.tflite").read_bytes()).hexdigest()
    cache = LAB / digest / "external"
    cache.mkdir(parents=True, exist_ok=True)

    def cached_infer(x, local):
        path = cache / (hashlib.sha256(x.tobytes()).hexdigest() + ".npz")
        if path.exists():
            with np.load(path) as d:
                return d["raw"], d["emb"]
        raw, emb = infer(x, local)
        tmp = path.with_suffix(".part.npz")
        np.savez(tmp, raw=raw, emb=emb)
        tmp.replace(path)
        return raw, emb

    source = [r for r in sources() if r["split"] != "test"]
    seen_id = {r["id"] for r in source}
    seen_user = {r["uploader"].casefold() for r in source}
    attribution = (LAB / "esc/LICENSE").read_text("utf8")
    author = {i: unquote(u) for u, i in re.findall(r"/people/([^/]+)/sounds/(\d+)", attribution)}
    ledger, manifest, patterns = [], [], []
    negative = defaultdict(list)

    def record(dataset, key, category, data, eligible=True, owner="", src=""):
        x = audio(data)
        manifest.append(
            dict(
                dataset=dataset,
                member=key,
                category=category,
                seconds=len(x) / RATE,
                source=src,
                author=owner,
                independent=int(eligible),
                sha256=hashlib.sha256(data).hexdigest(),
            )
        )
        return x

    def counts(raw):
        return [
            sum(1 for _ in event_indices(scores(raw, cfg["modes"][k], k), cfg["Balanced"][k], True))
            for k in range(2)
        ]

    for r in csv.DictReader((LAB / "esc/esc50.csv").open()):
        path = LAB / "esc" / r["filename"]
        if not path.exists():
            continue
        id_ = r["src_file"]
        owner = author.get(id_, "")
        eligible = bool(owner) and id_ not in seen_id and owner.casefold() not in seen_user
        x = record("ESC-50", path.name, r["category"], path.read_bytes(), eligible, owner, id_)
        if r["category"] == "door_wood_knock":
            raw, _ = cached_infer(np.pad(x, (RATE, RATE)), net)
            g = scores(raw, cfg["modes"][0], 0)
            hit = any(
                RATE <= WINDOW + i * HOP <= RATE + len(x) + 0.48 * RATE
                for i in event_indices(g, cfg["Balanced"][0], True)
            )
            ledger.append(
                dict(
                    dataset="ESC-50",
                    category=r["category"],
                    independent=int(eligible),
                    key=path.name,
                    seconds=len(x) / RATE,
                    hit=int(hit),
                    knock="",
                    doorbell="",
                )
            )
        else:
            negative[("ESC-50", r["category"], int(eligible))].append(x)
    with zipfile.ZipFile(LAB / "visualfy.zip") as z:
        for name in sorted(z.namelist()):
            if not name.endswith(".wav"):
                continue
            cat = name.split("/")[-2]
            x = record("Visualfy", name, cat, z.read(name))
            if "/unwanted_sounds/" in name:
                negative[("Visualfy", cat, 1)].append(x)
            else:
                patterns.append((cat, name, x))
    # Separate generic alarm-identity transfer exercise. The 24 anonymous pattern
    # IDs mix alarm types; none is assigned a semantic doorbell label.
    groups = defaultdict(list)
    for cat, name, x in patterns:
        groups[cat].append((name, x))

    def pattern_group(item):
        cat, takes = item
        local = Network()
        visual = []
        profiles = []
        probes = [
            (name, len(x), cached_infer(np.pad(x, (RATE, RATE)), local)[1]) for name, x in takes[3:]
        ]
        for shots in (1, 3):
            p = empty_profile()
            for _, x in takes[:shots]:
                update(p, "doorbell", "teach", example(local, x))
            profiles.append((cat, shots, p["labels"]["doorbell"]))
            for name, n, emb in probes:
                v = decision_values(
                    np.zeros(len(emb)), emb, p["labels"]["doorbell"], 1.0, cfg["personal_cut"]
                )
                hit = any(
                    RATE <= WINDOW + i * HOP <= RATE + n + 0.48 * RATE
                    for i in event_indices(v, 1.0, True)
                )
                visual.append(dict(pattern=cat, query=name, shots=shots, hit=int(hit)))
        return visual, profiles, [(cat, emb) for _, _, emb in probes]

    with ThreadPoolExecutor(4) as pool:
        group_outputs = list(pool.map(pattern_group, groups.items()))
    visual = [r for v, _, _ in group_outputs for r in v]
    csvwrite(ROOT / "metrics/m3-visualfy-patterns.csv", visual)
    with zipfile.ZipFile(LAB / "AID.zip") as z:
        for name in sorted(z.namelist()):
            if "__MACOSX" in name or not aid_member(name):
                continue
            category = Path(name).stem.rsplit("_", 3)[0]
            x = record("AID", name, category, z.read(name))
            negative[("AID", category, 1)].append(x)
    if Counter(r["dataset"] for r in manifest) != {"ESC-50": 160, "Visualfy": 1360, "AID": 240}:
        raise ValueError("Incomplete external benchmark; run m3_acquire.py")

    def negative_group(item):
        (dataset, cat, eligible), clips = item
        x = np.concatenate(clips)
        raw, _ = cached_infer(x, Network())
        k, b = counts(raw)
        return dict(
            dataset=dataset,
            category=cat,
            independent=eligible,
            key="category reel",
            seconds=len(x) / RATE,
            hit="",
            knock=k,
            doorbell=b,
        )

    with ThreadPoolExecutor(4) as pool:
        ledger.extend(pool.map(negative_group, negative.items()))
    unwanted = []
    for (dataset, cat, eligible), clips in negative.items():
        if dataset == "Visualfy":
            x = np.concatenate(clips)
            unwanted.append((len(x) / RATE / 3600, cached_infer(x, net)[1]))
    specificity = []
    for _, profiles, _ in group_outputs:
        for cat, shots, state in profiles:
            trials = false_clips = false_alerts = 0
            for _, _, queries in group_outputs:
                for other, emb in queries:
                    if cat != other:
                        values = decision_values(0.0, emb, state, 1.0, cfg["personal_cut"])
                        false_clips += int(np.any(values >= 1.0))
                        trials += 1
            for _, emb in unwanted:
                values = decision_values(0.0, emb, state, 1.0, cfg["personal_cut"])
                false_alerts += sum(1 for _ in event_indices(values, 1.0, True))
            specificity.append(
                dict(
                    pattern=cat,
                    shots=shots,
                    wrong_pattern_clips=false_clips,
                    wrong_pattern_trials=trials,
                    unwanted_alerts=false_alerts,
                    unwanted_hours=sum(h for h, _ in unwanted),
                )
            )
    csvwrite(ROOT / "metrics/m3-visualfy-specificity.csv", specificity)
    csvwrite(ROOT / "m3-external.csv", manifest)
    csvwrite(ROOT / "metrics/m3-external-events.csv", ledger)


def aid_member(name):
    return name.endswith("_RHODE_NT1.wav") and not Path(name).name.startswith("misc_")


def esc_baselines():
    from reference.stream_detect import detect

    rows = []
    cache = LAB / "esc16"
    cache.mkdir(exist_ok=True)
    with (ROOT / "m3-external.csv").open(encoding="utf8") as f:
        manifest = list(csv.DictReader(f))
    for r in manifest:
        if r["dataset"] != "ESC-50" or r["category"] != "door_wood_knock":
            continue
        x = audio((LAB / "esc" / r["member"]).read_bytes())
        wav = cache / r["member"]
        sf.write(wav, np.pad(x, (RATE, RATE)), RATE, subtype="FLOAT")
        for version in (1, 2):
            events = list(detect(wav, version=version))
            hit = any(
                e["label"] == "knock" and RATE <= e["sample"] <= RATE + len(x) + 0.48 * RATE
                for e in events
            )
            rows.append(
                dict(
                    model="M" + str(version),
                    member=r["member"],
                    independent=r["independent"],
                    hit=int(hit),
                )
            )
    csvwrite(ROOT / "metrics/m3-esc-baselines.csv", rows)


if __name__ == "__main__":
    with threadpool_limits(limits=1):
        if "--baselines" in sys.argv:
            esc_baselines()
        else:
            run()
