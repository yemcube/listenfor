"""Two-tier decisions across the armed v5.x routes on one capture clock."""

from reference.v5_1.detector import (
    Detector as AcousticDetector,
    policy,
    train as acoustic_train,
)
from .tiers import DoorEvents, cuts, severity


def train(takes, kind, single=False):
    profile = acoustic_train(takes, kind, single)
    profile["version"] = "5.2"
    profile["seed"] = 0
    profile["soft"] = profile["threshold"] if single else cuts()["routes"][kind]["soft"]
    return profile


class Detector:
    def __init__(self, profiles, heads_up=True):
        self.profiles = profiles
        self.acoustic = AcousticDetector(
            {k: dict(p, version="5.1") if p else None for k, p in profiles.items()}
        )
        self.visit = DoorEvents(cuts()["window_seconds"])
        self.heads_up = heads_up

    def push(self, pcm, accel=None, touched=None):
        first = self.acoustic.front.frames
        output = self.acoustic.push(pcm, accel, touched)
        crossings = {}
        for key, (scores, _) in output.items():
            p = self.profiles[key]
            kind = p["kind"] if p else "generic"
            hard = p["threshold"] if p else policy()[kind]["cut"]
            soft = p.get("soft", hard) if p else cuts()["routes"][kind]["soft"]
            pairs = bool(p) and p["model"] == "wave-head"
            single = self.acoustic.singles[key]
            for i in ((scores > 0) | (single > 0)).nonzero()[0]:
                level = severity(scores[i], single[i], soft, hard, pairs, self.heads_up)
                if not level:
                    continue
                end = int(512 + (first + i) * 160)
                # At equal strength a bell goes first, so that a knock visit cannot hide it.
                rank = level, kind == "tonal"
                if (
                    end not in crossings
                    or rank > crossings[end][0]
                    or (rank == crossings[end][0] and p)
                ):
                    crossings[end] = rank, key
        decisions = []
        for end, ((level, bell), key) in sorted(crossings.items()):
            tier = self.visit.cross(end, level == 2, bell)
            if tier:
                decisions.append((end, key, tier))
        return {k: s for k, (s, _) in output.items()}, decisions
