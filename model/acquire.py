"""Acquire only allowlisted clips from a revision-pinned FSD50K mirror."""

import collections
import concurrent.futures
import csv
import hashlib
import json
import random
import re
import threading
import time
from pathlib import Path

import requests

ROOT = Path(__file__).resolve().parent
DATA = ROOT / "data"
META = DATA / "sources"
HF = "https://huggingface.co/datasets/Fhrozen/FSD50k/resolve/ccf1acaff12f3f4a4c10052dddafbb6d22152c9b/"
YAM = "https://storage.googleapis.com/download.tensorflow.org/models/tflite/task_library/audio_classification/android/lite-model_yamnet_classification_tflite_1.tflite"
RIR = {"160145", "160143", "160137", "192336", "192337", "164887", "164888"}
LOCAL = threading.local()


def fetch(url, path, digest=None):
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists() and (digest is None or sha(path) == digest):
        return
    if not hasattr(LOCAL, "session"):
        LOCAL.session = requests.Session()
    for attempt in range(8):
        try:
            response = LOCAL.session.get(url, timeout=(12, 75))
            response.raise_for_status()
            temp = path.with_suffix(".part")
            temp.write_bytes(response.content)
            if digest and sha(temp) != digest:
                raise ValueError(f"checksum mismatch for {path}")
            temp.replace(path)
            return
        except requests.RequestException:
            if attempt == 7:
                raise
            time.sleep(min(90, 2**attempt))


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def partition(author):
    special = {"jorickhoofd": "train", "Ligidium": "val", "AlienXXX": "test"}
    n = int(hashlib.sha256(author.casefold().encode()).hexdigest()[:8], 16) % 100
    return special.get(author, "train" if n < 60 else "val" if n < 79 else "test")


def category(key, labels, meta):
    if key in RIR:
        return "rir"
    words = (" ".join([meta["title"], *meta["tags"]])).lower()
    title = meta["title"].lower()
    if re.search(r"youtube|youtu\.be|sampled from (a )?(movie|film)", meta["description"], re.I):
        return
    if "Doorbell" in labels:
        if re.search(r"elevator|lift door|subway|airport|fridge|clock", words):
            return
        return "doorbell"
    if "Knock" in labels:
        if re.search(r"table|desk|smartphone|microphone|keyboard", words):
            return "surface_tap"
        if re.search(r"door|knocker|t[uü]r", words):
            return "knock"
        return
    if re.search(r"doorbell|door.bell|knock|ding.dong", words):
        return
    if re.search(
        r"smartphone|cellphone|phone.handl|handl.{0,12}phone|taps.on.mic|tappingmic", words
    ):
        return "phone_contact"
    if re.search(r"cupboard|cabinet", words):
        return "cupboard"
    for label, name in [
        ("Tap", "surface_tap"),
        ("Hammer", "hammer"),
        ("Door", "door"),
        ("Walk_and_footsteps", "footsteps"),
        ("Cutlery_and_silverware", "cutlery"),
        ("Typing", "typing"),
        ("Tick-tock", "clock"),
        ("Speech", "speech"),
        ("Music", "music"),
        ("Water_tap_and_faucet", "kitchen"),
        ("Bicycle_bell", "other_bell"),
        ("Ringtone", "ringtone"),
    ]:
        if label in labels:
            return name
    if "kitchen" in words:
        return "kitchen"


def select():
    pools = collections.defaultdict(list)
    for subset in ("dev", "eval"):
        info = json.loads((META / f"{subset}_clips_info_FSD50K.json").read_text("utf8"))
        with (META / f"{subset}.csv").open(encoding="utf8") as f:
            for row in csv.DictReader(f):
                key = row["fname"]
                meta = info[key]
                if not re.fullmatch(
                    r"https?://creativecommons\.org/(?:licenses/by|publicdomain/zero)/[1-4]\.0/",
                    meta["license"],
                ):
                    continue
                kind = category(key, row["labels"].split(","), meta)
                if kind:
                    split = partition(meta["uploader"])
                    pools[split, kind].append(
                        dict(
                            id=key,
                            subset=subset,
                            split=split,
                            category=kind,
                            uploader=meta["uploader"],
                            title=meta["title"],
                            license=meta["license"],
                            source=f"https://freesound.org/s/{key}/",
                            url=HF + f"clips/{subset}/{key}.wav",
                        )
                    )
    rng = random.Random(747)
    chosen = []
    for (split, kind), pool in sorted(pools.items()):
        rng.shuffle(pool)
        quota = (
            10000
            if kind in {"rir", "knock", "doorbell"}
            else {"train": 48, "val": 24, "test": 42}[split]
        )
        chosen += pool[:quota]
    return sorted(chosen, key=lambda x: int(x["id"]))


def main():
    for subset in ("dev", "eval"):
        for folder, name in [
            ("metadata", f"{subset}_clips_info_FSD50K.json"),
            ("labels", f"{subset}.csv"),
        ]:
            fetch(HF + folder + "/" + name, META / name)
    fetch(HF + "LICENSE-DATASET.md", META / "LICENSE-DATASET.md")
    fetch(
        YAM,
        META / "yamnet.tflite",
        "10c95ea3eb9a7bb4cb8bddf6feb023250381008177ac162ce169694d05c317de",
    )
    manifest = ROOT / "sources.csv"
    locked = manifest.exists()
    if locked:
        with manifest.open(encoding="utf8", newline="") as f:
            rows = list(csv.DictReader(f))
        expected = select()
        unlocked = [{k: v for k, v in row.items() if k != "sha256"} for row in rows]
        if unlocked != expected:
            raise ValueError("Source lock differs from the pinned metadata and license selection")
    else:
        rows = select()
    print(len(rows), collections.Counter((r["split"], r["category"]) for r in rows), flush=True)

    def acquire(row):
        path = DATA / "fsd50k" / (row["id"] + ".wav")
        fetch(row["url"], path, row.get("sha256"))
        row["sha256"] = sha(path)

    with concurrent.futures.ThreadPoolExecutor(12) as pool:
        for i, _ in enumerate(pool.map(acquire, rows), 1):
            if i % 200 == 0:
                print(i, flush=True)
    if not locked:
        with manifest.open("w", encoding="utf8", newline="") as f:
            writer = csv.DictWriter(f, fieldnames=list(rows[0]))
            writer.writeheader()
            writer.writerows(rows)


if __name__ == "__main__":
    main()
