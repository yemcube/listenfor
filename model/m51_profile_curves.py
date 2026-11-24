"""Sweep a common score offset around the frozen development cut of each enrollment."""

import json
import sys

from m51_metrics import CACHE, MET, models, records, sweep, save, verify


def compute(split, family):
    verify(split, family)
    cfg = json.loads((MET / f"m51-profile-cuts-{family}.json").read_text())
    points = []
    curves = []
    for alg in models(split, family):
        for kind in ("knock", "tonal", "generic"):
            pos, neg = records(split, family, alg, kind)
            if not pos or not neg:
                continue

            # Binary64 avoids a second quantization near an inclusive float32 threshold.
            def centered(s, n, l):
                return 0.5 + 0.5 * (s.astype(float) - cfg[f"{alg}|{n}|{l}"])

            p = [(m, n, l, t, centered(s, n, l), arms) for m, n, l, t, s, arms in pos]
            z = {
                (n, l): [(m, t, centered(s, n, l)) for m, t, s in streams]
                for (n, l), streams in neg.items()
            }
            curve, atcut, _, _ = sweep(p, z, 0.5)
            tag = dict(model=alg, kind=kind)
            curves.extend(dict(**tag, **r) for r in curve)
            points.extend(dict(**tag, **r) for r in atcut)
    save(CACHE / f"{split}-{family}-profile-curves.csv", curves)
    save(CACHE / f"{split}-{family}-profile-operating.csv", points)


if __name__ == "__main__":
    for f in sys.argv[2:]:
        compute(sys.argv[1], f)
