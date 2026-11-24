"""Matched v4 counterfactuals on the same M5 sources, event stems and receiving paths."""

import numpy as np
from m5_scenes import LOSSES, series, teaching, knock_source, tonal_source, mix
from m5_evaluate import write
from m2_evaluate import event_indices
from reference import listener_v4 as v4
from reference.listener_v2 import HOP, WINDOW, ART, lite, scores


def generic_v4(x, net):
    if len(x) < WINDOW:
        return np.zeros(0)
    return scores(net(np.lib.stride_tricks.sliding_window_view(x, WINDOW)[::HOP]), "temporal", 0)


def pitch_density(templates, f):
    # Enrolled primary octave codes recovered per response frame (same-band tolerance).
    refs = np.vstack([a for t in templates for a in t])
    recovered = np.zeros((len(f), 5), bool)
    for band in range(5):
        for ref in np.unique(refs[:, 13 + band]):
            if ref > 0:
                recovered[:, band] |= np.minimum(
                    abs(ref - f[:, 12 + band]), abs(ref - f[:, 17 + band])
                ) <= max(4, min(12, 0.007 * ref))
    return recovered.sum() / max(1, len(f))


def main():
    net = lite(ART / "listener-v2.tflite", waveform=True)
    rows = []
    for name in ("mark646", "Ligidium", "Adam_N", "lever", "alarm-pattern_01"):
        kind, ids = series()[name]
        knock = kind == "knock"
        path = 164887 + list(series()).index(name) % 2
        templates = {
            loss: [v4.template(x, knock) for x in teaching(ids[:3], kind, loss, path)]
            for loss in LOSSES
        }
        for label, count, gap in (
            [("matched", 3, "0.30"), ("double", 2, "0.30"), ("slow", 3, "1.20")]
            if knock
            else [("single", 0, ""), ("cut", 0, "")]
        ):
            for loss in LOSSES:
                for ebr in (0, 3, 6, 12):
                    st = (
                        knock_source(ids[3], count, gap, np.random.default_rng(44), 0)
                        if knock
                        else tonal_source(ids[3], label)
                    )
                    x = mix(st, kind, loss, ebr, "fan", 44, path)
                    f = v4.features(x)
                    g = generic_v4(x, net) if knock else np.zeros(1 + (len(x) - WINDOW) // HOP)
                    for en in ("near", "seat"):
                        ts = templates[0 if en == "near" else loss]

                        def score(frames, gate):
                            return np.maximum.reduce(
                                [v4.stream_scores(t, frames, gate, knock) for t in ts]
                            )

                        def metric(v):
                            cut = v4.KNOCK_CUT if knock else v4.TONAL_CUT
                            return int(
                                any(
                                    st[1][0] <= WINDOW + h * HOP <= st[2] + 7680
                                    for h in event_indices(v.astype(np.float32), cut, True)
                                )
                            )

                        actual = score(f, g)
                        oracle = score(f, np.ones_like(g))
                        # Additional -24 dB common capture gain and exact inverse with G fixed.
                        quiet = f.copy()
                        quiet[:, 0] *= 10 ** (-24 / 20)
                        atten = score(quiet, np.ones_like(g))
                        a, b = int(st[1][0] // 320), int(st[2] // 320)
                        active = f[a : b + 1]
                        hm = np.arange(len(g)) * HOP + WINDOW
                        response = (hm >= st[1][0]) & (hm <= st[2] + 7680)
                        # Oracle best resonance per anchor over the whole response removes
                        # v4's shared alignment, preserving its rise criterion and 0.8/0.2 mix.
                        free = 0.0
                        if knock:
                            onset = (
                                np.flatnonzero(
                                    (f[2:, 0] >= 1.5 * np.minimum(f[:-2, 0], f[1:-1, 0]))
                                    & (f[2:, 0] >= 0.00018)
                                )
                                + 2
                            )
                            onset = onset[(onset >= a - 2) & (onset <= b)]
                            for t in ts:
                                if len(t[0]) >= 2 and len(onset) >= 2:
                                    sim = t[0][:, 5:13] @ f[onset, 4:12].T
                                    free = max(
                                        free,
                                        0.2
                                        + 0.8 * np.clip((sim.max(1) - 0.72) / 0.28, 0, 1).mean(),
                                    )
                        rows.append(
                            dict(
                                profile=name,
                                kind=kind,
                                variant=label,
                                loss=loss,
                                ebr=ebr,
                                enroll=en,
                                hit=metric(actual),
                                oracle_g_hit=metric(oracle),
                                quiet_oracle_hit=metric(atten),
                                peak=actual[response].max(initial=0),
                                oracle_g_peak=oracle[response].max(initial=0),
                                free_offset_oracle=free,
                                gate_open=np.mean(g[response] >= 0.3) if knock else "",
                                rms_eligible=np.mean(active[:, 0] >= 0.00018),
                                quiet_rms_eligible=np.mean(quiet[a : b + 1, 0] >= 0.00018),
                                pitch_codes_per_frame=(active[:, 12:17] > 0).sum() / len(active),
                                matching_codes_per_frame=(
                                    pitch_density(ts, active) if not knock else ""
                                ),
                            )
                        )
    write("m5-v4-diagnosis.csv", rows)


if __name__ == "__main__":
    main()
