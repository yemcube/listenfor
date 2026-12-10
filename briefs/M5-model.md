# Listen For: M5 model brief (v5 detector: far away, any knock pattern)

You're the model engineer on **Listen For** (`E:\Software\Projects\ListenFor`). Work in `model\` and `review\M5-model\` only.

An app engineer works in `app\`, `docs\` and `tools\` at the same time, so don't touch those. Commit only your own paths (`git add model review/M5-model`). If git reports `index.lock`, wait a few seconds and retry. Never commit `model/data/`.

Read these first:
- `briefs\M5-plan.md` (why v4 fails, and the design principles)
- `briefs\M5-roomcheck-format.md`
- `model\STATUS.md`, `RESULTS.md`, `CONTRACT.md` (v1–v4), `DATA.md`
- `review\M4\STATUS.md`
- `model\reference\`

Storage: C: is nearly full. Put data, caches and temp files on E: (e.g. `E:\Software\QA-Temp\ListenFor-M5\`).

The owner tested 0.4.0 at home:
- From his seat, far from the door, detection fails.
- A different variation (a double knock, or knocks timed differently from what he taught) is not detected.

He watches with Bluetooth headphones, so the room itself is mostly quiet. The phone's built-in mic hears the room, not the movie.

## 1. Diagnose v4 (short)
Reproduce both failures in the benchmark below. Show with numbers which v4 parts cause them:
- the rhythm offsets
- the G gate
- the absolute RMS rules
- landmark density at low SNR
- near-taught templates against a far query

## 2. Research (short, written)
Read the state of the art, then write `model\research\M5.md` (1–2 pages, with links). Cover:
- DCASE few-shot bioacoustic event detection (Task 5, 2021–2024): prototypical networks, PCEN, negative/background prototypes, transductive adaptation on the query recording
- PCEN for far-field keyword spotting (Wang et al. 2017)
- impulsive and knock sound detection
- room-acoustics augmentation
- on-device few-shot personalisation

Pick what fits a phone.

## 3. Build the far + variation benchmark
Use licence-clean data only, per `DATA.md`. ESC-50 and Visualfy stay eval-only.

**Sources:**
- Knocks from several different doors (Freesound CC0/CC-BY with per-file licences, FSD50K Knock)
- The M3 installed-bell takes
- Visualfy alarms
- Doorbell recordings

**Enrolment conditions:**
- (a) taught near the source
- (b) taught at the seat (far-simulated, same path as the test)

**Test variations** (always takes not used for enrolment):
- 1–6 knocks
- spacing 0.1–1.2 s, both regular and irregular
- force ±10 dB
- knuckle vs fist or palm, where the data allows
- bell: single press, double press, held, cut short

**Distance:**
- room impulse responses
- wall and door transfer
- a level drop from 0 to −35 dB relative to near
- high-frequency loss

Sweep the event-to-background ratio. Define it exactly in CONTRACT.

**Backgrounds:** quiet flats with a fridge, fan, traffic, rain, or a neighbour's TV through the wall.

**Negatives:** at least 5 h of long audio, including household impulses:
- footsteps
- other doors slamming
- neighbours knocking on *other* doors
- dishes, keys on a table, typing
- the phone being handled or tapped
- cupboards, chairs
- speech, TV

Report recall against count, spacing, distance/SNR and enrolment condition, plus false alerts per hour.

## 4. Design v5
This is a suggested design. Change it if the research or the data says otherwise, and say why.

- **Front end:** 16 kHz, log-mel 64 bands, 10 ms hop, with PCEN and an adaptive noise floor.
- **Event finder:** a noise-relative onset detector (spectral flux on PCEN) for impacts, and a sustained-peak tracker for tonal sounds. Cheap enough to run all the time.
- **Per-event features:** band profile, decay time and resonance peaks. Add an embedding from the student network (or a smaller one), computed only on candidate events.
- **Knocks:**
  - Group impacts into a burst (gap ≤ ~1.5 s).
  - Score the burst from: matches of individual impacts to the profile, self-similarity between the impacts in the burst (knocks on one door look alike; random household thuds don't), and the generic knock head.
  - **Count and timing are free.** By default at least 2 matching impacts are required. An optional "single knock" mode uses a stricter threshold.
  - Prefer to alert after the 2nd impact.
- **Tonal (bells, alarms, timers):** landmark matching that accepts partial matches (one "ding" of a ding-dong, a held bell, two presses, one cycle of an alarm) and works at far SNR.
- **Personal head trained on the phone:**
  - Start from 3+ taught takes, or Room check / "I missed one" positives.
  - Cut out single impacts (or bell segments).
  - Synthesise many variants: re-sequenced 1–6 knocks with random spacing and force, gain −30 to +6 dB, low-pass/RIR, mixed into the room's own background recorded during teaching.
  - Train a small classifier (logistic regression or a tiny MLP on event features) against a bundled negative feature bank, plus the room background, plus "That alert was wrong" clips, plus Room check confusers.
  - It must run in Kotlin in under 15 s on a mid-range phone, and be deterministic with a seed so Python and Kotlin agree.
- **Generic knock (no training):** retrain the knock head on PCEN event features with heavy far-field simulation.
- **Phone-handling veto:** suppress impacts while the accelerometer shows the phone moving or being tapped. The app provides accelerometer magnitude per 10 ms (see the format doc).
- **Calibration from a Room check bundle:** use the labelled windows to set a per-profile threshold that catches the owner's test sounds and stays silent on the quiet and confuser windows. Specify the algorithm.
- **Battery:** estimate compute per hour against v4. Event-gated inference should be cheaper.

## 5. Targets
Report honestly, and don't tune on the test set.

| Case | Target |
|---|---|
| Taught knock profile, 2+ knocks, any count, spacing or force, both enrolment conditions | recall ≥ 95% at event-to-background ≥ +6 dB; ≥ 85% at +3 dB |
| Drop from the taught pattern to other patterns | ≤ 5 points |
| Taught bell or alarm, including partial, double and held presses | recall ≥ 95% at +3 dB |
| Each taught profile, on the long negatives including household impulses | ≤ 0.2 false alerts per hour |
| Generic knock (no training) | ≥ 80% at +6 dB, with ≤ 0.5 false alerts per hour |
| Latency | ≤ 1.5 s after the last impact |

## 6. Deliverables
- **`CONTRACT.md` v5:** the exact maths and parameters, the on-device trainer and augmentation recipe, fusion, thresholds, calibration and the handling veto. Enough for a Kotlin port without guessing.
- **`model\reference\v5\`:** the Python reference (streaming detector, trainer, calibrator).
- **`model\fixtures\v5\`:** small parity fixtures: inputs plus the expected per-hop scores, alert onsets, and trained weights for a fixed seed. Nothing from `model/data`.
- **Exported model files:** TFLite if needed. Keep the APK growth at 10 MB or less.
- **`model\tools\analyze_room_check.py`:**
  - Input: a Room check zip or folder in the format doc.
  - Output: a per-prompt report (heard or missed, event-to-background ratio, waveform and spectrogram PNG per prompt, v4 vs v5 result, calibrated thresholds) as HTML or Markdown.
  - Test it on a synthetic Room check you generate yourself in that format. The app engineer will also put a sample in `review\M5a\sample-roomcheck\` later; use it if it appears.
- **`RESULTS.md`:** an M5 section. Also update `STATUS.md`.
- **Real data check:** before finishing, look in `model\data\real\` for Room check bundles or phone pulls the owner added during your run. If any are there, run the analyser and include the results. Only tune on them if you hold out whole sessions.

Commit in small commits, each ending with the line `Co-Authored-By: Codex <noreply@openai.com>`.

## Finish
Write `review\M5-model\STATUS.md`:
- the v4 diagnosis
- the v5 design in plain words
- results against the targets
- what the app engineer must port (files, functions)
- open risks

LAST, create the empty file `review\M5-model\DONE.txt`. Final reply: a short summary with paths. Don't print secrets.
