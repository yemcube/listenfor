"""Leave-one-take-out profiles, independent feedback exposure and streaming FA counts."""

import json
from itertools import combinations
from pathlib import Path
import numpy as np
from scipy.signal import correlate
from threadpoolctl import threadpool_limits
from m2_evaluate import event_indices, NEG, csvwrite
from m2_scenes import sources, read, mixture, RATE
from m3_evaluate import cached, infer
from reference.listener_v3 import (
    ART,
    Network,
    example,
    decision_values,
    empty_profile,
    update,
    LABELS,
)
from reference.listener_v2 import scores, WINDOW, HOP

ROOT = Path(__file__).resolve().parent
GROUPS = {
    "old-house-pull-bell": ("doorbell", [str(i) for i in [196368, *range(196370, 196381)]]),
    "mark646-door-series": ("knock", [str(i) for i in range(209220, 209224)]),
}


def values(raw, emb, cfg, p, k):
    g = scores(raw, cfg["modes"][k], k)
    return decision_values(g, emb, p["labels"][LABELS[k]], cfg["Balanced"][k], cfg["personal_cut"])


def negatives(split, cfg):
    rs = []
    for r in cached(split):
        if r["role"] in NEG:
            rs.append(
                (
                    r["n"],
                    r["path"],
                    r["emb"],
                    [scores(r["raw"], cfg["modes"][k], k) for k in range(2)],
                )
            )
    return rs


def feedback(p, k, cfg, val):
    # Pre-deployment review of the first false alert per independent validation
    # stream, up to five. No test query or negative stream is used to update.
    provenance = []
    for n, path, emb, gs in val:
        v = decision_values(
            gs[k], emb, p["labels"][LABELS[k]], cfg["Balanced"][k], cfg["personal_cut"]
        )
        first = next(event_indices(v, 1.0, True), None)
        if first is not None:
            update(p, LABELS[k], "no", emb[first])
            provenance.append([path, int(WINDOW + first * HOP)])
        if len(provenance) == 5:
            break
    return provenance


def evaluate():
    net = Network()
    cfg = json.loads((ART / "settings-v3.json").read_text())
    val, neg = negatives("val", cfg), negatives("test", cfg)
    src = sources()
    byid = {r["id"]: r for r in src}
    results, exposure, pairs = [], [], []
    for group, (label, ids) in GROUPS.items():
        k = LABELS.index(label)
        anchors = {i: example(net, read(byid[i])) for i in ids}
        for a, b in combinations(ids, 2):
            x, y = read(byid[a]), read(byid[b])
            similarity = float(
                abs(correlate(x, y, method="fft")).max() / (np.linalg.norm(x) * np.linalg.norm(y))
            )
            pairs.append(
                dict(group=group, first=a, second=b, peak_normalized_correlation=similarity)
            )
            assert byid[a]["sha256"] != byid[b]["sha256"] and similarity < 0.98
        for q, id_ in enumerate(ids):
            trials = {}
            for snr in (10, 5, 0):
                x, meta = mixture(byid[id_], src, int(id_) * 8011, 20, snr, intact=True)
                trials[snr] = (*infer(x, net), meta)
            for shots in (1, 3):
                train = [ids[(q + s + 1) % len(ids)] for s in range(shots)]
                assert id_ not in train
                p = empty_profile()
                for i in train:
                    update(p, label, "teach", anchors[i])
                wrong = []
                for stage in ("teach", "reviewed"):
                    if stage == "reviewed":
                        wrong = feedback(p, k, cfg, val)
                    profile = dict(
                        group=group,
                        kind=label,
                        query=id_,
                        shots=shots,
                        enrolled=" ".join(train),
                        stage=stage,
                        wrong=len(wrong),
                    )
                    for snr, (raw, emb, meta) in trials.items():
                        for mode in (
                            ["generic", stage] if stage == "teach" and shots == 1 else [stage]
                        ):
                            v = values(
                                raw, emb, cfg, empty_profile() if mode == "generic" else p, k
                            )
                            ends = [WINDOW + i * HOP for i in event_indices(v, 1.0, True)]
                            hit = next(
                                (
                                    t
                                    for t in ends
                                    if meta["start"] <= t <= meta["end"] + 0.48 * RATE
                                ),
                                None,
                            )
                            results.append(
                                dict(
                                    profile,
                                    snr=snr,
                                    mode=mode,
                                    hit=int(hit is not None),
                                    latency="" if hit is None else (hit - meta["start"]) / RATE,
                                )
                            )
                    count = [0, 0]
                    for n, path, emb, gs in neg:
                        for j in range(2):
                            v = decision_values(
                                gs[j],
                                emb,
                                p["labels"][LABELS[j]],
                                cfg["Balanced"][j],
                                cfg["personal_cut"],
                            )
                            count[j] += sum(1 for _ in event_indices(v, 1.0, True))
                    exposure.append(
                        dict(
                            profile,
                            knock=count[0],
                            doorbell=count[1],
                            hours=sum(r[0] for r in neg) / RATE / 3600,
                            reviewed_events=json.dumps(wrong),
                        )
                    )
    csvwrite(ROOT / "metrics/m3-personal-events.csv", results)
    csvwrite(ROOT / "metrics/m3-personal-exposure.csv", exposure)
    csvwrite(ROOT / "metrics/m3-personal-pairs.csv", pairs)


if __name__ == "__main__":
    with threadpool_limits(limits=1):
        evaluate()
