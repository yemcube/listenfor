"""Fixed 96 x 32 log-mel frontend used by the compact temporal CNN."""

import numpy as np

WINDOW = 15600
FFT, STRIDE = 256, 160
FREQ = np.fft.rfftfreq(FFT, 1 / 16000)
EDGES = 700 * (
    10 ** (np.linspace(2595 * np.log10(1 + 45 / 700), 2595 * np.log10(1 + 7500 / 700), 34) / 2595)
    - 1
)
MEL = np.stack(
    [
        np.maximum(0, np.minimum((FREQ - a) / (b - a), (c - FREQ) / (c - b)))
        for a, b, c in zip(EDGES, EDGES[1:], EDGES[2:])
    ],
    axis=1,
).astype("float32")
HANN = np.hanning(FFT).astype("float32")


def mel(x):
    frames = np.lib.stride_tricks.sliding_window_view(x, FFT, axis=-1)[..., ::STRIDE, :]
    spec = np.fft.rfft(frames * HANN)
    power = (spec.real**2 + spec.imag**2).astype("float32") @ MEL
    log = 10 * np.log10(np.maximum(power, 1e-10))
    return np.maximum(-60.0, log - log.max(axis=(-2, -1), keepdims=True)) / 60.0
