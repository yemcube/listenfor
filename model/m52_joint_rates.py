"""Synchronized false events with a personal door, installed bell and generic knock armed."""

import json
from collections import Counter

from m51_metrics import MET, records, save
from m52_visits import FAMILIES, key, points
from reference.v5_1.detector import policy
from reference.v5_2.tiers import RATE, cuts, events


def study(split):
    streams = {}
    hours = {}
    cfg = cuts()
    for kind, family in FAMILIES.items():
        selected = policy()[kind]["model"]
        profiles = json.loads((MET / f"m51-profile-cuts-{family}.json").read_text())
        for (name, level), rows in records(split, family, selected, kind)[1].items():
            if kind == "tonal" and name != "lever":
                continue
            ident = key(name, level)
            soft = cfg["routes"][kind]["profiles"][ident]
            hard = profiles[f"{selected}|{name}|{level}"]
            traces = {}
            for m, t, s in rows:
                path = m["source"]
                assert path not in traces
                traces[path] = points(t, s, soft, hard)
                hours[path] = m["n"] / (RATE * 3600)
            streams[kind, name, level] = traces
    result = []
    generic = streams["generic", "generic", 0]
    exposure = sum(hours[p] for p in generic)
    for (kind, name, level), door in sorted(streams.items()):
        if kind != "knock":
            continue
        bell = streams["tonal", "lever", level]
        counts = Counter()
        for path, zero_shot in generic.items():
            merged = door[path] + bell[path] + zero_shot
            counts.update(tier for _, tier in events(merged, cfg["window_seconds"]))
        result.append(
            dict(
                door=name,
                enrollment_loss=level,
                bell="lever",
                hours=exposure,
                heads=counts["heads-up"],
                alerts=counts["alert"],
                heads_h=counts["heads-up"] / exposure,
                alerts_h=counts["alert"] / exposure,
            )
        )
    save(MET / f"m52-{split}-joint.csv", result)


if __name__ == "__main__":
    for split in ["dev", "test"]:
        study(split)
