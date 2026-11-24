"""Publish auditable event counts, real-EBR slices and DET figures from frozen replays."""

import csv
import gzip
import io
import json
import math
from collections import defaultdict
from functools import lru_cache
from pathlib import Path

import numpy as np
from m51_grid import ROOT, CACHE, BY_ID, negatives
from m51_metrics import FAMILIES, EBRS, MET, count, records, save, sweep, verify
from reference.v5_1.cfar import Room, tail_cut
from reference.v5_1.detector import policy

FAMS = (*FAMILIES, "patchnet")
CHOSEN = {"generic": "matched", "knock": "matched", "tonal": "fusion"}
PLOTS = ROOT / "plots/m51"
PLOTS.mkdir(parents=True, exist_ok=True)


def read(path):
    with path.open(encoding="utf8", newline="") as f:
        return list(csv.DictReader(f))


def zipped(path, rows):
    with path.open("wb") as sink, gzip.GzipFile(
        filename="", fileobj=sink, mode="wb", mtime=0
    ) as gz:
        with io.TextIOWrapper(gz, encoding="utf8", newline="") as f:
            w = None
            for row in rows:
                if w is None:
                    w = csv.DictWriter(f, fieldnames=list(row))
                    w.writeheader()
                w.writerow(row)


def aggregate(key):
    for split in ("dev", "test"):
        for family in FAMS:
            for row in read(CACHE / f"{split}-{family}-{key}.csv"):
                yield dict(split=split, family=family, **row)


def optional(split):
    import sqlite3, zlib

    alg = policy()["single"]["model"]
    neg = records(split, "matched", alg, "knock")[1]
    p = []
    with sqlite3.connect(CACHE / f"{split}-single-matched.db") as db:
        for m, n, l, b in db.execute(
            "select meta,name,level,data from trace join scene on trace.scene=scene.id where model=?",
            (alg,),
        ):
            m = json.loads(m)
            a = np.frombuffer(zlib.decompress(b), np.int32).reshape(-1, 2)
            arms = [arm for arm, v in [("near", 0), ("seat", m["loss"])] if v == l]
            p.append((m, n, l, a[:, 0], a[:, 1].view(np.float32), arms))
    return p, neg


def alarms(t, s, c):
    last = -32000
    for e in t[s.astype(float, copy=False) >= c]:
        if e - last >= 32000:
            last = e
            yield int(e)


def chosen_data():
    trials = []
    rates = []
    log = []
    modes = []
    cfar = []
    optional_curves = []
    for split in ("dev", "test"):
        streams = {r["path"]: r for r in negatives(split)}
        for kind, fam in [*CHOSEN.items(), ("single", "matched")]:
            opt = policy()[kind]
            alg = opt["model"]
            cut = opt["cut"]
            if kind == "single":
                pos, neg = optional(split)
                curve, _, _, _ = sweep(pos, neg, cut)
                optional_curves.extend(
                    dict(split=split, family="single", model="optional-single", kind="knock", **r)
                    for r in curve
                )
            else:
                pos, neg = records(split, fam, alg, kind)
            levels = json.loads((MET / f"m51-profile-cuts-{fam}.json").read_text())

            # Optional single uses its independently chosen global cut in both policies.
            def prof(name, l):
                return cut if kind == "single" else levels[f"{alg}|{name}|{l}"]

            roomcuts = {}
            roomrates = {}
            for (name, l), reels in neg.items():
                hours = sum(m["n"] for m, t, s in reels) / 57600000
                room = Room(prof(name, l))
                for m, t, s in reels:
                    room.ingest(0, int(m["n"] * 0.4), t, s)
                hrs = sum(m["n"] - int(m["n"] * 0.4) for m, t, s in reels) / 57600000
                for target in (0.002, 0.01, 0.03, 0.06, 0.1, 0.2, 0.4, 0.8, 2, 5, 12, 30, 60):
                    rc, status = tail_cut(room.maxima, prof(name, l), target)
                    roomcuts[name, l, target] = rc
                    fa = 0
                    baseline = 0
                    for m, t, s in reels:
                        start = int(m["n"] * 0.4)
                        j = t.searchsorted(start, side="right")
                        fa += count(t[j:], s[j:], rc, start, m["n"])
                        baseline += count(t[j:], s[j:], prof(name, l), start, m["n"])
                    roomrates[name, l, target] = fa / hrs
                    if target == 0.2:
                        modes.append(
                            dict(
                                split=split,
                                kind=kind,
                                profile=name,
                                teach_loss=l,
                                blocks=len(room.maxima),
                                room_status=status,
                                profile_cut=prof(name, l),
                                room_cut=rc,
                                hours=hrs,
                                global_alerts=baseline,
                                room_alerts=fa,
                            )
                        )
                for mode, c in [("transfer", cut), ("profile", prof(name, l))]:
                    total = 0
                    for m, t, s in reels:
                        ts = list(alarms(t, s, c))
                        total += len(ts)
                        r = streams[m["source"]]
                        segments = r.get("segments", [])
                        for end in ts:
                            j = np.searchsorted([z[0] for z in segments], end, side="right") - 1
                            src = segments[j][1] if segments and j >= 0 else r["id"]
                            log.append(
                                dict(
                                    split=split,
                                    mode=mode,
                                    kind=kind,
                                    profile=name,
                                    teach_loss=l,
                                    stream=m["source"],
                                    end_sample=end,
                                    source=src,
                                    category=BY_ID.get(src, {}).get("category", r["role"]),
                                )
                            )
                    rates.append(
                        dict(
                            split=split,
                            mode=mode,
                            kind=kind,
                            profile=name,
                            teach_loss=l,
                            cut=c,
                            hours=hours,
                            alerts=total,
                            fa_h=total / hours,
                        )
                    )
            cfar_grid = defaultdict(list)
            for m, n, l, t, s, arms in pos:
                for target in (0.002, 0.01, 0.03, 0.06, 0.1, 0.2, 0.4, 0.8, 2, 5, 12, 30, 60):
                    hit = count(t, s, roomcuts[n, l, target], m["start"], m["end"]) > 0
                    for arm in arms:
                        cfar_grid[arm, m["ebr"], target].append(hit)
                for mode, c in [
                    ("transfer", cut),
                    ("profile", prof(n, l)),
                    ("room", roomcuts[n, l, 0.2]),
                ]:
                    ts = [e for e in alarms(t, s, c) if m["start"] <= e <= m["end"]]
                    for arm in arms:
                        trials.append(
                            dict(
                                split=split,
                                mode=mode,
                                kind=kind,
                                profile=n,
                                query=m["source"],
                                enroll=arm,
                                teach_loss=l,
                                loss=m["loss"],
                                ebr=m["ebr"],
                                variant=m["variant"],
                                gap=m["gap"],
                                force=m["force"],
                                bed=m["bed"],
                                hit=int(bool(ts)),
                                last_event_delay_s=(ts[0] - (m["n"] - 32000)) / 16000 if ts else "",
                            )
                        )
            for (arm, ebr, target), hits in cfar_grid.items():
                fa = [
                    r
                    for (n, l, tr), r in roomrates.items()
                    if tr == target and (arm != "near" or l == 0)
                ]
                cfar.append(
                    dict(
                        split=split,
                        family="room",
                        model="cfar-" + kind,
                        kind=kind,
                        enroll=arm,
                        ebr=ebr,
                        cut=target,
                        hits=sum(hits),
                        trials=len(hits),
                        recall=np.mean(hits),
                        mean_fa_h=np.mean(fa),
                        worst_fa_h=max(fa),
                    )
                )
    zipped(MET / "m51-chosen-trials.csv.gz", trials)
    save(MET / "m51-chosen-rates.csv", rates)
    save(MET / "m51-chosen-alerts.csv", log)
    save(MET / "m51-cfar.csv", modes)
    summary = defaultdict(list)
    for r in trials:
        summary[tuple(r[k] for k in ("split", "mode", "kind", "enroll", "ebr"))].append(r["hit"])
    save(
        MET / "m51-chosen-recall.csv",
        [
            dict(
                split=k[0],
                mode=k[1],
                kind=k[2],
                enroll=k[3],
                ebr=k[4],
                hits=sum(v),
                trials=len(v),
                recall=sum(v) / len(v),
            )
            for k, v in sorted(summary.items())
        ],
    )
    return cfar + optional_curves


def figures(curves, points):
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    from matplotlib.lines import Line2D

    groups = defaultdict(lambda: defaultdict(list))
    marks = {}
    for r in curves:
        groups[r["kind"]][r["model"], r["split"], r["enroll"], int(r["ebr"])].append(
            (float(r["worst_fa_h"]), float(r["recall"]), float(r["cut"]))
        )
    for r in points:
        marks[r["model"], r["kind"], r["split"], r["enroll"], int(r["ebr"])] = (
            float(r["worst_fa_h"]),
            float(r["recall"]),
        )
    colors = plt.cm.viridis(np.linspace(0.08, 0.88, len(EBRS)))
    gallery = []
    diagnostic = []
    for kind, group in groups.items():
        arms = ["none"] if kind == "generic" else ["near", "seat"]
        names = sorted({k[0] for k in group})
        for page, a in enumerate(range(0, len(names), 4), 1):
            subset = names[a : a + 4]
            cols = [(en, split) for en in arms for split in ("dev", "test")]
            height = 2.5 * len(subset) + 1.3
            fig, axes = plt.subplots(
                len(subset),
                len(cols),
                squeeze=False,
                figsize=(3.25 * len(cols), height),
            )
            fig.subplots_adjust(
                top=1 - 1.02 / height,
                bottom=0.55 / height,
                left=0.09,
                right=0.985,
                hspace=0.40,
                wspace=0.18,
            )
            for row, name in enumerate(subset):
                for j, (arm, split) in enumerate(cols):
                    ax = axes[row, j]
                    for e, color in zip(EBRS, colors):
                        data = group.get((name, split, arm, e), [])
                        if not data:
                            continue
                        # Empirical envelope of measured points at or below each observed rate.
                        rates = defaultdict(float)
                        for x, y, c in data:
                            rates[x] = max(rates[x], y)
                        xx = sorted(rates)
                        yy = np.maximum.accumulate([rates[x] for x in xx])
                        ax.step(xx, yy, where="post", color=color, linewidth=1.2)
                        mark = marks.get((name, kind, split, arm, e))
                        if name.startswith("cfar-"):
                            mark = next(((x, y) for x, y, c in data if c == 0.2), None)
                        elif name == "optional-single":
                            mark = next(
                                ((x, y) for x, y, c in data if c == policy()["single"]["cut"]), None
                            )
                        if mark:
                            ax.scatter(*mark, color=color, s=12, zorder=3)
                        diagnostic.append(
                            dict(
                                model=name,
                                kind=kind,
                                split=split,
                                enroll=arm,
                                ebr=e,
                                **{
                                    f"best_at_{b}": max(
                                        (y for x, y, c in data if x <= b), default=0
                                    )
                                    for b in (0.2, 0.5, 1, 5, 20)
                                },
                            )
                        )
                    ax.axvline(0.2, color="#ac5541", ls=":", lw=1)
                    ax.set_xscale("symlog", linthresh=0.3, linscale=0.6)
                    ax.set_xlim(-0.015, 2000)
                    ax.set_ylim(-0.03, 1.04)
                    ax.set_xticks([0, 0.2, 1, 10, 100, 1000], ["0", ".2", "1", "10", "100", "1k"])
                    ax.set_yticks([0, 0.5, 1], ["0", "50", "100"])
                    ax.grid(alpha=0.15)
                    if row == 0:
                        ax.set_title(f"{split.title()} · {arm if arm!='none' else 'no enrollment'}")
                    if j == 0:
                        ax.set_ylabel(name + "\nRecall (%)")
                    if row == len(subset) - 1:
                        ax.set_xlabel("Worst profile false alerts/h")
            fig.suptitle(f"{kind.title()} detection · {page}", y=1 - 0.05 / height, fontsize=14)
            fig.legend(
                [Line2D([0], [0], color=c) for c in colors],
                [f"{e:+} dB" for e in EBRS],
                loc="upper center",
                bbox_to_anchor=(0.5, 1 - 0.31 / height),
                ncol=6,
                frameon=False,
                fontsize=8,
            )
            filename = f"{kind}-{page:02}.png"
            fig.savefig(PLOTS / filename, dpi=125, bbox_inches="tight")
            plt.close(fig)
            gallery.append((kind, filename, ", ".join(subset)))
    save(MET / "m51-separation.csv", diagnostic)
    (PLOTS / "README.md").write_text(
        "# Recall against false alerts per hour\n\nThe line is the empirical upper envelope across measured thresholds. Dots mark the frozen operating point. The sweep moves each enrollment by the same offset from its own development cut. The vertical reference is 0.2 false alerts/h. Each panel uses the worst enrollment rate on its horizontal axis. Generic has one stream. Room curves vary the requested GPD return rate and measure the subsequent suffix. Optional single mode uses its independent global cut.\n\n"
        + "\n".join(f"- {names}. [{kind} curves]({path})" for kind, path, names in gallery)
        + "\n",
        encoding="utf8",
    )


def main():
    for split in ("dev", "test"):
        for family in FAMS:
            verify(split, family)
    extra = chosen_data()
    pts = list(aggregate("profile-operating"))
    save(
        MET / "m51-operating-points.csv",
        [dict(policy="profile", **r) for r in pts]
        + [dict(policy="transfer", **r) for r in aggregate("points")],
    )
    zipped(MET / "m51-all-profile-rates.csv.gz", aggregate("profile-rates"))
    zipped(MET / "m51-all-profile-points.csv.gz", aggregate("profile-points"))
    zipped(MET / "m51-transfer-det.csv.gz", aggregate("curves"))
    curves = list(aggregate("profile-curves")) + extra
    zipped(MET / "m51-det.csv.gz", curves)
    figures(curves, pts)


if __name__ == "__main__":
    main()
