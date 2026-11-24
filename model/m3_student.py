"""Distill clean teacher targets into a causal noisy-window CNN."""

import json
import os
import sys
from pathlib import Path
import numpy as np
import soundfile as sf
from scipy import fft

ROOT = Path(__file__).resolve().parent
LAB = ROOT / "data/m3"
sys.path.insert(0, str(ROOT))
from reference.listener_v2 import RATE, WINDOW, HOP, HANN


def features(windows, bank):
    frames = np.lib.stride_tricks.sliding_window_view(windows, 512, axis=-1)[:, ::160]
    power = abs(fft.rfft(frames * HANN)) ** 2
    mel = 10 * np.log10(np.maximum(1e-10, 4 * (power @ bank)))
    return np.maximum(-100, mel + np.minimum(65, 4 - mel.max((1, 2), keepdims=True)))


def prepare():
    rng = np.random.default_rng(7401)
    bank = np.load(ROOT / "data/m2/v2-mel.npy")
    windows, labels, identities = [], [], []
    for r in json.loads((ROOT / "data/m2/train.json").read_text()):
        kind = r["kind"]
        if kind == "wood_impact" or r.get("synthetic_bell"):
            continue
        x, sr = sf.read(ROOT / "data" / r["path"], dtype="float32")
        if len(x) < WINDOW:
            continue
        starts = np.arange(0, len(x) - WINDOW + 1, HOP)
        ends = starts + WINDOW
        y = np.full(len(ends), 2)
        if r["role"] == "native":
            peak = np.argmax(abs(x))
            y[(starts <= peak) & (ends > peak)] = int(kind == "doorbell")
        elif r["role"] == "pos":
            if kind == "doorbell":
                overlap = np.minimum(ends, r["end"]) - np.maximum(starts, r["start"])
                y[overlap >= min(2400, 0.65 * (r["end"] - r["start"]))] = 1
            else:
                for mark in r["marks"]:
                    y[(starts <= mark) & (ends > mark + 480)] = 0
        for k in np.unique(y):
            if k == 2 and r["role"] == "native":
                continue
            options = np.flatnonzero(y == k)
            ix = rng.choice(
                options, min(len(options), 6 if k < 2 or r["role"] == "neg" else 1), replace=False
            )
            windows.append(
                features(np.stack([x[s : s + WINDOW] for s in starts[ix]]), bank).astype("float16")
            )
            labels.extend([k] * len(ix))
            # Distill only source-matched windows. Background-only excerpts of a positive
            # and mixed-door schedules have no unique clean source.
            id_ = r["id"] if k < 2 or r["role"] == "neg" else ""
            if any(d[0] != r["id"] for d in r.get("donors", [])):
                id_ = ""
            identities.extend([id_] * len(ix))
    np.save(LAB / "train-mel.npy", np.concatenate(windows))
    np.savez(LAB / "train-index.npz", labels=labels, ids=identities)
    print("windows", np.bincount(labels), flush=True)


def fit():
    import torch
    from torch import nn
    from torch.nn import functional as F

    torch.manual_seed(7401)
    torch.set_num_threads(3)
    device = "cuda" if torch.cuda.is_available() else "cpu"
    # Retain frequency position for recognizing specific chimes.
    widths = (16, 24, 40, 64)
    layers = []
    for inp, out in zip((1, *widths[:-1]), widths):
        layers.extend(
            [
                nn.Conv2d(inp, out, 3, stride=2, padding=1, bias=False),
                nn.BatchNorm2d(out),
                nn.ReLU(),
            ]
        )
    conv = nn.Sequential(*layers).to(device)
    embed = nn.Linear(512, 64).to(device)
    head = nn.Linear(64, 3).to(device)
    soft = nn.Linear(64, 527).to(device)
    mel = torch.from_numpy(np.load(LAB / "train-mel.npy")).to(device)
    index = np.load(LAB / "train-index.npz")
    y = torch.tensor(index["labels"], dtype=torch.long, device=device)
    teacher = np.load(LAB / "clean-targets.npz")
    lookup = {i: n for n, i in enumerate(teacher["ids"])}
    idx = torch.tensor([lookup.get(i, -1) for i in index["ids"]], device=device)
    # Reserve alternating household windows for teacher-only supervision.
    household = torch.where((y == 2) & (idx >= 0))[0]
    y[household[::2]] = -100
    print("teacher-only household windows", len(household[::2]), flush=True)
    targets = torch.tensor(teacher["probabilities"], device=device).clamp(1e-6, 1 - 1e-6)
    # Temperature 2 on all 527 AudioSet classes. Preserve fine-grained soft evidence.
    targets = torch.sigmoid(torch.logit(targets) / 2)
    parameters = [p for m in (conv, embed, head, soft) for p in m.parameters()]
    opt = torch.optim.AdamW(parameters, lr=0.0015)
    for epoch in range(32):
        if epoch in (20, 28):
            opt.param_groups[0]["lr"] *= 0.33
        for ix in torch.randperm(len(y), device=device).split(192):
            x = (mel[ix].float().unsqueeze(1) + 35) / 20
            h = conv(x)
            h = torch.cat([h.mean(2), h.amax(2)], 1).flatten(1)
            z = embed(h)
            ce = F.cross_entropy(
                head(F.dropout(z.relu(), 0.20)), y[ix], weight=x.new_tensor([1.2, 1.5, 0.85])
            )
            take = idx[ix] >= 0
            kd = F.binary_cross_entropy_with_logits(soft(z[take]) / 2, targets[idx[ix][take]])
            loss = ce + 4 * kd
            opt.zero_grad()
            loss.backward()
            opt.step()
        print(epoch + 1, float(loss), flush=True)
    weights = {}
    for i in range(4):
        c, bn = conv[3 * i : 3 * i + 2]
        scale = bn.weight.detach() / torch.sqrt(bn.running_var + bn.eps)
        weights[f"k{i}"] = (
            (c.weight.detach() * scale[:, None, None, None]).permute(2, 3, 1, 0).cpu().numpy()
        )
        weights[f"b{i}"] = (bn.bias.detach() - scale * bn.running_mean).cpu().numpy()
    for name, layer in (("z", embed), ("head", head)):
        weights[name] = layer.weight.detach().cpu().numpy().T
        weights[name + "b"] = layer.bias.detach().cpu().numpy()
    np.savez(LAB / "student.npz", **weights)
    conv.eval()
    with torch.no_grad():
        h = conv((mel[:16].float().unsqueeze(1) + 35) / 20)
        z = embed(torch.cat([h.mean(2), h.amax(2)], 1).flatten(1))
        np.save(LAB / "student-parity.npy", head(z.relu()).softmax(1).cpu().numpy())


if __name__ == "__main__":
    if sys.argv[-1] == "prepare":
        from threadpoolctl import threadpool_limits

        with threadpool_limits(limits=1):
            prepare()
    else:
        fit()
