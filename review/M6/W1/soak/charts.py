#!/usr/bin/env python3
"""Draw a soak run as one PNG: charts.py <run_dir> [out.png]

Reads trials.csv, samples.csv, phases.csv and summary.json, writes an HTML page with inline SVG and
photographs it with headless Chromium. The CSV files are the table view of the same numbers.
"""

import csv
import html
import json
import os
import shutil
import subprocess
import sys

INK, MUTED, GRID, SERIES, BAND = "#191919", "#666666", "#e6e6e6", "#257de0", "#f1f1f1"
GOOD, WARNING, CRITICAL, SERIOUS = "#0aac23", "#fbb315", "#dc3c3d", "#f18a59"
W, LEFT, RIGHT = 1200, 70, 24


def rows(path):
    with open(path) as f:
        return list(csv.DictReader(f))


def main():
    run = sys.argv[1]
    out = sys.argv[2] if len(sys.argv) > 2 else os.path.join(run, "soak.png")
    trials, samples, phases = (rows(os.path.join(run, n + ".csv")) for n in ("trials", "samples", "phases"))
    with open(os.path.join(run, "summary.json")) as f:
        summary = json.load(f)
    minutes = summary["minutes"]
    hours = minutes / 60

    def x(minute):
        return LEFT + (W - LEFT - RIGHT) * min(minute, minutes) / minutes

    # A restart by the test script enters the same phase again; draw each phase once.
    changes = [p for i, p in enumerate(phases) if i == 0 or p["event"] != phases[i - 1]["event"]]
    spans = []
    for i, p in enumerate(changes):
        end = float(changes[i + 1]["minute"]) if i + 1 < len(changes) else minutes
        spans.append((float(p["minute"]), end, p["event"]))

    def text(px, py, s, size=13, fill=INK, anchor="start", weight=400):
        return (f'<text x="{px:.1f}" y="{py:.1f}" font-size="{size}" fill="{fill}" '
                f'text-anchor="{anchor}" font-weight="{weight}">{html.escape(str(s))}</text>')

    def panel(title, height, top, marks, labels_for_phases=False):
        """A plot with its own y axis from 0 to `top` and the shared time axis."""
        body = [text(0, 16, title, 15, weight=600)]
        base, head = height - 28, 34

        def y(v):
            return base - (base - head) * min(v, top) / top

        for start, end, name in spans:
            if name == "screen off":
                continue
            body.append(f'<rect x="{x(start):.1f}" y="{head}" width="{max(1, x(end) - x(start)):.1f}" '
                        f'height="{base - head}" fill="{BAND}"/>')
            if labels_for_phases:
                label = "Doze" if name.startswith("doze") else "Chrome video"
                body.append(text((x(start) + x(end)) / 2, head - 4, label, 12, MUTED, "middle"))
        for i in range(5):
            v = top * i / 4
            body.append(f'<line x1="{LEFT}" y1="{y(v):.1f}" x2="{W - RIGHT}" y2="{y(v):.1f}" stroke="{GRID}"/>')
            body.append(text(LEFT - 8, y(v) + 4, f"{v:g}", 12, MUTED, "end"))
        step = 1 if hours > 2 else max(round(minutes / 8), 1) / 60
        t = 0.0
        while t <= hours + 1e-9:
            label = f"{t:g} h" if hours > 2 else f"{t * 60:.0f} min"
            body.append(text(x(t * 60), base + 18, label, 12, MUTED, "middle"))
            t += step
        body.extend(marks(y))
        return f'<svg width="{W}" height="{height}" viewBox="0 0 {W} {height}">{"".join(body)}</svg>'

    def mark(kind, px, py):
        if kind == "void":
            return f'<circle cx="{px:.1f}" cy="{py:.1f}" r="4" fill="none" stroke="{MUTED}" stroke-width="2"/>'
        if kind == "alert":
            return f'<circle cx="{px:.1f}" cy="{py:.1f}" r="5" fill="{GOOD}" stroke="#fff" stroke-width="2"/>'
        if kind == "heads-up":
            return (f'<path d="M{px:.1f} {py - 7:.1f}l7 12h-14z" fill="{WARNING}" stroke="{INK}" stroke-width="1"/>')
        if kind == "confuser":
            return f'<path d="M{px:.1f} {py - 7:.1f}l7 7l-7 7l-7 -7z" fill="{SERIOUS}" stroke="{INK}" stroke-width="1"/>'
        return (f'<path d="M{px - 5:.1f} {py - 5:.1f}l10 10M{px + 5:.1f} {py - 5:.1f}l-10 10" '
                f'stroke="{CRITICAL}" stroke-width="3" fill="none"/>')

    restarts = len(summary.get("audio_pace", {}).get("listening_restarted_by_this_script", []))
    pace_note = (f"The emulator's microphone ran off real time {restarts} times; the test script restarted "
                 "listening each time." if restarts else "The test script never had to step in.")
    # Sounds played while the emulator's microphone ran off real time are drawn apart and not counted.
    void = [float(v[0]) for v in summary.get("void_trials", [])]
    counted = [t for t in trials if float(t["minute"]) not in void]
    wanted = [t for t in counted if not t["sound"].startswith("confuser_")]
    false = [t for t in counted if t["sound"].startswith("confuser_") and t["tier"] in ("alert", "heads-up")]
    latencies = [float(t["latency_s"]) for t in wanted if t["latency_s"]]
    ceiling = max(4, 2 * int(max(latencies, default=0) / 2) + 2)

    def latency_marks(y):
        out = []
        for t in wanted:
            px = x(float(t["minute"]))
            if t["latency_s"]:
                out.append(mark(t["tier"], px, y(float(t["latency_s"]))))
            else:
                out.append(mark("missed", px, y(0) - 8))
        out.extend(mark("void", x(minute_), y(0) - 8) for minute_ in void)
        out.extend(mark("confuser", x(float(t["minute"])), y(ceiling) + 10) for t in false)
        return out

    def line(key, scale=1.0):
        def marks(y):
            runs, current, pid = [], [], None
            for s in samples:
                if not s[key] or (pid and s["pid"] != pid):
                    runs.append(current)
                    current = []
                pid = s["pid"]
                if s[key]:
                    current.append((x(float(s["minute"])), y(float(s[key]) * scale)))
            runs.append(current)
            return [f'<polyline fill="none" stroke="{SERIES}" stroke-width="2" stroke-linejoin="round" points="'
                    + " ".join(f"{a:.1f},{b:.1f}" for a, b in r) + '"/>' for r in runs if r]
        return marks

    def nice(values, floor):
        top = floor
        while top < max(values, default=0) * 1.15:
            top *= 2
        return top

    pss = [float(s["pss_mb"]) for s in samples if s["pss_mb"]]
    cpu = [float(s["cpu_pct"]) for s in samples if s["cpu_pct"]]
    t = summary["targets"]
    latency = summary["latency_s"] or {}
    tiles = [
        ("Knocks and bells noticed", f'{t["alert"] + t["heads_up"]} of {t["injected"]}',
         f'{t["alert"]} alerts, {t["heads_up"]} heads-ups, {t["missed"]} missed'),
        ("Delay, median", f'{latency.get("median", 0):.1f} s', f'slowest {latency.get("max", 0):.1f} s'),
        ("False alerts", f'{summary["confusers"]["alerted"]} of {summary["confusers"]["injected"]}', "household noises"),
        ("Crashes and ANRs", summary["java_crashes"] + summary["native_crashes"] + summary["anrs"],
         f'{summary["process_restarts"]} process restarts'),
        ("CPU per listening hour", f'{summary["cpu_s_per_hour_all"]} s', "emulator, release-style build"),
    ]
    legend = "".join(
        f'<span><svg width="18" height="18">{mark(kind, 9, 9)}</svg>{label}</span>'
        for kind, label in [("alert", "Alert"), ("heads-up", "Heads-up"), ("missed", "Missed"),
                            ("confuser", "False alert on a household noise")]
        + ([("void", "Emulator microphone fault, not counted")] if void else [])
    )
    page = f"""<!doctype html><meta charset="utf-8"><style>
body{{margin:0;padding:24px;background:#fff;color:{INK};font-family:system-ui,sans-serif;width:{W}px}}
h1{{font-size:22px;margin:0 0 4px}} p{{margin:0 0 18px;color:{MUTED};font-size:13px}}
.tiles{{display:flex;gap:12px;margin-bottom:20px}} .tile{{flex:1;border:1px solid {GRID};border-radius:8px;padding:12px}}
.tile b{{display:block;font-size:26px;margin:4px 0}} .tile small{{color:{MUTED}}} .tile span{{font-size:13px}}
.legend{{display:flex;gap:20px;font-size:13px;margin:0 0 6px {LEFT}px;align-items:center}}
.legend span{{display:flex;gap:6px;align-items:center}} svg text{{font-family:system-ui,sans-serif}}
</style>
<h1>{hours:.1f}-hour listening run</h1>
<p>Android 17 emulator, sound injected digitally. Shaded: forced deep Doze and Chrome playing video; the screen is off elsewhere. {pace_note}</p>
<div class="tiles">{"".join(f'<div class="tile"><span>{html.escape(a)}</span><b>{b}</b><small>{html.escape(c)}</small></div>' for a, b, c in tiles)}</div>
<div class="legend">{legend}</div>
{panel("Seconds from the sound to its alert", 250, ceiling, latency_marks, True)}
{panel("App memory (PSS, MB)", 210, nice(pss, 50), line("pss_mb"))}
{panel("CPU (percent of one core, each minute)", 210, nice(cpu, 5), line("cpu_pct"))}
"""
    # Snap Chromium cannot read hidden folders, so the page is rendered somewhere visible.
    stage = os.path.expanduser("~/lf-evidence/w1-chart")
    os.makedirs(stage, exist_ok=True)
    with open(os.path.join(stage, "soak.html"), "w") as f:
        f.write(page)
    shot = os.path.join(stage, "soak.png")
    subprocess.run(["chromium", "--headless", "--disable-gpu", "--hide-scrollbars",
                    "--window-size=1248,1030", f"--screenshot={shot}", f"file://{stage}/soak.html"],
                   check=True, capture_output=True)
    shutil.copy(shot, out)
    print(out)


if __name__ == "__main__":
    main()
