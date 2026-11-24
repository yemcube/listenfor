"""Set cuts once from one hour of licensed validation confusers and train-source profiles."""

import json
from pathlib import Path
import numpy as np
import soundfile as sf
from m2_scenes import sources, read, DATA
from reference.v5.frontend import Frontend
from reference.v5.detector import Scorer, generic_scores
from reference.v5.trainer import train, CUT

OUT = Path(__file__).resolve().parent / "artifacts/v5-cuts.json"


def main():
    src = sources()
    profiles = {"generic": None}
    for name, kind, who, category in [
        ("wood", "knock", "Grégoire Lafay (IRCCyN)", "knock"),
        ("bell", "tonal", "FrogPrince79", "doorbell"),
    ]:
        rows = [
            r
            for r in src
            if r["split"] == "train" and r["category"] == category and r["uploader"] == who
        ][:3]
        profiles[name] = train([read(r) for r in rows], kind, threshold=CUT[kind])
    maxima = {k: 0.0 for k in profiles}
    for row in json.loads((DATA / "m2/val.json").read_text()):
        if row["role"] != "reel":
            continue
        front = Frontend()
        heads = {k: Scorer(v, threshold=1.0) for k, v in profiles.items()}
        with sf.SoundFile(DATA / row["path"]) as audio:
            for x in audio.blocks(blocksize=160000):
                ev = front.push(x)
                g = generic_scores(ev)
                for k, head in heads.items():
                    s, _ = head.score(ev, probability=g)
                    maxima[k] = max(maxima[k], float(s.max(initial=0)))
    result = {
        kind: max(CUT[kind], float(np.nextafter(maxima[k], np.inf)))
        for kind, k in [("tonal", "bell"), ("knock", "wood"), ("generic", "generic")]
    }
    OUT.write_text(json.dumps(result, indent=2) + "\n")
    print(maxima, result)


if __name__ == "__main__":
    main()
