"""Replay a format-v1 Room check directory or zip and write a local report."""

import argparse
import csv
import hashlib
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
from reference.v5_2.calibration import calibrate
from reference.v5_2.tiers import DoorEvents, cuts
from reference.v5.trainer import train
from reference.v5_1.detector import Detector as Detector51, train as train51, policy
from reference.v5_1.cfar import Room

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


def replay(x, profiles, accel, touch, factory=Detector):
    detector = factory(profiles)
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


def attack_ebr(x, background, expected):
    """Estimate the benchmark's union of post-attack 50 ms masks on a mixed recording."""
    if background is None or len(x) < 800:
        return None, []
    background = max(background, 1 / 32768**2)
    cells = len(x) // 80
    power = (x[: cells * 80].reshape(cells, 80) ** 2).mean(1)
    peaks = (
        signal.find_peaks(
            np.r_[0.0, power, 0.0], distance=16, prominence=max(background, 0.025 * power.max())
        )[0]
        - 1
    )
    if expected:
        peaks = peaks[np.argsort(-power[peaks])[:expected]]
    mask = np.zeros(len(x), bool)
    marks = []
    for peak in sorted(peaks):
        start = max(0, peak * 80 - 640)
        block = abs(x[start : min(len(x), peak * 80 + 160)])
        j = int(np.argmax(block))
        env = np.convolve(block**2, np.ones(32) / 32, "full")[: len(block)]
        quiet = np.flatnonzero(env[:j] < max(3 * background, 0.015 * env[j]))
        start += int(quiet[-1]) + 1 if len(quiet) else 0
        if start + 800 <= len(x):
            mask[start : start + 800] = True
            marks.append(int(start))
    if not marks:
        return None, []
    ratio = (np.mean(x[mask] ** 2) - background) / background
    return (round(float(10 * np.log10(ratio)), 2) if ratio > 0 else None), marks


def analyse(b, out, room_state=None, dev_calibrate=False, room_id=None):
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
    takes, profiles, profiles51, support, notes = {}, {}, {}, {}, []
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
                profiles51[key] = None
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
        try:
            profiles51[key] = train51(examples, kind)
        except ValueError as exc:
            notes.append(f"v5.1 {key}: {exc}")
    accel, touched = sensors(b, len(x))
    if dev_calibrate and any(p is not None for p in profiles51.values()):
        from m51_grid import DATA, negatives
        from reference.v5_1.calibration import development_profiles

        def recording(path):
            with sf.SoundFile(path) as f:
                yield from f.blocks(blocksize=160000)

        profiles51 = development_profiles(
            profiles51, (recording(DATA / r["path"]) for r in negatives("dev"))
        )
    values, alarms = replay(x, profiles, accel, touched)
    scores51, alarms51 = replay(x, profiles51, accel, touched, Detector51)
    old = legacy(x, takes, kinds)
    # Published app decisions retain native sensitivity, app settings and any feedback.
    orig = b.json("result.json") if "result.json" in b.files else []
    observed = {p["id"]: p.get("heard") for p in orig}
    clock = FFT + HOP * np.arange(max(0, 1 + (len(x) - FFT) // HOP))
    peaks = {
        k: [float(s[(clock >= a) & (clock < z)].max(initial=0)) for a, z in spans]
        for k, s in scores51.items()
    }

    def relevant(i, k):
        p = prompts[i]
        if p.get("profile_id"):
            return p["profile_id"] == k
        return prompt_kind(p) == kinds[k] and sum(v == kinds[k] for v in kinds.values()) == 1

    calibration, calibrated, room_info, prior_alerts = {}, {}, {}, {}
    stored = json.loads(room_state.read_text(encoding="utf8")) if room_state else {}
    device = b.json("device.json") if "device.json" in b.files else {}
    capture_route = {
        key: device.get(key)
        for key in (
            "manufacturer",
            "model",
            "audio_source",
            "routed_input",
            "sample_rate_hz",
            "channels",
        )
    }
    room_label = room_id if room_id is not None else manifest.get("spot")
    session = hashlib.sha256(b.read("audio_16k.wav")).hexdigest()
    from reference.v5.calibration import replay_alarms

    for k, profile in profiles51.items():
        valid = [(i, (p["id"], *spans[i])) for i, p in enumerate(prompts) if not p.get("user_flag")]
        pos = [w for i, w in valid if relevant(i, k) and i not in support[k]]
        neg = [w for i, w in valid if prompts[i]["kind"] in NEG]
        default = profile["threshold"] if profile else policy()["generic"]["cut"]
        kind = profile["kind"] if profile else "generic"
        soft = min(default, cuts()["routes"][kind]["soft"])
        calibration[k], calibrated[k] = calibrate(clock, scores51[k], pos, neg, soft, default, cuts()["window_seconds"])
        identity = hashlib.sha256(
            json.dumps([room_label, capture_route, policy(), k, profile], sort_keys=True).encode()
        ).hexdigest()
        saved = stored.get(identity, {})
        duplicate = session in saved.get("sessions", [])
        room = Room(
            default, saved.get("maxima", []), saved.get("samples", 0), saved.get("peak", 0.0)
        )
        prior_alerts[k] = replay_alarms(clock, scores51[k], room.cut) if not duplicate else []
        room_info[k] = dict(
            prior_cut=room.cut,
            prior_status=room.status,
            prior_blocks=len(room.maxima),
            duplicate=duplicate,
        )
        if not duplicate:
            for i, p in enumerate(prompts):
                if p["kind"] == "silence" and not p.get("user_flag"):
                    a, z = spans[i]
                    room.ingest(a, z, clock, scores51[k])
            stored[identity] = dict(
                maxima=list(room.maxima),
                samples=room.samples,
                peak=room.peak,
                sessions=[*saved.get("sessions", []), session],
            )
        room_info[k].update(
            next_cut=room.cut,
            next_status=room.status,
            blocks=len(room.maxima),
            partial_background_s=room.samples / RATE,
            global_cut=default,
        )

    def joint(tuned):
        state = DoorEvents(cuts()["window_seconds"])
        result = []
        for i, end in enumerate(clock):
            choices = []
            for k, s in scores51.items():
                c = calibration[k]
                low, high = (c["soft"], c["threshold"]) if tuned else (c["before_soft"], c["before_alert"])
                if s[i] >= low:
                    choices.append((s[i] >= high, profiles51[k] is not None, k))
            if choices:
                hard, _, k = max(choices)
                tier = state.cross(int(end), hard)
                if tier:
                    result.append(dict(end=int(end), profile=k, tier=tier))
        return result

    original_tiers, tuned_tiers = joint(False), joint(True)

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
        hit51 = fired(alarms51, a, z)
        ebr50, marks = (
            attack_ebr(c, local_floor, (p.get("variant") or {}).get("count"))
            if p["kind"] == "knock"
            else (None, [])
        )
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
                knock_50ms_ebr_est_db=ebr50,
                estimated_attack_samples=[a + t for t in marks],
                app=observed.get(p["id"]),
                v4=verdict(old_hit, kinds),
                v5=verdict(hit, profiles),
                v5_1=verdict(hit51, profiles51),
                calibrated_replay=verdict(cal_hit, profiles51),
                cfar_prior_replay=verdict(
                    fired(prior_alerts, a, z),
                    [k for k in profiles51 if not room_info[k]["duplicate"]],
                ),
                v4_alerts=old_hit,
                v5_alerts=hit,
                v5_1_alerts=hit51,
                tiers_before=[r for r in original_tiers if a <= r['end'] < z],
                tiers_after=[r for r in tuned_tiers if a <= r['end'] < z],
                peaks={k: v[i] for k, v in peaks.items()},
                image=tag,
            )
        )
    result = dict(
        detector_version="5.2", calibration=calibration, room=room_info, notes=notes, prompts=rows
    )
    (out / "report.json").write_text(
        json.dumps(result, indent=2, ensure_ascii=False) + "\n", encoding="utf8"
    )
    esc = lambda t: html.escape(str(t))
    page = [
        "<!doctype html><meta charset=utf-8><title>Room check</title><style>body{font:16px system-ui;max-width:900px;margin:2em auto}img{max-width:49%}pre{white-space:pre-wrap}</style>",
        "<h1>Room check</h1><p>Times use the detector audio clock. EBR estimates compare the strongest 60 ms in each response with median 20 ms quiet-window power, after subtracting the estimated background. A dash means the estimate is unavailable. Calibration replay uses the same labelled session.</p>",
        "<h2>V5.2 spot calibration</h2><pre>"
        + esc(json.dumps(calibration, indent=2))
        + "</pre>",
        "<h2>Room background</h2><pre>" + esc(json.dumps(room_info, indent=2)) + "</pre>",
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
                f"{row['start_s']:.2f}–{row['end_s']:.2f} s · estimated EBR {row['ebr_est_db'] if row['ebr_est_db'] is not None else '—'} dB · v4 {row['v4']} · v5 {row['v5']} · v5.1 {row['v5_1']} · v5.2 spot replay {row['calibrated_replay']} · prior-room replay {row['cfar_prior_replay']} · app heard {row['app']}"
            )
            + "</p>"
        )
        page.append("<p>Door cues before / after spot calibration: " + esc(row["tiers_before"])
                    + " / " + esc(row["tiers_after"]) + "</p>")
        page.append("<p>EBR reference · " + esc(row["ebr_reference"]) + "</p>")
        if row["kind"] == "knock":
            page.append(
                "<p>Estimated 50 ms attack-mask EBR · "
                + esc(row["knock_50ms_ebr_est_db"])
                + " dB</p>"
            )
        page.append(
            "<p>Alert identities (v4 / v5 / v5.1) "
            + esc(
                str(row["v4_alerts"])
                + " / "
                + str(row["v5_alerts"])
                + " / "
                + str(row["v5_1_alerts"])
            )
            + "</p>"
        )
        if row["image"]:
            page.extend(
                f'<img alt="{p}" src="{row["image"]}-{p}.png">' for p in ("wave", "spectrum")
            )
    (out / "index.html").write_text("\n".join(page), encoding="utf8")
    (out / "room-state.json").write_text(json.dumps(stored, allow_nan=False), encoding="utf8")
    return result


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("bundle", type=Path)
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument(
        "--room-state", type=Path, help="Previous score-only history for the same room and route"
    )
    ap.add_argument("--room-id", help="Stable room identifier when the bundle spot label is shared")
    ap.add_argument(
        "--dev-calibrate",
        action="store_true",
        help="Bind a cut to this enrollment using the licensed research development recordings",
    )
    args = ap.parse_args()
    bundle = Bundle(args.bundle)
    try:
        analyse(bundle, args.out, args.room_state, args.dev_calibrate, args.room_id)
    finally:
        if bundle.zip:
            bundle.zip.close()


if __name__ == "__main__":
    main()
