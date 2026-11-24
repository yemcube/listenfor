"""Frozen teacher probes on independent event crops and clean-source distillation targets."""

import contextlib
import csv
import importlib.util
import json
import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
LAB = ROOT / "data/m3"
sys.path.insert(0, str(LAB / "py"))
sys.path.insert(0, str(ROOT))
os.environ.setdefault("NUMBA_CACHE_DIR", str(LAB / "numba"))
os.environ.setdefault("TORCH_HOME", str(LAB / "torch"))
import numpy as np
import torch
import torchaudio
import soundfile as sf
from m2_scenes import sources, read

RATE = 16000
N = 32000
COLUMNS = {
    "Knock": 359,
    "Doorbell": 355,
    "Ding-dong": 356,
    "Door": 354,
    "Tap": 360,
    "Wood": 437,
    "Chime": 205,
    "Buzzer": 398,
    "Ding": 483,
}
TEACHERS = ("mn20_as", "mn10_as", "dymn10_as", "MobileNetV2", "Cnn14")


def crop(x, start):
    start = max(0, min(int(start), max(0, len(x) - N)))
    return np.pad(x[start : start + N], (0, max(0, N - len(x)))), start


def excerpt(x):
    energy = np.add.reduceat(x**2, np.arange(0, len(x), 800))
    return crop(x, energy.argmax() * 800 - N // 2)


def load(name):
    repo = LAB / "EfficientAT"
    sys.path.insert(0, str(repo))
    if name.endswith("_as"):
        os.chdir(repo)
        from models.mn.model import get_model as mn
        from models.dymn.model import get_model as dy
        from models.preprocess import AugmentMelSTFT
        from helpers.utils import NAME_TO_WIDTH

        with open(os.devnull, "w") as sink, contextlib.redirect_stdout(sink):
            net = (dy if name.startswith("dy") else mn)(
                width_mult=NAME_TO_WIDTH(name), pretrained_name=name
            )
            mel = AugmentMelSTFT().eval().to(DEVICE)
        os.chdir(ROOT)
        net.eval().to(DEVICE)
        return lambda x: net(mel(x).unsqueeze(1))[0].reshape(len(x), 527).sigmoid()
    upstream = LAB / "PANNs/pytorch"
    sys.path.insert(0, str(upstream))
    spec = importlib.util.spec_from_file_location("panns_models", upstream / "models.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    net = getattr(module, name)(32000, 1024, 320, 64, 50, 14000, 527)
    net.load_state_dict(
        torch.load(next(LAB.glob(name + "_mAP*.pth")), weights_only=True, map_location="cpu")[
            "model"
        ]
    )
    net.eval().to(DEVICE)
    return lambda x: net(x)["clipwise_output"]


def clips(name):
    for r in sources():
        if r["category"] == "rir":
            continue
        x = None
        if name == "mn20_as" and r["split"] == "train":
            x = read(r)
            y, start = excerpt(x)
            yield ("train", r["id"], r["category"], "source", start), y
        elif r["split"] in {"val", "test"} and r["category"] in {"knock", "doorbell"}:
            x = read(r)
            starts = sorted(set(min(s, max(0, len(x) - N)) for s in range(0, len(x), RATE)))
            for start in starts:
                yield (r["split"], r["id"], r["category"], "segment", start), crop(x, start)[0]
    for r in json.loads((ROOT / "data/m2/test.json").read_text()):
        if r["condition"] in {"close", "snr"}:
            x, sr = sf.read(ROOT / "data" / r["path"], dtype="float32")
            y, start = crop(x, r["start"] - RATE // 5)
            yield (
                "test",
                r["id"],
                r["kind"],
                "dry" if r["condition"] == "close" else str(r["snr"]),
                start,
            ), y


@torch.inference_mode()
def run(name, tile10=False):
    tag = name + ("-10s" if tile10 else "")
    if name == "YAMNet":
        import zipfile

        sys.path.append(str(ROOT / ".venv/Lib/site-packages"))
        from ai_edge_litert.interpreter import Interpreter

        path = ROOT / "data/sources/yamnet.tflite"
        interpreter = Interpreter(model_path=str(path), num_threads=1)
        interpreter.allocate_tensors()
        input_id = interpreter.get_input_details()[0]["index"]
        output_id = interpreter.get_output_details()[0]["index"]
        with zipfile.ZipFile(path) as z:
            names = z.read("yamnet_label_list.txt").decode().splitlines()
        indices = {key: names.index(key) for key in COLUMNS}
    else:
        net = load(name)
    rows, vectors, ids = [], [], []
    batch, keys = [], []

    def flush():
        if name == "YAMNet":
            out = []
            for x in batch:
                predictions = []
                for s in (0, 7800, 15600, N - 15600):
                    interpreter.set_tensor(input_id, x[s : s + 15600])
                    interpreter.invoke()
                    predictions.append(interpreter.get_tensor(output_id)[0])
                out.append(np.max(predictions, axis=0))
        else:
            x = torch.from_numpy(np.stack(batch)).to(DEVICE)
            x = torchaudio.functional.resample(x, 16000, 32000)
            if tile10:
                x = x.repeat(1, 5)
            out = net(x).cpu().numpy()
        assert np.isfinite(out).all()
        for key, p in zip(keys, out):
            split, id_, kind, cond, start = key
            if split == "train":
                ids.append(id_)
                vectors.append(p)
            else:
                cols = indices if name == "YAMNet" else COLUMNS
                target = (
                    p[cols["Knock"]]
                    if kind == "knock"
                    else max(p[cols["Doorbell"]], p[cols["Ding-dong"]])
                )
                rows.append(
                    dict(
                        model=tag,
                        split=split,
                        id=id_,
                        kind=kind,
                        condition=cond,
                        start16k=start,
                        score=float(target),
                        rank=1 + int((p > target).sum()),
                        **{c: float(p[i]) for c, i in cols.items()},
                    )
                )
        keys.clear()
        batch.clear()

    for key, x in clips(tag):
        keys.append(key)
        batch.append(x)
        if len(keys) == 24:
            flush()
    if keys:
        flush()
    if ids:
        np.savez(LAB / "clean-targets.npz", ids=ids, probabilities=vectors)
    with (ROOT / f"metrics/m3-teacher-{tag}.csv").open("w", newline="") as f:
        writer = csv.DictWriter(f, rows[0])
        writer.writeheader()
        writer.writerows(rows)
    print(name, len(rows), len(ids), flush=True)


DEVICE = "cuda" if torch.cuda.is_available() else "cpu"
if __name__ == "__main__":
    torch.set_num_threads(3)
    for teacher in [n for n in sys.argv[1:] if n != "--tile10"] or TEACHERS:
        run(teacher, tile10="--tile10" in sys.argv)
