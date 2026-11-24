"""Offline long-context MN40. Tile two seconds of actual receiving-room audio to ten seconds."""

import sys
import numpy as np
import torch
import torchaudio
from m51_embeddings import nets, DEVICE
from m51_traces import run, profiles_for


@torch.inference_mode()
def evaluate(meta, x):
    # Keep the full 2 s (left zero-padding only at capture start). Use a 480 ms analysis hop.
    ends = np.arange(7680, len(x) + 1, 7680)
    padded = np.pad(x.astype("float32"), (32000, 0))
    top = []
    model = nets()
    for a in range(0, len(ends), 16):
        w = torch.tensor(np.stack([padded[t : t + 32000] for t in ends[a : a + 16]]), device=DEVICE)
        w = torchaudio.functional.resample(w, 16000, 32000).repeat(1, 5)
        logits = model.net(model.mel(w)[:, None])[0].sigmoid()
        top.append(
            torch.stack([logits[:, 359], logits[:, [355, 356, 398, 483]].amax(1)], 1).cpu().numpy()
        )
    s = np.concatenate(top) if top else np.zeros((0, 2))
    for name, l, kind in profiles_for(meta):
        yield name, l, "teacher-10s", ends, s[:, int(kind == "tonal")]


if __name__ == "__main__":
    run(sys.argv[1], "teacher", evaluate)
