"""Replay the deployed TFLite weights before threshold fitting or held-out scoring."""

from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import json
import sys
import threading
import numpy as np
import soundfile as sf

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
from features import DATA, frames
from reference.stream_detect import WINDOW, Network, Scorer

LOCAL = threading.local()


def run(row):
    if not hasattr(LOCAL, "simple"):
        LOCAL.simple = Scorer("B1", ROOT / "artifacts/listen_for.tflite")
        LOCAL.context = Scorer("B1 context", ROOT / "artifacts/context.tflite")
    LOCAL.context.history = []
    x, _ = sf.read(DATA / "scenes" / row["path"], dtype="float32")
    result = []
    for t in frames(row):
        w = x[t : t + WINDOW]
        result.append([LOCAL.simple.run(w), LOCAL.context.run(w)])
    return np.array(result, dtype=np.float32)


if __name__ == "__main__":
    split = sys.argv[1]
    rows = [r for r in json.loads((DATA / "scenes.json").read_text()) if r["split"] == split]
    with ThreadPoolExecutor(7) as pool:
        scores = np.concatenate(list(pool.map(run, rows)))
    estimated = np.load(DATA / f"context-{split}.npy")
    delta = float(np.max(np.abs(estimated - scores[:, 1])))
    print(split, "max exported context score error", delta, flush=True)
    if delta > 0.001:
        raise ValueError("export parity")
    np.save(DATA / f"deployed-{split}.npy", scores)
