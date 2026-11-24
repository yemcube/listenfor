"""Warmed desktop comparison for a generic knock and one enabled household knock profile."""

import json
from time import process_time, perf_counter
import numpy as np
import soundfile as sf
from m5_scenes import DATA, ROOT, teaching, series
from reference.v5.detector import Detector
from reference.v5.trainer import train
from reference.listener_v2 import WINDOW, HOP, ART, lite, scores
from reference.listener_v4 import features, stream_scores, template
from m2_evaluate import event_indices


def main():
    takes = teaching(series()["mark646"][1][:3], "knock", 18, 164887)
    personal = train(takes, "knock")
    old = [template(t, True) for t in takes]
    net = lite(ART / "listener-v2.tflite", waveform=True)
    row = next(r for r in json.loads((DATA / "m2/test.json").read_text()) if r["role"] == "reel")
    x, _ = sf.read(DATA / row["path"], frames=60 * 16000)

    def run4(x):
        frames = features(x)
        raw = net(np.lib.stride_tricks.sliding_window_view(x, WINDOW)[::HOP])
        prob = scores(raw, "temporal", 0)
        list(event_indices(prob, 0.76800137758255, True))
        vals = np.maximum.reduce([stream_scores(t, frames, prob, True) for t in old])
        list(event_indices(vals, 0.87, True))

    def run5(x):
        state = Detector({"generic": None, "door": personal})
        for i in range(0, len(x), HOP):
            state.push(x[i : i + HOP])

    times = {}
    for name, run in (("v4", run4), ("v5", run5)):
        run(x[:32000])
        trials = []
        for _ in range(3):
            start, wall = process_time(), perf_counter()
            run(x)
            trials.append(dict(cpu_s=process_time() - start, wall_s=perf_counter() - wall))
        times[name] = trials
    result = dict(seconds=len(x) / 16000, source=row["path"], runs=times)
    (ROOT / "metrics/m5-timing.json").write_text(json.dumps(result, indent=2) + "\n")
    print(result)


if __name__ == "__main__":
    main()
