"""Exact inclusive threshold search and cooldown-aware DET traces on a frozen split."""

import argparse
import csv
import json
import sqlite3
import zlib
from collections import defaultdict
from functools import lru_cache

import numpy as np
from numba import njit
from m51_grid import CACHE, ROOT, GRID, series, negatives, audited_knocks
from reference.v5_1.cfar import Room

FAMILIES = (
    "v41",
    "acoustic",
    "signature",
    "matched",
    "burst",
    "pretrained",
    "teacher",
    "adapted",
    "devbank",
    "fusion",
)
EBRS = (*GRID, 30)
COOLDOWN = 32000
MET = ROOT / "metrics"


@lru_cache(None)
def groups():
    return {n: k for n, (k, _) in series().items()} | {"generic": "generic"}


def save(path, rows):
    if not rows:
        return
    with path.open("w", encoding="utf8", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]))
        w.writeheader()
        w.writerows(rows)


def records(split, family, model, kind):
    pos = []
    neg = defaultdict(list)
    for suffix in ("", "-30", "-speech") if split == "dev" else ("", "-30"):
        db = CACHE / f"{split}{suffix}-{family}.db"
        if not db.exists():
            continue
        con = sqlite3.connect(db)
        for m, n, l, b in con.execute(
            "select meta,name,level,data from trace join scene on trace.scene=scene.id where model=?",
            (model,),
        ):
            if groups()[n] != kind:
                continue
            meta = json.loads(m)
            if split == "dev" and meta.get("role") == "tv":
                continue
            a = np.frombuffer(zlib.decompress(b), np.int32).reshape(-1, 2)
            t = a[:, 0].copy()
            s = a[:, 1].view(np.float32).copy()
            if meta["negative"]:
                if kind == "generic" and meta["role"] == "other-doors":
                    continue
                neg[n, l].append((meta, t, s))
            else:
                arms = (
                    ["none"]
                    if kind == "generic"
                    else [en for en, level in [("near", 0), ("seat", meta["loss"])] if l == level]
                )
                pos.append((meta, n, l, t, s, arms))
        con.close()
    return pos, neg


@njit(cache=True)
def count(t, s, cut, start, end):
    last = -COOLDOWN
    hits = 0
    for j in range(len(t)):
        if t[j] > end:
            break
        if s[j] >= cut and t[j] - last >= COOLDOWN:
            last = t[j]
            if t[j] >= start:
                hits += 1
    return hits


@njit(cache=True)
def rates(t, s, cuts):
    return np.array([count(t, s, c, 0, 2147483647) for c in cuts])


def choose(pos, neg):
    # With <5 h this budget permits zero false alerts for each profile.
    assert all(sum(r["n"] for r, _, _ in rows) / 57600000 < 5 for rows in neg.values())
    top = max((s.max(initial=0) for rows in neg.values() for _, _, s in rows), default=0)
    lower = float(np.nextafter(np.float32(top), np.float32(np.inf)))
    changes = defaultdict(int)
    base = 0
    for m, n, l, t, s, arms in pos:
        keep = s >= lower
        s = s[keep]
        t = t[keep]
        if not len(s):
            continue
        orig = int(count(t, s, lower, m["start"], m["end"]) > 0)
        base += orig * len(arms)
        for q in np.nextafter(np.unique(s), np.float32(np.inf)):
            hit = int(count(t, s, float(q), m["start"], m["end"]) > 0)
            if orig != hit:
                changes[float(q)] += (hit - orig) * len(arms)
                orig = hit
    best = base
    cut = lower
    for c, d in sorted(changes.items()):
        base += d
        if base > best:
            best, cut = base, c
    return cut


def sweep(pos, neg, cut):
    scores = np.concatenate([s for v in neg.values() for _, _, s in v])
    pospeaks = np.asarray(
        [s[(t >= m["start"]) & (t <= m["end"])].max(initial=0) for m, n, l, t, s, arms in pos]
    )
    if not len(scores):
        scores = np.zeros(1, np.float32)
    ordered = np.sort(scores)
    # Dense sampling in the rare-alert tail and explicit cut and positive breakpoints.
    indices = np.unique(np.geomspace(1, len(ordered), 85).astype(int))
    cuts = np.unique(
        np.r_[
            1e-8,
            np.nextafter(ordered[-indices], np.float32(np.inf)),
            np.quantile(pospeaks, np.linspace(0, 1, 40)),
            cut,
            1.000001,
        ]
    ).astype(float)
    rates_by = {}
    per = []
    for (name, l), rows in neg.items():
        hours = sum(m["n"] for m, t, s in rows) / 57600000
        totals = sum(rates(t, s, cuts) for m, t, s in rows)
        rates_by[name, l] = totals / hours
        ix = int(np.searchsorted(cuts, cut))
        per.append(
            dict(
                profile=name,
                teach_loss=l,
                hours=hours,
                alerts=int(totals[ix]),
                fa_h=totals[ix] / hours,
            )
        )
    hits = defaultdict(lambda: np.zeros(len(cuts), int))
    den = defaultdict(int)
    details = []
    for m, n, l, t, s, arms in pos:
        v = np.array([count(t, s, c, m["start"], m["end"]) > 0 for c in cuts])
        for en in arms:
            key = en, m["ebr"]
            hits[key] += v
            den[key] += 1
            details.append(
                dict(
                    profile=n,
                    query=m["source"],
                    enroll=en,
                    loss=m["loss"],
                    ebr=m["ebr"],
                    variant=m["variant"],
                    gap=m["gap"],
                    force=m["force"],
                    bed=m["bed"],
                    hit=int(v[ix]),
                )
            )
    curves = []
    frozen = []
    for (en, ebr), v in sorted(hits.items()):
        rates_arm = np.asarray([r for (name, l), r in rates_by.items() if en != "near" or l == 0])
        worst = rates_arm.max(0)
        mean = rates_arm.mean(0)
        for j, c in enumerate(cuts):
            row = dict(
                enroll=en,
                ebr=ebr,
                cut=c,
                hits=int(v[j]),
                trials=den[en, ebr],
                recall=v[j] / den[en, ebr],
                mean_fa_h=mean[j],
                worst_fa_h=worst[j],
            )
            curves.append(row)
            if j == ix:
                frozen.append(row)
    return curves, frozen, per, details


def room_test(pos, neg, cut):
    cuts = {}
    rates_out = []
    for k, reels in neg.items():
        room = Room(cut)
        # One synthetic room. All leading 40% spans are heard first, then suffixes.
        for m, t, s in reels:
            room.ingest(0, int(m["n"] * 0.4), t, s)
        cuts[k] = room.cut
        totals = [0, 0]
        hours = 0
        for m, t, s in reels:
            start = int(m["n"] * 0.4)
            j = t.searchsorted(start, side="right")
            for i, c in enumerate((cut, room.cut)):
                totals[i] += count(t[j:], s[j:], c, start, m["n"])
            hours += (m["n"] - start) / 57600000
        rates_out.append(
            dict(
                profile=k[0],
                level=k[1],
                global_cut=cut,
                room_cut=room.cut,
                blocks=len(room.maxima),
                state=room.status,
                hours=hours,
                global_alerts=totals[0],
                room_alerts=totals[1],
            )
        )
    hits = defaultdict(list)
    for m, n, l, t, s, arms in pos:
        for en in arms:
            hits[en, m["ebr"]].append(count(t, s, cuts[n, l], m["start"], m["end"]) > 0)
    return rates_out, [
        dict(enroll=en, ebr=ebr, hits=sum(v), trials=len(v)) for (en, ebr), v in hits.items()
    ]


def models(split, family):
    db = CACHE / f"{split}-{family}.db"
    if not db.exists():
        return []
    with sqlite3.connect(db) as c:
        return sorted(r[0] for r in c.execute("select distinct model from trace"))


def verify(split, family):
    catalog = series()
    known = {k for _, ks in catalog.values() for k in ks}
    extra = [k for k in audited_knocks() if k not in known]
    per = 0
    for name, (kind, ks) in [*catalog.items(), ("generic-only", ("knock", extra))]:
        for q, _ in enumerate(ks if name == "generic-only" else ks[3:]):
            if ("test" if q % 2 == 0 else "dev") != split:
                continue
            per += 18 if kind == "knock" else 12 if name == "lever" else 1
    expect_neg = {r["path"]: r["n"] for r in negatives(split)}
    observed = {}
    for suffix, n in [("", per * len(GRID)), ("-30", per)] + (
        [("-speech", 0)] if split == "dev" else []
    ):
        p = CACHE / f"{split}{suffix}-{family}.db"
        if not p.is_file():
            raise ValueError(f"Missing traces {p}")
        with sqlite3.connect(p) as db:
            rows = [(i, json.loads(m)) for i, m in db.execute("select id,meta from scene")]
        ids = sorted(i for i, m in rows if not m["negative"])
        if ids != list(range(n)):
            raise ValueError(f"{p.name}: {len(ids)}/{n} query scenes")
        observed.update(
            {
                m["source"]: m["n"]
                for _, m in rows
                if m["negative"] and not (split == "dev" and m.get("role") == "tv")
            }
        )
    if observed != expect_neg:
        raise ValueError(f"{family}: incomplete negative exposure")


def analyse(split, family):
    verify(split, family)
    cuts_file = MET / f"m51-cuts-{family}.json"
    cfg = {} if split == "dev" else json.loads(cuts_file.read_text())
    individual_file = MET / f"m51-profile-cuts-{family}.json"
    individual = {} if split == "dev" else json.loads(individual_file.read_text())
    files = defaultdict(list)
    for alg in models(split, family):
        for kind in ("generic", "knock", "tonal"):
            pos, neg = records(split, family, alg, kind)
            if not pos or not neg:
                continue
            tag = dict(model=alg, kind=kind)
            if split == "dev":
                # Visualfy and CHiME are evaluation-only. Select transferable global
                # defaults on licensed door/installed-bell examples and backgrounds.
                select_pos = [
                    z for z in pos if not z[1].startswith("alarm-") and z[0]["bed"] != "wall-tv"
                ]
                select_neg = {k: v for k, v in neg.items() if not k[0].startswith("alarm-")}
                cfg.setdefault(alg, {})[kind] = choose(select_pos, select_neg)
            cut = cfg[alg][kind]
            for (name, level), streams in neg.items():
                key = f"{alg}|{name}|{level}"
                trials = [z for z in pos if z[1:3] == (name, level)]
                if split == "dev":
                    individual[key] = choose(trials, {(name, level): streams})
                c = individual[key]
                f = sum(count(t, s, c, 0, m["n"]) for m, t, s in streams)
                hours = sum(m["n"] for m, t, s in streams) / 57600000
                files["profile-rates"].append(
                    dict(**tag, profile=name, level=level, cut=c, hours=hours, alerts=f)
                )
                agg = defaultdict(list)
                for m, _, _, t, s, arms in trials:
                    for arm in arms:
                        agg[arm, m["ebr"]].append(count(t, s, c, m["start"], m["end"]) > 0)
                files["profile-points"].extend(
                    dict(
                        **tag,
                        profile=name,
                        level=level,
                        cut=c,
                        enroll=a,
                        ebr=e,
                        hits=sum(v),
                        trials=len(v),
                    )
                    for (a, e), v in agg.items()
                )
            curves, summary, per, details = sweep(pos, neg, cut)
            for key, rows in [("curves", curves), ("points", summary), ("rates", per)]:
                files[key].extend(dict(**tag, **r) for r in rows)
            if split == "test":
                files["trials"].extend(dict(**tag, **r) for r in details)
            room, recall = room_test(pos, neg, cut)
            files["room"].extend(dict(**tag, **r) for r in room)
            files["room-hits"].extend(dict(**tag, **r) for r in recall)
            print(
                split,
                alg,
                kind,
                round(cut, 6),
                [(r["enroll"], round(r["recall"], 3)) for r in summary if r["ebr"] == 12],
                flush=True,
            )
    if split == "dev":
        cuts_file.write_text(json.dumps(cfg, indent=2) + "\n")
        individual_file.write_text(json.dumps(individual, indent=2) + "\n")
    for k, rows in files.items():
        save(CACHE / f"{split}-{family}-{k}.csv", rows)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("split", choices=["dev", "test"])
    parser.add_argument("families", nargs="+")
    args = parser.parse_args()
    for family in args.families:
        analyse(args.split, family)
