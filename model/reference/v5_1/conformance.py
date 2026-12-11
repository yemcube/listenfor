"""Generate or verify the synthetic PCM, templates, dense decisions, room tails and host JVM input."""

import argparse
import gzip
import io
import json
import struct
import zipfile
from pathlib import Path

import numpy as np
import soundfile as sf
from reference.v5_1.detector import Detector, train, policy, ROOT
from reference.v5_1.matcher import weights
from reference.v5_1.cfar import Room, tail_cut, BLOCK
from tools.analyze_room_check import Bundle, sensors

FIX = ROOT / "fixtures/v5_1"
AUDIO = FIX / "roomcheck.zip"
GOLD = FIX / "golden.json.gz"


def inputs():
    b = Bundle(AUDIO)
    try:
        x = b.audio("audio_16k.wav")
        accel, touch = sensors(b, len(x))
        takes = {
            k: [
                b.audio(n)
                for n in sorted(b.files)
                if n.startswith(f"profiles/{k}/") and n.endswith(".wav")
            ]
            for k in ("front", "chime")
        }
    finally:
        b.zip.close()
    return takes, x, accel, touch


def build():
    takes, x, accel, touch = inputs()
    p = {
        "front": train(takes["front"], "knock"),
        "chime": train(takes["chime"], "tonal"),
        "single": train(takes["front"], "knock", True),
        "generic": None,
    }
    results = {}
    rng = np.random.default_rng(513)
    x1 = (1 - np.exp(-rng.exponential(0.1, 240))).tolist()
    for motion in ("sensors", "stationary", "adaptive"):

        def detector():
            rooms = (
                {
                    k: Room(
                        profile["threshold"] if profile else policy()["generic"]["cut"],
                        x1[:119],
                        BLOCK - 16000,
                        0.0,
                    )
                    for k, profile in p.items()
                }
                if motion == "adaptive"
                else None
            )
            return Detector(p, rooms)

        whole = detector()
        full = whole.push(
            x, accel if motion != "stationary" else None, touch if motion != "stationary" else None
        )
        results[motion] = {
            k: dict(scores=s.tolist(), alerts=a, singles=whole.singles[k].tolist(), lone=whole.lone[k])
            for k, (s, a) in full.items()
        }
        stream = detector()
        scores = {k: [] for k in p}
        alarms = {k: [] for k in p}
        singles = {k: [] for k in p}
        lone = {k: [] for k in p}
        start = 0
        block = 0
        while start < len(x):
            end = min(start + (160, 1120, 7840, 2560, 16320)[block % 5], len(x))
            cells = slice(start // 160, (end + 159) // 160)
            values = stream.push(
                x[start:end],
                accel[cells] if motion != "stationary" else None,
                touch[cells] if motion != "stationary" else None,
            )
            for k, (s, a) in values.items():
                scores[k].extend(s)
                alarms[k].extend(a)
                singles[k].extend(stream.singles[k])
                lone[k].extend(stream.lone[k])
            start = end
            block += 1
        for k, (s, a) in full.items():
            np.testing.assert_allclose(scores[k], s, rtol=0, atol=1e-7)
            assert alarms[k] == a, (k, alarms[k], a)
            np.testing.assert_allclose(singles[k], whole.singles[k], rtol=0, atol=1e-7)
            assert lone[k] == whole.lone[k], (k, lone[k], whole.lone[k])
    rooms = []
    for history in (x1[:119], x1[:120], x1, [0.1] * 150):
        cut, status = tail_cut(history, 0.83)
        rooms.append(dict(history=history, global_cut=0.83, cut=cut, status=status))
    return dict(schema="5.1", policy=policy(), profiles=p, runs=results, room=rooms)


def compare(actual, expected):
    if isinstance(expected, dict):
        assert actual.keys() == expected.keys()
        for k in expected:
            compare(actual[k], expected[k])
    elif isinstance(expected, list) and expected and isinstance(expected[0], (list, dict)):
        assert len(actual) == len(expected)
        for a, b in zip(actual, expected):
            compare(a, b)
    elif isinstance(expected, list):
        np.testing.assert_allclose(actual, expected, rtol=0, atol=1e-7)
    elif isinstance(expected, float):
        assert abs(actual - expected) < 1e-7
    else:
        assert actual == expected


def binary(destination, gold):
    takes, x, accel, touch = inputs()
    with destination.open("wb") as out:

        def integer(v):
            out.write(struct.pack(">i", v))

        def double(v):
            out.write(struct.pack(">d", v))

        def string(s):
            b = s.encode("ascii")
            out.write(struct.pack(">H", len(b)))
            out.write(b)

        def vec(a):
            integer(len(a))
            out.write(np.asarray(a, ">f8").tobytes())

        def matrix(a):
            integer(len(a))
            for row in a:
                vec(row)

        integer(len(weights()))
        for k, b in weights():
            matrix(k)
            vec(b)
        integer(len(gold["profiles"]))
        for key, p in gold["profiles"].items():
            string(key)
            if p is None:
                string("generic")
                string("patch-head")
                double(policy()["generic"]["cut"])
                continue
            string(p["kind"])
            string(p["model"])
            double(p["threshold"])
            matrix(takes["front" if p["kind"] == "knock" else "chime"])
            matrix(p["wave"])
            matrix(p["shape"])
            integer(len(p["sections"]))
            for pair in p["sections"]:
                integer(len(pair))
                for section in pair:
                    matrix(section)
        vec(x)
        vec(accel)
        vec(touch)
        vec(gold["room"][0]["history"])
        for mode, rows in gold["runs"].items():
            for key, r in rows.items():
                vec(r["scores"])
                integer(len(r["alerts"]))
                for t in r["alerts"]:
                    integer(t)
                vec(r["singles"])
                integer(len(r["lone"]))
                for t in r["lone"]:
                    integer(t)
        integer(len(gold["room"]))
        for case in gold["room"]:
            vec(case["history"])
            double(case["global_cut"])
            double(case["cut"])
            string(case["status"])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--write", action="store_true")
    ap.add_argument("--jvm", type=Path)
    a = ap.parse_args()
    if a.write:
        FIX.mkdir(parents=True, exist_ok=True)
        AUDIO.write_bytes(next((ROOT / "fixtures/v5").glob("*.zip")).read_bytes())
    actual = build()
    if a.write:
        GOLD.write_bytes(
            gzip.compress(
                json.dumps(actual, separators=(",", ":"), allow_nan=False).encode(), mtime=0
            )
        )
    expected = json.loads(gzip.decompress(GOLD.read_bytes()))
    compare(actual, expected)
    if a.jvm:
        binary(a.jvm, expected)
    print({m: {k: r["alerts"] for k, r in v.items()} for m, v in actual["runs"].items()})


if __name__ == "__main__":
    main()
