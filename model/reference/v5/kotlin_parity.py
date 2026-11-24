"""Write JVM parity input to an explicitly chosen scratch file on the data volume."""

import io
import struct
import sys
import zipfile
from pathlib import Path

import numpy as np
import soundfile as sf

from .trainer import assets, train


def main(destination):
    fixtures = Path(__file__).resolve().parents[2] / "fixtures/v5"
    with destination.open("wb") as out, zipfile.ZipFile(next(fixtures.glob("*.zip"))) as z:

        def count(n):
            out.write(struct.pack(">i", n))

        def array(x):
            out.write(np.asarray(x, dtype=">f8").tobytes())

        def clips(group):
            count(len(group))
            for x in group:
                count(len(x))
                array(x)

        bank = assets()["negative_bank"]
        count(len(bank))
        array(bank)
        count(4)
        for seed in (5, 264):
            for key, kind in (("front", "knock"), ("chime", "tonal")):
                takes = [
                    sf.read(io.BytesIO(z.read(n)))[0]
                    for n in sorted(z.namelist())
                    if "/profiles/" + key + "/" in n
                ]
                extra = sf.read(
                    io.BytesIO(z.read(next(n for n in z.namelist() if n.endswith("audio_16k.wav"))))
                )[0]
                beds = [] if seed == 5 else [extra[:24000]]
                wrong = [] if seed == 5 else [extra[6 * 16000 : 8 * 16000]]
                confusers = [] if seed == 5 else [extra[11 * 16000 :]]
                p = train(takes, kind, beds, wrong, seed, confusers=confusers)
                out.write(struct.pack(">?i", kind == "knock", seed))
                for g in (takes, beds, wrong, confusers):
                    clips(g)
                for g in ([p["weights"]], p["prototypes"], p["landmarks"]):
                    count(len(g))
                    array(g)


if __name__ == "__main__":
    main(Path(sys.argv[1]))
