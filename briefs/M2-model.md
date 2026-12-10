# Listen For: Model Milestone 2 brief (make far knocks and doorbells actually work)

You're the audio ML engineer on **Listen For**. Read `model\STATUS.md`, `model\RESULTS.md`, `model\DATA.md` and `briefs\M1-model.md` first. M1 built a good lab and was honest. The result isn't shippable: far knocks 8/128, bells 22.9% at +5 dB, and 7.85 false alerts/hour.

Work ONLY in `model\`. The app agent is working in `app\` at the same time and may integrate `model\artifacts\context.tflite` using `model\CONTRACT.md`. **Keep the contract stable if you can.** If the interface has to change, version it (`CONTRACT.md` v2, new artifact name) and keep v1 files in place.

## Shipping targets (Balanced sensitivity)
- Knocks: ≥ 90% at +10 dB SNR, ≥ 70% at +5 dB, and report 0 dB and −5 dB as they are.
- Doorbells: ≥ 95% at +5 dB.
- False alerts: ≤ 0.5 per hour on realistic household audio, including clocks, ringtones, hammering, cupboards, TV, speech, kitchen and phone handling.
- Latency: under 1.5 s from the first impact or ring.

## 1. Diagnose before building
- Plot recall versus SNR over a **wide** range (+20, +15, +10, +5, 0, −5 dB) and versus attenuation, for each stage separately: frame classifier alone, then with the event verifier. Check that clean, close positives score close to 100%. If they don't, there's a pipeline bug (resampling, gain, windowing, thresholds, verifier logic). Find it and fix it first.
- Check whether the M1 far simulation is unrealistically harsh. Compare it with what's known about knock levels through a closed wooden door and a couple of rooms. Keep a calibrated, realistic test ladder. Real recordings (step 4) will settle it.

## 2. A detector built for faint impacts
YAMNet's ~1 s window averages a short, faint impact into the noise. Try, in this order, and keep what wins on validation:
- **Impact-level detection:** high time resolution (≈10 ms hop) onset candidates, a small classifier on short windows (~100–250 ms) around each candidate (log-mel, plus spectral flux, decay and wood-resonance features), and then a sequence and rhythm stage over the impacts (2–5 hits, human timing, variable strength). Teach it the hard negatives: hammering (too regular, too many, too sharp), cupboards (single and with no rhythm) and footsteps.
- **A stronger pretrained backbone than YAMNet**, fine-tuned: e.g. EfficientAT MobileNet (MIT-licensed) or the PANNs mobile variants (MIT). Check that the weights' licences allow shipping in an open-source app, and record that in DATA.md. Must run in real time on a mid-range phone.
- **Doorbell:** add a tonal path (harmonic peaks, pitch steps such as ding-dong, sustain and decay). Learn to reject clocks, ringtones and alarms (they repeat endlessly; doorbells come as short groups).
- Synthesise realistic knock sequences from **many different impacts** with human-like timing and strength variation, instead of repeating one extracted attack.

## 3. More licence-clean data
Mine every usable clip from FSD50K, FSDKaggle2018/2019 and other CC0/CC-BY sets for door knocks, wood impacts, doorbells and ding-dongs, plus lots of hard negatives. Keep everything split by uploader or recording. ESC-50 and any non-commercial or YouTube-only sources stay **eval-only**, clearly marked. Update DATA.md.

## 4. Real recordings (most important evidence)
The owner will record real knocks and his doorbell from his room, through his closed wooden door, and put the files in `model\data\real\` (formats may be m4a/mp3/wav; convert them). When files show up there:
- Label first-impact times (semi-automatically, then check them by listening and looking at the spectrogram), measure the real SNR, and add a **"Real flat"** test set that's never used for training.
- Report results on it separately, clearly marked as one home, one phone.
If nothing has arrived by the time you're ready to finish, say so, and finish on simulated data.

## 5. Export and report
- Export the best pipeline to TFLite. Keep `reference\stream_detect.py` exactly matching it, update CONTRACT.md (v2 if needed), and measure size and CPU time.
- `RESULTS.md`: an M1 vs M2 table, recall-vs-SNR curves, false alerts/hour by cause, latency and an ablation. Honest, no cherry-picking. State which targets are met.
- Commit your work **only under model/**, never `model/data/`. Use `git add model/<paths>` and commit with a message ending in the line `Co-Authored-By: Codex <noreply@openai.com>`. Another agent commits in the same repo, so if git reports an index.lock, wait a few seconds and retry.

## Finish
`model\STATUS.md` (updated), then LAST create the empty file `model\M2-DONE.txt`. Final reply: the key numbers against the targets, and the paths. Don't print secrets.
