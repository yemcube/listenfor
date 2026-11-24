# M5 model handoff

**Keep v5 experimental.** Teaching at the seat improved bell and alarm recall. The frozen knock thresholds missed nearly all knocks, including the taught rhythm. The code is ready for port verification and controlled Room checks. It does not support a reliability claim for the owner’s home. [Full results](../../model/RESULTS.md) · [V5 contract](../../model/CONTRACT.md)

### Why 0.4.0 misses

With a fixed fan recording, v4 detected 9/15 near triples at the taught 0.30 s spacing, 1/15 when spaced 1.20 s apart, and 3/15 after 35 dB loss at the original spacing. On a slow mark646 query, removing the offset constraint in an oracle raised the score from 0.594 to 0.960. On a far Ligidium triple the generic gate stayed closed at every slow-response hop. Forcing G to one recovered a 0.986 peak. An additional 24 dB of common recording attenuation took RMS-eligible frames from 57.1% to zero on one far double at unchanged EBR. On a far installed-bell query, reducing EBR from +12 to 0 dB reduced recovered landmark bands from 1.80 to 1.51 per frame. An alarm missed the 0.84 cut when taught near (0.804) and fired on the same far query when taught at the seat (0.990). [Fixed-room trials](../../model/metrics/m5-v4-fixed-room.csv) · [Component measurements](../../model/metrics/m5-v4-diagnosis.csv)

### What changed

V5 listens for energy rising above the recent background in each frequency band. It describes each impact by its spectrum and decay. Two similar impacts up to 1.5 seconds apart can form a match regardless of the taught rhythm. Motion suppresses impact evidence when the phone is tapped. Bells and alarms match short stretches of recurring pitches. Three teaching clips supply the individual events, which the phone rearranges, filters and mixes into room sound to train a small classifier. Room check calibration tests whether a threshold separates positive and negative windows, then replays the whole session to catch cooldown conflicts. [Research](../../model/research/M5.md) · [Reference](../../model/reference/v5/)

| Target | Held-out result |
|---|---|
| Taught 2+ knocks, 95% at +6 dB and 85% at +3 dB | 0/270 near and 0/270 seat at each EBR. At +12 dB the seat profile detected 3/270. |
| Pattern drop ≤5 points | At +6 dB both matched and changed patterns scored zero. This floor prevents interpreting the gap. |
| Taught tones ≥95% at +3 dB | 50.6% near and 64.3% seat. The installed bell alone reached 20.4% and 63.9%. |
| Each taught profile ≤0.2 false alerts/h | 62/84 enrollment configurations met the point target in 5.3595 h each. Worst was 15.11/h. |
| Generic knock ≥80% at +6 dB and ≤0.5 false alerts/h | 2/345 (0.6%) and 9/5.3595 h (1.68/h). |
| Alert within 1.5 s of the last impact | All three taught knock hits preceded the final impact. The latest generic hit was 72 ms after the last impact. Physical notification latency is unmeasured. |
| Personal training under 15 s, ≤10 MB added model data | Kotlin/JVM took 29–125 ms for three-shot fixtures. The two assets total 43,215 bytes. Only an emulator was connected. Physical mid-range training time and installed APK size require the Android integration. |

The 24,696 personal rows are controlled renditions of 15 held-out knock recordings, nine installed-bell recordings and 888 alarm recordings. Near and seat results share queries. The generic corpus adds separate door uploaders. The fixed-room v4 test keeps background gain constant. The main v5 grid independently controls path loss and EBR. [Stratified recall](../../model/metrics/m5-recall.csv) · [False alerts per profile](../../model/metrics/m5-rates.csv) · [Data and licences](../../model/DATA.md)

### Android engineering

1. Carry the JSON assets into the experimental detector. `kernel`, `bias` and `generic_weights` implement the event-gated 24-unit MLP. The same asset contains the 192-row local negative bank. Global cuts were fixed in commit `e27ff07` before held-out scoring. [Parameters](../../model/artifacts/v5.json) · [Cuts](../../model/artifacts/v5-cuts.json)
2. Port `Frontend.push`, `generic_scores`, `Scorer.score` and `Detector.push` for live use. Share features and generic probabilities across armed profiles. Keep the 16 kHz sample clock, per-profile history and 10 ms motion alignment. The trainer already contains Kotlin frame math that can be reused with persistent buffers. [Frontend](../../model/reference/v5/frontend.py) · [Scoring and veto](../../model/reference/v5/detector.py)
3. Adopt `PersonalTrainer.train` and `TrainingFeatures.extract` off the audio thread. Persist the original WAVs, weights, prototypes, peak codes, kind, cut and seed as a versioned profile. Separate room beds, confusers and false-alert examples are accepted. With seeds 5 and 264 the host JVM matched Python weights, prototypes and peak codes within 5.33×10⁻¹⁵. [Kotlin sources](../../model/reference/v5/kotlin/) · [Python trainer](../../model/reference/v5/trainer.py)
4. Port `calibrate_stream` and its whole-capture cooldown replay. Restore defaults on insufficient evidence, overlap or cooldown conflict. Compare per-hop scores to 1e−7 and alert ends to the exact sample. The synthetic fixture alerts for the knocks at 46432 and 173632, and for the tones at 70912 and 136192. Disabling motion adds a knock at 114592. [Calibration](../../model/reference/v5/calibration.py) · [Fixture zip and goldens](../../model/fixtures/v5/)
5. Measure one personal plus generic knock stream on a physical phone. The matched desktop reference comparison projects 488 CPU seconds/hour for v4 and 16.9 for v5. Enabling the separate legacy generic bell graph adds its own work. [Host timing](../../model/metrics/m5-timing.json)

### Room check and reproduction

The model-generated zip passed the app format validator with six prompts, 69 v4 detector hops and 1,200 sensor rows. The analyser found both synthetic doubles and both brief tones, with no alert in either negative window. The app engineer’s separate four-second sample passed folder validation. Its saved result logged an alert. Replaying its PCM missed the double in both v4 Balanced and v5 generic (v5 peak 0.881). Its one positive and zero labelled quiet/confuser windows yield insufficient evidence for calibration. The EBR estimate in that sample uses a quantization-floor bound. [Synthetic report](synthetic-roomcheck/index.html) · [App sample report](app-sample/index.html) · [Analyser](../../model/tools/analyze_room_check.py)

From the repository root on the existing E: lab machine, these commands verify the golden vectors and generate a report. A fresh Python environment needs the model requirements, including NumPy, SciPy, SoundFile, Numba, LiteRT and Matplotlib. The raw M2/M3 caches are required to rebuild the research benchmark. The deployable reference and fixture verifier use the exported model assets.

~~~~powershell
Set-Location model
$env:TEMP = (Resolve-Path data/tmp).Path
$env:TMP = $env:TEMP
$env:MPLCONFIGDIR = (Resolve-Path data/matplotlib).Path
$env:NUMBA_CACHE_DIR = (Resolve-Path data/m3/numba).Path
$env:KERAS_HOME = (Resolve-Path data/keras).Path
$env:PYTHONPATH = (Resolve-Path data/m3/py).Path + ';' + (Get-Location).Path
$env:OPENBLAS_NUM_THREADS = '1'
$env:OMP_NUM_THREADS = '1'
$python = '.venv/Scripts/python.exe'
& $python -m reference.v5.conformance
& $python tools/analyze_room_check.py fixtures/v5/listenfor-roomcheck-20261124-120000.zip --out data/tmp/m5-room-report
~~~~

For independent Kotlin verification use the following with a Kotlin/JVM compiler. The host check used Kotlin 2.2.10 and JDK 21. The parity harness runs both kinds, two seeds and a feedback/room-noise case.

~~~~powershell
& $python -m reference.v5.kotlin_parity data/tmp/m5-jvm.bin
$trainerFiles = (Get-ChildItem reference/v5/kotlin/*.kt).FullName
kotlinc @trainerFiles -include-runtime -d data/tmp/m5-trainer.jar
java -jar data/tmp/m5-trainer.jar data/tmp/m5-jvm.bin
~~~~

To rebuild in order, run `m5_acquire.py`, `m5_fit.py`, `m5_operating_point.py`, then `m5_evaluate.py` once each with `personal`, `generic` and `negative`. Run `m5_diagnose.py`, `m5_fixed_room.py`, `m5_hand.py`, `m5_timing.py` and `m5_report.py` for the remaining ledgers. The calibration conflict tests covered separable, overlapping and incomplete labels and a proposal invalidated by an earlier cooldown.

### Open risks

No owner bundle or phone pull was present in `model/data/real/` at the final check. The app sample is a format example. Real door identity, force and hand style within a household, motion-veto sensitivity, sustained Android power, and capture-to-notification latency require field evidence. Few independent doors and a single installed bell limit generalization. Repeated audio in the long negatives limits precision on rare false alerts. The validation cut rejected all +6 dB personal knock peaks despite zero knock false alerts on the test reels. Further model selection needs separate development recordings and fresh whole-session holdouts. [Release status](../../model/STATUS.md)
