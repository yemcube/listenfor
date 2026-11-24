# Listen For: Model Milestone 1 brief (knock and doorbell detection lab)

You're the audio ML engineer on **Listen For**, an open-source, fully on-device Android app. Phones that are playing a movie to Bluetooth headphones listen with their **built-in mic** for **door knocks** and **doorbells**, often from a room far from the front door, and alert the user. It must work **out of the box with no training**. A later layer adds personal sounds (few-shot) and learning from Yes/No feedback.

Work ONLY in `E:\Software\Projects\ListenFor\model\`. Another agent is building the app in the same repo at the same time, so don't touch other folders and **don't make git commits** (leave your files for the lead to commit). Put large data in `model\data\` (it's gitignored).

Build from scratch. You may read `E:\Software\Projects\Listenfor Old\README.md` for lessons learned (on emulator recordings it caught alarm tones 20/20, but door knocks were weak, e.g. 2/5). Don't copy its code.

## Goal of this milestone
A reproducible lab, honest baselines, and a first on-device model that clearly beats "YAMNet's raw Knock label" at catching **far, faint knocks** while keeping false alerts rare.

## Steps
1. **Check the machine:** GPU (`nvidia-smi`), RAM, free disk on E:. Pick the plan to fit. CPU-only training of a small head on frozen embeddings is fine.
2. **Data, licence-clean.** The trained model will ship in a free, open-source app, so record every source's licence in `model\DATA.md`. Prefer CC0, CC-BY, Apache or MIT. Flag any non-commercial (e.g. ESC-50 is CC BY-NC) or YouTube-only sources and keep them out of the shipped model, though they can stay in eval-only sets if clearly marked.
   - Positives: door knocks and doorbells / ding-dongs (e.g. FSD50K, Freesound CC0/CC-BY, other open domestic datasets).
   - Hard negatives: taps on tables and phones, footsteps, cupboards, doors closing, hammering, cutlery, keyboard, clock ticks, speech, TV from another room, music, kitchen sounds, a neighbour's door, phone-handling noise.
   - Room impulse responses (e.g. OpenSLR RIR sets) and background noise (e.g. MUSAN) for augmentation.
3. **"Far from the door" simulation:** reverb with real RIRs; through-door/wall transfer (low-pass and resonance on wood); 15–40 dB attenuation; household noise at SNR from −5 to +20 dB; phone-mic frequency response and slight clipping and AGC variations; 16 kHz mono. Keep splits **by source clip/recording** so nothing leaks between train and test.
4. **Baselines:**
   - B0: pretrained YAMNet scores for Knock, Doorbell, Ding-dong (and related classes), with tuned thresholds.
   - B1: a small classifier head (knock / doorbell / other) on frozen YAMNet embeddings, trained with the augmentation.
   - Optional B2: a dedicated small model (e.g. a tiny CNN on log-mels, or distilled) if B1 falls short on far knocks. It must run in real time on a mid-range phone.
   - **Knock rhythm stage:** turn frame scores and onsets into events. A knock event needs 2–5 impacts with plausible spacing (about 100–700 ms; tune it). Doorbell events need the tonal sustain or repeat pattern. Report with and without this stage.
5. **Evaluation (`model\RESULTS.md`, with tables and plots):**
   - Recall for knocks and doorbells across attenuation/SNR bins (clean → very far).
   - **False alerts per hour** on long negative audio (stitch hours of realistic household audio) at the chosen operating point.
   - Detection latency from the first impact to the alert.
   - Compare B0, B1 (and B2), and the effect of the rhythm stage. Be honest; no cherry-picking.
6. **Export for Android:** a TFLite/LiteRT model (int8 or fp16 if accuracy holds). Write `model\CONTRACT.md` describing the exact interface the app must implement: sample rate, window and hop, pre-processing, input/output tensors, label order, score smoothing, rhythm-stage parameters, recommended thresholds per sensitivity (Low/Balanced/High), and model size plus measured CPU time per inference on this PC. Add a pure-Python reference implementation of the full streaming pipeline (`model\reference\stream_detect.py`) that runs on a WAV file and prints events. The app must match it.
7. **Reproducibility:** `model\README.md` with exact commands to download data, build the dataset, train, evaluate and export. Pin the Python dependencies in `requirements.txt` and use a venv in `model\.venv`. Run Python on downloaded files with `-I`, and keep downloaded archives in their own folders under `model\data\`.

## Finish
`model\STATUS.md`: what was done, key numbers, the chosen model, its weak spots, and the next steps (e.g. real recordings from real doors, personal few-shot layer, feedback learning). LAST step: create the empty file `model\DONE.txt`. Final reply: short summary with the key numbers and paths. Don't print secrets.
