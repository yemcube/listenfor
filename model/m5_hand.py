"""Auxiliary hand-style probe on three labelled CC series, without a home enrollment."""

import numpy as np
from m5_scenes import mix, knock_source, LOSSES, EBRS, BEDS
from m5_evaluate import trial, write
from reference.v5.detector import generic_scores
from reference.v5.frontend import extract


def main():
    out = []
    for i, (key, style) in enumerate(
        [
            ("82421", "fist and palm; strike labels unavailable"),
            ("336486", "palm on open door"),
            ("414942", "knuckles on hard wood"),
        ]
    ):
        for count in (2, 3, 5):
            st = knock_source(key, count, "0.30", np.random.default_rng(i + count))
            for j, loss in enumerate(LOSSES):
                for ebr in EBRS:
                    ev = extract(mix(st, "knock", loss, ebr, BEDS[(count + j + i) % 5], 105 + i))
                    hit, lat, peak = trial(None, ev, generic_scores(ev), st[1][1], st[2], st[1][-1])
                    out.append(
                        dict(
                            source=key,
                            style=style,
                            count=count,
                            loss=loss,
                            ebr=ebr,
                            hit=hit,
                            delay_s=lat,
                            peak=peak,
                        )
                    )
    write("m5-hand-style.csv", out)


if __name__ == "__main__":
    main()
