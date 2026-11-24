"""Select per-label semantic evidence on validation before exporting the hybrid."""

import json
from pathlib import Path
import numpy as np
from m2_evaluate import cached as legacy, evaluate, calibrate, csvwrite
from m3_evaluate import cached, DATA, MET
from threadpoolctl import threadpool_limits

ROOT = Path(__file__).resolve().parent
LAB = DATA / "m3"
if __name__ == "__main__":
    with threadpool_limits(limits=1):
        rows = cached("val", compact=True)
        previous = {r["path"]: r["raw"] for r in legacy("val")}
        compact = {r["path"]: r["raw"][:, 4:7].copy() for r in rows}
        weights = [0.0, 0.5, 1.0]
        utility, ledger = [{}, {}], []
        for w in weights:
            for r in rows:
                old = previous[r["path"]]
                r["raw"][:, 4:7] = (1 - w) * compact[r["path"]] + w * old[:, 4:7]
            for mode in ("mobile", "semantic temporal", "group", "temporal"):
                cuts = [calibrate(rows, k, mode) for k in range(2)]
                ev, _ = evaluate(rows, [mode, mode], cuts, mode, {})
                for k, kind in enumerate(("knock", "doorbell")):
                    u = sum(
                        a
                        * np.mean(
                            [
                                r["hit"]
                                for r in ev
                                if r["kind"] == kind
                                and r["condition"] == c
                                and (s is None or r["snr"] == s)
                            ]
                        )
                        for c, s, a in [
                            ("snr", 10, 0.35),
                            ("snr", 5, 0.45),
                            ("original", None, 0.2),
                        ]
                    )
                    utility[k][w] = max(utility[k].get(w, 0.0), u)
                    ledger.append(
                        dict(kind=kind, panns_weight=w, mode=mode, cut=cuts[k], utility=u)
                    )
        selected = [max(u, key=u.get) for u in utility]
        (LAB / "fusion.json").write_text(json.dumps(selected))
        csvwrite(MET / "m3-validation-fusion.csv", ledger)
        print(selected)
