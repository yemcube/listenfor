"""Generate synthetic PCM, Room check v1, trained weights and streaming parity vectors."""

import argparse
import io
import json
import sys
import zipfile
from pathlib import Path

import numpy as np
import soundfile as sf

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT))
from reference.v5.detector import Detector
from reference.v5.frontend import FFT, HOP, RATE
from reference.v5.trainer import train, cuts
from tools.analyze_room_check import legacy
from reference.listener_v2 import WINDOW, HOP as V4_HOP

FIX = ROOT / "fixtures/v5"
PREFIX = "roomcheck-20261124-120000"


def sound(kind, j=0):
    t = np.arange(2240 if kind == "knock" else 7200) / RATE
    if kind == "knock":
        return sum(
            a * np.exp(-t * d) * np.sin(2 * np.pi * f * t + 0.05 * j)
            for f, a, d in [(177, 0.26, 55), (438, 0.18, 75), (901, 0.09, 125)]
        )
    return np.exp(-t * 5) * (
        0.23 * np.sin(2 * np.pi * (688 + 0.4 * j) * t) + 0.08 * np.sin(2 * np.pi * 1288 * t)
    )


def pcm(x):
    return np.clip(np.rint(x * 32768), -32768, 32767).astype("<i2")


def wave_bytes(x):
    buf = io.BytesIO()
    sf.write(buf, pcm(x), RATE, format="WAV", subtype="PCM_16")
    return buf.getvalue()


def encoded(obj):
    return json.dumps(obj, ensure_ascii=False, separators=(",", ":"), allow_nan=False).encode()


def build():
    kinds = {"front": "knock", "chime": "tonal"}
    takes, files = {}, {}
    for key, kind in kinds.items():
        takes[key] = []
        for j in range(3):
            x = np.zeros(RATE)
            unit = sound(kind, j)
            for t in [0.12, 0.41, 0.70] if kind == "knock" else [0.21]:
                start = round(t * RATE)
                x[start : start + len(unit)] += unit * (1 - 0.16 * j)
            files[f"profiles/{key}/example_{j+1}.wav"] = wave_bytes(x)
            takes[key].append(pcm(x).astype(float) / 32768)
    duration = 12
    t = np.arange(RATE * duration) / RATE
    x = 0.00010 * np.sin(2 * np.pi * 51 * t) + 0.00005 * np.cos(2 * np.pi * 207 * t)
    magnitude, touched = np.zeros(duration * 100), np.zeros(duration * 100, int)
    for ts in (2.1, 2.83, 6.8, 7.09, 10.1, 10.78):
        unit = sound("knock", 4) * 0.19
        start = round(ts * RATE)
        x[start : start + len(unit)] += unit
        if 6 < ts < 8:
            magnitude[int(ts * 100) : int(ts * 100) + 5] = 2.4
            touched[int(ts * 100)] = 1
    for ts in (4.35, 8.45):
        unit = sound("tonal", 3)[:4000] * 0.12
        start = round(ts * RATE)
        x[start : start + len(unit)] += unit
    files["audio_raw.wav"] = files["audio_16k.wav"] = wave_bytes(x)
    x = pcm(x).astype(float) / 32768
    prompts = []
    for i, (kind, desc, a, z) in enumerate(
        [
            ("silence", "Sit quietly.", 0.2, 1.4),
            ("knock", "Knock twice.", 1.8, 3.5),
            ("bell", "Ring once.", 4, 5.6),
            ("confuser_near", "Tap the phone.", 6.4, 7.8),
            ("bell", "Press briefly.", 8.1, 9.2),
            ("knock", "Knock slowly.", 9.8, 11.8),
        ]
    ):
        prompts.append(
            dict(
                id=f"p{i+1}",
                kind=kind,
                text=desc,
                variant=dict(
                    count=2 if kind == "knock" else 0,
                    pace="normal",
                    force="normal",
                    presses=int(kind == "bell"),
                ),
                prompt_start_s=a - 0.15,
                prompt_end_s=a,
                window_start_s=a,
                window_end_s=z,
                user_flag=None,
            )
        )
    files["prompts.json"] = encoded(prompts)
    files["manifest.json"] = encoded(
        dict(
            format_version=1,
            app_version="synthetic",
            build=1,
            created_utc="2026-11-24T12:00:00Z",
            duration_s=duration,
            spot=dict(label="Synthetic seat", distance="far"),
            sounds_selected=list(kinds),
            profiles=[dict(id=k, name=k, kind=v, sensitivity=1.0) for k, v in kinds.items()],
            headphones=dict(connected=True, kind="a2dp"),
            prompt_voice="bundled",
        )
    )
    files["device.json"] = encoded(
        dict(
            manufacturer="synthetic",
            model="fixture",
            android_release="15",
            sdk=35,
            audio_source="synthetic",
            unprocessed_supported=True,
            sample_rate_hz=RATE,
            channels=1,
            routed_input=dict(type=15, id=1),
            audio_mode=0,
            output_route_type="a2dp",
        )
    )
    files["sensors.csv"] = (
        "t_s,accel_mag_max,touched\n"
        + "".join(f"{j/100:.2f},{m},{s}\n" for j, (m, s) in enumerate(zip(magnitude, touched)))
    ).encode()
    trace = {}
    old = legacy(x, takes, kinds, trace)
    hops = []
    for h in range(len(trace["front"][0])):
        end = WINDOW + h * V4_HOP
        hops.append(
            dict(
                t_s=end / RATE,
                version="v4",
                scores={k: float(v[0][h]) for k, v in trace.items()},
                thresholds={k: v[1] for k, v in trace.items()},
                alerts=[k for k, v in old.items() if end in v],
            )
        )
    files["detector.jsonl"] = b"\n".join(encoded(r) for r in hops) + b"\n"
    results = []
    for p in prompts:
        inside = [r for r in hops if p["window_start_s"] <= r["t_s"] < p["window_end_s"]]
        alerts = [dict(t_s=r["t_s"], id=k) for r in inside for k in r["alerts"]]
        results.append(
            dict(
                id=p["id"],
                heard=bool(alerts),
                max_score={k: max((r["scores"][k] for r in inside), default=0) for k in kinds},
                alerts=alerts,
            )
        )
    files["result.json"] = encoded(results)
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as z:
        for name, data in sorted(files.items()):
            member = zipfile.ZipInfo(PREFIX + "/" + name, (2026, 11, 24, 12, 0, 0))
            z.writestr(member, data, compress_type=zipfile.ZIP_DEFLATED)
    profiles = {k: train(takes[k], kind) for k, kind in kinds.items()}
    profiles["generic"] = None
    whole = Detector(profiles).push(x, magnitude, touched)
    detector = Detector(profiles)
    chunked = {k: ([], []) for k in profiles}
    for j in range(0, len(x), 13 * HOP):
        end = min(j + 13 * HOP, len(x))
        block = detector.push(
            x[j:end], magnitude[j // HOP : end // HOP], touched[j // HOP : end // HOP]
        )
        for k, (s, a) in block.items():
            chunked[k][0].extend(s)
            chunked[k][1].extend(a)
    for k, (s, a) in whole.items():
        np.testing.assert_allclose(s, chunked[k][0], atol=1e-10, rtol=0)
        assert a == chunked[k][1]
    dry = Detector(profiles).push(x)
    assert whole["chime"][1] and np.max(dry["front"][0] - whole["front"][0]) > 0.5
    expected = dict(
        seed=5,
        first_end_sample=FFT,
        hop_samples=HOP,
        weights={k: p["weights"] for k, p in profiles.items() if p},
        scores={k: s.round(9).tolist() for k, (s, a) in whole.items()},
        alert_samples={k: a for k, (s, a) in whole.items()},
        audio_only_alerts={k: a for k, (s, a) in dry.items()},
        thresholds=cuts(),
    )
    return {
        "listenfor-" + PREFIX + ".zip": buf.getvalue(),
        "expected.json": encoded(expected) + b"\n",
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--write", action="store_true")
    args = parser.parse_args()
    for name, b in build().items():
        if args.write:
            FIX.mkdir(parents=True, exist_ok=True)
            (FIX / name).write_bytes(b)
        elif name.endswith(".zip"):
            with zipfile.ZipFile(io.BytesIO(b)) as current, zipfile.ZipFile(FIX/name) as golden:
                assert current.namelist() == golden.namelist()
                for member in current.namelist():
                    if member.endswith((".wav",".csv","prompts.json","device.json","manifest.json")):
                        assert current.read(member) == golden.read(member), member
        else:
            current, golden = json.loads(b), json.loads((FIX/name).read_bytes())
            for key in ("scores","weights"):
                for profile, values in golden[key].items():
                    np.testing.assert_allclose(current[key][profile],values,atol=1e-7,rtol=0)
            for key in ("seed","first_end_sample","hop_samples","alert_samples","audio_only_alerts","thresholds"):
                assert current[key] == golden[key], key
    print("Fixture regenerated and checked for block-boundary parity.")
