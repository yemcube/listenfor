"""Resolve extra Kaggle targets against uploader metadata and extract original release members."""

import ast
import csv
import hashlib
import io
import json
import re
import sys
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from m2_sources import CACHE, META, partition, EXCLUDE, fetch, sha
import requests

LOCK = ROOT / "sources-m2-kaggle.csv"
INDEX = "https://huggingface.co/datasets/gijs/audio-datasets/resolve/cf2b5b79efac903d72c606e60724656a3356cba2/Freesound/freesound.csv"


def archive_for(url):
    import time

    name = url.split("/")[-1]
    expected = {
        "FSDKaggle2018.audio_train.zip": "a8b47ff4b52022c178f88fa5c6f080d0",
        "FSDKaggle2018.audio_test.zip": "f85c8665c3fc39311ea1b748e194a81d",
        "FSDKaggle2019.audio_train_curated.zip": "4ab1d3dfd1468c72ef0ba5957caaaf3b",
        "FSDKaggle2019.audio_test.zip": "e204c756be88a89e0956aa38632ce02e",
    }[name]
    path = META / name
    if not path.exists():
        for attempt in range(6):
            with requests.get(url, stream=True, timeout=(20, 120)) as response:
                if response.status_code == 429:
                    time.sleep(max(10, int(response.headers.get("Retry-After", 60))))
                    continue
                response.raise_for_status()
                part = path.with_suffix(".part")
                with part.open("wb") as f:
                    for chunk in response.iter_content(1024 * 1024):
                        f.write(chunk)
                with part.open("rb") as f:
                    if hashlib.file_digest(f, "md5").hexdigest() != expected:
                        raise ValueError("Kaggle archive checksum")
                part.replace(path)
                break
        else:
            raise RuntimeError("Kaggle archive rate limit")
    return path


def obtain(rows, locked=False):
    groups = {}
    for r in rows:
        if (
            locked
            and (CACHE / r["filename"]).exists()
            and sha(CACHE / r["filename"]) == r["sha256"]
        ):
            continue
        url, member = r["url"].split("#")
        groups.setdefault(url, []).append((member, r))

    def download(group):
        url, files = group
        reader = archive_for(url)
        with zipfile.ZipFile(reader) as z:
            paths = {Path(n).name: n for n in z.namelist()}
            for member, r in files:
                b = z.read(paths[member])
                digest = hashlib.sha256(b).hexdigest()
                if locked and digest != r["sha256"]:
                    raise ValueError("changed Kaggle member")
                (CACHE / r["filename"]).write_bytes(b)
                r["sha256"] = digest

    with ThreadPoolExecutor(2) as pool:
        list(pool.map(download, groups.items()))


def main():
    if LOCK.exists():
        obtain(list(csv.DictReader(LOCK.open(encoding="utf8"))), True)
        return
    exclude = {
        r["id"]
        for name in ["sources.csv", "sources-m2.csv", "sources-m2-catalog.csv"]
        for r in csv.DictReader((ROOT / name).open(encoding="utf8"))
    }
    candidates = {}
    for year, record in [(18, 2552860), (19, 3612637)]:
        with zipfile.ZipFile(META / f"k{year}.zip") as z:
            for member in z.namelist():
                if not member.endswith(".csv") or "vocabulary" in member or "noisy" in member:
                    continue
                for r in csv.DictReader(io.StringIO(z.read(member).decode())):
                    if r["fname"] in {
                        "f76181c4.wav",
                        "77b925c2.wav",
                        "6a1f682a.wav",
                        "c7db12aa.wav",
                        "7752cc8a.wav",
                        "1d44b0bd.wav",
                    }:
                        continue
                    key = r["freesound_id"]
                    if key in exclude or r["license"] not in {
                        "Attribution",
                        "Creative Commons 0",
                        "CC-BY",
                        "CC0",
                    }:
                        continue
                    portion = (
                        "test"
                        if "/test" in member
                        else ("train" if year == 18 else "train_curated")
                    )
                    r["url"] = (
                        f"https://zenodo.org/records/{record}/files/FSDKaggle20{year}.audio_{portion}.zip#"
                        + r["fname"]
                    )
                    r["collection"] = f"FSDKaggle20{year}"
                    candidates.setdefault(key, r)
    meta = META / "freesound-metadata.csv"
    fetch(INDEX, meta)
    rows = []
    with meta.open(encoding="utf8", newline="") as f:
        for line in csv.DictReader(f):
            text = line.get("original_data") or ""
            match = re.search(r"'id': (\d+)", text)
            if not match or match[1] not in candidates:
                continue
            key = match[1]
            r = candidates.pop(key)
            try:
                m = ast.literal_eval(text)
            except (SyntaxError, ValueError):
                continue
            title = m["title"]
            desc = m["description"] or ""
            if ("Standup_Bass_" in title and "Knock" not in title) or "Arpeko" in title:
                continue
            words = " ".join([title, desc, *m["tags"]]).lower()
            if re.search(
                EXCLUDE + r"|derived from|sample pack|samples from|downloaded from|collage|remix",
                words,
                re.I,
            ):
                continue
            kind = None
            if re.search(r"door.?bell|door.?chime|ding.?dong|türklingel", words) and not re.search(
                r"shop|store|train |airbus|airplane|elevator|security|alarm clock|announcement|fridge|wind chime|bicycle|bike bell",
                words,
            ):
                kind = "doorbell"
            elif (
                re.search(r"knock|klopf", words)
                and re.search(r"door|tür|porte", words)
                and not re.search(r"table|desk|cupboard|cabinet|hammer", words)
            ):
                kind = "knock"
            elif re.search(r"wood", words) and re.search(r"knock|impact|thud", words):
                kind = "wood_impact"
            if not kind:
                continue
            cc0 = r["license"] in {"Creative Commons 0", "CC0"}
            lic = (
                "https://creativecommons.org/publicdomain/zero/1.0/"
                if cc0
                else official.get(key, "CC BY (version unspecified in release)")
            )
            if "by-nc" in lic or "sampling" in lic:
                continue
            rows.append(
                dict(
                    id=key,
                    collection=r["collection"],
                    category=kind,
                    uploader=m["username"],
                    title=title,
                    license=lic,
                    source=f"https://freesound.org/s/{key}/",
                    url=r["url"],
                    filename=key + ".wav",
                    split=partition(m["username"]),
                )
            )
    print("extra Kaggle members", len(rows), flush=True)
    (META / "m2-kaggle-selection.json").write_text(json.dumps(rows))
    obtain(rows)
    known = set()
    for n in ("sources.csv", "sources-m2.csv", "sources-m2-catalog.csv"):
        known.update(r["sha256"] for r in csv.DictReader((ROOT / n).open(encoding="utf8")))
    with LOCK.open("w", encoding="utf8", newline="") as f:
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
        for r in rows:
            if r["sha256"] not in known:
                w.writerow(r)
                known.add(r["sha256"])


if __name__ == "__main__":
    official = {
        k: v["license"]
        for p in ("dev", "eval")
        for k, v in json.loads((META / f"{p}_clips_info_FSD50K.json").read_text("utf8")).items()
    }
    main()
