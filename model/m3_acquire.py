"""Fetch the publisher releases used by M3 into the ignored model cache."""

import csv
import hashlib
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import requests

ROOT = Path(__file__).resolve().parent
LAB = ROOT / "data/m3"
ESC = (
    "https://raw.githubusercontent.com/karolpiczak/ESC-50/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6"
)


def fetch(url, path, checksum=None):
    path.parent.mkdir(parents=True, exist_ok=True)
    algo = hashlib.sha256 if checksum and len(checksum) == 64 else hashlib.md5
    for attempt in range(4):
        if path.exists() and (checksum is None or algo(path.read_bytes()).hexdigest() == checksum):
            return path
        try:
            tmp = path.with_suffix(path.suffix + ".part")
            with requests.get(url, stream=True, timeout=(20, 90)) as response:
                response.raise_for_status()
                with tmp.open("wb") as f:
                    for chunk in response.iter_content(1048576):
                        f.write(chunk)
            if checksum and algo(tmp.read_bytes()).hexdigest() != checksum:
                raise ValueError("Checksum mismatch for " + path.name)
            tmp.replace(path)
            return path
        except (requests.RequestException, ValueError):
            if attempt == 3:
                raise
            time.sleep(2**attempt)


def external():
    meta = fetch(ESC + "/meta/esc50.csv", LAB / "esc/esc50.csv")
    rows = list(csv.DictReader(meta.open()))
    fetch(ESC + "/LICENSE", LAB / "esc/LICENSE")
    with ThreadPoolExecutor(8) as pool:
        list(
            pool.map(
                lambda n: fetch(ESC + "/audio/" + n, LAB / "esc" / n),
                [
                    r["filename"]
                    for r in rows
                    if r["category"]
                    in {"door_wood_knock", "clock_tick", "mouse_click", "footsteps"}
                ],
            )
        )


if __name__ == "__main__":
    weights = [
        ("Cnn14_mAP=0.431.pth", "541141fa2ee191a88f24a3219fff024e"),
        ("MobileNetV2_mAP=0.383.pth", "838421a9262cce976aa247946d6e2983"),
    ]
    urls = [
        ("https://zenodo.org/records/3987831/files/" + name, LAB / name, digest)
        for name, digest in weights
    ]
    urls.append(
        (
            "https://zenodo.org/records/3689288/files/Open-set_Recognition_Few-Shot_Learning_Dataset_for_Audio_Event_Classification.zip",
            LAB / "visualfy.zip",
            "ab96bea15df664f44d00cb10f8ff5d2d",
        )
    )
    urls.append(
        (
            "https://zenodo.org/records/6974033/files/AID.zip",
            LAB / "AID.zip",
            "e55212120175759e9f14f08975eced33",
        )
    )
    with ThreadPoolExecutor(6) as pool:
        jobs = [pool.submit(fetch, *args) for args in urls]
        jobs.append(pool.submit(external))
        for name, checksum in [
            (
                "mn10_as_mAP_471.pt",
                "0bd7dc2443af498c289a2e739f02ebb515d6aa3fd3ab9db539c86123ae368a4e",
            ),
            ("dymn10_as.pt", "f363baafb6f9dd807c55a60254565ff94373ea0964f08730ea8cf23d1865725d"),
            (
                "mn20_as_mAP_478.pt",
                "1561abc3a70373eb4fcae78628d8bde4d64ee7c37f51ba0f4cb89059fcd2a777",
            ),
        ]:
            jobs.append(
                pool.submit(
                    fetch,
                    "https://github.com/fschmid56/EfficientAT/releases/download/v0.0.1/" + name,
                    LAB / "EfficientAT/resources" / name,
                    checksum,
                )
            )
        for job in jobs:
            job.result()
