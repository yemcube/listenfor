"""Hard-negative training for a small event-centred spectrotemporal network."""

import json
import copy
import sys

import numpy as np
import soundfile as sf

from m51_grid import CACHE, ROOT, DATA
from m5_scenes import BY_ID, knock_source, receiver, waveform
from reference.v5_1.patchnet import patches, ART, predict


def dataset(split):
    path = CACHE / f"{split}-time-patches.npz"
    if path.exists():
        with np.load(path) as a:
            return a["x"], a["y"]
    xs = []
    ys = []

    def add(x, marks):
        h, v = patches(x)
        if len(h):
            delta = (h * 160 + 512)[:, None] - np.asarray(marks)
            y = ((delta >= 640) & (delta <= 2400)).any(1)
            xs.append(v.astype(np.float16))
            ys.append(y)

    for r in json.loads((DATA / f"m2/{split}.json").read_text()):
        if r["role"] not in ("neg", "extra") and not (r["role"] == "pos" and r["kind"] == "knock"):
            continue
        if split == "val" and any(
            BY_ID[k]["uploader"] in ("Adam_N", "Ligidium")
            for k in [r["id"], *(d[0] for d in r.get("donors", []))]
            if k in BY_ID
        ):
            continue
        x, _ = sf.read(DATA / r["path"])
        add(x, r["marks"] if r["role"] == "pos" else [])
    rng = np.random.default_rng(6117)
    bg = [
        k
        for k, r in BY_ID.items()
        if r["split"] == split and r["category"] not in ("knock", "doorbell", "wood_impact", "rir")
    ]
    ir = [k for k, r in BY_ID.items() if r["split"] == split and r["category"] == "rir"]
    for k, r in BY_ID.items():
        if (
            r["split"] != split
            or r["category"] != "knock"
            or r["uploader"] in ("Adam_N", "Ligidium")
        ):
            continue
        for j in range(36 if split == "train" else 6):
            st = knock_source(k, 2 + j % 5, "irregular", rng)
            fg = receiver(st[0], (0, 18, 35)[j % 3], rng.choice(ir))
            bed = waveform(str(rng.choice(bg)))
            n = bed[(np.arange(len(fg)) + rng.integers(len(bed))) % len(bed)].astype(float)
            mask = (st[1][:, None] + np.arange(800)).ravel()
            n *= np.sqrt(np.mean(fg[mask] ** 2) / max(1e-16, np.mean(n[mask] ** 2))) * 10 ** (
                -(0, 3, 6, 12, 18, 30)[j % 6] / 20
            )
            x = fg + n
            add(x * min(1, 0.96 / max(1e-12, abs(x).max())), st[1])
    x, y = np.concatenate(xs), np.concatenate(ys)
    np.savez(path, x=x, y=y)
    return x, y


def fit():
    import torch
    from torch import nn
    from torch.nn import functional as F
    from sklearn.metrics import log_loss, roc_auc_score

    torch.manual_seed(6117)
    torch.set_num_threads(2)
    device = "cuda" if torch.cuda.is_available() else "cpu"
    x, y = dataset("train")
    v, t = dataset("val")
    pos, neg = np.flatnonzero(y), np.flatnonzero(~y)
    rng = np.random.default_rng(6117)
    blocks = []
    cin = 2
    for cout in (12, 24, 32):
        blocks.extend(
            [
                nn.Conv2d(cin, cout, 3, stride=2, padding=1, bias=False),
                nn.BatchNorm2d(cout),
                nn.ReLU(),
            ]
        )
        cin = cout
    conv = nn.Sequential(*blocks).to(device)
    head = nn.Linear(256, 1).to(device)

    def forward(a):
        h = conv(a)
        z = torch.cat([h.mean(2), h.amax(2)], 1).flatten(1)
        return head(z).ravel()

    opt = torch.optim.AdamW([*conv.parameters(), *head.parameters()], lr=0.001)
    curve = []
    best = -1e9
    epoch = 0
    while len(curve) - epoch < 12:
        conv.train()
        # Each epoch sees all positive examples and three independent negatives per positive.
        ids = rng.permutation(np.r_[pos, rng.choice(neg, len(pos) * 3, replace=True)])
        for ix in np.array_split(ids, max(1, len(ids) // 256)):
            a = torch.tensor(x[ix], device=device, dtype=torch.float32)
            target = torch.tensor(y[ix], device=device)
            if not target.any() or target.all():
                continue
            z = forward(a)
            good = F.softplus(-z[target])
            bad = F.softplus(z[~target])
            loss = (
                0.5 * good.mean()
                + 0.25 * bad.mean()
                + 0.25 * bad.topk(max(1, len(bad) // 5)).values.mean()
            )
            opt.zero_grad()
            loss.backward()
            opt.step()
        conv.eval()
        with torch.no_grad():
            logits = np.concatenate(
                [
                    forward(torch.tensor(a, device=device, dtype=torch.float32)).cpu().numpy()
                    for a in np.array_split(v, max(1, len(v) // 256))
                ]
            )
        scores = 1 / (1 + np.exp(-np.clip(logits, -30, 30)))
        loss = log_loss(t, scores, sample_weight=np.where(t, 0.5 / t.mean(), 0.5 / (1 - t.mean())))
        pauc = roc_auc_score(t, scores, max_fpr=0.005)
        metric = pauc - 0.06 * loss
        curve.append([float(loss), float(pauc)])
        if metric > best + 0.0003:
            best = metric
            epoch = len(curve)
            bestconv = copy.deepcopy(conv.state_dict())
            besthead = copy.deepcopy(head.state_dict())
        if len(curve) - epoch == 6:
            for group in opt.param_groups:
                group["lr"] *= 0.5
    conv.load_state_dict(bestconv)
    head.load_state_dict(besthead)
    weights = {}
    for j in range(3):
        c, bn = conv[3 * j : 3 * j + 2]
        scale = bn.weight.detach() / (bn.running_var + bn.eps).sqrt()
        weights[f"k{j}"] = (c.weight.detach() * scale[:, None, None, None]).cpu().numpy()
        weights[f"b{j}"] = (bn.bias.detach() - bn.running_mean * scale).cpu().numpy()
    weights["out"] = head.weight.detach().cpu().numpy().ravel()
    weights["bias"] = head.bias.detach().cpu().numpy()
    np.savez(ART, **weights)
    with torch.no_grad():
        z = (
            forward(torch.tensor(v[:64], device=device, dtype=torch.float32))
            .sigmoid()
            .cpu()
            .numpy()
        )
    err = float(abs(predict(v[:64]) - z).max())
    assert err < 2e-5, err
    info = dict(
        train=[len(pos), len(neg)],
        validation=[int(t.sum()), int((~t).sum())],
        best_epoch=epoch,
        validation_loss_partial_auc=curve,
        folded_error=err,
    )
    (ROOT / "metrics/m51-patchnet-fit.json").write_text(json.dumps(info, indent=2) + "\n")
    print(epoch, curve[epoch - 1], err)


if __name__ == "__main__":
    fit()
