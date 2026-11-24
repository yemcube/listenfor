"""Freeze shipping routes and global cuts on clean development trials before held-out scoring."""

import json
import sys
from collections import defaultdict
from pathlib import Path

import numpy as np
from m51_metrics import CACHE, MET, ROOT, FAMILIES, records, count, choose, verify, save

# Each taught knock candidate below requires two distinct acoustic events.
# Offline teachers and single-event knock ablations remain in the comparison.
MOBILE = {
    "knock": {
        "v41",
        "v5",
        "fixed",
        "paired",
        "wave-burst",
        "wave-head",
        "relative",
        "bank-centered",
        "burst-tree",
        "tree-wave",
        "fixed-wave",
        "bank-wave",
        "cnn-taught",
    },
    "tonal": {
        "v41",
        "v5",
        "fixed",
        "paired",
        "wave",
        "wave-shape",
        "wave-burst",
        "relative",
        "bank-centered",
        "fixed-wave",
        "bank-wave",
        "landmark-wave",
        "fingerprint",
    },
    "generic": {
        "v41",
        "v5",
        "fixed",
        "patch-burst",
        "patch-head",
        "burst-tree",
        "tree-fixed",
        "patch-cnn",
        "cnn-pair",
        "cnn-tree",
        "yamnet",
        "student",
    },
}


def rank(families):
    ledger = []
    for family in families:
        cfg = json.loads((MET / f"m51-cuts-{family}.json").read_text())
        for alg, kinds in cfg.items():
            for kind, cut in kinds.items():
                p, n = records("dev", family, alg, kind)
                hits = defaultdict(list)
                for m, name, level, t, s, arms in p:
                    if (
                        m["ebr"] not in (12, 30)
                        or name.startswith("alarm-")
                        or m["bed"] == "wall-tv"
                    ):
                        continue
                    hit = count(t, s, cut, m["start"], m["end"]) > 0
                    for arm in arms:
                        hits[name, arm, m["ebr"]].append(hit)
                if not hits:
                    continue
                rate = max(
                    sum(count(t, s, cut, 0, m["n"]) for m, t, s in rows)
                    / (sum(m["n"] for m, t, s in rows) / 57600000)
                    for (name, _), rows in n.items()
                    if not name.startswith("alarm-")
                )
                metric = float(np.mean([np.mean(v) for v in hits.values()]))
                ledger.append(
                    dict(
                        kind=kind,
                        model=alg,
                        family=family,
                        cut=cut,
                        macro_recall=metric,
                        worst_selection_fa_h=rate,
                        eligible=alg in MOBILE[kind] and rate <= 0.2,
                    )
                )
    return ledger


def single_cut():
    # Waveform-only comparator uses the same references and negative scores in both modes.
    from m51_traces import Store
    import sqlite3, zlib

    con = sqlite3.connect(CACHE / "dev-single-matched.db")
    options = []
    for alg in ("wave", "wave-shape"):
        neg = records("dev", "matched", alg, "knock")[1]
        pos = []
        for m, n, l, b in con.execute(
            "select meta,name,level,data from trace join scene on trace.scene=scene.id where model=?",
            (alg,),
        ):
            m = json.loads(m)
            if m["bed"] == "wall-tv":
                continue
            a = np.frombuffer(zlib.decompress(b), np.int32).reshape(-1, 2)
            arms = [arm for arm, v in [("near", 0), ("seat", m["loss"])] if v == l]
            pos.append((m, n, l, a[:, 0], a[:, 1].view(np.float32), arms))
        c = choose(pos, neg)
        hits = [
            count(t, s, c, m["start"], m["end"]) > 0
            for m, n, l, t, s, arms in pos
            if m["ebr"] in (12, 30)
            for arm in arms
        ]
        options.append((float(np.mean(hits)), alg, c))
    _, alg, c = max(options)
    return dict(model=alg, cut=c)


def main():
    families = list(FAMILIES)
    if "patchnet" not in families:
        families.append("patchnet")
    for family in families:
        verify("dev", family)
    rows = rank(families)
    save(MET / "m51-selection.csv", rows)
    opts = {}
    for kind in MOBILE:
        winner = max(
            (r for r in rows if r["kind"] == kind and r["eligible"]),
            key=lambda r: r["macro_recall"],
        )
        opts[kind] = {k: winner[k] for k in ("model", "cut")}
    opts["single"] = single_cut()
    (ROOT / "artifacts/v5_1-policy.json").write_text(json.dumps(opts, indent=2) + "\n")
    print(opts)


if __name__ == "__main__":
    main()
