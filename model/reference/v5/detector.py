"""Score sparse candidates once per profile. A fresh Detector starts a new capture."""

import numpy as np
from numba import njit

from .frontend import Frontend, HOP, FFT
from .trainer import assets, cuts


@njit
def score_events(
    hops,
    impact,
    vectors,
    peaks,
    veto,
    kind,
    weights,
    probability,
    proto,
    refs,
    single,
    memory,
    history,
):
    result = np.zeros(len(hops))
    for i, h in enumerate(hops):
        v = vectors[i]
        if impact[i] != (kind != 2):
            continue
        if veto[i] and impact[i]:
            history[:, 0] = -1000
            continue
        g = probability[i]
        event = g
        if kind:
            personal = 1 / (1 + np.exp(-min(30.0, max(-30.0, v @ weights[:-1] + weights[-1]))))
            best = 0.0
            for j in range(len(proto)):
                shape = min(1.0, np.dot(v[:16], proto[j, :16]))
                if kind == 2:
                    f = refs[j, 0]
                    if f <= 0 or peaks[i, 0] <= 0:
                        continue
                    pitch = max(0.0, 1.0 - abs(f - peaks[i, 0]) / max(0.85, 0.013 * f))
                    second = refs[j, 1]
                    partial = 0.0
                    if second > 0 and peaks[i, 1] > 0:
                        partial = max(
                            0.0, 1.0 - abs(second - peaks[i, 1]) / max(1.0, 0.015 * second)
                        )
                    pure = second == 0 and peaks[i, 1] == 0
                    best = max(
                        best,
                        0.64 * pitch + 0.24 * shape + 0.12 * max(partial, 1.0 if pure else 0.0),
                    )
                else:
                    best = max(best, shape)
            if kind == 2:
                event = 0.94 * best + 0.06 * personal
                if h - memory[0] <= 8:
                    result[i] = min(event, memory[1])
                memory[0], memory[1] = h, event
                continue
            event = 0.68 * best + 0.23 * personal + 0.09 * g
        if single and kind == 1 and event >= 0.94:
            result[i] = event
        for row in history:
            if 8 <= h - row[0] <= 150:
                sim = min(1.0, np.dot(v[:16], row[2:]))
                result[i] = max(result[i], 0.77 * min(event, row[1]) + 0.23 * sim)
        slot = int(memory[2]) % 20
        history[slot, 0] = h
        history[slot, 1] = event
        history[slot, 2:] = v[:16]
        memory[2] = (slot + 1) % 20
    return result


class Scorer:
    def __init__(self, profile=None, single=False, threshold=None):
        p = profile or {}
        self.kind = {"generic": 0, "knock": 1, "tonal": 2}[p.get("kind", "generic")]
        self.weights = np.array(p.get("weights", np.zeros(21)))
        self.proto = np.array(p.get("prototypes", [])).reshape(-1, 20)
        self.refs = np.array(p.get("landmarks", [])).reshape(-1, 2)
        self.threshold = (
            threshold
            if threshold is not None
            else (p["threshold"] if profile else cuts()["generic"])
        )
        self.single = single
        self.memory = np.array([-1000.0, 0.0, 0.0])
        self.history = np.zeros((20, 18))
        self.history[:, 0] = -1000
        self.last_alert = -1000

    def score(self, events, veto=None, probability=None):
        if veto is None:
            veto = np.zeros(len(events.hop), bool)
        if probability is None:
            probability = generic_scores(events)
        s = score_events(
            events.hop,
            events.impact,
            events.vector,
            events.peaks,
            veto,
            self.kind,
            self.weights,
            probability,
            self.proto,
            self.refs,
            self.single,
            self.memory,
            self.history,
        )
        alerts = []
        for h in events.hop[s >= self.threshold]:
            if h - self.last_alert >= 200:
                alerts.append(int(FFT + h * HOP))
                self.last_alert = h
        return s, alerts


def generic_scores(events):
    p = assets()
    w = np.array(p["generic_weights"])
    probability = np.zeros(len(events.hop))
    embedding = np.maximum(0.0, events.vector[events.impact] @ p["kernel"] + p["bias"])
    probability[events.impact] = 1 / (1 + np.exp(-np.clip(embedding @ w[:-1] + w[-1], -30, 30)))
    return probability


class Detector:
    def __init__(self, profiles, single=False):
        self.front = Frontend()
        self.scorers = {k: Scorer(v, single) for k, v in profiles.items()}
        self.sensor_tail = np.empty(0, bool)
        self.samples = 0

    def push(self, pcm, accel=None, touched=None):
        """Append aligned 10-ms PCM/sensor cells. A final partial cell is allowed."""
        if self.samples % HOP:
            raise ValueError("A partial sensor cell must end the capture")
        n = (len(pcm) + HOP - 1) // HOP
        moving = np.zeros(n, bool)
        for a, cut in ((accel, 1.5), (touched, 1)):
            if a is not None:
                if np.shape(a) != (n,):
                    raise ValueError("Expected one sensor value per 10 ms cell")
                moving |= np.asarray(a) >= cut
        history = np.r_[self.sensor_tail, moving]
        origin = self.samples // HOP - len(self.sensor_tail)
        first = self.front.frames
        ev = self.front.push(pcm)
        endcell = (ev.hop * HOP + FFT - 1) // HOP - origin
        # The decision is available ~90 ms after the flux crest. Only completed
        # sensor cells are available at that instant.
        until = endcell
        sums = np.r_[0, np.cumsum(history)]
        veto = sums[until] > sums[np.maximum(0, until - 18)]
        self.sensor_tail = history[-24:].copy()
        self.samples += len(pcm)
        output = {}
        probability = generic_scores(ev)
        for key, scorer in self.scorers.items():
            s, alerts = scorer.score(ev, veto, probability)
            dense = np.zeros(self.front.frames - first)
            np.maximum.at(dense, ev.hop - first, s)
            output[key] = dense, alerts
        return output
