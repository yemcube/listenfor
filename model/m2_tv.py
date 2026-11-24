"""Build an evaluation-only reel of all majority TV/video-game chunks without percussion."""

import csv
import hashlib
import io
import json
from collections import defaultdict
from pathlib import Path
import tarfile
import urllib.request

import soundfile as sf

ROOT = Path(__file__).resolve().parent
DATA = ROOT / "data"


def main():
    archive = DATA / "sources/chime_home.tar.gz"
    if not archive.exists():
        urllib.request.urlretrieve(
            "https://archive.org/download/chime-home/chime_home.tar.gz", archive
        )
    with archive.open("rb") as f:
        if hashlib.file_digest(f, "md5").hexdigest() != "9ce9d584e229b465b3aa08db2d7fee67":
            raise ValueError("CHiME archive incomplete")
    folder = DATA / "m2/chime"
    folder.mkdir(parents=True, exist_ok=True)
    selected = {}
    with tarfile.open(archive, "r|gz") as t:
        for m in t:
            name = Path(m.name).name
            if not m.isfile() or "/chunks/" not in m.name:
                continue
            if name.endswith(".csv"):
                meta = dict(csv.reader(io.StringIO(t.extractfile(m).read().decode())))
                tags = meta.get("majorityvote", "")
                if "v" in tags and not set(tags).intersection("pobUS"):
                    selected[meta["chunkname"]] = meta
            elif name.endswith(".16kHz.wav"):
                (folder / name).write_bytes(t.extractfile(m).read())
    groups = defaultdict(list)
    for key, row in selected.items():
        groups[row["segmentname"]].append(key)
    rows = []
    for session, keys in sorted(groups.items()):
        path = folder / (session + ".wav")
        segments = []
        with sf.SoundFile(path, "w", 16000, 1, subtype="PCM_16") as f:
            for key in sorted(keys, key=lambda k: int(selected[k]["framestart"])):
                x, sr = sf.read(folder / (key + ".16kHz.wav"), dtype="int16")
                assert sr == 16000
                segments.append([f.tell(), key, False])
                f.write(x)
            n = f.tell()
        rows.append(
            dict(
                path=str(path.relative_to(DATA)),
                id=session,
                split="test",
                role="tv",
                kind="television",
                condition="CHiME",
                segments=segments,
                n=n,
            )
        )
    (DATA / "m2/tv.json").write_text(json.dumps(rows))
    print("TV segments", len(groups), "chunks", len(selected), flush=True)


if __name__ == "__main__":
    main()
