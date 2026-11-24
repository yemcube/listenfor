"""Evaluate three-example v4 profiles on independent takes and continuous M2 test streams."""

import io
import math
import json
import zipfile
from collections import defaultdict
from pathlib import Path
import numpy as np
import soundfile as sf
from scipy.signal import resample_poly
from m2_scenes import DATA, sources, read, mixture
from m2_evaluate import cached, NEG, event_indices
from reference.listener_v2 import lite, scores, ART, HOP, WINDOW
from reference.listener_v4 import features, template, stream_scores, TONAL_CUT, KNOCK_CUT

ROOT = Path(__file__).resolve().parent


def pcm16(x):
    return np.clip(np.rint(x * 32768), -32768, 32767) / 32768


def grid(x):
    # Bound FFT scratch even on a 30 minute recording; every tile starts on a frame.
    return np.concatenate(
        [features(x[i : i + 320 * 8192 + 192]) for i in range(0, len(x), 320 * 8192)]
    )


def evaluate():
    src = sources()
    by_id = {r["id"]: r for r in src}
    profiles, templates, trials = {}, {}, []
    alarm_probes = []
    knock_templates = set()
    net = lite(ART / "listener-v2.tflite", waveform=True)

    def query(profile, x, ref, meta, knock):
        x = pcm16(x)
        generic = np.zeros(max(0, 1 + (len(x) - WINDOW) // HOP))
        if knock and len(generic):
            raw = net(np.lib.stride_tricks.sliding_window_view(x, WINDOW)[::HOP])
            generic = scores(raw, "temporal", 0)
        f = grid(x)
        if profile.startswith("alarm-"):
            alarm_probes.append((profile, f, len(generic)))
        v = np.maximum.reduce(
            [stream_scores(templates[t], f, generic, knock) for t in profiles[profile]]
        )
        times = [
            WINDOW + i * HOP
            for i in event_indices(v.astype(np.float32), KNOCK_CUT if knock else TONAL_CUT, True)
        ]
        hit = any(meta["start"] <= t <= meta["end"] + 7680 for t in times)
        trials.append(dict(profile=profile, query=ref, peak=float(v.max(initial=0)), hit=bool(hit)))

    for label, ids in [
        ("bell", [196368, *range(196370, 196381)]),
        ("knock", range(209220, 209224)),
    ]:
        ids = list(map(str, ids))
        knock = label == "knock"
        for key in ids:
            templates[key] = template(pcm16(read(by_id[key])), knock)
            if knock:
                knock_templates.add(key)
        for i, key in enumerate(ids):
            name = label + "-" + key
            profiles[name] = [ids[(i + j) % len(ids)] for j in (1, 2, 3)]
            x, meta = mixture(by_id[key], src, int(key) * 8011, 20, 5, intact=True)
            query(name, x, key, meta, knock)
    groups = defaultdict(list)
    with zipfile.ZipFile(DATA / "m3/visualfy.zip") as archive:
        for n in sorted(archive.namelist()):
            if n.endswith(".wav") and "/unwanted_sounds/" not in n:
                groups[n.split("/")[-2]].append(n)
        for cat, takes in groups.items():
            name = "alarm-" + cat
            profiles[name] = takes[:3]
            for index, n in enumerate(takes):
                audio, sr = sf.read(io.BytesIO(archive.read(n)), always_2d=True)
                factor = math.gcd(sr, 16000)
                x = resample_poly(audio.mean(1), 16000 // factor, sr // factor)
                if index < 3:
                    templates[n] = template(pcm16(x))
                else:
                    # Independent real living room recording at measured clip RMS +5 dB.
                    bg, _ = sf.read(
                        DATA / "demand/DLIVING/ch01.wav", start=16000 * (10 + index), frames=len(x)
                    )
                    noise = np.resize(bg, len(x))
                    noise = (
                        noise
                        * np.sqrt(np.mean(x * x) / max(1e-14, np.mean(noise * noise)))
                        * 10 ** (-5 / 20)
                    )
                    query(
                        name,
                        np.pad((x + noise) * 0.25, (16000, 16000)),
                        n,
                        dict(start=16000, end=16000 + len(x)),
                        False,
                    )
    confusions = {name: 0 for name in profiles if name.startswith("alarm-")}
    for correct, f, hops in alarm_probes:
        generic = np.zeros(hops)
        for name in confusions:
            if name == correct:
                continue
            v = np.maximum.reduce([stream_scores(templates[t], f, generic) for t in profiles[name]])
            confusions[name] += int(
                any(True for _ in event_indices(v.astype(np.float32), TONAL_CUT, True))
            )
    counts = dict.fromkeys(profiles, 0)
    hours = 0
    for row in cached("test"):
        if row["role"] not in NEG:
            continue
        x, _ = sf.read(DATA / row["path"])
        generic = scores(row["raw"], "temporal", 0)
        f = grid(x)
        values = {
            key: stream_scores(t, f, generic, key in knock_templates)
            for key, t in templates.items()
        }
        for name, keys in profiles.items():
            v = np.maximum.reduce([values[k] for k in keys])
            counts[name] += sum(
                1
                for _ in event_indices(
                    v.astype(np.float32),
                    KNOCK_CUT if name.startswith("knock-") else TONAL_CUT,
                    True,
                )
            )
        hours += len(x) / 16000 / 3600
    result = dict(
        thresholds=dict(tonal=TONAL_CUT, knock=KNOCK_CUT),
        hours=hours,
        profiles=profiles,
        trials=trials,
        false_alerts=counts,
        wrong_pattern_queries_fired=confusions,
    )
    (ROOT / "metrics/m4-personal.json").write_text(json.dumps(result, indent=2) + "\n")


if __name__ == "__main__":
    evaluate()
