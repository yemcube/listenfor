"""Choose the deployment candidate on validation only."""

import csv
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent
ART = ROOT / "artifacts"

if __name__ == "__main__":
    with (ROOT / "metrics/val-events.csv").open() as f:
        r = [
            x
            for x in csv.DictReader(f)
            if x["stage"] == "gated" and x["sensitivity"] == "Balanced" and x["role"] == "pos"
        ]
    utility = {}
    for m in ("B1", "B2", "B1 context", "B1 event"):

        def recall(kind, bins):
            group = [x for x in r if x["model"] == m and x["kind"] == kind and x["bin"] in bins]
            return sum(int(x["hit"]) for x in group) / len(group)

        utility[m] = 0.7 * recall("knock", {"far", "very_far"}) + 0.3 * recall(
            "doorbell", {"clean", "across", "far", "very_far"}
        )
    selected = max(utility, key=utility.get)
    calibration = json.loads((ART / "calibration.json").read_text())
    (ART / "settings.json").write_text(json.dumps(calibration[selected]["gated"], indent=2) + "\n")
    chosen = {
        "model": selected,
        "file": {
            "B1": "listen_for.tflite",
            "B2": "compact.tflite",
            "B1 context": "context.tflite",
            "B1 event": "context.tflite",
        }[selected],
        "frontend": "relative_log_mel" if selected == "B2" else "waveform",
        "validation_utility": utility,
    }
    (ART / "deployment.json").write_text(json.dumps(chosen, indent=2) + "\n")
    print(chosen)
