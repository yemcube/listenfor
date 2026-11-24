"""Build a short CC0 conformance WAV and trace for an independent Android port."""

import csv
import json
from pathlib import Path
import sys
import numpy as np
import soundfile as sf

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from reference.stream_detect import (
    Scorer,
    Decisions,
    evidence,
    impacts,
    pair_weight,
    RATE,
    WINDOW,
    HOP,
    detect,
)


def main():
    ref = ROOT / "reference"
    scenes = {r["path"]: r for r in json.loads((ROOT / "data/scenes.json").read_text())}
    src = {r["id"]: r for r in csv.DictReader((ROOT / "sources.csv").open(encoding="utf8"))}
    chosen = ["006511.wav", "006192.wav"]
    parts = [np.zeros(12000, np.int16)]
    credits = []
    for file in chosen:
        row = scenes[file]
        assert row["attenuation"] == 0
        for key in (row["id"], row["bg"]):
            item = src[key]
            assert "/zero/" in item["license"]
            credits.append({k: item[k] for k in ("id", "title", "uploader", "license", "source")})
        parts.extend(
            [sf.read(ROOT / "data/scenes" / file, dtype="int16")[0], np.zeros(16000, np.int16)]
        )
    path = ref / "conformance.wav"
    sf.write(path, np.concatenate(parts), RATE, subtype="PCM_16")
    x, _ = sf.read(path, dtype="float32")
    config = json.loads((ROOT / "artifacts/deployment.json").read_text())
    scorer = Scorer(config["model"], ROOT / "artifacts" / config["file"])
    state = Decisions(json.loads((ROOT / "artifacts/settings.json").read_text())["Balanced"])
    frames = []
    for end in range(WINDOW, len(x) + 1, HOP):
        w = x[end - WINDOW : end]
        sem = scorer.run(w)
        gate = evidence(w)
        pair = float(pair_weight(impacts(w)))
        events = state.update(sem, gate, end, pair)
        frames.append(
            dict(
                end=end, semantic=sem.tolist(), gate=list(map(bool, gate)), pair=pair, events=events
            )
        )
    expected = [e for frame in frames for e in frame["events"]]
    assert list(detect(path)) == expected
    out = dict(
        rate=RATE,
        sensitivity="Balanced",
        credits=credits,
        changes="Resampled, cropped, repeated/mixed with household backgrounds, phone-filtered and concatenated with silence.",
        frames=frames,
    )
    (ref / "conformance.json").write_text(
        json.dumps(out, indent=2, ensure_ascii=False) + "\n", encoding="utf8"
    )
    print(expected)


if __name__ == "__main__":
    main()
