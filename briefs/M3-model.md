# Listen For: Model Milestone 3 brief (trustworthy benchmark, stronger teacher, personal layer)

You're the audio ML engineer on **Listen For**. Read `model\STATUS.md` and `model\RESULTS.md` (M1 and M2) first. M2 improved a lot (false alerts 6.76 → 1.88/h, knocks at +10 dB 0 → 40.6%) and was honest. Thank you.

The lead's read of M2 is this: the problem isn't mainly distance. Even **dry, close** sounds only reached 62.5% for knocks and 34.8% for bells at Balanced, and frame-level 72%/67% at 0.5. So either the recognizer is weak, or the **benchmark positives aren't what we think** (FSD50K weak clip labels: "Knock" covers knocks on anything, and "Doorbell" covers buzzers, odd tunes and so on). Settle that first.

Work ONLY in `model\`. Commit only `model/` paths (never `model/data/`), each commit ending with the line `Co-Authored-By: Codex <noreply@openai.com>`. If you hit an index.lock, wait and retry (the app agent commits too). Keep `CONTRACT.md` v2 and `listener-v2.tflite` in place; any new interface is v3 with a new artifact name.

## 1. Trustworthy benchmark
- Audit the knock and bell test positives. Use Freesound metadata (titles, tags, descriptions), segment-level evidence and a couple of strong pretrained taggers to flag clips that aren't a person knocking on a door or a home doorbell/chime. Build a **curated door benchmark** with strict criteria, and report how many of the old positives failed the audit.
- Add well-curated **eval-only** sets where licences allow eval use: ESC-50 `door_wood_knock` (and its negatives such as clock_tick, mouse_click, footsteps), the Visualfy domestic dataset if its licence allows (check it), and any other clean domestic-event sets. Mark everything clearly in DATA.md.
- Report every model on: raw-label positives versus curated positives, dry close, and the SNR ladder.

## 2. Stronger recognizer: teacher → student
- Measure **zero-shot** AudioSet class scores (Knock, Doorbell, Ding-dong, Door, Tap, Wood and so on) from strong pretrained taggers on the curated benchmark: EfficientAT (mn10 / dymn10 / larger), PANNs CNN14 / MobileNetV2, and others whose weights licence permits it. Record each licence.
- If a big tagger is strong on clean, curated audio, use it as a **teacher**: run it on clean sources, then train a phone-sized **student** on far-field and noisy versions of the same audio (knowledge distillation). Include lots of unlabeled household audio for the false-alert behaviour. The student must run in real time on a mid-range phone. Report size and CPU time.
- Keep the impact/rhythm stage and the tonal doorbell path from M2 where they help (ablate them).

## 3. Personal layer (the app already records 3 Teach examples and has Yes/No/Missed feedback)
- Few-shot matching: an embedding output from the deployed model, plus a prototype matcher. Positives come from Teach examples, and **negatives** come from "That alert was wrong" clips. Evaluate: given 1 and 3 examples of the *same* doorbell or door (different takes), recall at +10/+5/0 dB and false alerts per hour. This lets a user make the doorbell near-perfect with one ring.
- Feedback adaptation: a simple, bounded per-home threshold and prototype update from Yes/No answers. Specify it in the contract so it's deterministic and testable.
- Export as v3: the TFLite with class scores and an embedding output, `CONTRACT.md` v3 (including the personal-matching maths and the feedback update rules), and `reference\stream_detect.py` updated to support profiles and feedback.

## 4. Real data
Check `model\data\real\` for files from the owner (voice recordings or Field-test zip exports from the app: WAV + JSON sidecars). If any exist, add a separate "Real flat" test set (never trained on) and report it separately.

## Targets (Balanced, curated benchmark)
Knocks ≥ 90% at +10 dB and ≥ 70% at +5 dB; generic doorbells ≥ 95% at +5 dB **or**, if generic doorbells turn out to be unreasonably diverse, ≥ 95% with 1 personal example, plus an honest generic number; false alerts ≤ 0.5/h; latency < 1.5 s.

## Finish
Update `model\STATUS.md` and `RESULTS.md` with M1 → M2 → M3 tables and a clear recommendation for what ships. LAST create the empty file `model\M3-DONE.txt`. Final reply: the key numbers against the targets, and the paths. Don't print secrets.
