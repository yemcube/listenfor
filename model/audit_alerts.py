"""Attribute held-out false alerts to the recordings overlapping their decision windows."""

import csv
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from evaluate import load, eligible, events
from reference.stream_detect import LABELS, WINDOW, RATE

if __name__ == "__main__":
    art = ROOT / "artifacts"
    selected = json.loads((art / "deployment.json").read_text())["model"]
    thresholds = json.loads((art / "settings.json").read_text())["Balanced"]
    src = {r["id"]: r for r in csv.DictReader((ROOT / "sources.csv").open(encoding="utf8"))}
    found = []
    for row in load("test"):
        if row["role"] not in ("reel", "field"):
            continue
        for k, threshold in enumerate(thresholds):
            for t in events(row["times"], eligible(row, selected, k, True), threshold):
                nearby = []
                seg = row.get("segments", [])
                for i, (start, key, _) in enumerate(seg):
                    stop = seg[i + 1][0] if i + 1 < len(seg) else row["n"]
                    if stop > t - WINDOW and start < t:
                        nearby.append(src[key])
                found.append(
                    dict(
                        track=row["id"],
                        seconds=t / RATE,
                        label=LABELS[k],
                        ids="|".join(a["id"] for a in nearby),
                        titles="|".join(a["title"] for a in nearby),
                        categories="|".join(a["category"] for a in nearby),
                    )
                )
    with (ROOT / "metrics/false-alerts.csv").open("w", encoding="utf8", newline="") as f:
        writer = csv.DictWriter(
            f, fieldnames=["track", "seconds", "label", "ids", "titles", "categories"]
        )
        writer.writeheader()
        writer.writerows(found)
    print(len(found))
