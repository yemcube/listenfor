"""Replay the frozen generic detector on the three M5 sources with hand-style metadata."""

import numpy as np
from m5_scenes import mix, knock_source, LOSSES, BEDS, BY_ID
from m51_metrics import EBRS, MET, save
from reference.v5_1.detector import Detector


def main():
    out = []
    for i, (key, style) in enumerate(
        (
            ("82421", "fist and palm, strike labels unavailable"),
            ("336486", "palm on open door"),
            ("414942", "knuckles on hard wood"),
        )
    ):
        for count in (2, 3, 5):
            signal = knock_source(key, count, "0.30", np.random.default_rng(i + count))
            for j, loss in enumerate(LOSSES):
                for ebr in EBRS:
                    x = mix(signal, "knock", loss, ebr, BEDS[(count + j + i) % 5], 105 + i)
                    scores, alerts = Detector({"generic": None}).push(x)["generic"]
                    hits = [a for a in alerts if signal[1][1] <= a <= signal[2] + 30400]
                    out.append(
                        dict(
                            source=key,
                            source_partition=BY_ID[key]["split"],
                            style=style,
                            count=count,
                            loss=loss,
                            ebr=ebr,
                            hit=int(bool(hits)),
                            peak=float(scores.max(initial=0)),
                        )
                    )
    save(MET / "m51-hand-style.csv", out)


if __name__ == "__main__":
    main()
