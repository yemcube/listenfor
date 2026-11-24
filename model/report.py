"""Regenerate the report and figures from the frozen held-out event ledger."""

import csv
import json
import os
from collections import defaultdict
from pathlib import Path

import numpy as np
from scipy.stats import chi2

ROOT = Path(__file__).resolve().parent
os.environ.setdefault("MPLCONFIGDIR", str(ROOT / "data/matplotlib"))
import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt

M = ROOT / "metrics"
BINS = ["clean", "across", "far", "very_far"]
MODELS = ["B0 raw", "B0 matched", "B1", "B2", "B1 context", "B1 event"]
NAMES = {
    "B0 raw": "YAMNet raw",
    "B0 matched": "YAMNet + gain/related labels",
    "B1": "Linear embedding head",
    "B2": "Compact CNN",
    "B1 context": "Contextual embedding head",
    "B1 event": "Contextual head + impact verification",
}


def read(name):
    with (M / name).open(newline="", encoding="utf8") as f:
        return list(csv.DictReader(f))


def where(rows, **kwargs):
    return [r for r in rows if all(r[k] == val for k, val in kwargs.items())]


def hits(r):
    return sum(int(a["hit"]) for a in r)


def pct(r):
    return 100 * hits(r) / len(r)


def rate(r):
    neg = [a for a in r if a["role"] in ("reel", "field")]
    counts = np.array([sum(int(a[k]) for a in neg) for k in ("knock_events", "bell_events")])
    hours = sum(float(a["duration"]) for a in neg) / 3600
    return counts, hours


def latency(r, k):
    collection = [
        float(a["latency"])
        for a in r
        if a["role"] == "pos" and a["kind"] == k and a["latency"] != ""
    ]
    return (
        "—"
        if not collection
        else " / ".join(f"{x:.2f}" for x in np.quantile(collection, [0.5, 0.9]))
    )


def table(headers, rows):
    return "\n".join(
        ["| " + " | ".join(headers) + " |", "|" + "|".join("---" for _ in headers) + "|"]
        + ["| " + " | ".join(map(str, r)) + " |" for r in rows]
    )


def diff_interval(rows, selected):
    # Cluster bootstrap by uploader. Trial variants and bins stay together.
    sources = {
        r["id"]: r["uploader"] for r in csv.DictReader((ROOT / "sources.csv").open(encoding="utf8"))
    }
    by = defaultdict(lambda: [0, 0])
    for r in rows:
        if (
            r["model"] not in (selected, "B0 raw")
            or r["role"] != "pos"
            or r["kind"] != "knock"
            or r["bin"] not in ("far", "very_far")
        ):
            continue
        au = by[sources[r["source"]]]
        if r["model"] == selected:
            au[0] += int(r["hit"])
            au[1] += 1
        else:
            au[0] -= int(r["hit"])
    a = np.array(list(by.values()))
    rng = np.random.default_rng(76)
    s = a[rng.integers(0, len(a), (10000, len(a)))].sum(axis=1)
    return np.quantile(100 * s[:, 0] / s[:, 1], [0.025, 0.975])


def main():
    data = read("test-events.csv")
    natural = read("intact-test.csv")
    selected = json.loads((ROOT / "artifacts/deployment.json").read_text())["model"]
    benchmark = json.loads((M / "verification.json").read_text())
    paired = where(data, stage="gated", sensitivity="Balanced")
    winner = where(paired, model=selected)
    positive = where(winner, role="pos")
    figdir = ROOT / "plots"
    figdir.mkdir(exist_ok=True)
    fig, axes = plt.subplots(1, 2, figsize=(10, 4.3), sharey=True)
    colors = ["#646b75", "#a65b00", "#0d7b74", "#9466a1", "#547ca9", "#164bc5"]
    for k, (ax, kind) in enumerate(zip(axes, ["knock", "doorbell"])):
        for name, color in zip(MODELS, colors):
            r = where(paired, model=name, role="pos", kind=kind)
            ax.plot(
                range(4),
                [pct(where(r, bin=b)) for b in BINS],
                marker="o",
                color=color,
                linewidth=2.7 if name == selected else 1.2,
                label=name,
            )
        ax.set(
            title=kind.capitalize(),
            xticks=range(4),
            xticklabels=["Clean", "Across", "Far", "Very far"],
            ylim=(-2, 102),
        )
        ax.grid(axis="y", alpha=0.24)
    axes[0].set_ylabel("Event recall (%)")
    fig.legend(*axes[0].get_legend_handles_labels(), loc="lower center", ncol=3, frameon=False)
    fig.tight_layout(rect=[0, 0.16, 1, 1])
    fig.savefig(figdir / "recall.png", dpi=150)
    plt.close(fig)

    thresholds = ["Low", "Balanced", "High"]
    bysens = [where(data, model=selected, stage="gated", sensitivity=k) for k in thresholds]
    fig, ax = plt.subplots(figsize=(6.8, 3.4))
    results = np.array([rate(r)[0] / rate(r)[1] for r in bysens])
    ax.bar(thresholds, results[:, 0], color="#164bc5", label="Knock")
    ax.bar(thresholds, results[:, 1], bottom=results[:, 0], color="#189d91", label="Doorbell")
    ax.set_ylabel("False alerts per hour")
    ax.set_ylim(0, max(1.5, results.sum(axis=1).max() * 1.28))
    for i, y in enumerate(results.sum(axis=1)):
        ax.text(i, y + 0.02, f"{y:.2f}", ha="center")
    ax.legend(loc="upper left", frameon=False, ncol=2)
    fig.tight_layout()
    fig.savefig(figdir / "false-alerts.png", dpi=150)
    plt.close(fig)

    lines = ["# Held-out evaluation", ""]
    far = lambda r: [
        a
        for a in r
        if a["kind"] == "knock" and a["role"] == "pos" and a["bin"] in ("far", "very_far")
    ]
    a = far(winner)
    b = far(where(paired, model="B0 raw"))
    counts, hours = rate(winner)
    lower, upper = diff_interval(paired, selected)
    natural_far = [
        r
        for r in natural
        if r["model"] == selected and r["kind"] == "knock" and r["bin"] in ("far", "very_far")
    ]
    lines += [
        f"At Balanced, {NAMES[selected].lower()} detected **{hits(a)}/{len(a)} far and very-far programmed knocks ({pct(a):.1f}%)**, compared with **{hits(b)}/{len(b)} ({pct(b):.1f}%)** for tuned raw YAMNet. The paired gain was {pct(a)-pct(b):.1f} percentage points (95% uploader-cluster bootstrap interval {lower:.1f} to {upper:.1f}). It issued **{counts.sum()} false alerts in {hours:.2f} hours ({counts.sum()/hours:.2f}/h)**.",
        "",
        f"With original recording timing, the selected model detected {hits(natural_far)}/{len(natural_far)} far and very-far knocks. The release decision for this run is in [STATUS.md](STATUS.md).",
        "",
        "## Programmed events",
        "",
        "Each knock bin has 64 trials from 32 source recordings. Each bell bin has 96 trials from 48 recordings. Two independent schedules or crops per source are reused across conditions. Knock trials use 2–5 placements of one extracted attack. Bell trials use a continuous excerpt. The clean bin is a close-source mix at +30 dB SNR. The across, far and very-far bins use 15, 28 and 40 dB attenuation at +20, +5 and −5 dB SNR respectively. SNR uses foreground RMS on samples above 4% of its peak and full background RMS, before the phone chain. These settings have no measured mapping to meters.",
        "",
        "![Recall against distance simulation](plots/recall.png)",
        "",
    ]
    for kind in ("knock", "doorbell"):
        lines += [
            "### " + kind.capitalize() + " recall (%)",
            "",
            table(
                ["Balanced, rhythm enabled", "Clean", "Across", "Far", "Very far"],
                [
                    [NAMES[m]]
                    + [f"{pct(where(paired,model=m,role='pos',kind=kind,bin=b)):.1f}" for b in BINS]
                    for m in MODELS
                ],
            ),
            "",
        ]
    lines += [
        "## Event stage, latency and alarm rate",
        "",
        "Scores-only uses independently calibrated thresholds. Bypass uses the gated thresholds with all event evidence disabled, isolating the effect of enabling the stage at the same numerical setting. Gated is the deployed algorithm for that candidate. Latency is from the first injected impact or start of the cropped chime to the end of the first matching inference window. Misses are excluded from latency. A correct-label alert must fall between the annotated start and 480 ms after the foreground ends. Class-specific two-second cooldown applies throughout. Elapsed audio time excludes Android capture, inference and notification delays.",
        "",
    ]
    rows = []
    for m in MODELS:
        for stage in ("scores", "gate bypassed", "gated"):
            r = where(data, model=m, stage=stage, sensitivity="Balanced")
            c, h = rate(r)
            rows.append(
                [
                    m,
                    stage,
                    f"{pct(far(r)):.1f}",
                    f"{pct(where(r,role='pos',kind='doorbell')):.1f}",
                    f"{c[0]} / {c[1]}",
                    f"{sum(c)/h:.2f}",
                    latency(r, "knock"),
                    latency(r, "doorbell"),
                ]
            )
    lines += [
        table(
            [
                "Model",
                "Stage",
                "Far + very-far knock %",
                "All bell %",
                "False knock / bell",
                "FA/h",
                "Knock p50 / p90 (s)",
                "Bell p50 / p90 (s)",
            ],
            rows,
        ),
        "",
        "## Negative exposure and sensitivity",
        "",
        "The stitched test uses twelve ten-minute tracks drawn from 490 held-out clips (65.8 minutes of original material). Varying gain, distant filtering and new joins extend playback to two hours. Two additional unaltered five-minute field recordings cover a kitchen and a living room. Cooldowns continue across joins. Each track starts with fresh state. The 2.17 hours contain repeated source content.",
        "",
    ]
    rows = []
    for label, r in zip(thresholds, bysens):
        c, h = rate(r)
        lo = 0 if c.sum() == 0 else chi2.ppf(0.025, 2 * c.sum()) / (2 * h)
        hi = chi2.ppf(0.975, 2 * (c.sum() + 1)) / (2 * h)
        rows.append(
            [
                label,
                f"{pct(far(r)):.1f}",
                f"{pct(where(r,role='pos',kind='doorbell')):.1f}",
                f"{rate(where(r,role='reel'))[0].sum()} / 2.00 h",
                f"{rate(where(r,role='field'))[0].sum()} / 0.17 h",
                f"{c.sum()/h:.2f}",
                f"{lo:.2f}–{hi:.2f}",
            ]
        )
    lines += [
        table(
            [
                "Sensitivity",
                "Far knock %¹",
                "Bell %",
                "Stitched FAs",
                "Field FAs",
                "Combined FA/h",
                "Poisson 95% interval /h",
            ],
            rows,
        ),
        "",
        "¹ Far and very far combined. Poisson intervals assume independent events at a constant rate. Repeated material and clustered confusers make them descriptive. Field recordings have weak environment labels. Field alerts count as false under the assumption that no visitor arrived.",
        "",
        "The four false knock alerts overlapped a cupboard recording (one) and a hammer recording (three). Six false bell alerts overlapped clocks, five overlapped ringtones or a ringtone join, and two overlapped slide guitar. One alarm-clock recording triggered five times. [False-alert timestamps and source IDs](metrics/false-alerts.csv)",
        "",
        "![False alerts by sensitivity](plots/false-alerts.png)",
        "",
        "## Original timing",
        "",
        "The following check keeps each full held-out recording, including its original hit count, dynamics and spacing. It adds the same types of acoustic transformation and a different fixed background per source. Each cell gives knock / doorbell recall (%), over 32 / 48 recordings. Source labels are weak and include single knocks, mixed scenes and other incidental transients. A hit can be credited anywhere in the source interval plus 480 ms. This check has no verified first-impact annotations.",
        "",
        table(
            ["Balanced, rhythm enabled"] + [b.replace("_", " ") for b in BINS],
            [
                [m]
                + [
                    " / ".join(
                        f"{pct(where(natural,model=m,kind=k,bin=b)):.1f}"
                        for k in ("knock", "doorbell")
                    )
                    for b in BINS
                ]
                for m in MODELS
            ],
        ),
        "",
        "A separate pass plays the unfiltered, unmixed source clips with one second of lead-in and tail. The per-clip outcomes appear under the native role in the event ledger.",
        "",
        table(
            ["Native clip recall (%)", "Knock", "Doorbell"],
            [
                [m]
                + [
                    f"{pct(where(paired,model=m,role='native',kind=k)):.1f}"
                    for k in ("knock", "doorbell")
                ]
                for m in MODELS
            ],
        ),
        "",
        "## Model selection and interpretation",
        "",
        "B0 raw uses Knock and the maximum of Doorbell and Ding-dong. B0 matched gives the upstream scores the same level normalization as the learned heads, with related Tap/Thump and Chime scores weighted at 0.35. B1 fits a linear 3-way head on frozen YAMNet embeddings. B2 is a separate compact log-mel CNN. B1 context learns the current embedding and its difference from a causal background embedding. B1 event fuses the two YAMNet heads for knocks and checks the timbre and waveform consistency of consecutive impacts. Its bell path uses B1. All use the same basic causal onset and tonal gates for their gated rows.",
        "",
        "Validation uses one hour of stitched negatives. Balanced chooses the lowest per-label threshold giving zero validation false events. High allows two per label and Low halves the remaining distance from Balanced to 1. Variants and impact weights were explored on validation. Model choice weighted far knock recall 70% and all-bin bell recall 30%. The final choice and thresholds were frozen before evaluating test. Every test model uses the exported TFLite forward pass or the original YAMNet scores. There is no device-in-the-loop result.",
        "",
        "The programmed knock test reuses one impact with gain changes. Spectral and waveform matching can benefit from this structure. The original-timing table is necessary to assess transfer. A neighboring door can have the same acoustic signature as the user's door. The short field exposure, small number of bell uploaders and absence of microphone recordings from intended handset positions limit any deployment claim.",
        "",
        "[Validation events](metrics/val-events.csv) · [Test events](metrics/test-events.csv) · [Original timing](metrics/intact-test.csv) · [TFLite and CLI checks](metrics/verification.json)",
    ]
    (ROOT / "RESULTS.md").write_text("\n".join(lines) + "\n", encoding="utf8")
    summary = dict(
        selected=selected,
        far=dict(hit=hits(a), total=len(a), raw=hits(b), interval=[lower, upper]),
        false_counts=counts.tolist(),
        hours=hours,
        knock_latency=latency(winner, "knock"),
        bell_latency=latency(winner, "doorbell"),
        recall={
            k: [pct(where(positive, kind=k, bin=b)) for b in BINS] for k in ["knock", "doorbell"]
        },
        intact={
            k: [pct(where(natural, model=selected, kind=k, bin=b)) for b in BINS]
            for k in ["knock", "doorbell"]
        },
    )
    (M / "summary.json").write_text(json.dumps(summary, indent=2) + "\n")
    print(json.dumps(summary))


if __name__ == "__main__":
    main()
