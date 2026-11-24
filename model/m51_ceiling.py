"""Post-hoc upper bound for any scalar threshold on each fixed score stream.

The smallest cut satisfying the test negative budget admits the most possible
positive crossings. Ignoring cooldown on positive clips only enlarges this set.
These test-derived bounds are diagnostic and never enter the product policy.
"""

from collections import defaultdict

import numpy as np
from m51_metrics import FAMILIES, MET, count, models, records, save, verify


def lowest_feasible(streams, budget):
    hours = sum(m["n"] for m, _, _ in streams) / 57_600_000
    permitted = int(hours * budget)
    positive = np.nextafter(np.float32(0), np.float32(np.inf))
    if permitted == 0:
        peak = max(s.max(initial=0) for _, _, s in streams)
        return float(np.nextafter(np.float32(peak), np.float32(np.inf)))
    values = np.unique(np.concatenate([s for _, _, s in streams]))
    cuts = np.r_[positive, np.nextafter(values, np.float32(np.inf))]
    lo, hi = 0, len(cuts) - 1
    while lo < hi:
        mid = (lo + hi) // 2
        alerts = sum(count(t, s, float(cuts[mid]), 0, m["n"]) for m, t, s in streams)
        if alerts > permitted:
            lo = mid + 1
        else:
            hi = mid
    return float(cuts[lo])


def main():
    rows = []
    for family in (*FAMILIES, "patchnet"):
        verify("test", family)
        for model in models("test", family):
            for kind in ("knock", "tonal", "generic"):
                pos, neg = records("test", family, model, kind)
                if not pos or not neg:
                    continue
                budget = 0.5 if kind == "generic" else 0.2
                limits = {k: lowest_feasible(reels, budget) for k, reels in neg.items()}
                groups = defaultdict(list)
                for m, n, l, t, s, arms in pos:
                    peak = float(s[(t >= m["start"]) & (t <= m["end"])].max(initial=0))
                    for arm in arms:
                        groups[arm, m["ebr"]].append((peak > 0, peak >= limits[n, l]))
                for (arm, ebr), values in sorted(groups.items()):
                    active, ceiling = np.asarray(values).sum(axis=0)
                    rows.append(
                        dict(
                            family=family,
                            model=model,
                            kind=kind,
                            enroll=arm,
                            ebr=ebr,
                            fa_budget=budget,
                            trials=len(values),
                            with_candidate=int(active),
                            possible_hits=int(ceiling),
                            upper_bound=ceiling / len(values),
                        )
                    )
    save(MET / "m51-threshold-ceiling.csv", rows)


if __name__ == "__main__":
    main()
