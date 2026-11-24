"""Bind an enrollment-specific global cut to the exact trained profile using development audio."""

import copy
from collections import defaultdict
import numpy as np
from .detector import Detector


def development_profiles(profiles, negative_streams, positive_streams=()):
    """Negative streams yield iterables of mono PCM blocks, one fresh capture per stream.
    Optional independent positive captures yield (key, blocks, start, end), inclusive samples.
    At 3 to <5 h the 0.2/h budget permits no alerts. Resolve recall ties toward the lower cut.
    """
    maxima = dict.fromkeys(profiles, 0.0)
    samples = 0
    for blocks in negative_streams:
        detector = Detector(profiles)
        for x in blocks:
            output = detector.push(x)
            samples += len(x)
            for key, (s, _) in output.items():
                maxima[key] = max(maxima[key], float(s.max(initial=0)))
    if not 3 * 57600000 <= samples < 5 * 57600000:
        raise ValueError(
            "The zero-alert operating point requires 3 to <5 hours of development exposure"
        )
    lower = {k: float(np.nextafter(np.float32(v), np.float32(np.inf))) for k, v in maxima.items()}
    changes = defaultdict(lambda: defaultdict(int))
    for key, blocks, start, end in positive_streams:
        det = Detector({key: profiles[key]})
        parts = []
        for x in blocks:
            parts.append(det.push(x)[key][0])
        s = np.concatenate(parts)
        clock = 512 + 160 * np.arange(len(s))
        keep = (s >= lower[key]) & (clock <= end)
        s = s[keep]
        t = clock[keep]

        def heard(cut):
            last = -32000
            for e in t[s >= cut]:
                if e - last >= 32000:
                    if e >= start:
                        return 1
                    last = e
            return 0

        prev = heard(lower[key])
        for c in np.nextafter(np.unique(s.astype(np.float32)), np.float32(np.inf)):
            hit = heard(float(c))
            changes[key][float(c)] += hit - prev
            prev = hit
    result = copy.deepcopy(profiles)
    for key, p in result.items():
        if p is None:
            continue
        cut = lower[key]
        best = 0
        delta = 0
        for c, diff in sorted(changes[key].items()):
            delta += diff
            if delta > best:
                cut, best = c, delta
        p["threshold"] = cut
        p["development_hours"] = samples / 57600000
    return result
