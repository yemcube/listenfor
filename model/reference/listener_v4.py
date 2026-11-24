"""Personal matcher. Input mono float PCM at 16 kHz. V2 still supplies generic knock evidence."""

import numpy as np
from numpy.lib.stride_tricks import sliding_window_view
from numba import njit

RATE, FFT, STEP, SPAN = 16000, 512, 320, 36
TONAL_CUT, KNOCK_CUT = 0.84, 0.87
BANDS = (2, 5, 9, 16, 28, 48, 80, 128, 224)


def features(pcm):
    """RMS, dominant bin, harmonic flag, concentration, eight resonance bands and ten peak codes."""
    pcm = np.asarray(pcm, dtype=np.float64)
    if len(pcm) < FFT:
        return np.empty((0, 22))
    frames = sliding_window_view(pcm, FFT)[::STEP]
    power = abs(np.fft.rfft(frames * np.hanning(FFT))) ** 2
    peaks = np.zeros_like(power)
    peaks[:, 4:224] = power[:, 4:224] * (
        (power[:, 4:224] > power[:, 3:223]) & (power[:, 4:224] >= power[:, 5:225])
    )
    # Local peak per octave survives frequency-dependent attenuation. Parabolic
    # interpolation in log power gives frequencies in eighths of an FFT bin.
    octaves = []
    alternates = []
    spectral_sum = power[:, 2:224].sum(1)
    for lo, hi in ((4, 16), (16, 32), (32, 64), (64, 128), (128, 224)):
        ii = lo + peaks[:, lo:hi].argmax(1)
        rr = np.arange(len(ii))
        pp = power[rr, ii]
        left, mid, right = [np.log(np.maximum(power[rr, ii + d], 1e-24)) for d in (-1, 0, 1)]
        delta = np.clip(
            0.5 * (left - right) / np.minimum(left - 2 * mid + right, -1e-12), -0.5, 0.5
        )
        valid = (
            (peaks[rr, ii] > 0) & (pp > 0.12 * power[:, lo:hi].sum(1)) & (pp > 0.001 * spectral_sum)
        )
        octaves.append(np.where(valid, np.floor(8 * (ii + delta) + 0.5), 0))
        local = peaks[:, lo:hi].copy()
        local[rr, ii - lo] = 0
        jj = lo + local.argmax(1)
        left, mid, right = [np.log(np.maximum(power[rr, jj + d], 1e-24)) for d in (-1, 0, 1)]
        delta = np.clip(
            0.5 * (left - right) / np.minimum(left - 2 * mid + right, -1e-12), -0.5, 0.5
        )
        valid = (
            (local[rr, jj - lo] > 0)
            & (power[rr, jj] > 0.06 * power[:, lo:hi].sum(1))
            & (power[rr, jj] > 0.0003 * spectral_sum)
        )
        alternates.append(np.where(valid, np.floor(8 * (jj + delta) + 0.5), 0))
    first = peaks.argmax(1)
    row = np.arange(len(first))
    codes = np.stack(octaves, 1)
    base = np.min(np.where(codes > 0, codes, 1e6), axis=1, keepdims=True)
    harmonic = (
        np.sum(
            (codes > 0)
            & (abs(codes - base * np.round(codes / base)) <= np.maximum(3.0, 0.012 * codes)),
            axis=1,
        )
        >= 3
    )
    bands = np.stack([power[:, a:b].sum(1) for a, b in zip(BANDS, BANDS[1:])], 1)
    total = bands.sum(1)
    return np.column_stack(
        (
            np.sqrt((frames**2).mean(1)),
            first,
            harmonic,
            power[row, first] / np.maximum(total, 1e-18),
            np.sqrt(bands / np.maximum(total[:, None], 1e-18)),
            *octaves,
            *alternates,
        )
    )


def template(pcm, knock=False):
    f = features(np.pad(pcm, (0, max(0, FFT + STEP * (SPAN - 1) - len(pcm)))))
    energy = np.convolve(f[:, 0] ** 2, np.ones(SPAN), "valid")
    best = int(np.argmax(energy))
    if not knock and len(energy) > 32:
        paired = np.minimum(energy[:-32], energy[32:])
        st = int(np.argmax(paired))
        if paired[st] >= 0.14 * energy[best]:
            a = anchors(f[st : st + SPAN], False)
            b = anchors(f[st + 32 : st + 32 + SPAN], False)
            if len(a) >= 3 and len(b) >= 3:
                return [a, b]
    return [anchors(f[best : best + SPAN], knock)]


def anchors(f, knock):
    if f[:, 0].max() < 0.00018:
        return np.empty((0, 23))
    if knock:
        # Local maxima with a 100 ms refractory period; retain strongest in a cluster.
        anchors = []
        for i in np.argsort(-f[:, 0], kind="stable"):
            if f[i, 0] < 0.14 * f[:, 0].max() or len(anchors) == 4:
                break
            if (
                all(abs(i - j) >= 5 for j in anchors)
                and f[i, 0] >= 1.4 * f[max(0, i - 3) : i + 1, 0].min()
            ):
                anchors.append(i)
        anchors.sort()
    else:
        anchors = [i + int(np.argmax(f[i : i + 6, 0] * f[i : i + 6, 3])) for i in range(0, SPAN, 6)]
        anchors = [i for i in anchors if f[i, 0] >= 0.07 * f[:, 0].max() and f[i, 3] >= 0.055]
    return np.column_stack((anchors, f[np.array(anchors, dtype=int)]))


@njit
def aligned(t, f, start, knock, generic, window_start):
    if len(t) < (2 if knock else 3) or (knock and generic < 0.30):
        return 0.0
    votes = 0.0
    links = 0.0
    previous = 0.0
    for j in range(len(t)):
        a = t[j]
        i = start + int(a[0])
        best = 0.0
        link = 0.0
        for k in range(
            max(start, i - (2 if knock else 1)), min(window_start + 48, i + (3 if knock else 2))
        ):
            b = f[k]
            if b[0] < 0.00018:
                continue
            if knock:
                if k < window_start + 2 or b[0] < 1.5 * min(f[k - 1, 0], f[k - 2, 0]):
                    continue
                sim = np.dot(a[5:13], b[4:12])
                best = max(best, max(0.0, (sim - 0.72) / 0.28))
            elif b[3] >= 0.035:
                primary = abs(a[2] - b[1]) <= 1
                exact = 0
                eligible = 0
                for band in range(5):
                    ref = a[13 + band]
                    if ref > 0:
                        eligible += 1
                        tol = max(2.0 if primary else 4.0, min(12.0, 0.007 * ref))
                        if min(abs(ref - b[12 + band]), abs(ref - b[17 + band])) <= tol:
                            exact += 1
                if exact:
                    # Each consecutive pair at a consistent alignment votes for
                    # a (previous octave peak, current octave peak, delta-time) hash.
                    link = 1.0
                    coverage = exact / max(1, min(eligible, 3))
                    shape = np.dot(a[5:13], b[4:12])
                    pure = eligible == 1 and primary and b[3] >= max(0.12, 0.4 * a[4])
                    foreground = False
                    for band in range(5):
                        ref = a[13 + band]
                        if ref > 0 and abs(b[1] - ref / 8) <= 0.85:
                            foreground = True
                    spectral = (
                        0.56 * min(1.0, coverage) + 0.19 * (exact >= 2 or pure) + 0.25 * foreground
                    )
                    if a[3]:
                        # Harmonic combs can occur in voiced speech and music.
                        # Verify the dominant note, relative band energies and partials.
                        spectral *= min(1.0, max(0.0, (shape - 0.55) / 0.38)) * (
                            1.0 if primary else 0.82
                        )
                    best = max(best, spectral)
        votes += min(1.0, best)
        if j:
            links += previous * link
        previous = link
    if knock:
        return 0.8 * votes / len(t) + 0.2 * min(1.0, generic / 0.65)
    return 0.35 * links / (len(t) - 1) + 0.65 * votes / len(t)


@njit
def section_scores(t, frames, generic, knock=False):
    # V2 first window spans 48 complete FFT frames; hop = 8 frames.
    result = np.zeros(len(generic))
    for h in range(len(result)):
        for s in range(h * 8, h * 8 + 48 - SPAN + 1):
            result[h] = max(result[h], aligned(t, frames, s, knock, generic[h], h * 8))
    return result


def profile_score(positive, negative):
    return np.maximum(0.0, positive - np.maximum(0.0, negative - 0.60))


def stream_scores(pair, frames, generic, knock=False):
    v = section_scores(pair[0], frames, generic, knock)
    if len(pair) == 1 or len(v) < 5:
        return v if len(pair) == 1 else np.zeros_like(v)
    w = section_scores(pair[1], frames, generic, False)
    prev = np.r_[np.zeros(4), v[:-4]]
    return np.sqrt(prev * w)
