#!/usr/bin/env python3
"""Who dealt with the audio faults of a soak, and the results the test script had no hand in.

  split.py <run_dir>
"""

import csv
import json
import re
import sys

run = sys.argv[1]
trials = list(csv.DictReader(open(f"{run}/trials.csv")))
samples = list(csv.DictReader(open(f"{run}/samples.csv")))
summary = json.load(open(f"{run}/summary.json"))
log = open(f"{run}/logcat.txt", errors="replace").read().splitlines()
script = summary["audio_pace"]["listening_restarted_by_this_script"]

# The run's start on the phone's clock, from the first injected sound that was heard.
first = next(t for t in trials if t["log"])
posted = next(line for line in log if "ListenForAlert" in line and first["log"] in line)
start = float(posted.split()[0]) - float(first["minute"]) * 60 + 6

mic = [(float(m.group(1)), m.group(2)) for m in (re.match(r"\s*([\d.]+).*ListenForMic: (.*)", line) for line in log) if m]
own = []
for i, (at, text) in enumerate(mic):
    found = re.match(r"audio at ([\d.]+)x", text)
    if found:
        again = next((t for t, line in mic[i:] if line.startswith("start route")), None)
        own.append({"minute": round((at - start) / 60, 1), "audio_x": float(found.group(1)),
                    "deaf_s": round(again - at, 2) if again else None})
reopened = sum(text.startswith("start route") for _, text in mic)

wanted = [t for t in trials if not t["sound"].startswith("confuser_")]
void = {float(v[0]) for v in summary.get("void_trials", [])}
untouched, previous = [], 0.0
for t in wanted:
    now = float(t["minute"])
    if not any(previous < r["minute"] <= now for r in script) and now not in void:
        untouched.append(t)
    previous = now

print("(a) fast audio the app recovered from by itself:", len(own))
for event in own:
    print("     ", event)
print("(b) times the test script restarted listening:", len(script))
for event in script:
    print("     ", event)
print("    microphone reopenings in the app's log, by anyone:", reopened)
count = {tier: sum(t["tier"] == tier for t in untouched) for tier in ("alert", "heads-up", "none", "not-injected")}
print(f"(c) knocks and bells with no script restart since the one before, at real-time audio: "
      f"{len(untouched)} of {len(wanted)}:", count)
fast = [s for s in samples if s["audio_x"] and not .8 <= float(s["audio_x"]) <= 1.2]
print("    minutes sampled off real time:", len(fast), [f'{s["minute"]}:{s["audio_x"]}' for s in fast])
