"""Expand the M1 lock using Freesound IDs shared among FSD releases."""

import csv
import hashlib
import html
import io
import json
import re
import sys
import zipfile
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
import requests
from acquire import DATA, META, HF, partition, fetch, sha

LOCK = ROOT / "sources-m2.csv"
CACHE = DATA / "m2/audio"
CC = r"https?://creativecommons.org/(?:licenses/by|publicdomain/zero)/[1-4]\.0/"
EXCLUDE = (
    r"youtube|youtu\.be|sampled from (?:a )?(?:movie|film)|ripped from|from freesound|remix of"
)
HARD = {
    "Knock": "impact",
    "Chime": "chime",
    "Computer_keyboard": "typing",
    "Drawer_open_or_close": "cupboard",
    "Cupboard_open_or_close": "cupboard",
    "Walk_and_footsteps": "footsteps",
    "Tick-tock": "clock",
    "Telephone": "ringtone",
    "Dishes_and_pots_and_pans": "kitchen",
    "Hammer": "hammer",
    "Ringtone": "ringtone",
    "Tap": "surface_tap",
    "Slam": "door",
    "Microwave_oven": "kitchen",
}


def classify(title, tags, fallback):
    t = title.lower()
    words = t + " " + " ".join(tags).lower()
    if re.search(r"door.?bell|door.?chime|ding.?dong|sonnette|türklingel", words):
        if not re.search(
            r"airport|train |lift |elevator|subway|telephone|announcement|bird|clock|jingle|guitar|seatbelt|microwave|wind.?chime",
            words,
        ):
            return "doorbell"
    if re.search(r"knock|knocking|klopf", words) and re.search(r"door|tür|porte", words):
        if not re.search(r"plastic|desk|table|hammer|footstep|cupboard|cabinet|opening", t):
            return "knock"
    if re.search(r"wood", words) and re.search(r"impact|thud|knock|wooden hit|hit.*wood", words):
        return "wood_impact"
    if fallback == "impact":
        return "wood_impact" if "wood" in words else None
    return "other_bell" if fallback == "chime" else fallback


def acquire():
    CACHE.mkdir(parents=True, exist_ok=True)
    if LOCK.exists():
        rows = list(csv.DictReader(LOCK.open(encoding="utf8")))
        with ThreadPoolExecutor(8) as pool:
            list(pool.map(lambda r: fetch(r["url"], CACHE / r["filename"], r["sha256"]), rows))
        return
    original = list(csv.DictReader((ROOT / "sources.csv").open(encoding="utf8")))
    old = {r["id"] for r in original}
    sources = {}
    for year, rec in [(18, "2552860"), (19, "3612637")]:
        path = META / f"k{year}.zip"
        fetch(f"https://zenodo.org/records/{rec}/files/FSDKaggle20{year}.meta.zip", path)
        with zipfile.ZipFile(path) as z:
            for name in z.namelist():
                if not name.endswith(".csv") or "noisy" in name or "vocabulary" in name:
                    continue
                for r in csv.DictReader(io.StringIO(z.read(name).decode())):
                    if r["license"] not in {"Attribution", "Creative Commons 0", "CC0", "CC-BY"}:
                        continue
                    labels = r.get("labels", r.get("label", "")).split(",")
                    kind = next((HARD[l] for l in labels if l in HARD), None)
                    if kind:
                        sources[r["freesound_id"]] = (f"FSDKaggle20{year}", kind)
    candidates = {}
    for subset in ("dev", "eval"):
        info = json.loads((META / f"{subset}_clips_info_FSD50K.json").read_text("utf8"))
        for r in csv.DictReader((META / f"{subset}.csv").open(encoding="utf8")):
            key = r["fname"]
            src, fallback = sources.pop(key, ("FSD50K", None))
            if key in old:
                continue
            m = info[key]
            if not re.fullmatch(CC, m["license"]) or re.search(EXCLUDE, m["description"], re.I):
                continue
            labels = r["labels"].split(",")
            fallback = fallback or next((HARD[l] for l in labels if l in HARD), None)
            kind = classify(m["title"], m["tags"], fallback)
            if kind:
                candidates[key] = dict(
                    id=key,
                    collection=src,
                    category=kind,
                    uploader=m["uploader"],
                    title=m["title"],
                    license=m["license"],
                    source=f"https://freesound.org/s/{key}/",
                    url=HF + f"clips/{subset}/{key}.wav",
                    filename=key + ".wav",
                )
    # Beyond FSD50K, resolve target-related Kaggle IDs plus a fixed, bounded
    # clean-license search for new independent doors and phone-handling negatives.
    external = {k: v for k, v in sources.items() if v[1] in {"impact", "chime"} and k not in old}
    for query, kind, pages in [
        ('"door knock"', "impact", 5),
        ('"doorbell"', "chime", 8),
        ('"ding dong"', "chime", 3),
        ('"phone handling"', "phone_contact", 2),
    ]:
        for page in range(1, pages + 1):
            resp = requests.get(
                "https://freesound.org/search/",
                params={
                    "q": query,
                    "f": 'license:("Attribution" OR "Creative Commons 0")',
                    "page": page,
                },
                timeout=30,
            )
            resp.raise_for_status()
            keys = re.findall(r'data-sound-id="(\d+)"', resp.text)
            if not keys:
                break
            for key in keys:
                if key not in old and key not in candidates:
                    external.setdefault(key, ("Freesound", kind))

    def resolve(item):
        key, (src, fallback) = item
        response = requests.get(f"https://freesound.org/s/{key}/", timeout=35)
        if response.status_code != 200:
            return
        page = response.text

        def attr(pattern):
            match = re.search(pattern, page)
            return html.unescape(match[1]) if match else ""

        lic = attr(r'title="Go to the full license text" href="([^"]+)"')
        url = attr(r'data-static-file-url="([^"]+-hq.mp3)"')
        author = attr(r'property="og:audio:artist" content="([^"]+)"')
        title = attr(r'property="og:audio:title" content="([^"]+)"')
        description = attr(r'<meta name="description" content="([^"]*)"')
        if not (re.fullmatch(CC, lic) and url and author and title) or re.search(
            EXCLUDE, page.split('id="share-link"')[0], re.I
        ):
            return
        tags = re.findall(r"/search/\?q=&amp;f=tag[^>]+>([^<]+)<", page)
        kind = classify(title, tags + [description], fallback)
        if kind:
            return dict(
                id=key,
                collection=src,
                category=kind,
                uploader=author,
                title=title,
                license=lic,
                source=f"https://freesound.org/s/{key}/",
                url=url,
                filename=key + ".mp3",
            )

    with ThreadPoolExecutor(6) as pool:
        for r in pool.map(resolve, sorted(external.items())):
            if r:
                candidates[r["id"]] = r
    by_kind = Counter()
    chosen = []
    for k in sorted(candidates, key=lambda k: hashlib.sha256(k.encode()).hexdigest()):
        r = candidates[k]
        r["split"] = partition(r["uploader"])
        group = (r["category"], r["split"])
        if (
            group[0] not in {"knock", "doorbell", "wood_impact"}
            and by_kind[group] >= {"train": 72, "val": 24, "test": 32}[group[1]]
        ):
            continue
        chosen.append(r)
        by_kind[group] += 1
    print("additional sources", by_kind, flush=True)

    def download(r):
        p = CACHE / r["filename"]
        fetch(r["url"], p)
        r["sha256"] = sha(p)

    with ThreadPoolExecutor(12) as pool:
        list(pool.map(download, chosen))
    seen = {r["sha256"] for r in original}
    with LOCK.open("w", newline="", encoding="utf8") as f:
        w = csv.DictWriter(f, chosen[0])
        w.writeheader()
        for r in sorted(chosen, key=lambda r: int(r["id"])):
            if r["sha256"] not in seen:
                w.writerow(r)
                seen.add(r["sha256"])


if __name__ == "__main__":
    acquire()
