#!/usr/bin/env python3
"""Runner for the shipped app (0.7.0 shape): its own Kotlin detector on the JVM, its own doorbell
model through TFLite.

  app_runner.py <split_dir> <untaught|taught> <events.jsonl> [--src <checkout>] [--ref <git ref>]

--ref extracts app sources and assets from a commit (default: master) so the working tree does not
matter. Sources are compiled with the Kotlin compiler already in the Gradle cache (no network).

Runner contract, for any engine:  in: <split_dir>/manifest.jsonl ({id, wav, takes}); out: one line
per clip {"id": ..., "events": [{"t": s, "tier": "heads_up"|"alert", "kind": "knock"|"doorbell",
"impacts": n|null}]}. Never read truth.jsonl.
"""

import argparse
import json
import os
import subprocess
import sys
import tempfile
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
import soundfile as sf

ROOT = Path(__file__).resolve().parents[2]
CACHE = Path(os.environ.get("LF_BENCH_CACHE", Path.home() / "lf-evidence/M7/bench/cache"))
JAVA = Path.home() / "tools/jdk-21/bin/java"
GRADLE = Path.home() / ".gradle/caches/modules-2/files-2.1"
RATE, WINDOW, HOP, COOLDOWN = 16000, 15712, 2560, 32000


def jar(group, name, version):
    found = sorted((GRADLE / group / name / version).glob(f"*/{name}-{version}.jar"))
    if not found:
        sys.exit(f"missing in the Gradle cache: {group}:{name}:{version}")
    return str(found[0])


def newest(group, name):
    versions = sorted((GRADLE / group / name).iterdir(), key=lambda p: [int(x) for x in p.name.split("-")[0].split(".") if x.isdigit()])
    for v in reversed(versions):
        found = sorted(v.glob(f"*/{name}-{v.name}.jar"))
        if found:
            return str(found[0])
    sys.exit(f"missing in the Gradle cache: {group}:{name}")


def build(source):
    """Compile the detector classes of one checkout with the harness. Cached by content."""
    import hashlib

    main = source / "app/src/main/java/listenfor"
    lone = "fun severity(" in (main / "v51/DoorEvents.kt").read_text()
    glue = Path(__file__).with_name("HarnessM7.kt" if lone else "Harness.kt")
    files = sorted(main.glob("v51/*.kt")) + sorted(main.glob("v5/*.kt")) + [glue]
    key = hashlib.sha256(b"".join(f.read_bytes() for f in files)).hexdigest()[:16]
    out = CACHE / f"harness-{key}.jar"
    stdlib = jar("org.jetbrains.kotlin", "kotlin-stdlib", "2.2.10")
    if not out.exists():
        CACHE.mkdir(parents=True, exist_ok=True)
        compiler = [
            jar("org.jetbrains.kotlin", "kotlin-compiler-embeddable", "2.2.10"),
            stdlib,
            jar("org.jetbrains.kotlin", "kotlin-script-runtime", "2.2.10"),
            newest("org.jetbrains", "annotations"),
            newest("org.jetbrains.kotlinx", "kotlinx-coroutines-core-jvm"),
        ]
        subprocess.run(
            [str(JAVA), "-cp", ":".join(compiler), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
             "-no-stdlib", "-no-reflect", "-nowarn", "-classpath", stdlib, "-d", str(out)] + [str(f) for f in files],
            check=True,
        )
    return f"{out}:{stdlib}"


def classpath_is_lone(source):
    return "fun severity(" in (source / "app/src/main/java/listenfor/v51/DoorEvents.kt").read_text()


def checkout(ref):
    commit = subprocess.check_output(["git", "-C", str(ROOT), "rev-parse", ref], text=True).strip()
    out = CACHE / f"src-{commit[:12]}"
    if not out.exists():
        out.mkdir(parents=True)
        tar = subprocess.Popen(
            ["git", "-C", str(ROOT), "archive", commit, "app/src/main/java/listenfor", "app/src/main/assets"],
            stdout=subprocess.PIPE,
        )
        subprocess.run(["tar", "-x", "-C", str(out)], stdin=tar.stdout, check=True)
        tar.wait()
    return out


def write_config(source, path):
    assets = source / "app/src/main/assets/detector"
    policy = json.loads((assets / "v5_1-policy.json").read_text())
    tiers = json.loads((assets / "v5_2-policy.json").read_text())
    head = json.loads((assets / "v5_1-signature-head.json").read_text())
    with open(path, "w") as f:
        f.write(f"value window {tiers['window_seconds']}\n")
        for kind, spec in policy.items():
            f.write(f"value cut.{kind} {spec['cut']!r}\nmodel {kind} {spec['model']}\n")
        for kind, spec in tiers["routes"].items():
            if "soft" in spec:
                f.write(f"value soft.{kind} {spec['soft']!r}\n")
        for kernel, bias in zip(head["kernels"], head["bias"]):
            f.write(f"layer {len(kernel)}\n")
            for row in kernel:
                f.write(" ".join(repr(float(v)) for v in row) + "\n")
            f.write(" ".join(repr(float(v)) for v in bias) + "\n")


# ---- the TFLite doorbell, as ModelDetector in 0.7.0 does it ----

_net = None


def bell_start(model, threshold):
    global _net
    from ai_edge_litert.interpreter import Interpreter

    net = Interpreter(model_path=model, num_threads=1)
    net.allocate_tensors()
    _net = (net, net.get_input_details()[0], net.get_output_details()[0], threshold)


def bell_ends(path):
    net, entry, exit_, threshold = _net
    x = sf.read(path, dtype="int16")[0].astype(np.float32) / 32768
    x = x[: len(x) // 800 * 800]
    past = np.zeros(12, np.float32)
    quiet, last, fires = 10, -COOLDOWN, []
    for end in range(WINDOW, len(x) + 1, HOP):
        net.set_tensor(entry["index"], x[end - WINDOW : end].reshape(entry["shape"]))
        net.invoke()
        raw = net.get_tensor(exit_["index"]).reshape(-1)
        tonal = raw[3] * min(1.0, 1.5 * raw[2])
        group = float(np.cbrt(tonal * raw[5] * raw[8]))
        recent = np.sqrt(group * max(past[10], past[11]))
        background = past[:5].max()
        past[:-1] = past[1:]
        past[11] = group
        score = float(recent * (1 - 0.85 * background))
        if score < 0.4 * threshold:
            quiet = min(quiet + 1, 10)
        elif quiet >= 3 and score >= threshold and end - last >= COOLDOWN:
            last, quiet = end, 0
            fires.append(end)
        elif quiet < 3:
            quiet = 0
    return fires


def bells_for(split, rows, source, workers):
    assets = source / "app/src/main/assets/detector"
    threshold = json.loads((assets / "settings-v2.json").read_text())["Balanced"][1]
    model = str(assets / "listener-v2.tflite")
    import hashlib

    key = hashlib.sha256(Path(model).read_bytes() + repr(threshold).encode()).hexdigest()[:12]
    cache = split / f"bells-{key}.json"
    known = json.loads(cache.read_text()) if cache.exists() else {}
    todo = [r for r in rows if r["id"] not in known]
    if todo:
        with ProcessPoolExecutor(workers, initializer=bell_start, initargs=(model, threshold)) as pool:
            for r, fires in zip(todo, pool.map(bell_ends, [str(split / r["wav"]) for r in todo], chunksize=4)):
                known[r["id"]] = fires
        cache.write_text(json.dumps(known))
    return known


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("split")
    parser.add_argument("arm", choices=("untaught", "taught"))
    parser.add_argument("out")
    parser.add_argument("--ref", default="master")
    parser.add_argument("--src", help="use this checkout's files instead of --ref")
    parser.add_argument("--workers", type=int, default=6)
    args = parser.parse_args()
    split = Path(args.split).resolve()
    source = Path(args.src).resolve() if args.src else checkout(args.ref)
    rows = [json.loads(l) for l in open(split / "manifest.jsonl")]
    classpath = build(source)
    bells = bells_for(split, rows, source, args.workers)
    jobs = []
    for r in rows:
        takes = ",".join(str(split / t) for t in r["takes"]) if args.arm == "taught" and r["takes"] else "-"
        ends = ",".join(map(str, bells[r["id"]])) or "-"
        jobs.append(f"{r['id']}\t{split / r['wav']}\t{takes}\t{ends}\n")
    events = {r["id"]: [] for r in rows}
    with tempfile.NamedTemporaryFile("w", suffix=".cfg") as config:
        write_config(source, config.name)
        done = subprocess.run(
            [str(JAVA), "-Xmx2g", "-cp", classpath, "HarnessM7Kt" if classpath_is_lone(source) else "HarnessKt", config.name, str(args.workers)],
            input="".join(jobs), capture_output=True, text=True,
        )
    if done.returncode:
        sys.exit(done.stderr[-4000:])
    for line in done.stdout.splitlines():
        key, end, tier, kind = line.split("\t")
        events[key].append({"t": round(int(end) / RATE, 3), "tier": tier, "kind": kind, "impacts": None})
    with open(args.out, "w") as f:
        for key, found in events.items():
            f.write(json.dumps({"id": key, "events": found}) + "\n")
    print(f"{args.arm}: {sum(map(len, events.values()))} events on {len(rows)} clips -> {args.out}")


if __name__ == "__main__":
    main()
