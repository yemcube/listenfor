"""48-frame noise-relative attack patch. All 24 pooled frames precede the reported decision."""

from functools import lru_cache
from pathlib import Path
import numpy as np
from scipy import signal
from reference.v5.frontend import HANN, MEL
from reference.v5_1.signature import extract

ART = Path(__file__).resolve().parents[2] / "artifacts/v5_1-patchnet.npz"
BANK = MEL.reshape(257, 32, 2).sum(2)


def patches(x):
    ev = extract(x)
    h = ev.hop[ev.impact]
    n = max(0, 1 + (len(x) - 512) // 160)
    h = h[(h >= 28) & (h + 19 < n)]
    return h, at_hops(x, h)


def at_hops(x, h):
    n = max(0, 1 + (len(x) - 512) // 160)
    # Bound FFT scratch on long recordings.
    frames = np.lib.stride_tricks.sliding_window_view(x, 512)[::160] if n else []
    power = []
    for i in range(0, n, 1024):
        fft = np.fft.rfft(frames[i : i + 1024] * HANN)
        power.append((abs(fft) ** 2) @ BANK)
    if not len(h):
        return np.empty((0, 2, 24, 32), np.float32)
    mel = np.concatenate(power)
    groups = mel[h[:, None] + np.arange(-28, 20)].reshape(len(h), 24, 2, 32).mean(2)
    log = 10 * np.log10(np.maximum(1e-13, groups))
    level = np.maximum(-65, log - log.max((1, 2), keepdims=True)) / 20
    floor = np.median(log[:, :8], axis=1, keepdims=True)
    contrast = np.clip(log - floor, -24, 36) / 16
    return np.stack((level, contrast), axis=1).astype(np.float32)


@lru_cache(None)
def weights():
    return dict(np.load(ART))


def predict(x):
    # Binary64 NumPy reference, NCHW. Frozen kernels include normalization affine.
    w = weights()
    a = x.astype(float)
    for i in range(3):
        p = np.pad(a, ((0, 0), (0, 0), (1, 1), (1, 1)))
        view = np.lib.stride_tricks.sliding_window_view(p, (3, 3), axis=(2, 3))[:, :, ::2, ::2]
        patches = view.transpose(0, 2, 3, 1, 4, 5).reshape(-1, a.shape[1] * 9)
        v = patches @ w[f"k{i}"].reshape(len(w[f"b{i}"]), -1).T + w[f"b{i}"]
        a = np.maximum(0, v.reshape(len(x), view.shape[2], view.shape[3], -1)).transpose(0, 3, 1, 2)
    z = np.concatenate((a.mean(2), a.max(2)), axis=1).reshape(len(x), -1)
    logit = z @ w["out"] + w["bias"]
    return 1 / (1 + np.exp(-logit.clip(-30, 30)))
