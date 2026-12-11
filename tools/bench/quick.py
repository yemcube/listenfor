#!/usr/bin/env python3
"""The quick check: seat level (+12 dB) only, seven patterns, 21 visits each, plus 3 h of household audio.

  quick.py make <dir> --seed-file <file>      build the set (held-out source recordings)
  quick.py score <dir> <events.jsonl>...      one column pair per events file, in the order given
"""

import json
import statistics
import sys

import make
from score import score

PATTERNS = ["single", "double", "three", "five", "slow3", "repeat20", "bell1"]
usual_burst = make.burst


def burst(kind, rng):
    if kind == "five":
        gap = rng.uniform(0.18, 0.25)
        return [i * gap for i in range(5)], list(rng.uniform(-2, 2, 5))
    if kind == "slow3":
        a, b = rng.uniform(2.0, 2.5, 2)
        return [0.0, a, a + b], list(rng.uniform(-2, 2, 3))
    return usual_burst(kind, rng)


def build(out, rest):
    make.PATTERNS, make.VISIT_LEVELS, make.VISITS_PER_CELL = PATTERNS, ["seat12"], 7
    make.CONFUSERS_ALONE = []
    make.burst = burst
    sys.argv = ["make.py", "test", out, *rest]
    make.main()


def figures(split, events):
    visits, _, hours, false, _ = score(split, events)
    rows = {}
    for p in PATTERNS:
        v = [x for x in visits if x["pattern"] == p]
        times = [x["t_alert"] for x in v if x["t_alert"] is not None]
        rows[p] = (
            len(v),
            round(100 * sum(x["heard"] for x in v) / len(v)),
            round(100 * sum(x["alert"] for x in v) / len(v)),
            round(statistics.median(times), 1) if times else "-",
        )
    per_hour = {t: round(sum(e["tier"] == t for e in false) / hours, 1) for t in ("alert", "heads_up")}
    return rows, per_hour, hours


def main():
    command, split, *rest = sys.argv[1:]
    if command == "make":
        return build(split, rest)
    runs = [figures(split, path) for path in rest]
    names = [path.rsplit("/", 1)[-1].removesuffix(".jsonl") for path in rest]
    print("| pattern (n) | " + " | ".join(f"{n}: heard % / full % / s to full" for n in names) + " |")
    print("|" + " --- |" * (len(names) + 1))
    for p in PATTERNS:
        cells = [f"{r[p][1]} / {r[p][2]} / {r[p][3]}" for r, _, _ in runs]
        print(f"| {p} ({runs[0][0][p][0]}) | " + " | ".join(cells) + " |")
    print(f"\nFalse per hour on {runs[0][2]:.1f} h of household audio (full alerts, heads-ups only):")
    for n, (_, f, _) in zip(names, runs):
        print(f"- {n}: {f['alert']} full, {f['heads_up']} heads-up")


if __name__ == "__main__":
    main()
