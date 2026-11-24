"""Offline PCEN-conditioned YAMNet, distilled student and MN40 event-window comparisons."""

import contextlib
import json
import os
import sys
from functools import lru_cache

import numpy as np
import torch
import torchaudio
from torch.nn import functional as F

from m51_grid import ROOT, DATA, series, teaching, LOSSES
from m51_traces import run, profiles_for
from reference.v5.frontend import extract
from m5_scenes import BY_ID, waveform

sys.path.append(str(ROOT / ".venv/Lib/site-packages"))
from ai_edge_litert.interpreter import Interpreter

DEVICE = "cuda" if torch.cuda.is_available() else "cpu"
N = 15712
MODELS = ("yamnet", "student", "mn40")


def windows(x):
    # Non-overlapping 480 ms search cells. Strongest PCEN candidate determines crop centre.
    # Empty cells still pass an unlocalized crop to the offline teacher.
    ev = extract(x)
    decision = ev.hop * 160 + 512
    t = decision - np.where(ev.impact, 960, 320)
    starts = []
    ends = []
    strengths = []
    for a in range(0, len(x), 7680):
        lo, hi = np.searchsorted(decision, [a, a + 7680])
        i = lo + int(np.argmax(ev.strength[lo:hi])) if hi > lo else None
        mid = int(t[i]) if i is not None else a + 3840
        start = mid - N // 2
        end = max(a + 7680, start + N)
        if end <= len(x):
            starts.append(start)
            ends.append(end)
            strengths.append(ev.strength[i] if i is not None else 0.0)
    padded = np.pad(x, (N, 0))
    return (
        np.asarray(ends, int),
        np.asarray(strengths),
        (
            np.stack([padded[s + N : s + 2 * N] for s in starts]).astype("float32")
            if starts
            else np.empty((0, N), np.float32)
        ),
    )


def norm(x):
    return x / np.maximum(1e-12, np.linalg.norm(x, axis=1, keepdims=True))


def pcen_audio(x):
    win = torch.hann_window(512, device=x.device)
    z = torch.stft(x, 512, 160, window=win, return_complex=True)
    p = z.abs().square()
    t = p.shape[-1]
    h = torch.arange(t, device=x.device)
    d = h[None, :] - h[:, None]
    weights = 0.025 * 0.975 ** d.clamp(min=0) * (d >= 0)
    weights[0] += 0.975 ** (h + 1)
    floor = p @ weights
    pcen = torch.sqrt(2 + p / (1e-9 + floor).pow(0.85)) - 2**0.5
    y = torch.istft(z * (pcen.clamp(min=0) / (p + 1e-12)).sqrt(), 512, 160, window=win, length=N)
    return 0.35 * y / y.abs().amax(1, keepdims=True).clamp(min=1e-6)


class Networks:
    def __init__(self):
        torch.set_num_threads(2)
        repo = DATA / "m3/EfficientAT"
        sys.path.insert(0, str(repo))
        previous = os.getcwd()
        try:
            os.chdir(repo)
            from models.mn.model import get_model
            from models.preprocess import AugmentMelSTFT

            with open(os.devnull, "w") as sink, contextlib.redirect_stdout(sink):
                self.net = get_model(width_mult=4.0, pretrained_name="mn40_as").eval().to(DEVICE)
                self.mel = AugmentMelSTFT().eval().to(DEVICE)
        finally:
            os.chdir(previous)
        self.yam = Interpreter(
            model_path=str(DATA / "sources/yamnet.tflite"),
            num_threads=1,
            experimental_preserve_all_tensors=True,
        )
        self.yam.allocate_tensors()
        self.input = self.yam.get_input_details()[0]["index"]
        self.embedding = next(
            r["index"]
            for r in self.yam.get_tensor_details()
            if r["name"].endswith("/reduce_mean") and r["shape"][-1] == 1024
        )
        self.weights = {
            k: torch.tensor(v, device=DEVICE) for k, v in np.load(DATA / "m3/student.npz").items()
        }
        self.bank = torch.tensor(np.load(DATA / "m2/v2-mel.npy"), device=DEVICE)
        self.hann = torch.hann_window(512, device=DEVICE)
        self.yam_layers = []
        details = {r["index"]: r for r in self.yam.get_tensor_details()}

        def tensor(i):
            r = details[i]["quantization_parameters"]
            a = self.yam.get_tensor(i).astype("float32")
            if len(r["scales"]):
                dims = [1] * a.ndim
                dims[r["quantized_dimension"]] = -1
                a = (a - r["zero_points"].reshape(dims)) * r["scales"].reshape(dims)
            return torch.tensor(a, dtype=torch.float32, device=DEVICE)

        self.yam_window = tensor(11)
        self.yam_mel = tensor(22).T
        self.yam_bias = tensor(23)
        self.input_quant = details[32]["quantization"]
        self.embed_quant = details[115]["quantization"]
        for op in self.yam._get_ops_details():
            if op["op_name"] not in ("CONV_2D", "DEPTHWISE_CONV_2D"):
                continue
            i, k, b = op["inputs"]
            o = op["outputs"][0]
            depth = op["op_name"] == "DEPTHWISE_CONV_2D"
            w = tensor(k).permute(3, 0, 1, 2) if depth else tensor(k).permute(0, 3, 1, 2)
            stride = 2 if details[o]["shape"][1] < details[i]["shape"][1] else 1
            self.yam_layers.append(
                (w, tensor(b), stride, w.shape[0] if depth else 1, details[o]["quantization"])
            )

    @staticmethod
    def quant(x, q):
        scale, zero = q
        return ((x / scale).round() + zero).clamp(-128, 127).sub(zero) * scale

    def yam_batch(self, y):
        x = y[:, 56:15656].unfold(1, 400, 160) * self.yam_window
        x = torch.log(torch.fft.rfft(x, n=512).abs() @ self.yam_mel + self.yam_bias)
        x = self.quant(x[:, None], self.input_quant)
        for w, b, stride, groups, q in self.yam_layers:
            if w.shape[2] == 3:
                a, c = x.shape[2:]
                top = 1 if stride == 1 or a % 2 else 0
                left = 1 if stride == 1 or c % 2 else 0
                x = F.pad(x, (left, 1, top, 1))
            x = self.quant(F.conv2d(x, w, b, stride, groups=groups).clamp(0, 6), q)
        return self.quant(x.mean((2, 3)), self.embed_quant)

    def student(self, x):
        p = torch.fft.rfft(x.unfold(1, 512, 160) * self.hann).abs().square()
        mel = 10 * torch.log10((4 * p @ self.bank).clamp(min=1e-10))
        mel = (mel + (4 - mel.amax((1, 2), keepdim=True)).clamp(max=65)).clamp(min=-100)
        h = (mel[:, None] + 35) / 20
        w = self.weights
        for j in range(4):
            h = F.conv2d(h, w[f"k{j}"].permute(3, 2, 0, 1), w[f"b{j}"], stride=2, padding=1).relu()
        z = torch.cat([h.mean(2), h.amax(2)], 1).flatten(1) @ w["z"] + w["zb"]
        return z

    @torch.inference_mode()
    def __call__(self, windows):
        outputs = {k: [] for k in (*MODELS, "teacher")}
        for chunk in np.array_split(windows, max(1, (len(windows) + 23) // 24)):
            x = torch.tensor(chunk, device=DEVICE)
            y = pcen_audio(x)
            z = self.student(y)
            outputs["student"].append(z.cpu().numpy())
            both = torchaudio.functional.resample(torch.cat([x, y]), 16000, 32000)
            logits, emb = self.net(self.mel(both)[:, None])
            outputs["mn40"].append(emb[len(x) :].cpu().numpy())
            # AudioSet knock, doorbell, ding-dong, buzzer, alarm, ding.
            p = logits[: len(x)].sigmoid()
            outputs["teacher"].append(
                torch.stack([p[:, 359], p[:, [355, 356, 398, 483]].amax(1)], 1).cpu().numpy()
            )
            outputs["yamnet"].append(self.yam_batch(y).cpu().numpy())
        return {
            k: (np.vstack(v) if k == "teacher" else norm(np.vstack(v))) for k, v in outputs.items()
        }


@lru_cache(None)
def nets():
    return Networks()


@lru_cache(None)
def bank(name, level):
    clips = []
    if name == "background" or name == "generic":
        rows = [
            r
            for r in BY_ID.values()
            if r["split"] == "train"
            and (
                r["category"] == "knock"
                if name == "generic"
                else r["category"] not in ("knock", "doorbell", "wood_impact", "rir")
            )
        ]
        rng = np.random.default_rng(514)
        for j in rng.choice(len(rows), size=min(64, len(rows)), replace=False):
            x = waveform(rows[j]["id"])
            if len(x):
                peak = np.argmax(abs(x))
                clips.append(np.pad(x, (N, N))[peak + N // 2 : peak + N // 2 + N])
    else:
        kind, ids = series()[name]
        for x in teaching(ids[:3], kind, level, 164887 + list(series()).index(name) % 2):
            _, strength, w = windows(x)
            if len(w):
                clips.extend(w[np.argsort(-strength)[:2]])
    return nets()(np.asarray(clips, dtype="float32"))


def evaluate(meta, x):
    ends, strength, w = windows(x)
    if not len(w):
        return
    emb = nets()(w)
    bg = bank("background", 0)
    bg_sim = {k: (emb[k] @ bg[k].T).max(1) for k in MODELS}
    for name, level, kind in profiles_for(meta):
        ref = bank(name, level)
        for k in MODELS:
            sim = (emb[k] @ ref[k].T).max(1)
            yield name, level, k + "-positive", ends, (1 + sim) / 2
            yield name, level, k, ends, 0.5 + 0.25 * (sim - bg_sim[k])
        yield name, level, "teacher", ends, emb["teacher"][:, int(kind == "tonal")]


if __name__ == "__main__":
    run(sys.argv[1], "pretrained", evaluate)
