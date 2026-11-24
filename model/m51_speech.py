"""License-clean, unique audiobook chapter material for development exposure."""

import hashlib
import io
import json
import tarfile
from urllib.request import urlopen
from collections import defaultdict

import soundfile as sf
from m51_grid import CACHE, DATA, RATE

URL = "https://www.openslr.org/resources/12/dev-clean.tar.gz"
MD5 = "42e2234ba48799c1f50f24a7926300a1"


def main():
    p = CACHE / "dev-clean-mirror.tar.gz"
    if not p.exists():
        p = CACHE / "dev-clean.tar.gz"
    if not p.exists():
        import shutil

        with urlopen(URL, timeout=90) as src, p.open("wb") as sink:
            shutil.copyfileobj(src, sink)
    with p.open("rb") as f:
        assert hashlib.file_digest(f, "md5").hexdigest() == MD5
    reels = []
    total = 0
    with tarfile.open(p, "r:gz") as tar:
        groups = defaultdict(list)
        for member in tar.getmembers():
            if member.isfile() and member.name.endswith(".flac"):
                groups[member.name.rsplit("/", 1)[0]].append(member)
        # Process archive in one sequential pass for decompression efficiency.
        selected = {}
        for member in sorted((m for g in groups.values() for m in g), key=lambda m: m.offset):
            if total >= 1.65 * 3600 * RATE:
                break
            key = member.name.rsplit("/", 1)[0]
            if key not in selected:
                path = CACHE / ("speech-" + key.split("/")[-2] + "-" + key.split("/")[-1] + ".wav")
                selected[key] = (path, [])
            audio, sr = sf.read(io.BytesIO(tar.extractfile(member).read()), dtype="int16")
            assert sr == RATE and audio.ndim == 1
            selected[key][1].append((member.name, audio))
            total += len(audio)
        for key, (path, clips) in selected.items():
            # Keep reels bounded for the reference implementation and preserve all samples.
            out = None
            part = 0
            for member, x in clips:
                if out is None or out.tell() >= 300 * RATE:
                    if out is not None:
                        out.close()
                    dest = path.with_stem(path.stem + f"-{part:02}")
                    part += 1
                    out = sf.SoundFile(dest, "w", RATE, 1, subtype="PCM_16")
                    reels.append(
                        dict(
                            path=str(dest.relative_to(DATA)),
                            role="read-speech",
                            id=dest.stem,
                            n=0,
                            segments=[],
                        )
                    )
                reels[-1]["segments"].append([out.tell(), member, False])
                out.write(x)
                reels[-1]["n"] += len(x)
            if out is not None:
                out.close()
    (CACHE / "speech.json").write_text(json.dumps(reels))
    print(len(reels), total / RATE / 3600)


if __name__ == "__main__":
    main()
