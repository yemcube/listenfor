"""Third iteration: background-relative scores, waveform coherence and trained event evidence."""

import sys
from functools import lru_cache

import numpy as np

from m51_grid import enrollment
from m51_traces import run, profiles_for
from m51_background import events
from reference.v5.frontend import extract as old_events
from reference.v5_1.heads import fixed, probability
from reference.v5_1.signature import extract, paired, similarity
from reference.v5_1.matcher import baseband, atoms, evidence, semantic, teach_wave, normalize


@lru_cache(None)
def ref(name, level, kind):
    return teach_wave(enrollment(name, level)[0], kind)


@lru_cache(None)
def background():
    ev = events()
    return ev, probability(ev)


@lru_cache(None)
def anchor(name, level):
    ev, g = background()
    p = enrollment(name, level)[1]
    vals = fixed(p, ev, g)
    vals = vals[vals > 0]
    # Treat missing or nearly constant background scores as weak evidence.
    return float(np.clip(np.quantile(vals, 0.999) if len(vals) else 0.5, 0.01, 0.99))


def relative(vals, a):
    return np.where(vals > 0, vals * (1 - a) / (vals * (1 - a) + (1 - vals) * a), 0)


def evaluate(m, x):
    ev = extract(x)
    old = old_events(x)
    old_g = probability(old)
    a = baseband(x)
    shared = {}
    for hit in (True, False):
        mask = ev.impact == hit
        h, v = ev.hop[mask], ev.vector[mask]
        shared[hit] = (h, v, atoms(a, h, hit), semantic(v) if hit else np.ones(len(h)))
    profiles = list(profiles_for(m))
    fast = {}
    if m["negative"]:
        try:
            import torch
        except ImportError:
            torch = None
        if torch is not None and torch.cuda.is_available():
            for hit in (True, False):
                subset = [(n, l, k) for n, l, k in profiles if k == ("knock" if hit else "tonal")]
                if not subset:
                    continue
                banks = [ref(*key)[0] for key in subset]
                matrix = torch.from_numpy(np.vstack(banks).T.copy()).cuda()
                bounds = np.cumsum([0] + [len(b) for b in banks])
                rows = shared[hit][2]
                for key in subset:
                    fast[key] = np.zeros(len(rows))
                for a0 in range(0, len(rows), 64):
                    chunk = rows[a0 : a0 + 64]
                    width = matrix.shape[0]
                    q = normalize(np.lib.stride_tricks.sliding_window_view(chunk, width, axis=1))
                    prod = (
                        (torch.from_numpy(q.reshape(-1, width)).cuda() @ matrix)
                        .abs()
                        .reshape(len(q), 25, -1)
                        .amax(1)
                    )
                    pooled = (
                        torch.stack(
                            [prod[:, lo:hi].amax(1) for lo, hi in zip(bounds, bounds[1:])], 1
                        )
                        .cpu()
                        .numpy()
                    )
                    for j, key in enumerate(subset):
                        fast[key][a0 : a0 + len(q)] = pooled[:, j].clip(0, 1)
    for name, level, kind in profiles:
        hit = kind != "tonal"
        h, v, rows, g = shared[hit]
        ends = 512 + h * 160
        if kind == "generic":
            yield name, level, "patch-head", ends, g
            yield name, level, "patch-burst", ends, paired(h, v, g, True)
            continue
        r = ref(name, level, kind)
        if (name, level, kind) in fast:
            match = fast[name, level, kind]
            personal = match**0.60 * similarity(v, r[1]) ** 0.40
            fused = personal * (0.50 + 0.50 * g) if hit else personal
        else:
            match, personal, fused = evidence(v, rows, r, hit, g)
        yield name, level, "wave", ends, match
        yield name, level, "wave-shape", ends, personal
        yield name, level, "wave-burst", ends, paired(h, v, personal, hit)
        if hit:
            yield name, level, "wave-head", ends, paired(h, v, fused, True)
        p = enrollment(name, level)[1]
        vals = fixed(p, old, old_g)
        yield name, level, "relative", 512 + old.hop * 160, relative(vals, anchor(name, level))


if __name__ == "__main__":
    run(sys.argv[1], "matched", evaluate)
