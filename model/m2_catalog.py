"""Lock supplementary high-precision Openverse searches and the Nantes office sessions."""

import csv
import hashlib
import re
import sys
import time
import zipfile
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from m2_sources import CACHE, META, CC, EXCLUDE, partition, fetch, sha
import requests

LOCK = ROOT / "sources-m2-catalog.csv"
ARCHIVE = "https://archive.org/download/dcase2016_task2_train_dev/dcase2016_task2_train_dev.zip"


def nantes():
    archive = META / "nantes.zip"
    fetch(ARCHIVE, archive)
    if hashlib.md5(archive.read_bytes()).hexdigest() != "4e1b5e8887159193e8624dec801eb9e7":
        raise ValueError("Nantes archive changed")
    rows = []
    mapped = dict(
        knock="knock",
        doorslam="door",
        drawer="cupboard",
        keyboard="typing",
        keys="surface_tap",
        phone="ringtone",
        speech="speech",
        clearthroat="speech",
        cough="speech",
        laughter="speech",
        pageturn="handling",
    )
    with zipfile.ZipFile(archive) as z:
        for index, n in enumerate(sorted(z.namelist())):
            if (
                not n.lower().endswith(".wav")
                or "train" not in n.lower()
                or "__macosx" in n.lower()
            ):
                continue
            title = Path(n).stem
            category = next((v for k, v in mapped.items() if title.lower().startswith(k)), None)
            if not category:
                continue
            key = str(990000000 + index)
            b = z.read(n)
            (CACHE / (key + ".wav")).write_bytes(b)
            rows.append(
                dict(
                    id=key,
                    collection="DCASE2016",
                    category=category,
                    uploader="Grégoire Lafay (IRCCyN)",
                    title=title,
                    license="https://creativecommons.org/licenses/by/3.0/",
                    source="https://archive.org/details/dcase2016_task2_train_dev",
                    url=ARCHIVE + "#" + n,
                    filename=key + ".wav",
                    split="train",
                    sha256=hashlib.sha256(b).hexdigest(),
                )
            )
    return rows


def main():
    CACHE.mkdir(parents=True, exist_ok=True)
    existing = [
        r
        for name in ("sources.csv", "sources-m2.csv")
        for r in csv.DictReader((ROOT / name).open(encoding="utf8"))
    ]
    seen = {r["id"] for r in existing}
    rows = []
    if LOCK.exists() and LOCK.stat().st_size:
        nantes()
        stored = list(csv.DictReader(LOCK.open(encoding="utf8")))
        with ThreadPoolExecutor(6) as pool:
            list(
                pool.map(
                    lambda r: fetch(r["url"], CACHE / r["filename"], r["sha256"]),
                    [r for r in stored if r["collection"] != "DCASE2016"],
                )
            )
        assert all(sha(CACHE / r["filename"]) == r["sha256"] for r in stored)
        return
    groups = [
        ("doorbell", "doorbell", r"door.?bell|door.?chime|ding.?dong"),
        ("door knock", "knock", r"knock.*door|door.*knock"),
        ("ding dong", "doorbell", r"door.?bell|ding.?dong"),
        ("phone handling", "phone_contact", r"phone|mobile"),
    ]
    for query, kind, pattern in groups:
        for page in range(1, 11):
            params = dict(q=query, license="by,cc0", page_size=20, page=page)
            r = requests.get("https://api.openverse.org/v1/audio/", params=params, timeout=40)
            if r.status_code == 429:
                time.sleep(min(60, int(r.headers.get("Retry-After", "15"))))
                r = requests.get("https://api.openverse.org/v1/audio/", params=params, timeout=40)
            if r.status_code in {400, 403, 429}:
                break
            r.raise_for_status()
            result = r.json()
            for v in result["results"]:
                match = re.search(r"/sounds/(\d+)", v["foreign_landing_url"])
                title = v.get("title") or ""
                words = " ".join([title] + [t["name"] for t in v.get("tags") or []])
                if not (
                    match
                    and v["creator"]
                    and re.fullmatch(CC, v["license_url"])
                    and re.search(pattern, title, re.I)
                    and v["duration"]
                    and 200 <= v["duration"] <= 120000
                ):
                    continue
                key = match[1]
                if key in seen or re.search(
                    EXCLUDE
                    + r"|elevator|subway|airport|telephone ring|beatbox|sleigh|song|movie|minecraft|zelda|simpsons|sample pack|alert notification",
                    words,
                    re.I,
                ):
                    continue
                seen.add(key)
                rows.append(
                    dict(
                        id=key,
                        collection="Openverse/Freesound",
                        category=kind,
                        uploader=v["creator"],
                        title=title,
                        license=v["license_url"],
                        source=v["foreign_landing_url"],
                        url=v["url"],
                        filename=key + ".mp3",
                        split=partition(v["creator"]),
                    )
                )
            if page >= result["page_count"]:
                break

    def download(r):
        if "sha256" not in r:
            try:
                response = requests.get(r["url"], timeout=25)
                response.raise_for_status()
                (CACHE / r["filename"]).write_bytes(response.content)
            except requests.HTTPError as e:
                if e.response.status_code in (403, 404, 410):
                    return
                raise
            r["sha256"] = sha(CACHE / r["filename"])
        return r

    print("indexed", len(rows), flush=True)
    rows += nantes()
    known = {r["sha256"] for r in existing}
    with ThreadPoolExecutor(4) as pool, LOCK.with_suffix(".part").open(
        "w", newline="", encoding="utf8"
    ) as f:
        w = csv.DictWriter(
            f,
            [
                "id",
                "collection",
                "category",
                "uploader",
                "title",
                "license",
                "source",
                "url",
                "filename",
                "split",
                "sha256",
            ],
        )
        w.writeheader()
        for r in pool.map(download, rows):
            if r and r["sha256"] not in known:
                known.add(r["sha256"])
                w.writerow(r)
    LOCK.with_suffix(".part").replace(LOCK)
    print("catalog", len(known) - len({r["sha256"] for r in existing}), flush=True)


if __name__ == "__main__":
    main()
