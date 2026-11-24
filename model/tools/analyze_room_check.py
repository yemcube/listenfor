"""Replay a format-v1 Room check directory or zip and write a local report."""

import argparse
import csv
import html
import io
import json
import math
import sys
import zipfile
from pathlib import Path, PurePosixPath

import numpy as np
import soundfile as sf
from scipy import signal

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from m2_evaluate import event_indices
from reference import listener_v4 as v4
from reference.listener_v2 import ART, WINDOW, HOP as OLD_HOP, lite, scores
from reference.v5.frontend import FFT, HOP, RATE
from reference.v5.detector import Detector
from reference.v5.calibration import calibrate_stream
from reference.v5.trainer import cuts, train

NEG = {"silence", "confuser_near", "confuser_far"}


class Bundle:
    """Read members in place. Never unpack an archive into the filesystem."""

    def __init__(self, path):
        self.zip = None
        if path.is_dir():
            manifests = (
                [path / "manifest.json"]
                if (path / "manifest.json").is_file()
                else list(path.glob("*/manifest.json"))
            )
            if len(manifests) != 1:
                raise ValueError("Expected one Room check manifest")
            self.root = manifests[0].parent
            self.files = [
                p.relative_to(self.root).as_posix() for p in self.root.rglob("*") if p.is_file()
            ]
        else:
            self.zip = zipfile.ZipFile(path)
            files = self.zip.namelist()
            manifests = [p for p in files if PurePosixPath(p).name == "manifest.json"]
            if len(manifests) != 1:
                raise ValueError("Expected one Room check manifest")
            self.root = manifests[0][: -len("manifest.json")]
            self.files = [p[len(self.root) :] for p in files if p.startswith(self.root)]

    def read(self, name):
        if name not in self.files:
            raise ValueError("Missing bundle member " + name)
        return self.zip.read(self.root + name) if self.zip else (self.root / name).read_bytes()

    def json(self, name):
        return json.loads(self.read(name))

    def audio(self, name):
        x, sr = sf.read(io.BytesIO(self.read(name)), always_2d=True)
        if name == "audio_16k.wav" and (sr != RATE or x.shape[1] != 1):
            raise ValueError("Detector audio must be 16 kHz mono")
        g = math.gcd(sr, RATE)
        return signal.resample_poly(x.mean(1), RATE // g, sr // g)


def legacy(x, takes, kinds, traces=None):
    taps = (
        np.lib.stride_tricks.sliding_window_view(x, WINDOW)[::OLD_HOP] if len(x) >= WINDOW else []
    )
    net = lite(ART / "listener-v2.tflite", waveform=True)
    raw = net(taps) if len(taps) else np.empty((0, 10))
    cfg = json.loads((ART / "settings-v2.json").read_text())
    g, bell = [scores(raw, "temporal", k) for k in range(2)]
    # Bound FFT scratch for minutes-long Room checks.
    frame = np.concatenate(
        [v4.features(x[i : i + 8192 * 320 + 192]) for i in range(0, len(x), 8192 * 320)]
    )
    output = {}
    for key, kind in kinds.items():
        knock = kind == "knock"
        examples = takes[key]
        if examples:
            s = np.maximum.reduce(
                [v4.stream_scores(v4.template(t, knock), frame, g, knock) for t in examples]
            )
            cut = v4.KNOCK_CUT if knock else v4.TONAL_CUT
        else:
            s, cut = (g, cfg["Balanced"][0]) if knock else (bell, cfg["Balanced"][1])
        output[key] = [
            int(WINDOW + h * OLD_HOP) for h in event_indices(s.astype(np.float32), cut, True)
        ]
        if traces is not None:
            traces[key] = s, cut
    return output


def sensors(bundle, n):
    cells = (n + HOP - 1) // HOP
    accel, touch = np.zeros(cells), np.zeros(cells)
    if "sensors.csv" in bundle.files:
        for r in csv.DictReader(io.StringIO(bundle.read("sensors.csv").decode("utf-8-sig"))):
            i = round(float(r["t_s"]) * 100)
            if 0 <= i < cells:
                accel[i] = max(accel[i], float(r["accel_mag_max"]))
                touch[i] = max(touch[i], int(r["touched"]))
    return accel, touch


def replay(x, profiles, accel, touch):
    detector = Detector(profiles)
    values, alerts = {k: [] for k in profiles}, {k: [] for k in profiles}
    for i in range(0, len(x), 160000):
        block = x[i : i + 160000]
        idx = slice(i // HOP, (i + len(block) + HOP - 1) // HOP)
        for k, (s, a) in detector.push(block, accel[idx], touch[idx]).items():
            values[k].append(s)
            alerts[k].extend(a)
    return {k: np.concatenate(v) for k, v in values.items()}, alerts


def draw(x, out, i):
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    tag = f"prompt-{i:03}"
    for plot in ("wave", "spectrum"):
        fig, ax = plt.subplots(figsize=(6.4, 1.65), layout="constrained")
        if plot == "wave":
            # Min/max decimation keeps short transients visible in a long window.
            step = max(1, len(x) // 1200)
            padded = np.pad(x, (0, (-len(x)) % step)).reshape(-1, step)
            t = np.arange(len(padded)) * step / RATE
            ax.fill_between(t, padded.min(1), padded.max(1), color="#32658a")
            ax.set_ylabel("PCM")
        else:
            f, t, z = signal.stft(
                np.pad(x, (0, max(0, 512 - len(x)))), RATE, nperseg=512, noverlap=352
            )
            db = 20 * np.log10(np.maximum(1e-8, abs(z)))
            ax.pcolormesh(
                t,
                f / 1000,
                db,
                shading="auto",
                vmin=max(-100, db.max() - 65),
                vmax=max(-35, db.max()),
                cmap="magma",
            )
            ax.set_ylabel("kHz")
        ax.set_xlabel("Seconds in window")
        fig.savefig(out / f"{tag}-{plot}.png", dpi=105)
        plt.close(fig)
    return tag


def prompt_kind(p):
    return {"knock": "knock", "bell": "tonal"}.get(p["kind"])


def analyse(b, out):
    manifest = b.json("manifest.json")
    if manifest["format_version"] != 1:
        raise ValueError("Unsupported Room check format")
    prompts = b.json("prompts.json")
    x = b.audio("audio_16k.wav")
    if not len(x):
        raise ValueError("Empty recording")
    spans = []
    for p in prompts:
        a, z = [int(round(p[k] * RATE)) for k in ("window_start_s", "window_end_s")]
        if a < 0 or z < a or a > len(x) + HOP:
            raise ValueError("Invalid response window")
        spans.append((min(a, len(x)), min(z, len(x))))
    clips = [x[a:z] for a, z in spans]
    kinds = {p["id"]: p["kind"] for p in manifest["profiles"]}
    for key in manifest["sounds_selected"]:
        if key in ("knock", "bell", "doorbell") and key not in kinds:
            kinds[key] = "knock" if key == "knock" else "tonal"
    takes, profiles, support, notes = {}, {}, {}, []
    quiet = [
        c
        for p, c in zip(prompts, clips)
        if p["kind"] == "silence" and not p.get("user_flag") and len(c)
    ]
    for key, kind in kinds.items():
        names = sorted(
            n
            for n in b.files
            if PurePosixPath(n).parent.as_posix() == f"profiles/{key}" and n.endswith(".wav")
        )
        examples = [b.audio(n) for n in names]
        takes[key] = examples
        support[key] = []
        if len(examples) < 3:
            # Built-in knock has an explicit zero-shot head.
            if key == "knock":
                profiles[key] = None
                continue
            # Only associate a broad prompt with a named profile if uniquely identified.
            ids = [
                i
                for i, p in enumerate(prompts)
                if prompt_kind(p) == kind
                and not p.get("user_flag")
                and (p.get("profile_id") == key or sum(v == kind for v in kinds.values()) == 1)
                and len(clips[i])
            ]
            support[key] = ids[: max(0, 3 - len(examples))]
            examples = examples + [clips[i] for i in support[key]]
        try:
            profiles[key] = train(examples, kind)
        except ValueError as exc:
            notes.append(f"{key}: {exc}")
    accel, touched = sensors(b, len(x))
    values, alarms = replay(x, profiles, accel, touched)
    old = legacy(x, takes, kinds)
    # Published app decisions retain native sensitivity, app settings and any feedback.
    orig = b.json("result.json") if "result.json" in b.files else []
    observed = {p["id"]: p.get("heard") for p in orig}
    clock = FFT + HOP * np.arange(max(0, 1 + (len(x) - FFT) // HOP))
    peaks = {
        k: [float(s[(clock >= a) & (clock < z)].max(initial=0)) for a, z in spans]
        for k, s in values.items()
    }

    def relevant(i, k):
        p = prompts[i]
        if p.get("profile_id"):
            return p["profile_id"] == k
        return prompt_kind(p) == kinds[k] and sum(v == kinds[k] for v in kinds.values()) == 1

    calibration, calibrated = {}, {}
    for k, profile in profiles.items():
        valid = [(i, (p["id"], *spans[i])) for i, p in enumerate(prompts) if not p.get("user_flag")]
        pos = [w for i, w in valid if relevant(i, k) and i not in support[k]]
        neg = [w for i, w in valid if prompts[i]["kind"] in NEG]
        default = profile["threshold"] if profile else cuts()["generic"]
        calibration[k], calibrated[k] = calibrate_stream(clock, values[k], pos, neg, default)

    def fired(d, a, z):
        return [k for k, ts in d.items() if any(a <= t < z for t in ts)]

    def power(c):
        n = len(c) // 320
        return np.mean(c[: n * 320].reshape(n, 320) ** 2, axis=1) if n else np.array([])

    noise = np.concatenate([power(c) for c in quiet]) if quiet else np.array([])
    floor = float(np.median(noise)) if len(noise) else None
    rows = []
    out.mkdir(parents=True, exist_ok=True)
    for i, (p, (a, z), c) in enumerate(zip(prompts, spans, clips)):
        if len(c):
            tag = draw(c, out, i)
        else:
            tag = None
        energy = power(c)
        ebr = None
        local_floor = floor
        method = "labelled silence"
        if local_floor is None and len(energy):
            local_floor = float(np.percentile(energy, 20))
            method = "within-window 20th percentile (quiet reference unavailable)"
        if len(energy) and local_floor is not None:
            if local_floor <= 0:
                local_floor = 1 / 32768**2
                method += ", one-LSB power bound"
            total = np.max(
                np.convolve(energy, np.ones(min(3, len(energy))) / min(3, len(energy)), "valid")
            )
            if total > local_floor:
                ebr = round(float(10 * np.log10((total - local_floor) / local_floor)), 2)
        hit = fired(alarms, a, z)
        old_hit = fired(old, a, z)
        cal_hit = fired(calibrated, a, z)
        targets = (
            [p["profile_id"]]
            if p.get("profile_id")
            else [k for k in kinds if kinds[k] == prompt_kind(p)]
        )

        def verdict(active, available):
            if p.get("user_flag"):
                return p["user_flag"]
            if any(i in support.get(k, []) for k in targets):
                return "enrollment"
            if p["kind"] in NEG:
                return ("alert" if active else "quiet") if available else "unavailable"
            if prompt_kind(p) is None:
                return "transition"
            if not targets or not any(k in available for k in targets):
                return "unavailable / unspecified target"
            return "heard" if any(k in targets for k in active) else "missed"

        rows.append(
            dict(
                id=p["id"],
                text=p.get("text", ""),
                kind=p["kind"],
                flag=p.get("user_flag"),
                start_s=a / RATE,
                end_s=z / RATE,
                ebr_est_db=ebr,
                ebr_reference=method,
                app=observed.get(p["id"]),
                v4=verdict(old_hit, kinds),
                v5=verdict(hit, profiles),
                calibrated_replay=verdict(cal_hit, profiles),
                v4_alerts=old_hit,
                v5_alerts=hit,
                peaks={k: v[i] for k, v in peaks.items()},
                image=tag,
            )
        )
    result = dict(calibration=calibration, notes=notes, prompts=rows)
    (out / "report.json").write_text(
        json.dumps(result, indent=2, ensure_ascii=False) + "\n", encoding="utf8"
    )
    esc = lambda t: html.escape(str(t))
    page = [
        "<!doctype html><meta charset=utf-8><title>Room check</title><style>body{font:16px system-ui;max-width:900px;margin:2em auto}img{max-width:49%}pre{white-space:pre-wrap}</style>",
        "<h1>Room check</h1><p>Times use the detector audio clock. EBR estimates compare the strongest 60 ms in each response with median 20 ms quiet-window power, after subtracting the estimated background. A dash means the estimate is unavailable. Calibration replay uses the same labelled session.</p>",
        "<h2>Profile calibration</h2><pre>" + esc(json.dumps(calibration, indent=2)) + "</pre>",
        esc(" ".join(notes)),
    ]
    for row in rows:
        page.append(
            "<h2>"
            + esc(row["id"])
            + " · "
            + esc(row["kind"])
            + "</h2><p>"
            + esc(row["text"])
            + "</p>"
        )
        page.append(
            "<p>"
            + esc(
                f"{row['start_s']:.2f}–{row['end_s']:.2f} s · estimated EBR {row['ebr_est_db'] if row['ebr_est_db'] is not None else '—'} dB · v4 {row['v4']} · v5 {row['v5']} · calibration replay {row['calibrated_replay']} · app heard {row['app']}"
            )
            + "</p>"
        )
        page.append("<p>EBR reference · " + esc(row["ebr_reference"]) + "</p>")
        page.append(
            "<p>Alert identities (v4 / v5) "
            + esc(str(row["v4_alerts"]) + " / " + str(row["v5_alerts"]))
            + "</p>"
        )
        if row["image"]:
            page.extend(
                f'<img alt="{p}" src="{row["image"]}-{p}.png">' for p in ("wave", "spectrum")
            )
    (out / "index.html").write_text("\n".join(page), encoding="utf8")
    return result


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("bundle", type=Path)
    ap.add_argument("--out", type=Path, required=True)
    args = ap.parse_args()
    bundle = Bundle(args.bundle)
    try:
        analyse(bundle, args.out)
    finally:
        if bundle.zip:
            bundle.zip.close()


if __name__ == "__main__":
    main()
