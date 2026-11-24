"""Render target decisions, matched baselines, ablations and exposure-normalized cause rates."""

import csv
import json
import os
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
os.environ.setdefault("MPLCONFIGDIR", str(ROOT / "data/matplotlib"))
import matplotlib.pyplot as plt
import numpy as np
from scipy.stats import chi2
from m2_evaluate import NEG, DATA, MET, rows_for
from m2_scenes import sources

KINDS = ("knock", "doorbell")


def read(name):
    with (MET / name).open(encoding="utf8") as f:
        return list(csv.DictReader(f))


def subset(rows, **criteria):
    return [r for r in rows if all(r[k] == str(v) for k, v in criteria.items())]


def recall(rows, **criteria):
    r = subset(rows, **criteria)
    return sum(int(v["hit"]) for v in r), len(r)


def rate(pair):
    h, n = pair
    return "—" if not n else f"{h}/{n} ({100*h/n:.1f}%)"


def alarm(rows):
    r = [v for v in rows if v["role"] in NEG]
    count = sum(int(v["knock"]) + int(v["doorbell"]) for v in r)
    hours = sum(float(v["duration"]) for v in r) / 3600
    return count, hours


def latencies(rows, kind):
    return np.array(
        [
            float(v["latency"])
            for v in rows
            if v["kind"] == kind and v["condition"] == "snr" and v["hit"] == "1"
        ]
    )


def quant(a, q):
    return "—" if not len(a) else f"{np.percentile(a,q):.2f}"


def table(header, rs):
    return "\n".join(
        "| " + " | ".join(map(str, r)) + " |" for r in [header, ["---"] * len(header), *rs]
    )


def main():
    full = read("m2-test.csv")
    m2 = subset(full, model="Balanced")
    m1 = read("m2-matched-m1.csv")
    val = read("m2-val.csv")
    alerts = read("m2-test-alerts.csv")
    rt = json.loads((MET / "m2-runtime.json").read_text())
    cfg = json.loads((ROOT / "artifacts/settings-v2.json").read_text())
    models = [m1, m2]
    count, h = alarm(m2)
    interval = [
        0 if not count else 0.5 * chi2.ppf(0.025, 2 * count) / h,
        0.5 * chi2.ppf(0.975, 2 * (count + 1)) / h,
    ]
    out = ["# M2 held-out evaluation"]
    out.append(
        "Balanced uses the validation-selected "
        + cfg["modes"][0]
        + " path for knocks and "
        + cfg["modes"][1]
        + " for doorbells. Every M2 test decision below came from the exported PCM-input graph with frozen thresholds. M1 was replayed on the identical new waveforms."
    )
    summary = []
    checks = []
    for kind, s, target in [("knock", 10, 0.90), ("knock", 5, 0.70), ("doorbell", 5, 0.95)]:
        pairs = [recall(v, condition="snr", kind=kind, snr=s) for v in models]
        met = pairs[-1][0] >= target * pairs[-1][1]
        summary.append(
            [
                f"{kind.capitalize()} +{s} dB",
                f"≥{100*target:.0f}%",
                *[rate(p) for p in pairs],
                "Met" if met else "Missed",
            ]
        )
        checks.append(met)
    rates = [alarm(r) for r in models]
    checks.append(count / h <= 0.5)
    summary.append(
        [
            "False alerts",
            "≤0.50/h",
            *[f"{n}/{hours:.2f} h ({n/hours:.2f}/h)" for n, hours in rates],
            "Met" if checks[-1] else "Missed",
        ]
    )
    delays = [np.concatenate([latencies(v, k) for k in KINDS]) for v in models]
    checks.append(bool(len(delays[1]) and np.max(delays[1]) < 1.5))
    summary.append(
        [
            "Latest detected event, SNR ladder",
            "<1.50 s",
            *[quant(a, 100) + " s" for a in delays],
            "Met on hits" if checks[-1] else "Missed",
        ]
    )
    out.append(table(["Matched measure", "Target", "M1", "M2", "M2 result"], summary))
    out.append(
        "Latency is elapsed audio from the first scheduled attack or the start of the cropped ring to the exclusive end of the alert window. Misses have no finite alert latency. The handset capture, notification and power paths remain unmeasured."
    )
    out.append("## SNR and level sweeps")

    def curves(condition, field, levels):
        return table(
            [field + " (dB)", "M1 knock", "M2 knock", "M1 bell", "M2 bell"],
            [
                [
                    f"{s:+d}",
                    *[
                        rate(recall(m, kind=k, condition=condition, **{field: s}))
                        for k in KINDS
                        for m in models
                    ],
                ]
                for s in levels
            ],
        )

    out.append(
        "Each test condition reuses one schedule per recording, including 32 knocks and 46 bells. The receiving signal loses 20 dB before mixing. SNR compares post-filter foreground and background over the same onset samples. Each clip gets one vote. Multiple source recordings can come from the same uploader or door."
    )
    out.append(curves("snr", "snr", [20, 15, 10, 5, 0, -5]))
    out.append("![Recall by SNR and attenuation](plots/m2-curves.png)")
    out.append(
        "The separate loss sweep keeps the filtered room path and background level fixed for each trial. Losses of 0, 10, 20, 28 and 40 dB give receiving SNRs of +30, +20, +10, +2 and −10 dB. The dry +30 dB close control below uses the direct path."
    )
    out.append(curves("level", "attenuation", [0, 10, 20, 28, 40]))
    out.append(
        table(
            ["Control", "M1 knock", "M2 knock", "M1 bell", "M2 bell"],
            [
                [label, *[rate(recall(m, kind=k, condition=cond)) for k in KINDS for m in models]]
                for cond, label in [
                    ("close", "Dry +30 dB"),
                    ("original", "Original timing, unaltered source"),
                    ("intact", "Original timing, +5 dB noise"),
                ]
            ],
        )
    )
    out.append(
        "Original-timing clips carry weak recording labels. In the +5 dB intact test the foreground remains continuous, with its active-sample RMS used for SNR. A correct-label alert must land inside the labeled interval or the following 480 ms. Exact first-impact latency is reported only for programmed trials."
    )
    out.append("## M1 diagnosis")
    out.append(
        "At the deployed M1 cutoff, the frame stage detected 12/24 clean validation knocks. Its rise gate passed all 12 and the pair verifier retained 4. At +10 dB and 20 dB attenuation the counts were 15, 14 and 1. The verifier raises spectral similarity to the 16th power and multiplies by waveform correlation and a background penalty. Modest timbre changes sharply reduce the score. The bell frame stage caught 9/18 clean examples and its gate passed all nine. These controls locate separate recognition and verification losses. Correctly resampled loud audio alone did not restore clean recall."
    )
    out.append("![M1 frame, gate and verifier recall on validation](plots/m2-m1-diagnosis.png)")
    out.append(
        "Structural transmission matters for an impact on the door itself. Savage and Fothergill measured door slams and an airborne loudspeaker between rooms and attributed 10–20 dB differences to transmission through the structure. Their source was a slam. It supplies evidence for varying the simulated path, while leaving the level of a person's knuckles at the owner's phone unknown. [Impact transmission measurements](https://www.ioa.org.uk/system/files/publications/JE%20SAVAGE%20LC%20FOTHERGILL%20REDUCTION%20OF%20NOISE%20NUISANCE%20FROM%20FOOTSTEPS%20ON%20STAIRS%20AND%20SLAMMED%20DOORS.pdf)"
    )
    out.append(
        "A fixed 0.5 diagnostic cutoff distinguishes the new model's clean signal recognition from the cost of requiring rare false alerts. These diagnostic cutoffs were specified before test."
    )
    out.append(
        table(
            ["M2 diagnostic", "Dry close knock", "Dry close bell", "Held-out FA/h"],
            [
                [
                    mode,
                    *[rate(recall(group, kind=k, condition="close")) for k in KINDS],
                    f"{alarm(group)[0]/alarm(group)[1]:.2f}",
                ]
                for mode in ("frame at 0.5", "mobile at 0.5", "group at 0.5", "Balanced")
                for group in [subset(full, model=mode)]
            ],
        )
    )
    out.append(
        "M1 tied level loss, path filtering and a global background RMS to one distance label. Replaying the exact phone filter and nonlinear gain on the two stems showed that its nominal +5 dB knock scenes had receiving onset SNRs of +1.1 / +8.2 / +25.4 dB at the 10th / 50th / 90th percentiles. Bells measured +0.4 / +10.8 / +26.1 dB. Some trials were harsher than specified, while the median was easier. Kim measured about 21 dB across an example closed interior door with a 9.4 mm bottom opening. A knock also excites the panel itself, and rooms, gaps and background change the receiving level. The 20 dB reference is a plausible scenario. No measurement here maps 28 or 40 dB to a number of rooms. [Measured door transmission](https://www.jstage.jst.go.jp/article/jaabe/11/1/11_205/_pdf) · [M1 stem measurements](metrics/m2-m1-receiver.csv) · [Stage diagnosis](metrics/m2-diagnosis.csv)"
    )
    out.append(
        "On the unchanged M1 programmed benchmark, the old model caught 6/64 knocks at +5 dB and 2/64 at −5 dB, with 22/96 and 9/96 bells. The M2 replay on those exact WAVs follows. The original M1 negative reels and DEMAND sessions are broken out below."
    )
    out.append(
        table(
            ["M1 programmed WAVs", "M2 knock", "M2 bell"],
            [
                [b, *[rate(recall(m2, condition="M1-" + b, kind=k)) for k in KINDS]]
                for b in ["clean", "across", "far", "very_far"]
            ],
        )
    )
    out.append("## False alerts and latency")
    out.append(
        table(
            ["Negative material", "Hours", "M1 knock / bell", "M2 knock / bell", "M2 FA/h"],
            [
                [
                    label,
                    f"{hrs:.3f}",
                    *[
                        f"{sum(int(v['knock']) for v in r)} / {sum(int(v['doorbell']) for v in r)}"
                        for r in groups
                    ],
                    f"{alarm(groups[1])[0]/hrs:.2f}",
                ]
                for role, label in [
                    ("reel", "M1 stitched household"),
                    ("field", "DEMAND continuous"),
                    ("extra", "New source clips"),
                    ("tv", "CHiME living room TV / video games"),
                ]
                for groups in [[subset(m, role=role) for m in models]]
                for hrs in [alarm(groups[1])[1]]
            ],
        )
    )
    out.append(
        f"The combined M2 rate was {count/h:.2f}/h. Its descriptive 95% Poisson interval is {interval[0]:.2f}–{interval[1]:.2f}/h. Reused sources in stitched audio and bursts on a single confuser violate independence. {sum(int(a['crosses_join']) for a in alerts)} alerts had an inference window crossing a source join. The ledger assigns those alerts to the source playing at the decision time."
    )
    by_cause = Counter()
    exposure = Counter()
    names = {r["id"]: r["category"] for r in sources()}
    for a in alerts:
        by_cause[a["cause"], a["alert"]] += 1
    for r in rows_for("test"):
        if r["role"] not in NEG:
            continue
        seg = r.get("segments", [[0, r["id"], False]])
        for a, b in zip(seg, seg[1:] + [[r["n"], "", False]]):
            name = names.get(a[1], r["id"] if r["role"] == "field" else r["kind"])
            exposure[name] += (b[0] - a[0]) / 16000 / 3600
    out.append(
        table(
            ["End-of-window cause", "Hours", "Knock FAs", "Bell FAs", "FA/h within cause"],
            [
                [
                    c,
                    f"{v:.3f}",
                    by_cause[c, "knock"],
                    by_cause[c, "doorbell"],
                    f"{(by_cause[c,'knock']+by_cause[c,'doorbell'])/v:.2f}",
                ]
                for c, v in sorted(
                    exposure.items(),
                    key=lambda p: (-by_cause[p[0], "knock"] - by_cause[p[0], "doorbell"], p[0]),
                )
            ],
        )
    )
    out.append(
        table(
            ["M2 latency, six SNR bins", "Hits", "p50", "p90", "Maximum", "Hits under 1.5 s"],
            [
                [
                    k,
                    len(a),
                    quant(a, 50),
                    quant(a, 90),
                    quant(a, 100),
                    f"{int(np.sum(a<1.5))}/{len(a)}",
                ]
                for k in KINDS
                for a in [latencies(m2, k)]
            ],
        )
    )
    out.append("## Ablation and model selection")
    out.append(
        "Frame uses the short-impact or tonal classifier alone. Physical adds impact pairing or tonal sustain. Mobile uses fine-tuned PANNs alone. Combined fuses the physical and mobile scores. Group adds the learned rhythm/decay verifier. Temporal adds two-hop confirmation and earlier-background contrast. Each candidate gets its own validation-calibrated thresholds. Eligible event paths were ranked by 35% +10 dB recall, 45% +5 dB recall and 20% original-timing recall per label, subject to the validation false-alert budget. The frame-only row is diagnostic. Balanced permits floor(0.25 × validation hours) false alerts per label, zero in 1.47 hours."
    )

    def abl(rows, mode):
        r = subset(rows, model=mode)
        n, hrs = alarm(r)
        return [
            mode,
            *[
                rate(recall(r, kind=k, condition="snr", snr=s))
                for k, s in [("knock", 10), ("knock", 5), ("doorbell", 5)]
            ],
            f"{n/hrs:.2f}",
        ]

    cols = ["Deployed-precision path", "Knock +10", "Knock +5", "Bell +5", "FA/h"]
    out.append("**Validation**")
    out.append(
        table(cols, [abl(read("m2-val-m1.csv"), "M1")] + [abl(val, m) for m in cfg["ablation"]])
    )
    out.append("**Held-out test**")
    out.append(
        table(
            cols, [abl(full, m) for m in [*cfg["ablation"], "Balanced", "no rearm", "gate bypass"]]
        )
    )
    out.append(
        "No rearm removes the quiet-period requirement while retaining cooldown. Gate bypass uses the semantic backbone score at the chosen numerical cutoff, or the short classifier for a physical-only selection. Similarity scores have different scales, so the independently calibrated mobile and frame rows are the fairer comparison of standalone choices."
    )
    out.append("## Runtime and field evidence")
    out.append(
        f"The single PCM-input flatbuffer is {rt['bytes']:,} bytes ({rt['bytes']/2**20:.2f} MiB). On one i9-12900KS CPU thread, graph inference took {rt['graph_ms_p50_p95'][0]:.2f} ms median / {rt['graph_ms_p50_p95'][1]:.2f} ms p95 per 160 ms hop. The reference including decisions took {rt['full_ms_p50_p95'][0]:.2f} / {rt['full_ms_p50_p95'][1]:.2f} ms. No physical mid-range Android phone was connected for latency, sustained CPU or power measurements."
    )
    out.append(
        f"All ten outputs were finite on {rt['parity_windows']} reference windows, including digital silence. The largest absolute difference from the independent feature pipeline was {max(rt['max_abs_by_channel']):.5f}. Whole-graph fp16 conversion had produced nonfinite values on quiet input. The release stores only large learned kernels in fp16 and keeps spectral analysis in float32."
    )
    if any(
        p.is_file()
        and p.suffix.lower() in {".m4a", ".wav", ".mp3", ".ogg", ".flac", ".aac", ".mp4"}
        for p in (DATA / "real").rglob("*")
    ):
        raise ValueError(
            "Real flat recordings are present. Review first-impact labels and add the independent field results."
        )
    out.append(
        "**Real flat.** No owner-supplied recordings were present at the final field-data check. There is no measured one-home, one-phone knock or bell result. CHiME and DEMAND contribute only negative exposure."
    )
    out.append(
        "[M1 report](RESULTS-M1.md) · [M1 matched replay](metrics/m2-matched-m1.csv) · [M2 validation](metrics/m2-val.csv) · [M2 test events](metrics/m2-test.csv) · [False-alert timestamps](metrics/m2-test-alerts.csv) · [Runtime and parity](metrics/m2-runtime.json) · [Android contract](CONTRACT.md)"
    )
    (ROOT / "RESULTS.md").write_text("\n\n".join(out) + "\n", encoding="utf8")
    contract = ROOT / "CONTRACT.md"
    pre, marker, post = contract.read_text(encoding="utf8").partition(
        "## Runtime and integration checks"
    )
    if not marker:
        raise ValueError("Missing contract runtime section")
    pre = pre.partition("## Validated operating point")[0].rstrip()
    operating = "\n\n".join(
        [
            "## Validated operating point",
            f"Knocks use **{cfg['modes'][0]}** and doorbells use **{cfg['modes'][1]}**. Compare scores inclusively against the stored thresholds.",
            table(
                ["Sensitivity", "Knock", "Doorbell"],
                [[s, *cfg[s]] for s in ("Low", "Balanced", "High")],
            ),
            f"The graph occupies {rt['bytes']:,} bytes. Its SHA-256 is `{rt['sha256']}`. Measured CPU graph time was {rt['graph_ms_p50_p95'][0]:.2f} ms median and {rt['graph_ms_p50_p95'][1]:.2f} ms p95. [Machine-readable deployment](artifacts/deployment-v2.json)",
        ]
    )
    contract.write_text(pre + "\n\n" + operating + "\n\n" + marker + post, encoding="utf8")
    fig, axes = plt.subplots(2, 2, figsize=(10, 6.8), sharey=True)
    for i, k in enumerate(KINDS):
        for ax, condition, field, levels, label in [
            (axes[i, 0], "snr", "snr", [-5, 0, 5, 10, 15, 20], "Receiver SNR (dB)"),
            (
                axes[i, 1],
                "level",
                "attenuation",
                [0, 10, 20, 28, 40],
                "Foreground loss (dB), fixed background",
            ),
        ]:
            for group, name, style in [
                (m1, "M1 event", "--o"),
                (subset(full, model="frame"), "M2 short classifier", ":s"),
                (subset(full, model="mobile"), "M2 mobile alone", "-.^"),
                (m2, "M2 Balanced", "-o"),
            ]:
                ps = [recall(group, kind=k, condition=condition, **{field: s}) for s in levels]
                ax.plot(levels, [100 * h / n for h, n in ps], style, markersize=4, label=name)
            ax.set(
                xlabel=label, ylabel=k.capitalize() + " recall (%)", ylim=(-3, 104), xticks=levels
            )
            ax.grid(alpha=0.23)
    handles, labels = axes[0, 0].get_legend_handles_labels()
    fig.legend(handles, labels, loc="upper center", ncol=4)
    fig.tight_layout(rect=(0, 0, 1, 0.93))
    fig.savefig(ROOT / "plots/m2-curves.png", dpi=160)
    print("Wrote RESULTS.md, CONTRACT.md and plots/m2-curves.png.", flush=True)


if __name__ == "__main__":
    main()
