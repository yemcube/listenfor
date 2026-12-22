# Listen For: M5 model, round 2 (make v5 actually detect)

You're the model engineer on **Listen For**. Same rules as `briefs\M5-model.md`:
- Work in `model\` and `review\M5-model-r2\` only. The app engineer may still be working in `app\`, `docs\` and `tools\`.
- Commit only your own paths, and retry on `index.lock`.
- Never commit `model/data/`.
- Keep data and temp files on E:.

Read `review\M5-model\STATUS.md`, the M5 section of `model\RESULTS.md` and `model\CONTRACT.md` v5 first.

**This round matters more than speed. Expect to spend several hours and to iterate.** Round 1 ended after one frozen pass:
- Taught knocks: 0/270 at +6 dB.
- Generic knock: 0.6%.
- Tones: 64%.

The diagnosis was useful. The detector itself isn't usable yet.

## What round 1 shows
- **The knock cut rejects everything.** The frozen cut was 0.9536. The median personal knock peak was 0.879 near and 0.887 at the seat; the maxima were 0.933 and 0.954. Yet the test reels had **zero** knock false alerts. Two things are wrong at once: the threshold selection (one hour of validation negatives, and a cut fixed early) and the score scale (everything is squeezed into 0.87–0.95, so there's no usable separation).
- **The generic MLP never converged.** "A fixed 100-epoch training budget stopped the MLP optimizer before convergence."
- **The v4 oracle hints that a simple fix works.** Removing the rhythm offsets raised a slow triple from 0.594 to 0.960. Forcing G = 1 recovered a far triple to 0.986.
- **The benchmark may be harder than reality.** EBR is measured on 50 ms after each impact. Nobody has checked what EBR a real knock heard from the next room actually has.

## 1. Use curves, not single points
- For every system and component, plot **recall against false alerts per hour** (DET curves) at each EBR (0, +3, +6, +12, +18 dB), for both near and seat enrolment.
- Split the negatives into **dev** (≥ 3 h) and **test** (the rest), using different source files.
- Choose every operating point on dev only: the maximum recall with ≤ 0.2 false alerts per hour per profile. Then report test.
- From the curves, state clearly whether each failure is a **threshold problem** (separation exists, but the cut is wrong) or a **feature problem** (no separation at all).

## 2. Systems to compare, on the same grid, each with its own dev-chosen threshold
- **a. v4.1:** v4 with the rhythm offsets removed. Each taught anchor matches its best rising onset in the burst, with no frame reused. The hard G gate becomes a soft factor. This is a cheap fix that may already beat v5.
- **b. v5 fixed:** a converged generic head (train until validation loss plateaus, balance the classes, use more data), and a wider score scale (a calibrated logistic on dev, or similar).
- **c. Few-shot prototypes on pretrained embeddings** (YAMNet, the M3 student, the EfficientAT teacher) over event-centred PCEN windows. Use negative/background prototypes, DCASE Task 5 style.
- **d. Upper bound:** the best offline teacher model available (EfficientAT MN40, BEATs, CLAP or PANNs, whichever you can run). This tells us whether the benchmark is solvable at each EBR at all.
- Fusions of the above, if the curves suggest they help.

## 3. Adaptive per-room threshold (CFAR)
The owner's room is mostly quiet; the movie goes to his headphones. Add and evaluate a **constant false alarm rate** threshold:
- Learn the distribution of each profile's background scores in *this* room: from Room check silence windows, and then from normal listening hours. Store scores only, never audio.
- Fit the tail with extreme-value statistics (e.g. GPD or Gumbel) and set the threshold for the target rate (0.2 per hour).
- Fall back to the dev-chosen global cut until there's enough room evidence.
- Evaluate it with the long negatives as "the room": warm up on part of the audio, then test on the rest.
- Specify it for Kotlin.

## 4. Ground the benchmark in reality
- Find licence-clean recordings of knocks heard from a distance, through a door or from the next room (Freesound "distant knock", "knock other room" and so on, with per-file licences).
- Measure their EBR with the same mask, and report the distribution. This tells us which EBR rows correspond to "barely hear it from my room", which is the owner's case.
- Restate the targets in those terms. If +6 dB is below realistic levels, say so with evidence. Don't use that to excuse weak results at realistic levels.

## 5. Iterate
Do at least 3 real design iterations, each with ablations, until the targets are met at realistic EBR or the curves show why not. Keep a trial ledger. Pick the shipped system by dev results. Report test once.

**Targets** (unchanged from round 1, at the EBR rows you show to be realistic):

| Case | Target |
|---|---|
| Taught knocks, any pattern | ≥ 95% recall |
| Taught tones, including partial presses | ≥ 95% recall |
| Each taught profile | ≤ 0.2 false alerts per hour |
| Generic knock (no training) | ≥ 80% recall with ≤ 0.5 false alerts per hour |

## 6. Deliverables
- **`CONTRACT.md` v5.1** for the chosen system, including CFAR. Keep it portable to Kotlin, with parity fixtures in `model\fixtures\v5_1\`, the reference in `model\reference\v5_1\`, and Kotlin trainer/scorer parity like round 1.
- **The analyser** (`model\tools\analyze_room_check.py`) updated to the chosen system.
- **`RESULTS.md` M5-r2 section:** the DET curves (PNG), the comparison table and the EBR reality check.
- **Real data check:** look in `model\data\real\` for owner bundles before finishing. If any are there, analyse them with whole-session holdout.
- Commit in small commits, each ending with the line `Co-Authored-By: Codex <noreply@openai.com>`.

## Finish
Write `review\M5-model-r2\STATUS.md` in plain words:
- which system won and why
- the curves
- the realistic-EBR results against the targets
- what to port
- the risks

LAST, create the empty file `review\M5-model-r2\DONE.txt`. Final reply: short, with paths. Don't print secrets.
