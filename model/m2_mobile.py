"""Fine-tune the final separable block and dense layer of released PANNs MobileNetV1."""

import hashlib
import sys
from pathlib import Path

import numpy as np
import torch
from torch import nn

ROOT = Path(__file__).resolve().parent
DATA = ROOT / "data"
CHANNELS = [32, 64, 128, 128, 256, 256, 512, 512, 512, 512, 512, 512, 1024, 1024]
STRIDES = [2, 1, 2, 1, 2, 1, 2, 1, 1, 1, 1, 1, 2, 1]


class Mobile(nn.Module):
    def __init__(self):
        super().__init__()
        self.bn0 = nn.BatchNorm2d(64)
        blocks = []
        for i, (out, s) in enumerate(zip(CHANNELS, STRIDES)):
            inp = CHANNELS[i - 1] if i else 1
            bands = inp if i else out
            layers = [
                nn.Conv2d(inp, bands, 3, padding=1, groups=inp, bias=False),
                nn.AvgPool2d(s),
                nn.BatchNorm2d(bands),
                nn.ReLU(),
            ]
            if i:
                layers.extend([nn.Conv2d(inp, out, 1, bias=False), nn.BatchNorm2d(out), nn.ReLU()])
            blocks.append(nn.Sequential(*layers))
        self.features = nn.Sequential(*blocks)
        self.fc1 = nn.Linear(1024, 1024)
        self.head = nn.Linear(1024, 3)

    def prefix(self, mel):
        x = self.bn0(mel.unsqueeze(1).transpose(1, 3)).transpose(1, 3)
        return self.features[:-1](x)

    def tail(self, x):
        x = self.features[-1](x).mean(3)
        x = self.fc1(x.amax(2) + x.mean(2)).relu()
        return self.head(nn.functional.dropout(x, p=0.35, training=self.training))


def unpack():
    import urllib.request

    p = DATA / "sources/mobile1.pth"
    if not p.exists():
        urllib.request.urlretrieve(
            "https://zenodo.org/records/3987831/files/MobileNetV1_mAP=0.389.pth", p
        )
    if hashlib.md5(p.read_bytes()).hexdigest() != "a419303e1c88aa1b9d2ac3811563d371":
        raise ValueError("PANNs weight checksum")
    w = torch.load(p, map_location="cpu", weights_only=True)["model"]
    np.savez(
        DATA / "m2-panns.npz",
        **{k: v.numpy() for k, v in w.items() if "spectrogram_extractor" not in k}
    )
    return w


def train():
    torch.manual_seed(2029)
    device = "cuda" if torch.cuda.is_available() else "cpu"
    torch.set_num_threads(5)
    net = Mobile()
    incompatible = net.load_state_dict(unpack(), strict=False)
    assert set(incompatible.missing_keys) == {"head.weight", "head.bias"}
    net = net.to(device).eval()
    x = np.load(DATA / "m2/window-train.npy", mmap_mode="r")
    y = torch.from_numpy(np.load(DATA / "m2/train-features.npz")["label"]).long()
    h = []
    with torch.inference_mode():
        for i in range(0, len(y), 64):
            z = torch.from_numpy(x[i : i + 64].astype("float32")).to(device)
            h.append(net.prefix(z).cpu().half())
    h = torch.cat(h)
    rng = np.random.default_rng(2029)
    # Balance source-window classes while retaining more negative exposure.
    weight = torch.tensor([0.27, 0.23, 0.5]) * len(y) / y.bincount()
    loss = nn.CrossEntropyLoss(weight=weight.to(device))
    opt = torch.optim.AdamW(
        [
            {"params": net.features[-1].parameters(), "lr": 0.00015},
            {"params": net.fc1.parameters(), "lr": 0.00015},
            {"params": net.head.parameters(), "lr": 0.001},
        ],
        weight_decay=0.007,
    )
    for epoch in range(12):
        net.train()
        for ix in np.array_split(rng.permutation(len(y)), int(np.ceil(len(y) / 128))):
            a = h[ix].to(device, dtype=torch.float32)
            opt.zero_grad()
            err = loss(net.tail(a), y[ix].to(device))
            err.backward()
            opt.step()
    net.eval()
    probe = torch.from_numpy(np.array(x[:24], dtype="float32")).to(device)
    with torch.inference_mode():
        pred = net.tail(net.prefix(probe)).softmax(dim=-1).cpu().numpy()
    np.savez(
        DATA / "m2/mobile-tuned.npz", **{k: v.cpu().numpy() for k, v in net.state_dict().items()}
    )
    np.save(DATA / "m2/mobile-parity.npy", pred)
    print(device, len(y), "training windows", flush=True)


if __name__ == "__main__":
    if sys.argv[-1] == "unpack":
        unpack()
    else:
        train()
