"""Regenerate the Android personal fixture from the already licensed v2 WAV and trace."""

import json
from pathlib import Path
import numpy as np
import soundfile as sf
from listener_v4 import features, template, stream_scores, profile_score

assets = Path(__file__).resolve().parents[2] / "app/src/androidTest/assets"
pcm, _ = sf.read(assets / "conformance-v2-alerts.wav", dtype="int16")
generic = np.array(
    [
        r["scores"][0]
        for r in json.loads((assets / "conformance-v2-alerts.json").read_text())["frames"]
    ]
)
f = features(np.trunc(pcm / 4) / 32768)
out = []
for start, end, knock in [(0, 40000, True), (96000, 148000, False)]:
    t = template(pcm[start:end] / 32768, knock)
    values = stream_scores(t, f, generic, knock)
    out.append(
        dict(
            start=start,
            end=end,
            knock=knock,
            scores=values.tolist(),
            rejected=profile_score(values, values).tolist(),
        )
    )
(assets / "personal-v4.json").write_text(json.dumps(out, indent=2) + "\n")
