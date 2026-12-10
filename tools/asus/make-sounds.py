#!/usr/bin/env python3
"""Write the emulator test sounds into a folder (default ~/lf-evidence/sounds).

  make-sounds.py [out_dir]

teach_knock_1..3 / teach_chime_1..3   the app's synthetic parity fixture examples, for seed-profile.sh.
                                       The built-in detector does not recognise them.
knock / chime                          a real knock and bell (CC0, freesound 347944 and 331569), cut from
                                       the conformance fixture; sound starts at 1.0 s. The built-in
                                       detector alerts on both. For inject.sh.
confuser_*                             synthetic household noises that must stay quiet

Everything is deterministic and 16 kHz mono PCM16. They check the pipeline end to end; they say
nothing about accuracy at a real door.
"""

import math
import os
import random
import struct
import sys
import wave
import zipfile

RATE = 16000
HERE = os.path.dirname(os.path.abspath(__file__))
FIXTURE = os.path.join(HERE, "..", "..", "model", "fixtures", "v5_1", "roomcheck.zip")
REAL = os.path.join(HERE, "..", "..", "app", "src", "androidTest", "assets", "conformance-v2-alerts.wav")


def write(path, samples):
    with wave.open(path, "wb") as out:
        out.setnchannels(1)
        out.setsampwidth(2)
        out.setframerate(RATE)
        out.writeframes(
            struct.pack("<%dh" % len(samples), *[max(-32767, min(32767, int(s))) for s in samples])
        )


def read(data):
    return list(struct.unpack("<%dh" % ((len(data) - 44) // 2), data[44:]))


def silence(seconds):
    return [0] * int(seconds * RATE)


def tone(seconds, freq, amp, decay=0.0):
    return [
        amp * math.exp(-decay * i / RATE) * math.sin(2 * math.pi * freq * i / RATE)
        for i in range(int(seconds * RATE))
    ]


def noise(rng, seconds, amp, decay=0.0, smooth=0.0):
    out, last = [], 0.0
    for i in range(int(seconds * RATE)):
        last = smooth * last + (1 - smooth) * rng.uniform(-1, 1)
        out.append(amp * math.exp(-decay * i / RATE) * last)
    return out


def mix(*parts):
    out = [0.0] * max(len(p) for p in parts)
    for part in parts:
        for i, v in enumerate(part):
            out[i] += v
    return out


def confusers():
    rng = random.Random(7)
    speech = []
    for _ in range(14):  # syllables: a pitched buzz with two moving formants
        length = rng.uniform(0.09, 0.22)
        f0, f1, f2 = rng.uniform(100, 220), rng.uniform(350, 800), rng.uniform(1100, 2300)
        syllable = mix(tone(length, f0, 3000), tone(length, f1, 2200), tone(length, f2, 900))
        n = len(syllable)
        speech += [v * math.sin(math.pi * i / n) for i, v in enumerate(syllable)]
        speech += silence(rng.uniform(0.02, 0.12))
    clap = noise(rng, 0.25, 22000, decay=45)
    clink = []
    for _ in range(3):
        clink += mix(tone(0.3, 3150, 6000, 18), tone(0.3, 4700, 4000, 25)) + silence(0.25)
    slam = mix(noise(rng, 0.6, 20000, decay=11, smooth=0.9), tone(0.6, 70, 12000, 9))
    music = []
    for chord in ((262, 330, 392), (294, 370, 440), (247, 311, 370), (262, 330, 392)):
        music += mix(*[tone(0.7, f, 2500, 1.2) for f in chord])
    typing = []
    for _ in range(18):
        typing += noise(rng, 0.03, 5000, decay=150) + silence(rng.uniform(0.06, 0.22))
    return {
        "speech": speech,
        "clap": clap,
        "clink": clink,
        "slam": slam,
        "music": music,
        "typing": typing,
    }


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.expanduser("~/lf-evidence/sounds")
    os.makedirs(out, exist_ok=True)
    with zipfile.ZipFile(FIXTURE) as bundle:
        root = "roomcheck-20261124-120000/profiles/"
        takes = {
            kind: [bundle.read(f"{root}{folder}/example_{i}.wav") for i in (1, 2, 3)]
            for kind, folder in (("knock", "front"), ("chime", "chime"))
        }
    for kind, files in takes.items():
        for i, data in enumerate(files, 1):
            with open(os.path.join(out, f"teach_{kind}_{i}.wav"), "wb") as f:
                f.write(data)
    with wave.open(REAL) as source:
        real = source.readframes(source.getnframes())
        real = list(struct.unpack("<%dh" % (len(real) // 2), real))[:: source.getnchannels()]
    write(os.path.join(out, "knock.wav"), real[0 : 3 * RATE])
    write(os.path.join(out, "chime.wav"), real[6 * RATE : 11 * RATE])
    for name, samples in confusers().items():
        write(os.path.join(out, f"confuser_{name}.wav"), silence(0.5) + samples + silence(0.5))
    print(out)


if __name__ == "__main__":
    main()
