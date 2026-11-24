"""M5.1 balanced generic head and expanded event-score scale."""

import json
from functools import lru_cache
from pathlib import Path

import numpy as np

from reference.v5.detector import Scorer


@lru_cache(None)
def head():
    path = Path(__file__).resolve().parents[2] / "artifacts/v5_1-head.json"
    return {k: np.asarray(v) for k, v in json.loads(path.read_text()).items()}


def probability(ev):
    p = head()
    g = np.zeros(len(ev.hop))
    h = np.maximum(0, ev.vector[ev.impact] @ p["kernel"] + p["bias"])
    g[ev.impact] = 1 / (1 + np.exp(-np.clip(h @ p["out"][:-1] + p["out"][-1], -30, 30)))
    return g


def expanded(scores):
    return np.where(scores > 0, 1 / (1 + np.exp(-32 * (scores - 0.86))), 0)


def fixed(profile, ev, g):
    s, _ = Scorer(profile, threshold=2).score(ev, probability=g)
    return expanded(s)
