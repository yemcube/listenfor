"""Listen For v5.1 streaming reference. All state belongs to one continuous audio route."""

from collections import deque
from functools import lru_cache
import json
from pathlib import Path

import numpy as np

from reference import listener_v4 as v4
from reference.listener_v2 import WINDOW, HOP as LEGACY_HOP
from reference.v5_1.signature import Front
from reference.v5_1.matcher import atoms, baseband, semantic, teach_wave, wave_score
from reference.v5_1.signature import similarity
from reference.v5_1.cfar import BLOCK
from reference.v5_2.tiers import LONE, PAIR_HOPS

ROOT = Path(__file__).resolve().parents[2]


@lru_cache(None)
def policy():
    return json.loads((ROOT / "artifacts/v5_1-policy.json").read_text())


def train(takes, kind, single=False):
    if kind not in ("knock", "tonal") or len(takes) < 3:
        raise ValueError("Three or more enrollment recordings of one kind required")
    if single and kind != "knock":
        raise ValueError("Single mode applies to knocks")
    wave, shape = teach_wave(takes, kind)
    mode = "single" if single else kind
    return dict(
        version="5.1",
        kind=kind,
        single=single,
        model=policy()[mode]["model"],
        threshold=policy()[mode]["cut"],
        wave=wave.tolist(),
        shape=shape.tolist(),
        sections=(
            [[a.tolist() for a in v4.template(x, False)] for x in takes[:12]]
            if kind == "tonal"
            else []
        ),
    )


def _f32(x):
    return np.asarray(x, dtype=np.float32).astype(float)


class Detector:
    def __init__(self, profiles, rooms=None):
        self.profiles = profiles
        self.rooms = rooms or {}
        self.front = Front()
        self.samples = 0
        self.origin = 0
        self.raw = np.empty(0)
        self.motion = np.empty(0, bool)
        self.history = {k: deque() for k in profiles}
        self.support = {k: (deque(), deque()) for k in profiles}
        self.last = {k: -32000 for k in profiles}
        # The same routes judging one impact by itself; see reference/v5_2/tiers.py.
        self.singles = {}
        self.lone = {}
        self.last_lone = {k: -32000 for k in profiles}
        self.bank = {}
        for k, p in profiles.items():
            if p:
                if p["version"] != "5.1":
                    raise ValueError("Rebuild this profile from Teach audio")
                self.bank[k] = (
                    np.asarray(p["wave"]),
                    np.asarray(p["shape"]),
                    [[np.asarray(a) for a in pair] for pair in p["sections"]],
                )

    def _landmarks(self, prints, x, offset, after):
        # Only four preceding 160 ms decisions influence the second section.
        start = max(0, ((after - offset - WINDOW) // LEGACY_HOP - 4) * LEGACY_HOP)
        segment = x[start:]
        n = max(0, 1 + (len(segment) - WINDOW) // LEGACY_HOP)
        if not n:
            return np.empty(0, int), np.empty(0)
        g = np.zeros(n)
        f = v4.features(segment)
        values = np.maximum.reduce([v4.stream_scores(p, f, g, False) for p in prints])
        ends = offset + start + WINDOW + np.arange(n) * LEGACY_HOP
        keep = ends > after
        return ends[keep], _f32(values[keep])

    def _fuse(self, key, t, a, u, b):
        # Benchmark traces retain strictly positive inputs and round each detector output once.
        left = {int(k): v for k, v in zip(t, a) if v > 0}
        right = {int(k): v for k, v in zip(u, b) if v > 0}
        lt, rt = self.support[key]
        out = []
        ends = sorted(left.keys() | right.keys())
        for end in ends:
            for queue, source in ((lt, left), (rt, right)):
                while queue and queue[0][0] < end - 3840:
                    queue.popleft()
                if end in source:
                    queue.append((end, source[end]))
            out.append(
                np.sqrt(max((v for _, v in lt), default=0) * max((v for _, v in rt), default=0))
            )
        return np.asarray(ends, int), _f32(out)

    def push(self, pcm, accel=None, touched=None, background=True):
        x = np.asarray(pcm, dtype=float)
        if x.ndim != 1 or self.samples % 160:
            raise ValueError("Pass aligned mono PCM cells and one optional final partial cell")
        cells = (len(x) + 159) // 160
        moving = np.zeros(cells, bool)
        for sensor, cut in ((accel, 1.5), (touched, 1)):
            if sensor is not None:
                a = np.asarray(sensor)
                if a.shape != (cells,):
                    raise ValueError("Expected one motion value per 10 ms")
                moving |= a >= cut
        old = self.samples
        origin = self.origin
        raw = np.r_[self.raw, x]
        motion = np.r_[self.motion, moving]
        self.samples += len(x)
        first = self.front.frames
        ev = self.front.push(x)
        a = baseband(raw)
        output = {}
        for key, p in self.profiles.items():
            kind = p["kind"] if p else "generic"
            model = p["model"] if p else policy()["generic"]["model"]
            hit = kind != "tonal"
            mask = ev.impact == hit
            h = ev.hop[mask]
            v = ev.vector[mask]
            ends = 512 + h * 160
            g = semantic(v) if hit else np.ones(len(h))
            if p:
                wave, shape, prints = self.bank[key]
                rows = atoms(a, h - origin // 160, hit)
                match = wave_score(rows, wave)
                personal = match**0.60 * similarity(v, shape) ** 0.40
            if kind == "tonal":
                if model != "landmark-wave":
                    raise ValueError("Unknown tonal route")
                u, b = self._landmarks(prints, raw, origin, old)
                ends, s = self._fuse(key, ends, _f32(personal), u, b)
            else:
                s = np.zeros(len(h))
                own = np.zeros(len(h))
                queue = self.history[key]
                for i, j in enumerate(h):
                    cell = (ends[i] - 1) // 160 - origin // 160
                    if motion[max(0, cell - 18) : cell].any():
                        queue.clear()
                        continue
                    if model == "patch-head":
                        s[i] = g[i]
                    elif model == "wave-shape":
                        s[i] = personal[i]
                    elif model == "wave-head":
                        event = personal[i] * (0.50 + 0.50 * g[i])
                        while queue and j - queue[0][0] > PAIR_HOPS:
                            queue.popleft()
                        for prev, score, vector in queue:
                            if j - prev >= 8:
                                sim = v[i, 128:256] @ vector
                                s[i] = max(s[i], min(score, event) * (0.78 + 0.22 * sim))
                        queue.append((j, event, v[i, 128:256].copy()))
                        own[i] = event
                    else:
                        raise ValueError("Unknown knock route")
                s = _f32(s)
            dense = np.zeros(self.front.frames - first)
            np.maximum.at(dense, (ends - 512) // 160 - first, s)
            alone = np.zeros(len(ends))
            if kind != "tonal":
                alone = _f32(own)
            single = np.zeros(len(dense))
            np.maximum.at(single, (ends - 512) // 160 - first, alone)
            lone = []
            cut = p["threshold"] if p else policy()["generic"]["cut"]
            alerts = []
            room = self.rooms.get(key)
            start = old
            while start < self.samples:
                stop = (
                    min(self.samples, start + BLOCK - room.samples)
                    if room and background
                    else self.samples
                )
                threshold = room.cut if room else cut
                lo, hi = np.searchsorted(ends, [start, stop], side="right")
                for end in ends[lo:hi][s[lo:hi] >= threshold]:
                    if end - self.last[key] >= 32000:
                        self.last[key] = int(end)
                        alerts.append(int(end))
                for end in ends[lo:hi][(alone[lo:hi] > 0) & (alone[lo:hi] >= LONE * threshold)]:
                    if end - self.last_lone[key] >= 32000:
                        self.last_lone[key] = int(end)
                        lone.append(int(end))
                if room and background:
                    room.ingest(start, stop, ends, s)
                start = stop
            output[key] = dense, alerts
            self.singles[key] = single
            self.lone[key] = lone
        # Preserve a whole number of legacy hops. The motion veto and all waveform windows fit.
        self.origin = max(0, (self.samples // LEGACY_HOP - 16) * LEGACY_HOP)
        self.raw = raw[self.origin - origin :].copy()
        self.motion = motion[(self.origin - origin) // 160 :].copy()
        return output
