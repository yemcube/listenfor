"""Causal 10-ms impact analysis and mobile/tonal window scoring for contract v2."""

import json
from pathlib import Path

import numpy as np
import soundfile as sf
from scipy import fft
from numpy.lib.stride_tricks import sliding_window_view

ROOT = Path(__file__).resolve().parents[1]
ART = ROOT / "artifacts"
LAB = ROOT / "data/m2"
RATE, CELL, FRAMES, STRIDE = 16000, 160, 96, 16
WINDOW = (FRAMES - 1) * CELL + 512
HOP = STRIDE * CELL
HANN = np.hanning(513)[:-1].astype("float32")


def describe(x, mel_bank):
    """Features on complete windows. Interior candidates have 60 ms of history and 100 ms of tail."""
    frames = sliding_window_view(x, 512)[::CELL]
    power = np.abs(fft.rfft(frames * HANN, axis=-1)) ** 2
    mel = (10 * np.log10(np.maximum(1e-10, 4 * (power @ mel_bank)))).astype("float32")
    env = 10 * np.log10(np.maximum(1e-12, power[:, 1:90].sum(axis=1)))
    # A local crest and its spectral flux above nearby background generate candidate hits.
    p = np.arange(6, len(frames) - 10)
    local = sliding_window_view(env, 9)[p - 4]
    rise = env[p] - np.median(sliding_window_view(env, 4)[p - 6], axis=1)
    p = p[(env[p] == local.max(axis=1)) & (env[p] > local[:, 3]) & (rise > 2.5)]
    patch = mel[p[:, None] + np.arange(-6, 10), :48].reshape(-1, 4, 4, 24, 2).mean(axis=(2, 4))
    norm = patch.max(axis=(1, 2), keepdims=True)
    shape = (patch - norm).clip(-65, 0) / 20
    band = power[p, 1:96]
    bass = band[:, :10].sum(axis=1) / (band.sum(axis=1) + 1e-12)
    flux = np.maximum(0, patch[:, 1] - patch[:, 0]).mean(axis=1) / 20
    decay = (env[p] - env[p + 8]) / 20
    rise = (env[p] - env[p - 5]) / 20
    impact = np.column_stack([shape.reshape(len(p), 96), bass, flux, decay, rise]).astype("float32")
    starts = np.arange(0, len(frames) - FRAMES + 1, STRIDE)
    idx = starts[:, None] + np.arange(FRAMES)
    mobile = mel[idx]
    # Match training level, preserve the time-frequency shape; digital silence clips to -100 dB.
    mobile = np.maximum(-100, mobile + np.minimum(65, 4 - mobile.max(axis=(1, 2), keepdims=True)))
    pitches = np.argmax(power[:, 6:125], axis=1) + 6
    total = power.sum(axis=1) + 1e-12
    pitches = np.where(
        power[np.arange(len(power)), pitches] > np.maximum(1e-12, 1e-8 * total), pitches, 6
    )
    peak = power[np.arange(len(power)), pitches]
    harmonic = power[np.arange(len(power)), 2 * pitches] / total
    tonal_fraction = peak / total
    features = np.stack([pitches / 128, tonal_fraction, harmonic, env / 30], axis=1)[idx].reshape(
        -1, 6, 16, 4
    )
    features[:, :, :, 3] -= features[:, :, :, 3].max(axis=(1, 2), keepdims=True)
    summary = mobile[:, :, :48].reshape(-1, 6, 16, 24, 2).mean(axis=(2, 4))
    tonal = np.concatenate([summary / 20, features.mean(axis=2), features.std(axis=2)], axis=-1)
    return (
        p,
        impact,
        starts,
        mobile.astype("float32"),
        tonal.reshape(-1, 192).astype("float32"),
        tonal_fraction,
    )


def lite(path, waveform=False):
    from ai_edge_litert.interpreter import Interpreter

    net = Interpreter(model_path=str(path), num_threads=1)
    net.allocate_tensors()
    i, o = net.get_input_details()[0]["index"], net.get_output_details()[0]["index"]

    def forward(rows):
        result = []
        for v in rows:
            net.set_tensor(i, np.ascontiguousarray(v if waveform else v[None], dtype=np.float32))
            net.invoke()
            result.append(net.get_tensor(o)[0])
        return np.asarray(result, dtype=np.float32)

    return forward


def evidence(peaks, impact_scores, starts, tonal_fraction):
    raw = np.zeros((len(starts), 3), np.float32)
    for n, start in enumerate(starts):
        lo, hi = np.searchsorted(peaks, [start + 6, start + 86])
        times = peaks[lo:hi] - start
        scores = impact_scores[lo:hi]
        if len(times):
            raw[n, 0] = scores.max()
        for i in range(1, len(times)):
            if times[i] < 45:
                continue
            gap = times[i] - times[:i]
            valid = (gap >= 10) & (gap <= 64)
            if valid.any():
                pair = np.sqrt(scores[i] * scores[:i][valid].max())
                # Penalize long, regularly spaced trains of similar high-scoring attacks.
                train = np.diff(times[scores >= 0.5])
                if len(train) >= 4 and np.std(train) / max(np.mean(train), 1) < 0.13:
                    pair *= 0.35
                raw[n, 1] = max(raw[n, 1], pair)
        group = tonal_fraction[start + 24 : start + 96]
        raw[n, 2] = np.max(np.convolve((group > 0.12).astype(float), np.ones(12), "valid")) / 12
    return raw


def group_features(peaks, patch, starts, mobile, tonal):
    """Describe attack timing/resonance and short tonal groups independently of semantic scores."""
    all_features = []
    for i, start in enumerate(starts):
        lo, hi = np.searchsorted(peaks, [start + 6, start + 86])
        p = peaks[lo:hi] - start
        # Log-sum mel energy relative to this window. Octave dynamics are
        # preserved even if the OS changes the microphone gain.
        mel = mobile[i, :, :48]
        linear = 10 ** ((mel - mel.max()) / 10)
        energy = 10 * np.log10(linear.sum(axis=1) + 1e-10)
        energy -= energy.max()
        keep = energy[p] > -21
        local = patch[lo:hi][keep]
        p = p[keep]
        gaps = np.diff(p)
        valid = (gaps >= 10) & (gaps <= 64)
        sequence = np.zeros(17, np.float32)
        sequence[:5] = [
            len(p) / 8,
            valid.sum() / 5,
            (p >= 48).sum() / 5,
            np.mean(energy > -12),
            np.mean(energy > -24),
        ]
        if len(p):
            sequence[5:10] = [p[0] / 96, p[-1] / 96, *np.mean(local[:, [96, 98, 99]], axis=0)]
        if valid.any():
            # Compare spectra of adjacent attacks after level normalization.
            s = 10 ** (local[:, :96].reshape(-1, 4, 24)[:, 1:3].max(axis=1))
            s /= np.maximum(1e-8, np.linalg.norm(s, axis=1, keepdims=True))
            sim = (s[1:] * s[:-1]).sum(axis=1)[valid]
            g = gaps[valid]
            sequence[10:] = [
                sim.min(),
                sim.mean(),
                sim.max(),
                np.mean(g) / 48,
                np.std(g) / 20,
                np.mean(np.abs(np.diff(energy[p]))[valid]) / 15,
                (p[-1] - p[0]) / 96,
            ]
        # Capture the attack, sustain and release in six successive 160-ms bands.
        e = energy.reshape(6, 16)
        tail = np.column_stack(
            [
                e.max(1) / 30,
                e.mean(1) / 30,
                e.min(1) / 30,
                (e[:, -4:].mean(1) - e[:, :4].mean(1)) / 20,
            ]
        ).ravel()
        all_features.append(np.r_[sequence, tail, tonal[i].reshape(6, 32)[:, 24:].ravel()])
    return np.asarray(all_features, dtype=np.float32).reshape(-1, 89)


def score_block(x, bank, nets):
    peaks, patch, starts, mobile, tonal, fraction = describe(x, bank)
    hit = nets["impact"](patch).ravel() if len(patch) else np.empty(0, np.float32)
    physical = evidence(peaks, hit, starts, fraction)
    bell = nets["tonal"](tonal).ravel()
    semantic = nets["mobile"](mobile)
    group = nets["group"](group_features(peaks, patch, starts, mobile, tonal))
    return np.column_stack([physical, bell, semantic, group]).astype("float32")


def scores(raw, mode, k):
    if mode == "semantic temporal":
        return history_score(raw[:, 4 + k])
    if mode == "temporal without physical":
        return history_score(np.sqrt(raw[:, 4 + k] * raw[:, 7 + k]))
    if mode == "temporal without group":
        physical = raw[:, 1] if k == 0 else raw[:, 3] * np.minimum(1, 1.5 * raw[:, 2])
        return history_score(np.sqrt(physical * raw[:, 4 + k]))
    # Columns: impact, impact pair, tonal support, tonal classifier, PANN knock/bell/other.
    if k == 0:
        combined = np.sqrt(raw[:, 1] * raw[:, 4])
        group = np.cbrt(raw[:, 1] * raw[:, 4] * raw[:, 7])
        return {
            "frame": raw[:, 0],
            "physical": raw[:, 1],
            "mobile": raw[:, 4],
            "combined": combined,
            "group": group,
            "temporal": history_score(group),
        }[mode]
    tonal = raw[:, 3] * np.minimum(1, raw[:, 2] * 1.5)
    group = np.cbrt(tonal * raw[:, 5] * raw[:, 8])
    return {
        "frame": raw[:, 3],
        "physical": tonal,
        "mobile": raw[:, 5],
        "combined": np.sqrt(tonal * raw[:, 5]),
        "group": group,
        "temporal": history_score(group),
    }[mode]


def history_score(values):
    if not len(values):
        return values
    past = np.pad(values, (12, 0))
    frames = sliding_window_view(past, 13)
    recent = np.sqrt(frames[:, -1] * np.maximum(frames[:, -2], frames[:, -3]))
    background = np.max(frames[:, :5], axis=1)
    return recent * (1 - 0.85 * background)


class Alerts:
    def __init__(self):
        self.last = [-32000, -32000]
        self.quiet = [10, 10]

    def step(self, end, values, thresholds, rearm=True):
        found = []
        for k, label in enumerate(("knock", "doorbell")):
            s = float(values[k])
            if s < 0.4 * thresholds[k]:
                self.quiet[k] += 1
            else:
                if (
                    s >= thresholds[k]
                    and end - self.last[k] >= 32000
                    and (not rearm or self.quiet[k] >= 3)
                ):
                    found.append(dict(label=label, sample=int(end), seconds=end / RATE, score=s))
                    self.last[k] = end
                    self.quiet[k] = 0
                elif self.quiet[k] < 3:
                    self.quiet[k] = 0
        return found


def load_models():
    return {k: lite(LAB / f"v2-{k}.tflite") for k in ("impact", "tonal", "mobile", "group")}


def detect(path, sensitivity="Balanced"):
    cfg = json.loads((ART / "settings-v2.json").read_text())
    model = lite(ART / "listener-v2.tflite", waveform=True)
    state = Alerts()
    history = []
    with sf.SoundFile(path) as f:
        if f.samplerate != RATE or f.channels != 1:
            raise ValueError("Expected 16 kHz mono PCM")
        end = WINDOW
        x = f.read(WINDOW, dtype="float32")
        while len(x) == WINDOW:
            raw = model([x])
            history = (history + [raw[0]])[-13:]
            vals = [scores(np.asarray(history), cfg["modes"][k], k)[-1] for k in range(2)]
            yield from state.step(end, vals, cfg[sensitivity])
            tail = f.read(HOP, dtype="float32")
            if len(tail) < HOP:
                break
            x = np.concatenate([x[HOP:], tail])
            end += HOP
