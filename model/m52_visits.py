"""Freeze on dev, then score test with the committed policy. Times are PCM samples."""

import argparse
import json
from collections import defaultdict
from random import Random

import numpy as np
from m51_metrics import records, count, save, MET
from reference.v5_1.detector import policy
from reference.v5_2.tiers import RATE, POLICY, events

FAMILIES = {"knock": "matched", "tonal": "fusion", "generic": "matched"}
WINDOWS = [20, 30, 45, 60]
SEED = 52007


def key(name, level):
    return f"{name}|{level}"


def soft_cut(rows, hard):
    # A 2-second refractory counter bounds independent cue starts from above.
    # Keeping the top tail avoids searching millions of low-score hops.
    allowed = int(sum(m["n"] for m, _, _ in rows) / (3600 * RATE))
    all_scores = np.concatenate([s for _, _, s in rows])
    lower = float(
        np.partition(all_scores, -min(4096, len(all_scores)))[
            -min(4096, len(all_scores))
        ]
    )
    tail = [(t[s >= lower], s[s >= lower]) for _, t, s in rows]
    choices = np.unique(
        np.r_[
            lower,
            np.nextafter(np.concatenate([s for _, s in tail]), np.float32(np.inf)),
        ]
    )
    lo, hi = 0, len(choices) - 1
    while lo < hi:
        mid = (lo + hi) // 2
        if (
            sum(count(t, s, float(choices[mid]), 0, 2147483647) for t, s in tail)
            <= allowed
        ):
            hi = mid
        else:
            lo = mid + 1
    return min(hard, float(choices[lo]))


def points(t, s, soft, hard):
    take = s >= soft
    return [(int(e), bool(h)) for e, h in zip(t[take], s[take] >= hard)]


def study(split):
    dev = split == "dev"
    cfg = {"routes": {}, "seed": SEED} if dev else json.loads(POLICY.read_text())
    windows = WINDOWS if dev else [cfg["window_seconds"]]
    trials, rates, visits = [], [], []
    bank = defaultdict(list)
    for kind, fam in FAMILIES.items():
        alg, default = (policy()[kind][k] for k in ("model", "cut"))
        pos, neg = records(split, fam, alg, kind)
        bound = json.loads((MET / f"m51-profile-cuts-{fam}.json").read_text())
        if dev:
            cfg["routes"][kind] = {"profiles": {}}
        route = cfg["routes"][kind]
        for (name, level), rows in sorted(neg.items()):
            hard = bound[f"{alg}|{name}|{level}"]
            ident = key(name, level)
            if dev:
                route["profiles"][ident] = soft_cut(rows, hard)
            soft = route["profiles"][ident]
            for window in windows:
                counts = defaultdict(int)
                for m, t, s in rows:
                    for _, tier in events(points(t, s, soft, hard), window):
                        counts[tier] += 1
                hours = sum(m["n"] for m, _, _ in rows) / (RATE * 3600)
                rates.append(
                    dict(
                        kind=kind,
                        profile=ident,
                        window=window,
                        hours=hours,
                        heads=counts["heads-up"],
                        alerts=counts["alert"],
                        heads_h=counts["heads-up"] / hours,
                        alerts_h=counts["alert"] / hours,
                    )
                )
        if dev:
            route["soft"] = min(
                default,
                max(
                    v
                    for n, v in route["profiles"].items()
                    if not n.startswith("alarm-")
                ),
            )
        for m, name, level, t, s, arms in pos:
            if dev and (m["bed"] == "wall-tv" or name.startswith("alarm-")):
                continue
            hard = bound[f"{alg}|{name}|{level}"]
            soft = route["profiles"][key(name, level)]
            pts = points(t, s, soft, hard)
            # Retain in-window crossings for visits; replay leading context for single trials.
            crop = [(e - RATE, h) for e, h in pts if m["start"] <= e <= m["end"]]
            # The source generator places its first strike at RATE. The knock hit label starts
            # at strike two. Preserve that initial gap in the visit's 60-second deadline.
            for arm in arms:
                bank[kind, name, arm, m["loss"], m["ebr"]].append(crop)
                if m["ebr"] in (12, 30):
                    seen = [
                        v
                        for e, v in events(pts, windows[-1])
                        if m["start"] <= e <= m["end"]
                    ]
                    trials.append(
                        dict(
                            kind=kind,
                            arm=arm,
                            ebr=m["ebr"],
                            any=int(bool(seen)),
                            full=int("alert" in seen),
                        )
                    )
    for (kind, name, arm, loss, ebr), population in sorted(bank.items()):
        if kind != "knock" or ebr not in (12, 30):
            continue
        for n in (1, 2, 3):
            for bell in (False, True):
                for window in windows:
                    rng = Random(f"{SEED}/{name}/{arm}/{loss}/{ebr}/{n}/{bell}")
                    for _ in range(len(population) * 20):
                        pts = []
                        start = 0
                        for i in range(n + int(bell)):
                            route, owner = (
                                ("tonal", "lever") if bell and i == 0 else (kind, name)
                            )
                            jitter = rng.choice(
                                [6, 12, 12, 18] if ebr == 12 else [18, 30, 30, 30]
                            )
                            pool = bank[route, owner, arm, loss, jitter]
                            pts.extend(
                                (start + t, h)
                                for t, h in rng.choice(pool)
                                if start + t <= 60 * RATE
                            )
                            start += rng.randint(8 * RATE, 30 * RATE)
                        seen = [v for _, v in events(pts, window)]
                        visits.append(
                            dict(
                                arm=arm,
                                ebr=ebr,
                                knocks=n,
                                bell=int(bell),
                                window=window,
                                any=int(bool(seen)),
                                full=int("alert" in seen),
                            )
                        )

    def aggregate(rows):
        groups = defaultdict(lambda: [0, 0, 0])
        for r in rows:
            k = tuple((a, v) for a, v in r.items() if a not in ("any", "full"))
            v = groups[k]
            v[0] += 1
            v[1] += r["any"]
            v[2] += r["full"]
        return [dict(k, trials=v[0], any=v[1], full=v[2]) for k, v in groups.items()]

    if dev:
        # Maximize timely full visits, then minimize false alerts and window duration.
        cfg["window_seconds"] = max(
            windows,
            key=lambda w: (
                sum(r["full"] for r in visits if r["window"] == w),
                -sum(r["alerts"] for r in rates if r["window"] == w),
                -w,
            ),
        )
        POLICY.write_text(json.dumps(cfg, indent=2) + "\n")
    for label, rows in [
        ("bursts", aggregate(trials)),
        ("visits", aggregate(visits)),
        ("rates", rates),
    ]:
        save(MET / f"m52-{split}-{label}.csv", rows)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("split", choices=["dev", "test"])
    study(parser.parse_args().split)
