"""Room-specific threshold from complete 30 s background score maxima. No PCM is retained."""

from collections import deque
import math
import numpy as np

BLOCK = 480000
MIN_BLOCKS = 120
CAPACITY = 2880
TARGET = 0.2


def tail_cut(maxima, default, target=TARGET):
    x = np.sort(np.asarray(maxima, dtype=float))
    if np.any(~np.isfinite(x)) or np.any(x < 0) or np.any(x > 1):
        raise ValueError("Expected finite [0,1] background maxima")
    if len(x) < MIN_BLOCKS:
        return float(default), "warmup"
    u = x[math.ceil(0.9 * len(x)) - 1]
    excess = x[x > u] - u
    if len(excess) < 12:
        return float(default), "tied-tail"
    mean = float(excess.mean())
    var = float(np.mean((excess - mean) ** 2))
    if var < 1e-14 or mean <= 0:
        return float(default), "flat-tail"
    shape = float(np.clip(0.5 * (1 - mean * mean / var), -0.45, 0.25))
    scale = mean * (1 - shape)
    p = -math.expm1(-target / 120)
    ratio = (len(excess) / len(x)) / p
    if ratio <= 1:
        return float(default), "sparse-tail"
    delta = (
        scale * math.log(ratio)
        if abs(shape) < 1e-8
        else scale * math.expm1(shape * math.log(ratio)) / shape
    )
    # A cut above all representable probabilities legitimately disables this stream.
    return float(np.clip(u + delta, 1e-7, 1.000001)), "gpd"


class Room:
    def __init__(self, default, history=(), samples=0, peak=0.0):
        if not 0 <= samples < BLOCK or not 0 <= peak <= 1:
            raise ValueError("Invalid partial background block")
        self.default = float(default)
        self.maxima = deque(history, maxlen=CAPACITY)
        self.cut, self.status = tail_cut(self.maxima, default)
        self.samples = int(samples)
        self.peak = float(peak)

    def ingest(self, start, end, ends, scores):
        """Contiguous eligible background on the capture clock, exclusive sample ends.
        Each call adds eligible exposure only. Short quiet prompts from the same room
        can jointly complete a block. A room/route change starts a separate Room.
        Call the detector with the previous cut before adding its background evidence.
        """
        if end < start:
            raise ValueError("Reversed background span")
        while start < end:
            stop = min(end, start + BLOCK - self.samples)
            lo, hi = np.searchsorted(ends, [start, stop], side="right")
            self.peak = max(self.peak, float(np.max(scores[lo:hi], initial=0)))
            self.samples += stop - start
            start = stop
            if self.samples == BLOCK:
                self.maxima.append(self.peak)
                self.cut, self.status = tail_cut(self.maxima, self.default)
                self.gap()

    def gap(self):
        self.samples = 0
        self.peak = 0.0
