"""Cache additional CC0/CC BY evaluation sources with their pinned provenance."""

import csv
import hashlib
import json
from urllib.request import urlopen

from m5_scenes import ROOT, DATA, BY_ID

IDS = {
    "145084": "fridge",
    "350288": "fan",
    "251626": "traffic",
    "54964": "rain",
    "146335": "keys on table",
    "151892": "chair",
}
BASE = "https://huggingface.co/datasets/Fhrozen/FSD50k/resolve/ccf1acaff12f3f4a4c10052dddafbb6d22152c9b"


def main():
    dest = DATA / "m5/audio"
    dest.mkdir(exist_ok=True, parents=True)
    rows = []
    lock = ROOT / "metrics/m5-sources.csv"
    locked = {}
    if lock.exists():
        with lock.open(encoding="utf8") as stream:
            locked = {r["id"]: r["sha256"] for r in csv.DictReader(stream)}
    excluded = {r["uploader"].casefold() for r in BY_ID.values() if r["split"] == "train"}
    for part in ("dev", "eval"):
        meta = json.loads(
            (DATA / f"sources/{part}_clips_info_FSD50K.json").read_text(encoding="utf8")
        )
        for key in IDS.keys() & meta.keys():
            m = meta[key]
            assert m["uploader"].casefold() not in excluded
            assert any(x in m["license"] for x in ("/by/", "/zero/"))
            url = f"{BASE}/clips/{part}/{key}.wav"
            path = dest / (key + ".wav")
            if not path.exists():
                with urlopen(url, timeout=60) as resp:
                    audio = resp.read()
                assert audio[:4] == b"RIFF"
                path.write_bytes(audio)
            digest = hashlib.sha256(path.read_bytes()).hexdigest()
            if key in locked and digest != locked[key]:
                raise ValueError("SHA-256 mismatch for " + key)
            rows.append(
                dict(
                    id=key,
                    role=IDS[key],
                    title=m["title"],
                    uploader=m["uploader"],
                    license=m["license"],
                    page=f"https://freesound.org/s/{key}/",
                    url=url,
                    sha256=digest,
                )
            )
    assert len(rows) == len(IDS)
    with (ROOT / "metrics/m5-sources.csv").open("w", newline="", encoding="utf8") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(sorted(rows, key=lambda r: r["id"]))


if __name__ == "__main__":
    main()
