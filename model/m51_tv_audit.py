"""Development-only stress replay for CHiME sessions seen during preliminary exploration."""

import json
from collections import defaultdict

import numpy as np
import soundfile as sf

from m51_grid import DATA, ROOT, negatives
from m51_learned import evaluate
from m51_v41 import evaluate as v41
from m51_fuse import combine
from m51_metrics import count, save, MET
from reference.v5_1.detector import policy


def main():
    # These sessions are disjoint from the held-out nights. Never fit on these scores.
    existing = {r["path"] for r in negatives("test")}
    reels = [r for r in json.loads((DATA / "m2/tv.json").read_text()) if r["path"] not in existing]
    cuts = {
        k: json.loads((MET / f"m51-profile-cuts-{f}.json").read_text())
        for k, f in [("knock", "matched"), ("tonal", "fusion"), ("generic", "matched")]
    }
    rows = []
    for r in reels:
        x, _ = sf.read(DATA / r["path"])
        m = dict(negative=True, source=r["path"], role="tv", n=len(x))
        waves = {
            (n, l, k): (t, np.asarray(s, np.float32))
            for n, l, k, t, s in evaluate(m, x)
            if k in ("wave-head", "wave-shape", "patch-head")
        }
        for n, l, k, t, s in v41(m, x):
            if k == "v41" and (n == "lever" or n.startswith("alarm-")):
                u, v = waves[n, l, "wave-shape"]
                mask = s > 0
                valid = v > 0
                waves[n, l, "landmark-wave"] = combine(
                    t[mask], np.asarray(s[mask], np.float32), u[valid], v[valid]
                )
        for (n, l, k), (t, s) in waves.items():
            kind = (
                "generic"
                if n == "generic"
                else "tonal" if n == "lever" or n.startswith("alarm-") else "knock"
            )
            if k != policy()[kind]["model"]:
                continue
            c = cuts[kind][f"{k}|{n}|{l}"]
            s = np.asarray(s, np.float32)
            rows.append(
                dict(
                    stream=r["path"],
                    samples=len(x),
                    profile=n,
                    teach_loss=l,
                    kind=kind,
                    profile_alerts=count(t, s, c, 0, len(x)),
                    transfer_alerts=count(t, s, policy()[kind]["cut"], 0, len(x)),
                )
            )
    save(MET / "m51-development-tv-audit.csv", rows)
    print(len(reels), sum(r["n"] for r in reels) / 57600000)


if __name__ == "__main__":
    main()
