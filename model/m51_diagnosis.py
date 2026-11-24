"""Summarize test tradeoffs and stratify the frozen decisions without fitting any cuts."""

import csv
import gzip
from collections import defaultdict

import numpy as np
from m51_metrics import MET, save


def read(name):
    path = MET / name
    opener = gzip.open if name.endswith(".gz") else open
    with opener(path, "rt", encoding="utf8", newline="") as source:
        yield from csv.DictReader(source)


def strata():
    groups = defaultdict(list)
    for row in read("m51-chosen-trials.csv.gz"):
        if row["mode"] != "profile" or row["split"] != "test":
            continue
        for key in ("variant", "gap", "force", "bed", "loss", "profile", "overall"):
            value = "all" if key == "overall" else row[key]
            if not value and key == "force" and row["gap"]:
                value = "within-burst ramp"
            if value:
                groups[row["kind"], row["enroll"], row["ebr"], key, value].append(row)
    rows = []
    for (kind, arm, ebr, key, value), group in sorted(groups.items()):
        hits = [r for r in group if int(r["hit"])]
        delays = [float(r["last_event_delay_s"]) for r in hits]
        rows.append(
            dict(
                kind=kind,
                enroll=arm,
                ebr=ebr,
                axis=key,
                level=value,
                hits=len(hits),
                trials=len(group),
                recall=len(hits) / len(group),
                delay_p50_s=np.median(delays) if delays else "",
                delay_p90_s=np.percentile(delays, 90) if delays else "",
            )
        )
    save(MET / "m51-test-strata.csv", rows)


def diagnoses():
    keys = ("model", "kind", "split", "enroll", "ebr")
    points = {
        tuple(r[k] for k in keys): r
        for r in read("m51-operating-points.csv")
        if r["policy"] == "profile"
    }
    ceilings = {
        tuple(r[k] for k in ("model", "kind", "enroll", "ebr")): float(r["upper_bound"])
        for r in read("m51-threshold-ceiling.csv")
    }
    rows = []
    for r in read("m51-separation.csv"):
        target = 0.8 if r["kind"] == "generic" else 0.95
        budget = 0.5 if r["kind"] == "generic" else 0.2
        constrained = float(r[f"best_at_{budget}"])
        case = tuple(r[k] for k in keys)
        p = points.get(case)
        bound = (
            ceilings.get((r["model"], r["kind"], r["enroll"], r["ebr"]))
            if r["split"] == "test"
            else None
        )
        verdict = "insufficient separation on measured sweep"
        if bound is not None and bound < target:
            verdict = "feature or candidate limitation even with independent oracle cuts"
        if constrained >= target:
            verdict = "available separation"
            if p:
                verdict = (
                    "target met"
                    if float(p["recall"]) >= target and float(p["worst_fa_h"]) <= budget
                    else "operating cut misses available separation"
                )
        rows.append(
            dict(
                **r,
                recall_target=target,
                false_rate_target=budget,
                frozen_recall=p["recall"] if p else "",
                frozen_worst_fa_h=p["worst_fa_h"] if p else "",
                independent_cut_upper_bound=bound if bound is not None else "",
                diagnosis=verdict,
            )
        )
    save(MET / "m51-diagnosis.csv", rows)


if __name__ == "__main__":
    strata()
    diagnoses()
