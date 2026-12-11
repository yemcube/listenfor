"""Encode v5.1 PCM gold and v5.2 sample-clock decisions for both Android test runners."""

import csv
import gzip
import json
from pathlib import Path
from reference.v5_1.conformance import GOLD, binary
from reference.v5_2.tiers import DoorEvents, cuts


def build(tmp):
    gold = json.loads(gzip.decompress(GOLD.read_bytes()))
    dest = GOLD.parent.parent / "v5_2"
    dest.mkdir(exist_ok=True)
    binary(tmp, gold)
    (dest / "pcm-fixture.dat").write_bytes(gzip.compress(tmp.read_bytes(), mtime=0))
    # Stream a known synthetic enrollment with bound lines. This exercises a lone
    # first impact, the pair that escalates it and a later pair, directly from PCM.
    from reference.v5_1.conformance import inputs
    from reference.v5_2.detector import Detector

    _, pcm, acceleration, touch = inputs()
    profile = dict(gold["profiles"]["front"], version="5.2", soft=0.6, threshold=0.65)
    rows = Detector({"front": profile}).push(pcm, acceleration, touch)[1]
    assert [tier for _, _, tier in rows] == ["heads-up", "alert", "alert"]
    (dest / "pcm-tiers.csv").write_text(
        "end,tier\n" + "".join(f"{end},{tier}\n" for end, _, tier in rows)
    )
    # Include ties, a crossing within an episode, the inclusive boundary and an expired visit.
    rows = [
        (512, "front", 0.6),
        (512, "bell", 0.52),
        (12000, "front", 0.81),
        (12700, "bell", 0.94),
        (130000, "bell", 0.64),
        (450000, "front", 0.65),
        (510000, "front", 0.60),
        (1470000, "bell", 0.65),
        (1550000, "bell", 0.65),
        (2510001, "front", 0.65),
    ]
    state = DoorEvents(cuts()["window_seconds"])
    with (dest / "tier-clock.csv").open("w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["end", "route", "score", "soft", "hard", "decision"])
        for end, k, s in rows:
            w.writerow(
                [
                    end,
                    k,
                    s,
                    0.6,
                    0.8,
                    (state.cross(end, s >= 0.8) if s >= 0.6 else None) or "-",
                ]
            )


if __name__ == "__main__":
    import sys

    build(Path(sys.argv[1]))
