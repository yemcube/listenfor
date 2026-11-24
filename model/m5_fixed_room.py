"""Diagnose moving the listener away while the receiving-room background stays fixed."""

import numpy as np
from m5_scenes import RATE, LOSSES, series, teaching, knock_source, receiver, background
from m5_diagnose import generic_v4
from m5_evaluate import write
from m2_evaluate import event_indices
from reference.listener_v2 import lite, ART, HOP, WINDOW
from reference import listener_v4 as v4


def main():
    net = lite(ART / "listener-v2.tflite", waveform=True)
    rows = []
    for i, name in enumerate(("mark646", "Adam_N", "Ligidium")):
        _, ids = series()[name]
        path = 164887 + i % 2
        ts = [v4.template(t, True) for t in teaching(ids[:3], "knock", 0, path)]
        for key in ids[3:]:
            for gap in ("0.30", "1.20"):
                y, marks, end = knock_source(key, 3, gap, np.random.default_rng(501), 0)
                mask = np.zeros(len(y), bool)
                for m in marks:
                    mask[m : m + 800] = True
                noise = background("fan", len(y), np.random.default_rng(501))
                noise *= np.sqrt(np.mean(y[mask] ** 2) / np.mean(noise[mask] ** 2)) * 10 ** (
                    -30 / 20
                )
                for loss in LOSSES:
                    fg = receiver(y, loss, path)
                    ebr = 10 * np.log10(np.mean(fg[mask] ** 2) / np.mean(noise[mask] ** 2))
                    x = np.clip(np.rint((fg + noise) * 32768), -32768, 32767) / 32768
                    g = generic_v4(x, net)
                    f = v4.features(x)
                    v = np.maximum.reduce([v4.stream_scores(t, f, g, True) for t in ts])
                    hits = [
                        WINDOW + h * HOP
                        for h in event_indices(v.astype(np.float32), v4.KNOCK_CUT, True)
                    ]
                    hit = any(marks[0] <= h <= end + 7680 for h in hits)
                    rows.append(
                        dict(
                            series=name,
                            query=key,
                            gap=gap,
                            loss=loss,
                            measured_ebr=ebr,
                            max_g=g.max(),
                            peak=v.max(),
                            hit=int(hit),
                        )
                    )
    write("m5-v4-fixed-room.csv", rows)


if __name__ == "__main__":
    main()
