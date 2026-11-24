# M5 model round 2 handoff

**Hold v5.1 from default release.** Seat enrollment helped the detector recognize a door, particularly at higher event-to-background ratios. It still missed more than half the knock bursts at +12 dB. Partial bell presses and false alerts in household audio also missed the release targets.

| Held-out case | +12 dB | +30 dB | Worst false alerts/h | Target |
|---|---:|---:|---:|---|
| Taught knocks, near / seat | 17.9% / 45.7% | 30.9% / 59.3% | 1.57 | ≥95%, ≤0.2/h for each profile |
| Taught tones, near / seat | 85.3% / 87.4% | 81.8% / 83.5% | 3.94 | ≥95%, ≤0.2/h for each profile |
| Generic knock | 19.0% | 20.5% | 1.05 | ≥80%, ≤0.5/h |

These are the results with development-calibrated enrollments. A new phone-only enrollment has a transferable default. With that default the +12 dB seat figures were 35.2% for knocks and 82.9% for tones. The denominator per EBR was 162 personal knock bursts per enrollment arm, 516 tones per arm and 342 generic knocks. Only 1 of 9 taught knock configurations and 29 of 75 taught tone configurations met the observed false-alert limit with individual cuts. [Full comparison and error analysis](../../model/RESULTS.md) · [Per-enrollment rates](../../model/metrics/m51-chosen-rates.csv)

### Why these levels and models

A recording made approximately 10 m from the door had a median attack EBR of +29.9 dB. The opposite side of an office door measured +29.8 dB. Three mixed recordings made inside a room had medians of +11.4 to +12.5 dB. That evidence motivated the +12 and +30 rows before test. +6 dB is a useful quieter stress case. The owner's barely audible level is still unknown. [Received-level plot](../../model/plots/m51/received-ebr.png) · [Source licenses and measurements](../../model/metrics/m51-real-ebr.csv)

For taught knocks, the winning route looks for two impacts that resemble the examples in both waveform and spectrum, then uses a learned transient classifier to reject confusers. Tones combine the old pitch landmarks with waveform agreement. Generic knocks use the transient classifier alone. These routes had the highest development recall among the portable candidates under the false-alert constraint. The choices and cuts were committed before held-out scoring. [Freeze](FREEZE.md) · [Iteration ledger and reproduction](TRIALS.md)

![Recall versus worst false alerts per hour for the three selected routes](../../model/plots/m51/selected-det.png)

A lower cut catches more knocks and admits more surface taps, phone handling and footsteps. Even granting a perfect choice of separate scalar cuts from the test negatives and ignoring cooldown on positives, the +12 dB ceilings were **34.0% seat knock, 82.8% seat tone and 20.8% generic** for the selected streams. All seat knock trials had a candidate. Score overlap limits what calibration can recover. Among cut-short seat tones the frozen system heard 73/129 at +12 and 55/129 at +30. The suite includes every component at all six EBRs and both enrollment positions. [Full DET gallery](../../model/plots/m51/README.md) · [Threshold ceilings](../../model/metrics/m51-threshold-ceiling.csv)

### What to port

For an experimental build, use the Kotlin trainer, streaming detector, landmark scorer, shared FFT and the two JSON assets. They total 262,160 bytes for the two assets. Bind the selected cut to the exact enrollment. Preserve the capture clock and motion veto. Keep optional single-knock mode explicit. The fixture checks trained templates, per-hop scores, alert times, motion and warmed room state. The final JVM matched every alert and score. The Python reference also matched 20 benchmark trace comparisons exactly. [Contract](../../model/CONTRACT.md) · [Kotlin sources](../../model/reference/v5_1/kotlin/) · [Parity fixtures](../../model/fixtures/v5_1/) · [Analyzer](../../model/tools/analyze_room_check.py)

Keep adaptive room thresholds opt-in. The implementation stores 30-second score maxima and partial-block state per room, route and profile. On the held-out suffixes the worst knock rate fell from 2.19 to 0.87/h, but the worst tone rate rose from 4.81 to 7.00/h. Generic adaptation produced zero positives and zero suffix alerts. [Matched suffix comparisons](../../model/metrics/m51-cfar.csv)

The analyzer also completed the full 3.126 h development calibration on the synthetic enrollment. Its bound cuts were 0.506517 for the taught knock and 0.673474 for the tone. Replaying the same session preserved its accumulated quiet exposure exactly. Supplying a different room identity started separate histories.

### What remains unverified

The model was tested on held-out source takes and 3.810 h of negative audio. The three door series, shared simulated paths, synthetic partial presses and repeated renditions limit generalization. Desktop timings establish reference parity and cost. Physical handset power and owner-room sensitivity remain open. The owner bundle directory was empty at handoff. On the M5a emulator capture, v5.1 missed the six knock prompts and lacked enough bell examples to train. The synthetic fixture heard both taught knocks and one of two tones. [Emulator replay](app-capture/index.html) · [Synthetic replay](synthetic/index.html) · [One-prompt app fixture](app-sample/index.html)

