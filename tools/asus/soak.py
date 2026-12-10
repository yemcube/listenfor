#!/usr/bin/env python3
"""Detection soak: inject knocks on a schedule and watch what the app does about them.

  soak.py <worker> <out_dir> [--minutes 120] [--every 300] [--sounds DIR]
          [--wav knock.wav] [--levels 0,-20] [--onset 1.0] [--seed 1]

Expects the app installed and already listening (and whatever should play alongside it). Every
--every seconds it injects the target sound, alternating levels, with one household confuser at
a random time in between. Writes into out_dir:

  trials.csv    one row per injection: what it was, whether an alert or heads-up was posted, latency
  samples.csv   every interval: process alive, service running, PSS (MB), CPU (% of one core)

The emulator's microphone sometimes runs faster than real time, which makes a trial meaningless.
Before each target injection the rate is measured; above 1.15x, --restart is run (it should restart
listening) and the event is counted. Each trial records the rate it started at.
  logcat.txt    the app's own log lines for the whole run
  summary.json  totals; a "not-listening" trial (nothing in the guest was recording) is neither a miss
                nor a false alert, so confuser counts leave those out

Latency is from the sound's onset in the emulator mic (host clock, corrected to device time) to
the notification post logged by the app. It includes the time ffmpeg and the gRPC call take to
start (roughly 0.2 s), so true latency is a little lower.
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

HERE = os.path.dirname(os.path.abspath(__file__))
PKG = "com.littyl.listenfor"
PORTS = {"w0": 5560, "w1": 5562, "w2": 5564, "w3": 5566}
ADB = os.path.expanduser("~/Android/Sdk/platform-tools/adb")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("worker", choices=PORTS)
    parser.add_argument("out")
    parser.add_argument("--minutes", type=float, default=120)
    parser.add_argument("--every", type=float, default=300)
    parser.add_argument("--sounds", default=os.path.expanduser("~/lf-evidence/sounds"))
    parser.add_argument("--wav", default="knock.wav")
    parser.add_argument("--levels", default="0,-20")
    parser.add_argument("--onset", type=float, default=1.0, help="silence before the sound in --wav")
    parser.add_argument("--seed", type=int, default=1)
    parser.add_argument("--restart", help="shell command that restarts listening")
    args = parser.parse_args()
    os.makedirs(args.out, exist_ok=True)
    adb = [ADB, "-s", f"emulator-{PORTS[args.worker]}"]

    def shell(command):
        return subprocess.run(
            adb + ["shell", command], capture_output=True, text=True, timeout=60
        ).stdout.strip()

    def device_offset():
        before = time.time()
        device = float(shell("date +%s.%N"))
        return device - (before + time.time()) / 2

    lines = []
    log_file = open(os.path.join(args.out, "logcat.txt"), "w")
    logcat = subprocess.Popen(
        adb + ["logcat", "-v", "epoch", "-T", "1", "-s",
               "ListenForEvent", "ListenForAlert", "ListenForMic", "AndroidRuntime", "ActivityManager:W"],
        stdout=subprocess.PIPE, text=True,
    )

    def pump():
        for line in logcat.stdout:
            lines.append(line)
            log_file.write(line)
            log_file.flush()

    threading.Thread(target=pump, daemon=True).start()

    trials = csv.writer(open(os.path.join(args.out, "trials.csv"), "w", buffering=1))
    samples = csv.writer(open(os.path.join(args.out, "samples.csv"), "w", buffering=1))
    trials.writerow(["minute", "sound", "gain_db", "tier", "latency_s", "log", "audio_rate"])
    samples.writerow(["minute", "pid", "service", "pss_mb", "cpu_pct"])
    rows, mems, cpus = [], [], []
    rng = random.Random(args.seed)
    levels = [float(v) for v in args.levels.split(",")]
    confusers = sorted(f for f in os.listdir(args.sounds) if f.startswith("confuser_"))
    start = time.time()
    last_cpu = None

    def minute():
        return round((time.time() - start) / 60, 2)

    def sample():
        nonlocal last_cpu
        pid = shell(f"pidof {PKG}")
        service = "SessionService" in shell(f"dumpsys activity services {PKG}/.SessionService")
        pss = cpu = ""
        if pid:
            found = re.search(r"TOTAL PSS:\s+(\d+)|TOTAL\s+(\d+)", shell(f"dumpsys meminfo {PKG}"))
            if found:
                pss = round(int(found.group(1) or found.group(2)) / 1024, 1)
                mems.append(pss)
            # CPU seconds from /proc, so the figure covers the whole interval, not one instant.
            stat = shell(f"cat /proc/{pid.split()[0]}/stat").rsplit(") ", 1)[-1].split()
            if len(stat) > 12:
                used, now = (int(stat[11]) + int(stat[12])) / 100, time.time()
                if last_cpu and last_cpu[0] == pid:
                    cpu = round(100 * (used - last_cpu[1]) / (now - last_cpu[2]), 1)
                    cpus.append(cpu)
                last_cpu = (pid, used, now)
        samples.writerow([minute(), pid, int(service), pss, cpu])

    def audio_rate(window=8):
        """Seconds of audio the app took in per second of wall clock (20 motion rows = 1 s)."""
        def rows():
            return int(shell(f"run-as {PKG} sh -c 'cat files/field-test/session-*.jsonl' | grep -c motion") or 0)
        a, t = rows(), time.time()
        time.sleep(window)
        return round((rows() - a) / 20 / (time.time() - t), 2)

    resets = []

    def inject(name, gain, onset, rate=""):
        offset = device_offset()
        mark = len(lines)
        began = time.time() + offset
        code = subprocess.run(
            [os.path.join(HERE, "inject.sh"), args.worker, os.path.join(args.sounds, name), str(gain)]
        ).returncode
        time.sleep(5)
        tier, latency, text = "none" if code == 0 else "not-listening", "", ""
        for line in lines[mark:]:
            if "ListenForAlert" in line and " posted " in line:
                tier = "heads-up" if "tier=heads-up" in line else "alert"
                latency = round(float(line.split()[0]) - began - onset, 2)
                text = line.split(": ", 1)[1].strip()
                break
        row = [minute(), name, gain, tier, latency, text, rate]
        trials.writerow(row)
        rows.append(row)
        print(*row[:5], flush=True)

    sample()
    index = 0
    while time.time() - start < args.minutes * 60 - 1:
        slot = start + index * args.every
        time.sleep(max(0, slot - time.time()))
        rate = audio_rate()
        if rate > 1.15 and args.restart:
            resets.append([minute(), rate])
            print("audio at", rate, "x real time: restarting listening", flush=True)
            subprocess.run(args.restart, shell=True)
            time.sleep(10)
            rate = audio_rate()
        inject(args.wav, levels[index % len(levels)], args.onset, rate)
        if confusers:
            # Far enough from the knocks that a late alert cannot be blamed on the wrong sound.
            when = slot + rng.uniform(80, max(81, args.every - 80))
            if when < start + args.minutes * 60:
                time.sleep(max(0, when - time.time()))
                inject(rng.choice(confusers), rng.choice(levels), 0.5)
        time.sleep(max(0, min(slot + args.every, start + args.minutes * 60) - time.time()))
        sample()
        index += 1

    logcat.terminate()
    target = [r for r in rows if r[1] == args.wav]
    other = [r for r in rows if r[1] != args.wav]
    latencies = [r[4] for r in target if r[4] != ""]
    summary = {
        "minutes": minute(),
        "target_injections": len(target),
        "by_level": {
            str(level): {
                "injected": sum(r[2] == level for r in target),
                "alert": sum(r[2] == level and r[3] == "alert" for r in target),
                "heads_up": sum(r[2] == level and r[3] == "heads-up" for r in target),
                "not_listening": sum(r[2] == level and r[3] == "not-listening" for r in target),
            }
            for level in levels
        },
        "latency_s_median": statistics.median(latencies) if latencies else None,
        "latency_s_max": max(latencies) if latencies else None,
        "confusers_injected": sum(r[3] != "not-listening" for r in other),
        "confusers_alerted": sum(r[3] in ("alert", "heads-up") for r in other),
        "pss_mb_first_last_max": [mems[0], mems[-1], max(mems)] if mems else None,
        "cpu_pct_mean": round(statistics.mean(cpus), 1) if cpus else None,
        "audio_resets": resets,
        "trials_at_real_time": sum(1 for r in target if r[6] != "" and 0.85 <= r[6] <= 1.15),
        "service_alive_at_end": bool(shell(f"pidof {PKG}"))
        and "SessionService" in shell(f"dumpsys activity services {PKG}/.SessionService"),
    }
    with open(os.path.join(args.out, "summary.json"), "w") as f:
        json.dump(summary, f, indent=2)
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
