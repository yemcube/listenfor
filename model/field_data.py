"""Acquire official DEMAND archives and verify the two evaluation channels."""

from pathlib import Path
import sys
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from acquire import DATA, fetch, sha

SOURCES = [
    (
        "DKITCHEN",
        "9d68e46d2709847c59580770e2f8aa160607ebff7475788174aa1080332cc845",
        "94eda18f9461348d1d070ca69d001e7fa9e51604731509026b4905d2e321561d",
    ),
    (
        "DLIVING",
        "2b1726fe06e41551ce2397f2aaf3e4fb692c912d81914b04708df0bbb5252338",
        "9567ff039c040359534075d575b469b587b1e3858ef48a93acd3ecba95f57210",
    ),
]

if __name__ == "__main__":
    for name, archive_hash, wav_hash in SOURCES:
        folder = DATA / "demand" / name
        filename = name + "_16k.zip"
        path = folder / filename
        fetch(
            "https://zenodo.org/records/1227121/files/" + filename + "?download=1",
            path,
            archive_hash,
        )
        with ZipFile(path) as z:
            (entry,) = [
                i
                for i in z.namelist()
                if i.lower().endswith("/ch01.wav") and "__macosx" not in i.lower()
            ]
            wav = folder / "ch01.wav"
            wav.write_bytes(z.read(entry))
        if sha(wav) != wav_hash:
            raise ValueError("channel checksum mismatch")
        print(name, flush=True)
