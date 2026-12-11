#!/usr/bin/env python3
"""Score a runner's events against a bench split, per visit.

  score.py <split_dir> <events.jsonl> [--md report.md] [--json totals.json] [--cells cells.csv]
           [--title "..."]

A "visit" is one clip holding one visitor. It counts as heard when any event (heads-up or alert,
knock or doorbell) lands between the first impact and 5 s after the last one.
"""

import argparse
import csv
import json
import statistics
from collections import defaultdict
from pathlib import Path

from make import CONFUSERS, DOORS, LEVELS, PATTERNS

BELL_ONLY = ("bell1", "bell2")
KNOCK = [p for p in PATTERNS if p not in BELL_ONLY]


def visit(truth, events):
    knocks, bells = truth.get("onsets", []), truth.get("bell_onsets", [])
    onsets = sorted(knocks + bells)
    first, last = onsets[0], onsets[-1]
    inside = [e for e in events if first - 0.3 <= e["t"] <= last + 5]
    alerts = [e for e in inside if e["tier"] == "alert"]
    pattern = truth.get("pattern", "")
    burst_end = knocks[2] if pattern.startswith("repeat") else (knocks[-1] if knocks else last)
    counted = [e["impacts"] for e in inside if e.get("impacts") is not None]
    return {
        "heard": bool(inside),
        "alert": bool(alerts),
        "first_burst_alert": any(e["t"] <= burst_end + 2.0 for e in alerts),
        "t_heard": round(inside[0]["t"] - first, 2) if inside else None,
        "t_alert": round(alerts[0]["t"] - first, 2) if alerts else None,
        "called_bell": bool(inside) and bool(knocks) and all(e["kind"] == "doorbell" for e in inside),
        "bell_after": any(e["kind"] == "doorbell" and e["t"] >= bells[0] - 0.3 for e in inside) if bells else None,
        "counted": max(counted) if counted else None,
        "true_count": len(knocks),
        "early": sum(e["t"] < first - 0.3 for e in events),
    }


def rate(rows, key):
    return sum(bool(r[key]) for r in rows) / len(rows) if rows else 0.0


def median(rows, key):
    values = [r[key] for r in rows if r[key] is not None]
    return round(statistics.median(values), 2) if values else None


def summary(rows):
    out = {
        "visits": len(rows),
        "heard": round(rate(rows, "heard"), 3),
        "alert": round(rate(rows, "alert"), 3),
        "first_burst_alert": round(rate(rows, "first_burst_alert"), 3),
        "median_s_to_heard": median(rows, "t_heard"),
        "median_s_to_alert": median(rows, "t_alert"),
        "knock_called_doorbell": round(rate(rows, "called_bell"), 3),
    }
    counted = [r for r in rows if r["counted"] is not None]
    out["count_exact"] = round(sum(r["counted"] == r["true_count"] for r in counted) / len(counted), 3) if counted else None
    out["count_mean_error"] = (
        round(statistics.mean(abs(r["counted"] - r["true_count"]) for r in counted), 2) if counted else None
    )
    return out


def pct(v):
    return f"{100 * v:.0f}"


def table(head, rows):
    out = ["| " + " | ".join(head) + " |", "|" + " --- |" * len(head)]
    out += ["| " + " | ".join("-" if c is None else str(c) for c in r) + " |" for r in rows]
    return "\n".join(out)


def score(split, events_path):
    split = Path(split)
    truth = {r["id"]: r for r in map(json.loads, open(split / "truth.jsonl"))}
    events = {r["id"]: r["events"] for r in map(json.loads, open(events_path))}
    missing = set(truth) - set(events)
    if missing:
        raise SystemExit(f"{len(missing)} clips have no line in {events_path}")
    visits, confusers, hours, false, real = [], defaultdict(list), 0.0, [], []
    for key, t in truth.items():
        found = sorted(events[key], key=lambda e: e["t"])
        if t["set"] == "visit":
            visits.append({**t, **visit(t, found)})
        elif t["set"] == "confuser":
            confusers[t["category"]].append(found)
        elif t["set"] == "household":
            hours += t["duration"] / 3600
            for e in found:
                at = [x["kind"] for x in t["events"] if x["t"] <= e["t"] <= x["end"] + 3]
                false.append({**e, "during": at[-1] if at else "quiet"})
        else:
            real.append({"source": t["source"], **visit(t, found)})
    return visits, confusers, hours, false, real


def report(visits, confusers, hours, false, real, title):
    knock = [v for v in visits if v["pattern"] in KNOCK]
    bell = [v for v in visits if v["pattern"] in BELL_ONLY]
    per_hour = lambda tier: round(sum(e["tier"] == tier for e in false) / hours, 2)
    flat = [e for found in confusers.values() for e in found]
    totals = {
        "knock": summary(knock),
        "doorbell": summary(bell),
        "by_pattern": {p: summary([v for v in visits if v["pattern"] == p]) for p in PATTERNS},
        "by_level": {l: summary([v for v in knock if v["level"] == l]) for l in LEVELS},
        "by_door": {d: summary([v for v in knock if v["door_type"] == d]) for d in DOORS},
        "household_hours": round(hours, 2),
        "false_heads_up_per_hour": per_hour("heads_up"),
        "false_alert_per_hour": per_hour("alert"),
        "false_by_kind": {k: sum(e["kind"] == k for e in false) for k in ("knock", "doorbell")},
        "confuser_clips": len(flat),
        "confuser_clips_with_any_event": sum(bool(f) for f in flat),
        "confuser_clips_with_alert": sum(any(e["tier"] == "alert" for e in f) for f in flat),
        "events_before_first_impact": sum(v["early"] for v in visits),
    }
    md = [f"# {title}", ""]
    k, b = totals["knock"], totals["doorbell"]
    md += [
        f"- Knock visits ({k['visits']}): heard {pct(k['heard'])}%, full alert {pct(k['alert'])}%, "
        f"full alert in the first burst {pct(k['first_burst_alert'])}%.",
        f"- Doorbell visits ({b['visits']}): heard {pct(b['heard'])}%, full alert {pct(b['alert'])}%.",
        f"- False on {totals['household_hours']} h of household audio: {totals['false_heads_up_per_hour']} heads-ups/h, "
        f"{totals['false_alert_per_hour']} full alerts/h (called knock {totals['false_by_kind']['knock']}, "
        f"doorbell {totals['false_by_kind']['doorbell']}).",
        f"- Confuser clips: {totals['confuser_clips_with_any_event']} of {totals['confuser_clips']} raised something, "
        f"{totals['confuser_clips_with_alert']} a full alert.",
        "",
        "## By pattern (all levels and doors, %)",
        "",
    ]
    counts = any(totals["by_pattern"][p]["count_exact"] is not None for p in PATTERNS)
    head = ["pattern", "visits", "heard", "full alert", "alert in first burst", "s to heard", "s to alert", "called doorbell"]
    rows = []
    for p in PATTERNS:
        s = totals["by_pattern"][p]
        row = [p, s["visits"], pct(s["heard"]), pct(s["alert"]), pct(s["first_burst_alert"]),
               s["median_s_to_heard"], s["median_s_to_alert"], pct(s["knock_called_doorbell"])]
        if counts:
            row += [None if s["count_exact"] is None else pct(s["count_exact"]), s["count_mean_error"]]
        rows.append(row)
    if counts:
        head += ["count exact", "count mean error"]
    md += [table(head, rows), ""]
    for label, key, names in (("level", "level", LEVELS), ("door", "door_type", DOORS)):
        md += [f"## Pattern x {label}: heard / full alert (%)", ""]
        body = []
        for p in PATTERNS:
            row = [p]
            for name in names:
                s = summary([v for v in visits if v["pattern"] == p and v[key] == name])
                row.append(f"{pct(s['heard'])} / {pct(s['alert'])}")
            body.append(row)
        body.append(
            ["all knock patterns"]
            + [f"{pct(totals['by_' + label][n]['heard'])} / {pct(totals['by_' + label][n]['alert'])}" for n in names]
        )
        md += [table(["pattern", *names], body), ""]
    md += ["## Confusers: clips that raised anything / a full alert", ""]
    md += [
        table(
            ["category", "clips", "anything", "full alert"],
            [
                [c, len(confusers[c]), sum(bool(f) for f in confusers[c]),
                 sum(any(e["tier"] == "alert" for e in f) for f in confusers[c])]
                for c in CONFUSERS
            ],
        ),
        "",
    ]
    if false:
        during = defaultdict(int)
        for e in false:
            during[e["during"]] += 1
        md += ["Household false events by what was playing: "
               + ", ".join(f"{k} {n}" for k, n in sorted(during.items(), key=lambda x: -x[1])) + ".", ""]
    md += ["## Real distant recordings (not held out from earlier work)", ""]
    md += [
        table(
            ["recording", "strikes", "heard", "full alert", "s to heard"],
            [[r["source"], r["true_count"], "yes" if r["heard"] else "no", "yes" if r["alert"] else "no", r["t_heard"]] for r in real],
        ),
        "",
    ]
    totals["real"] = real
    return "\n".join(md), totals


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("split")
    parser.add_argument("events")
    parser.add_argument("--md")
    parser.add_argument("--json")
    parser.add_argument("--cells")
    parser.add_argument("--title", default="Bench score")
    args = parser.parse_args()
    visits, confusers, hours, false, real = score(args.split, args.events)
    text, totals = report(visits, confusers, hours, false, real, args.title)
    print(text if not args.md else text.split("## Pattern x")[0])
    if args.md:
        Path(args.md).write_text(text + "\n")
    if args.json:
        Path(args.json).write_text(json.dumps(totals, indent=2) + "\n")
    if args.cells:
        with open(args.cells, "w", newline="") as f:
            w = csv.writer(f)
            fields = ["visits", "heard", "alert", "first_burst_alert", "median_s_to_heard", "median_s_to_alert"]
            w.writerow(["pattern", "level", "door_type", *fields])
            for p in PATTERNS:
                for l in LEVELS:
                    for d in DOORS:
                        s = summary([v for v in visits if (v["pattern"], v["level"], v["door_type"]) == (p, l, d)])
                        w.writerow([p, l, d, *[s[x] for x in fields]])


if __name__ == "__main__":
    main()
