#!/usr/bin/env python3
"""Long listening run with the phone states a movie night brings.

  soak.py <worker> <out_dir> [--hours 8] [--every 600] [--video-url http://10.0.2.2:8765/v.html]

Expects the app installed, two sounds taught (seed-profile.sh) and already listening, and `adb root`.
Every --every seconds it injects knock.wav or chime.wav in turn at 0, -10, -20 and -30 dB, and one
confuser at a random time in between. The screen is off except while Chrome plays video (hours 3 to
4). Deep Doze is forced twice for 30 minutes. Times scale with --hours, so a short run covers the
same states.

Writes trials.csv, samples.csv (one a minute), phases.csv, logcat.txt and summary.json.

The emulator's microphone sometimes delivers audio faster than real time, which makes detection and
CPU figures meaningless. The pace is recorded every minute and checked before every sound; when it is
off, listening is stopped and started again and the summary says so. A sound whose minute ran off real
time is set aside whatever its result ("void"), and such minutes are left out of the CPU figure.
"""

import argparse
import csv
import json
import os
import random
import re
import statistics
import subprocess
import threading
import time

PKG = "com.littyl.listenfor"
PORTS = {"w0": 5560, "w1": 5562, "w2": 5564, "w3": 5566}
ADB = os.path.expanduser("~/Android/Sdk/platform-tools/adb")
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "..", ".."))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("worker", choices=PORTS)
    parser.add_argument("out")
    parser.add_argument("--hours", type=float, default=8)
    parser.add_argument("--every", type=float, default=600)
    parser.add_argument("--sounds", default=os.path.expanduser("~/lf-evidence/sounds"))
    parser.add_argument("--video-url", default="")
    parser.add_argument("--seed", type=int, default=1)
    # Leave fast audio alone, to see whether the app recovers from it by itself.
    parser.add_argument("--no-restart", action="store_true")
    args = parser.parse_args()
    os.makedirs(args.out, exist_ok=True)
    adb = [ADB, "-s", f"emulator-{PORTS[args.worker]}"]
    inject_sh = os.path.join(ROOT, "tools", "asus", "inject.sh")

    def shell(command):
        for attempt in (1, 2, 3):
            try:
                return subprocess.run(
                    adb + ["shell", command], capture_output=True, text=True, timeout=60
                ).stdout.strip()
            except subprocess.TimeoutExpired:
                print("adb timeout:", command, flush=True)
        return ""

    def table(name, header):
        handle = open(os.path.join(args.out, name), "w", buffering=1)
        writer = csv.writer(handle)
        writer.writerow(header)
        return writer

    trials = table("trials.csv", ["minute", "sound", "gain_db", "phase", "tier", "latency_s", "log"])
    samples = table(
        "samples.csv",
        ["minute", "phase", "pid", "foreground", "pss_mb", "rss_mb", "cpu_s", "cpu_pct", "idle", "screen", "audio_x"],
    )
    phases = table("phases.csv", ["minute", "event"])

    lines = []
    log_file = open(os.path.join(args.out, "logcat.txt"), "w", buffering=1)
    shell("logcat -c; logcat -G 16M")
    logcat = None

    def pump():
        nonlocal logcat
        while True:
            logcat = subprocess.Popen(
                adb + ["logcat", "-v", "epoch", "-T", "1", "ListenForEvent:V", "ListenForAlert:V",
                       "ListenForMic:V", "ListenForHealth:V", "ListenForAnr:V", "ListenForField:V",
                       "AndroidRuntime:E", "DEBUG:V", "libc:F", "ActivityManager:W", "*:S"],
                stdout=subprocess.PIPE, text=True, errors="replace",
            )
            for line in logcat.stdout:
                lines.append(line)
                log_file.write(line)
            time.sleep(2)

    threading.Thread(target=pump, daemon=True).start()

    start = time.time()
    length = args.hours * 3600
    scale = args.hours / 8

    def minute():
        return round((time.time() - start) / 60, 2)

    state = {"phase": "screen off"}
    # (hour on the 8 h clock, phase)
    plan = [(1.5, "doze 1"), (2.0, "screen off"), (3.0, "chrome video"), (4.0, "screen off"),
            (5.5, "doze 2"), (6.0, "screen off")]

    def enter(phase):
        old = state["phase"]
        if old.startswith("doze"):
            shell("dumpsys deviceidle unforce; dumpsys battery reset")
        if old == "chrome video":
            shell("am force-stop com.android.chrome")
        if phase.startswith("doze"):
            shell("input keyevent KEYCODE_SLEEP; dumpsys battery unplug; dumpsys deviceidle force-idle deep")
        elif phase == "chrome video":
            shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
            if args.video_url:
                shell(f"am start -a android.intent.action.VIEW -d {args.video_url} com.android.chrome")
        else:
            shell("input keyevent KEYCODE_SLEEP")
        state["phase"] = phase
        phases.writerow([minute(), phase])
        print(minute(), "phase:", phase, flush=True)

    last_cpu = {}
    last_frames = {}
    pace_restarts = []
    rows, restarts, pids = [], 0, []

    def frames():
        text = shell("dumpsys media.audio_flinger")
        return sum(int(n) for n in re.findall(r"(?m)^ *Frames read: (\d+)", text)), time.time()

    def off(pace):
        return pace != "" and not .8 <= pace <= 1.2

    def audio_pace():
        """Seconds of audio the guest captured per second since the last call."""
        total, now = frames()
        pace = ""
        if last_frames and total >= last_frames["total"]:
            pace = round((total - last_frames["total"]) / 48000 / (now - last_frames["at"]), 2)
        last_frames.update(total=total, at=now)
        return pace

    def restart_listening(pace):
        if args.no_restart:
            print(minute(), "audio pace", pace, "left for the app to handle", flush=True)
            return
        pace_restarts.append({"minute": minute(), "audio_x": pace, "phase": state["phase"]})
        print(minute(), "audio pace", pace, "so restarting listening", flush=True)
        ui = os.path.join(ROOT, "tools", "asus", "ui.py")
        shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
        shell(f"am start -W -n {PKG}/.MainActivity")
        time.sleep(3)
        for label in ("Stop listening", "Start listening"):
            subprocess.run([ui, args.worker, "tap", label], capture_output=True, timeout=60)
            time.sleep(3)
        shell("input keyevent KEYCODE_HOME")
        last_frames.clear()
        enter(state["phase"])

    def sample():
        nonlocal restarts
        pid = (shell(f"pidof {PKG}").split() or [""])[0]
        if pid and pid not in pids:
            restarts += bool(pids)
            pids.append(pid)
        foreground = "isForeground=true" in shell(f"dumpsys activity services {PKG}/.SessionService")
        pss = rss = cpu_s = pct = ""
        if pid:
            memory = shell(f"dumpsys meminfo {pid}")
            found = re.search(r"TOTAL PSS:\s+(\d+)", memory) or re.search(r"TOTAL\s+(\d+)", memory)
            if found:
                pss = round(int(found.group(1)) / 1024, 1)
            found = re.search(r"TOTAL RSS:\s+(\d+)", memory)
            if found:
                rss = round(int(found.group(1)) / 1024, 1)
            stat = shell(f"cat /proc/{pid}/stat").rsplit(") ", 1)[-1].split()
            if len(stat) > 12:
                cpu_s, now = (int(stat[11]) + int(stat[12])) / 100, time.time()
                if last_cpu.get("pid") == pid:
                    pct = round(100 * (cpu_s - last_cpu["cpu"]) / (now - last_cpu["at"]), 2)
                last_cpu.update(pid=pid, cpu=cpu_s, at=now)
        idle = shell("dumpsys deviceidle get deep")
        screen = re.search(r"mWakefulness=(\w+)", shell("dumpsys power"))
        pace = audio_pace()
        row = [minute(), state["phase"], pid, int(foreground), pss, rss, cpu_s, pct, idle,
               screen.group(1) if screen else "", pace]
        samples.writerow(row)
        rows.append(row)
        if off(pace):
            restart_listening(pace)

    results = []

    def inject(name, gain, onset):
        first, since = frames()
        time.sleep(3)
        last, now = frames()
        pace = round((last - first) / 48000 / (now - since), 2)
        if off(pace):
            restart_listening(pace)
            time.sleep(8)
        before = time.time()
        offset = float(shell("date +%s.%N") or 0) - (before + time.time()) / 2
        mark = len(lines)
        began = time.time() + offset
        code = subprocess.run([inject_sh, args.worker, os.path.join(args.sounds, name), str(gain)]).returncode
        time.sleep(6)
        tier, latency, text = "none" if code == 0 else "not-injected", "", ""
        for line in lines[mark:]:
            if "ListenForAlert" in line and " posted " in line:
                tier = "heads-up" if "tier=heads-up" in line else "alert"
                latency = round(float(line.split()[0]) - began - onset, 2)
                text = line.split(": ", 1)[1].strip()
                break
        row = [minute(), name, gain, state["phase"], tier, latency, text]
        trials.writerow(row)
        results.append(row)
        print(*row[:6], flush=True)

    levels = [0, -10, -20, -30]
    confusers = sorted(f for f in os.listdir(args.sounds) if f.startswith("confuser_"))
    rng = random.Random(args.seed)
    every = args.every * (scale if scale < 1 else 1)
    every = max(every, 60)

    # Knock and chime alternate; each hears every level.
    targets = []
    for i in range(int(length // every)):
        name, onset = [("knock.wav", 1.0), ("chime.wav", 1.2)][i % 2]
        targets.append((i * every + 30, name, levels[(i // 2) % 4], onset))
    schedule = targets + [
        (at + rng.uniform(.4, .6) * every, rng.choice(confusers), rng.choice(levels[:3]), 0.5)
        for at, *_ in targets
    ]
    schedule += [(hour * 3600 * scale, "phase:" + phase, 0, 0) for hour, phase in plan]
    schedule.sort()

    shell("input keyevent KEYCODE_HOME; input keyevent KEYCODE_SLEEP")
    phases.writerow([0, "screen off"])
    next_sample = 0
    for at, what, gain, onset in schedule + [(length, "end", 0, 0)]:
        while time.time() - start < min(at, length):
            if time.time() - start >= next_sample:
                sample()
                next_sample += 60
            time.sleep(max(0, min(start + at, start + next_sample, start + length) - time.time()))
        if what == "end" or time.time() - start >= length:
            break
        if what.startswith("phase:"):
            enter(what[6:])
        else:
            inject(what, gain, onset)

    enter("screen off")
    sample()
    if logcat:
        logcat.terminate()

    log = "".join(lines)

    def pace_around(at):
        return next((r[10] for r in rows if r[0] >= at and r[10] != ""), "")

    void = [r[:6] + [pace_around(r[0])] for r in results if off(pace_around(r[0]))]
    kept = [r for r in results if not off(pace_around(r[0]))]
    wanted = [r for r in kept if r[1] in ("knock.wav", "chime.wav")]
    other = [r for r in kept if r[1].startswith("confuser_")]
    latencies = sorted(r[5] for r in wanted if r[5] != "")

    def count(group):
        return {
            "injected": len(group),
            "alert": sum(r[4] == "alert" for r in group),
            "heads_up": sum(r[4] == "heads-up" for r in group),
            "missed": sum(r[4] == "none" for r in group),
        }

    # Minutes with a fast microphone, or with this script restarting listening, are not listening CPU.
    cpu = [(r[7], r[1]) for r in rows if r[7] != "" and r[10] != "" and not off(r[10])]
    pss = [r[4] for r in rows if r[4] != ""]
    growth = None
    steady = [(r[0] / 60, r[4]) for r in rows if r[4] != "" and r[0] >= 10]
    if len(steady) > 2:
        xs, ys = zip(*steady)
        growth = round(statistics.linear_regression(xs, ys).slope, 2)
    summary = {
        "pss_mb_per_hour_after_10_min": growth,
        "void_trials": void,
        "minutes": minute(),
        "targets": count(wanted),
        "by_sound": {n: count([r for r in wanted if r[1] == n]) for n in ("knock.wav", "chime.wav")},
        "by_level_db": {str(l): count([r for r in wanted if r[2] == l]) for l in levels},
        "by_phase": {p: count([r for r in wanted if r[3] == p]) for p in sorted({r[3] for r in wanted})},
        "latency_s": {
            "median": statistics.median(latencies),
            "p90": latencies[int(.9 * (len(latencies) - 1))],
            "max": latencies[-1],
        } if latencies else None,
        "confusers": {"injected": len(other), "alerted": sum(r[4] in ("alert", "heads-up") for r in other),
                      "which": [r[1:6] for r in other if r[4] in ("alert", "heads-up")]},
        "process_restarts": restarts,
        "audio_pace": {
            "median": statistics.median([r[10] for r in rows if r[10] != ""] or [0]),
            "listening_restarted_by_this_script": pace_restarts,
        },
        "samples_not_foreground": sum(not r[3] for r in rows),
        "java_crashes": log.count("FATAL EXCEPTION"),
        "native_crashes": log.count("Fatal signal"),
        "anrs": log.count(f"ANR in {PKG}") + log.count("main thread stalled"),
        "mic_reopens": max(0, log.count("start route=") - 0),
        "pss_mb": {"first": pss[0], "last": pss[-1], "max": max(pss), "median": statistics.median(pss)} if pss else None,
        "cpu_s_per_hour": {
            p: round(36 * statistics.mean(v for v, q in cpu if q == p))
            for p in sorted({q for _, q in cpu})
        } if cpu else None,
        "cpu_s_per_hour_all": round(36 * statistics.mean(v for v, _ in cpu)) if cpu else None,
        "crash_files": shell(f"ls /data/data/{PKG}/files/crashes 2>/dev/null").split(),
    }
    with open(os.path.join(args.out, "summary.json"), "w") as f:
        json.dump(summary, f, indent=2)
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
