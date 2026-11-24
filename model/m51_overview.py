"""Two small handoff figures backed by the trace and received-recording ledgers."""

import csv
import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.lines import Line2D
import numpy as np

from m51_metrics import MET, ROOT, EBRS

OUT = ROOT / "plots/m51"


def read(key):
    with (MET / key).open(encoding="utf8") as f:
        return list(csv.DictReader(f))


def reality():
    rows = read("m51-real-ebr.csv")
    bursts = read("m51-real-burst-ebr.csv")
    ids = ["186517", "413742", "372230", "372231", "372232"]
    labels = [
        "Ragamuffin · about 10 m",
        "Opposite side of office door",
        "Inside room · take 1",
        "Inside room · take 2",
        "Inside room · take 3",
    ]
    fig, ax = plt.subplots(figsize=(8.6, 3.4), layout="constrained")
    for e in EBRS:
        ax.axvline(e, color="#adb7c0", linestyle=":", linewidth=0.9)
    for i, k in enumerate(ids):
        points = [float(r["ebr_db"]) for r in rows if r["id"] == k]
        group = [float(r["ebr_db"]) for r in bursts if r["id"] == k]
        ax.scatter(
            points,
            i + 0.10 * np.sin(np.arange(len(points)) * 2.4),
            s=19,
            color="#277b8a",
            alpha=0.65,
            edgecolors="none",
        )
        ax.scatter(group, [i - 0.18] * len(group), marker="D", s=24, color="#8c482b")
    ax.set_yticks(range(len(ids)), labels)
    ax.invert_yaxis()
    ax.set_xticks([0, 3, 6, 12, 18, 24, 30, 36])
    ax.set_xlim(-1, 40)
    ax.set_xlabel("Estimated active event-to-background ratio (dB)")
    ax.set_title("Real knocks in three recording setups", loc="left", weight="bold")
    ax.legend(
        handles=[
            Line2D(
                [], [], marker="o", linestyle="", color="#277b8a", label="One 50 ms attack mask"
            ),
            Line2D([], [], marker="D", linestyle="", color="#8c482b", label="Union over a burst"),
        ],
        loc="lower right",
        fontsize=8,
    )
    ax.spines[["top", "right", "left"]].set_visible(False)
    fig.savefig(OUT / "received-ebr.png", dpi=155)
    plt.close(fig)


def summary():
    rows = [r for r in read("m51-chosen-recall.csv") if r["split"] == "test"]
    fig, axes = plt.subplots(1, 3, figsize=(11, 3.7), sharey=True)
    fig.subplots_adjust(left=0.07, right=0.99, top=0.76, bottom=0.2, wspace=0.12)
    for ax, kind, title, target in zip(
        axes,
        ("knock", "tonal", "generic"),
        ("Taught knock bursts", "Taught tones", "Generic knocks"),
        (0.95, 0.95, 0.80),
    ):
        ax.axhline(target, color="#ad5946", lw=1, ls=":")
        for en, color in (("near", "#16768a"), ("seat", "#6e4d94"), ("none", "#16768a")):
            for mode, ls in (("profile", "-"), ("transfer", "--")):
                q = sorted(
                    [
                        r
                        for r in rows
                        if r["kind"] == kind and r["mode"] == mode and r["enroll"] == en
                    ],
                    key=lambda r: int(r["ebr"]),
                )
                if q:
                    ax.plot(
                        [int(r["ebr"]) for r in q],
                        [float(r["recall"]) for r in q],
                        color=color,
                        ls=ls,
                        marker="o" if mode == "profile" else None,
                        ms=4,
                    )
        ax.set_xticks(EBRS)
        ax.set_xlabel("Event/background (dB)")
        ax.set_title(title)
        ax.set_ylim(-0.03, 1.04)
        ax.grid(alpha=0.16)
        ax.spines[["top", "right"]].set_visible(False)
    axes[0].set_ylabel("Held-out recall")
    fig.suptitle("M5.1 held-out detections at frozen development cuts", fontweight="bold")
    fig.legend(
        handles=[
            Line2D([], [], color="#16768a", label="Near / generic"),
            Line2D([], [], color="#6e4d94", label="Seat"),
            Line2D([], [], color="#444", label="Enrollment-specific cut"),
            Line2D([], [], color="#444", ls="--", label="Phone-only default"),
            Line2D([], [], color="#ad5946", ls=":", label="Target"),
        ],
        loc="upper center",
        bbox_to_anchor=(0.5, 0.927),
        ncol=5,
        fontsize=8,
        frameon=False,
    )
    fig.savefig(OUT / "held-out-recall.png", dpi=150)
    plt.close(fig)


def chosen_curves():
    import gzip
    from collections import defaultdict

    with gzip.open(MET / "m51-det.csv.gz", "rt", encoding="utf8", newline="") as source:
        points = list(csv.DictReader(source))
    frozen = read("m51-operating-points.csv")
    fig, axes = plt.subplots(1, 3, figsize=(11, 3.9), sharey=True)
    fig.subplots_adjust(left=0.07, right=0.99, top=0.76, bottom=0.19, wspace=0.15)
    for ax, (model, title, budget) in zip(
        axes,
        [
            ("wave-head", "Taught knock bursts", 0.2),
            ("landmark-wave", "Taught tones", 0.2),
            ("patch-head", "Generic knocks", 0.5),
        ],
    ):
        ax.axvline(budget, color="#a65243", ls=":", lw=1.2)
        ax.axhline(0.8 if model == "patch-head" else 0.95, color="#a65243", ls=":", lw=1.2)
        for arm, style in (("none", "-"), ("seat", "-"), ("near", "--")):
            for eb, color in ((12, "#16768a"), (30, "#704f95")):

                def matches(r):
                    return (
                        r["model"] == model
                        and r["split"] == "test"
                        and r["enroll"] == arm
                        and int(r["ebr"]) == eb
                    )

                rates = defaultdict(float)
                for r in filter(matches, points):
                    x = float(r["worst_fa_h"])
                    rates[x] = max(rates[x], float(r["recall"]))
                if not rates:
                    continue
                x = sorted(rates)
                ax.step(
                    x,
                    np.maximum.accumulate([rates[t] for t in x]),
                    where="post",
                    color=color,
                    ls=style,
                    lw=1.6,
                )
                r = next(r for r in frozen if r["policy"] == "profile" and matches(r))
                ax.scatter(
                    float(r["worst_fa_h"]),
                    float(r["recall"]),
                    color=color,
                    marker="o" if arm != "near" else "^",
                    s=27,
                )
        ax.set_xscale("symlog", linthresh=0.3, linscale=0.5)
        ax.set_xlim(-0.015, 1300)
        ax.set_xticks([0, 0.2, 1, 10, 100, 1000], ["0", ".2", "1", "10", "100", "1k"])
        ax.set_title(title)
        ax.set_xlabel("Worst profile false alerts/h")
        ax.set_ylim(-0.04, 1.05)
        ax.grid(alpha=0.16)
    axes[0].set_ylabel("Held-out recall")
    fig.suptitle("Recall and false alerts on the measured-room EBR rows", weight="bold")
    fig.legend(
        handles=[
            Line2D([], [], color="#16768a", label="+12 dB"),
            Line2D([], [], color="#704f95", label="+30 dB"),
            Line2D([], [], color="#555", marker="o", label="Seat / generic"),
            Line2D([], [], color="#555", ls="--", marker="^", label="Near"),
            Line2D([], [], color="#a65243", ls=":", label="Target"),
        ],
        loc="upper center",
        bbox_to_anchor=(0.5, 0.93),
        ncol=5,
        fontsize=8,
        frameon=False,
    )
    fig.savefig(OUT / "selected-det.png", dpi=150)
    plt.close(fig)


if __name__ == "__main__":
    reality()
    summary()
    chosen_curves()
