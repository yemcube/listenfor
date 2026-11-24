# M2 held-out evaluation

Balanced uses the validation-selected temporal path for knocks and temporal for doorbells. Every M2 test decision below came from the exported PCM-input graph with frozen thresholds. M1 was replayed on the identical new waveforms.

| Matched measure | Target | M1 | M2 | M2 result |
| --- | --- | --- | --- | --- |
| Knock +10 dB | ≥90% | 0/32 (0.0%) | 13/32 (40.6%) | Missed |
| Knock +5 dB | ≥70% | 0/32 (0.0%) | 10/32 (31.2%) | Missed |
| Doorbell +5 dB | ≥95% | 6/46 (13.0%) | 13/46 (28.3%) | Missed |
| False alerts | ≤0.50/h | 36/5.33 h (6.76/h) | 10/5.33 h (1.88/h) | Missed |
| Latest detected event, SNR ladder | <1.50 s | 1.73 s | 1.32 s | Met on hits |

Latency is elapsed audio from the first scheduled attack or the start of the cropped ring to the exclusive end of the alert window. Misses have no finite alert latency. The handset capture, notification and power paths remain unmeasured.

## SNR and level sweeps

Each test condition reuses one schedule per recording, including 32 knocks and 46 bells. The receiving signal loses 20 dB before mixing. SNR compares post-filter foreground and background over the same onset samples. Each clip gets one vote. Multiple source recordings can come from the same uploader or door.

| snr (dB) | M1 knock | M2 knock | M1 bell | M2 bell |
| --- | --- | --- | --- | --- |
| +20 | 0/32 (0.0%) | 18/32 (56.2%) | 12/46 (26.1%) | 19/46 (41.3%) |
| +15 | 0/32 (0.0%) | 16/32 (50.0%) | 11/46 (23.9%) | 18/46 (39.1%) |
| +10 | 0/32 (0.0%) | 13/32 (40.6%) | 7/46 (15.2%) | 17/46 (37.0%) |
| +5 | 0/32 (0.0%) | 10/32 (31.2%) | 6/46 (13.0%) | 13/46 (28.3%) |
| +0 | 1/32 (3.1%) | 6/32 (18.8%) | 4/46 (8.7%) | 6/46 (13.0%) |
| -5 | 0/32 (0.0%) | 3/32 (9.4%) | 3/46 (6.5%) | 3/46 (6.5%) |

![Recall by SNR and attenuation](plots/m2-curves.png)

The separate loss sweep keeps the filtered room path and background level fixed for each trial. Losses of 0, 10, 20, 28 and 40 dB give receiving SNRs of +30, +20, +10, +2 and −10 dB. The dry +30 dB close control below uses the direct path.

| attenuation (dB) | M1 knock | M2 knock | M1 bell | M2 bell |
| --- | --- | --- | --- | --- |
| +0 | 1/32 (3.1%) | 17/32 (53.1%) | 17/46 (37.0%) | 19/46 (41.3%) |
| +10 | 0/32 (0.0%) | 16/32 (50.0%) | 12/46 (26.1%) | 19/46 (41.3%) |
| +20 | 0/32 (0.0%) | 13/32 (40.6%) | 7/46 (15.2%) | 17/46 (37.0%) |
| +28 | 0/32 (0.0%) | 6/32 (18.8%) | 4/46 (8.7%) | 8/46 (17.4%) |
| +40 | 0/32 (0.0%) | 2/32 (6.2%) | 2/46 (4.3%) | 2/46 (4.3%) |

| Control | M1 knock | M2 knock | M1 bell | M2 bell |
| --- | --- | --- | --- | --- |
| Dry +30 dB | 0/32 (0.0%) | 20/32 (62.5%) | 21/46 (45.7%) | 16/46 (34.8%) |
| Original timing, unaltered source | 1/32 (3.1%) | 13/32 (40.6%) | 25/46 (54.3%) | 18/46 (39.1%) |
| Original timing, +5 dB noise | 0/32 (0.0%) | 13/32 (40.6%) | 11/46 (23.9%) | 20/46 (43.5%) |

Original-timing clips carry weak recording labels. In the +5 dB intact test the foreground remains continuous, with its active-sample RMS used for SNR. A correct-label alert must land inside the labeled interval or the following 480 ms. Exact first-impact latency is reported only for programmed trials.

## M1 diagnosis

At the deployed M1 cutoff, the frame stage detected 12/24 clean validation knocks. Its rise gate passed all 12 and the pair verifier retained 4. At +10 dB and 20 dB attenuation the counts were 15, 14 and 1. The verifier raises spectral similarity to the 16th power and multiplies by waveform correlation and a background penalty. Modest timbre changes sharply reduce the score. The bell frame stage caught 9/18 clean examples and its gate passed all nine. These controls locate separate recognition and verification losses. Correctly resampled loud audio alone did not restore clean recall.

![M1 frame, gate and verifier recall on validation](plots/m2-m1-diagnosis.png)

Structural transmission matters for an impact on the door itself. Savage and Fothergill measured door slams and an airborne loudspeaker between rooms and attributed 10–20 dB differences to transmission through the structure. Their source was a slam. It supplies evidence for varying the simulated path, while leaving the level of a person's knuckles at the owner's phone unknown. [Impact transmission measurements](https://www.ioa.org.uk/system/files/publications/JE%20SAVAGE%20LC%20FOTHERGILL%20REDUCTION%20OF%20NOISE%20NUISANCE%20FROM%20FOOTSTEPS%20ON%20STAIRS%20AND%20SLAMMED%20DOORS.pdf)

A fixed 0.5 diagnostic cutoff distinguishes the new model's clean signal recognition from the cost of requiring rare false alerts. These diagnostic cutoffs were specified before test.

| M2 diagnostic | Dry close knock | Dry close bell | Held-out FA/h |
| --- | --- | --- | --- |
| frame at 0.5 | 23/32 (71.9%) | 31/46 (67.4%) | 562.48 |
| mobile at 0.5 | 24/32 (75.0%) | 35/46 (76.1%) | 649.19 |
| group at 0.5 | 26/32 (81.2%) | 33/46 (71.7%) | 142.45 |
| Balanced | 20/32 (62.5%) | 16/46 (34.8%) | 1.88 |

M1 tied level loss, path filtering and a global background RMS to one distance label. Replaying the exact phone filter and nonlinear gain on the two stems showed that its nominal +5 dB knock scenes had receiving onset SNRs of +1.1 / +8.2 / +25.4 dB at the 10th / 50th / 90th percentiles. Bells measured +0.4 / +10.8 / +26.1 dB. Some trials were harsher than specified, while the median was easier. Kim measured about 21 dB across an example closed interior door with a 9.4 mm bottom opening. A knock also excites the panel itself, and rooms, gaps and background change the receiving level. The 20 dB reference is a plausible scenario. No measurement here maps 28 or 40 dB to a number of rooms. [Measured door transmission](https://www.jstage.jst.go.jp/article/jaabe/11/1/11_205/_pdf) · [M1 stem measurements](metrics/m2-m1-receiver.csv) · [Stage diagnosis](metrics/m2-diagnosis.csv)

On the unchanged M1 programmed benchmark, the old model caught 6/64 knocks at +5 dB and 2/64 at −5 dB, with 22/96 and 9/96 bells. The M2 replay on those exact WAVs follows. The original M1 negative reels and DEMAND sessions are broken out below.

| M1 programmed WAVs | M2 knock | M2 bell |
| --- | --- | --- |
| clean | 16/64 (25.0%) | 22/96 (22.9%) |
| across | 11/64 (17.2%) | 17/96 (17.7%) |
| far | 10/64 (15.6%) | 18/96 (18.8%) |
| very_far | 4/64 (6.2%) | 9/96 (9.4%) |

## False alerts and latency

| Negative material | Hours | M1 knock / bell | M2 knock / bell | M2 FA/h |
| --- | --- | --- | --- | --- |
| M1 stitched household | 2.000 | 4 / 13 | 8 / 2 | 5.00 |
| DEMAND continuous | 0.167 | 0 / 0 | 0 / 0 | 0.00 |
| New source clips | 0.580 | 0 / 9 | 0 / 0 | 0.00 |
| CHiME living room TV / video games | 2.581 | 0 / 10 | 0 / 0 | 0.00 |

The combined M2 rate was 1.88/h. Its descriptive 95% Poisson interval is 0.90–3.45/h. Reused sources in stitched audio and bursts on a single confuser violate independence. 3 alerts had an inference window crossing a source join. The ledger assigns those alerts to the source playing at the decision time.

| End-of-window cause | Hours | Knock FAs | Bell FAs | FA/h within cause |
| --- | --- | --- | --- | --- |
| surface_tap | 0.197 | 4 | 0 | 20.31 |
| footsteps | 0.282 | 2 | 0 | 7.10 |
| hammer | 0.213 | 2 | 0 | 9.39 |
| music | 0.132 | 0 | 1 | 7.55 |
| ringtone | 0.164 | 0 | 1 | 6.10 |
| DKITCHEN | 0.083 | 0 | 0 | 0.00 |
| DLIVING | 0.083 | 0 | 0 | 0.00 |
| clock | 0.095 | 0 | 0 | 0.00 |
| cupboard | 0.156 | 0 | 0 | 0.00 |
| cutlery | 0.031 | 0 | 0 | 0.00 |
| door | 0.190 | 0 | 0 | 0.00 |
| kitchen | 0.345 | 0 | 0 | 0.00 |
| other_bell | 0.165 | 0 | 0 | 0.00 |
| phone_contact | 0.172 | 0 | 0 | 0.00 |
| speech | 0.138 | 0 | 0 | 0.00 |
| television | 2.581 | 0 | 0 | 0.00 |
| typing | 0.301 | 0 | 0 | 0.00 |

| M2 latency, six SNR bins | Hits | p50 | p90 | Maximum | Hits under 1.5 s |
| --- | --- | --- | --- | --- | --- |
| knock | 66 | 0.77 | 1.14 | 1.32 | 66/66 |
| doorbell | 76 | 0.51 | 0.81 | 1.14 | 76/76 |

## Ablation and model selection

Frame uses the short-impact or tonal classifier alone. Physical adds impact pairing or tonal sustain. Mobile uses fine-tuned PANNs alone. Combined fuses the physical and mobile scores. Group adds the learned rhythm/decay verifier. Temporal adds two-hop confirmation and earlier-background contrast. Each candidate gets its own validation-calibrated thresholds. Eligible event paths were ranked by 35% +10 dB recall, 45% +5 dB recall and 20% original-timing recall per label, subject to the validation false-alert budget. The frame-only row is diagnostic. Balanced permits floor(0.25 × validation hours) false alerts per label, zero in 1.47 hours.

**Validation**

| Deployed-precision path | Knock +10 | Knock +5 | Bell +5 | FA/h |
| --- | --- | --- | --- | --- |
| M1 | 0/147 (0.0%) | 0/147 (0.0%) | 2/18 (11.1%) | 10.86 |
| frame | 3/147 (2.0%) | 2/147 (1.4%) | 0/18 (0.0%) | 0.00 |
| physical | 9/147 (6.1%) | 6/147 (4.1%) | 0/18 (0.0%) | 0.00 |
| mobile | 1/147 (0.7%) | 1/147 (0.7%) | 1/18 (5.6%) | 0.00 |
| combined | 7/147 (4.8%) | 2/147 (1.4%) | 1/18 (5.6%) | 0.00 |
| group | 16/147 (10.9%) | 10/147 (6.8%) | 3/18 (16.7%) | 0.00 |
| temporal | 44/147 (29.9%) | 27/147 (18.4%) | 5/18 (27.8%) | 0.00 |

**Held-out test**

| Deployed-precision path | Knock +10 | Knock +5 | Bell +5 | FA/h |
| --- | --- | --- | --- | --- |
| frame | 2/32 (6.2%) | 2/32 (6.2%) | 0/46 (0.0%) | 0.00 |
| physical | 7/32 (21.9%) | 4/32 (12.5%) | 0/46 (0.0%) | 1.88 |
| mobile | 2/32 (6.2%) | 2/32 (6.2%) | 4/46 (8.7%) | 0.56 |
| combined | 4/32 (12.5%) | 4/32 (12.5%) | 3/46 (6.5%) | 0.94 |
| group | 4/32 (12.5%) | 1/32 (3.1%) | 9/46 (19.6%) | 1.69 |
| temporal | 13/32 (40.6%) | 10/32 (31.2%) | 13/46 (28.3%) | 1.88 |
| Balanced | 13/32 (40.6%) | 10/32 (31.2%) | 13/46 (28.3%) | 1.88 |
| no rearm | 13/32 (40.6%) | 10/32 (31.2%) | 13/46 (28.3%) | 1.88 |
| gate bypass | 25/32 (78.1%) | 22/32 (68.8%) | 33/46 (71.7%) | 160.28 |

No rearm removes the quiet-period requirement while retaining cooldown. Gate bypass uses the semantic backbone score at the chosen numerical cutoff, or the short classifier for a physical-only selection. Similarity scores have different scales, so the independently calibrated mobile and frame rows are the fairer comparison of standalone choices.

## Runtime and field evidence

The single PCM-input flatbuffer is 9,224,684 bytes (8.80 MiB). On one i9-12900KS CPU thread, graph inference took 14.73 ms median / 16.14 ms p95 per 160 ms hop. The reference including decisions took 14.99 / 16.44 ms. No physical mid-range Android phone was connected for latency, sustained CPU or power measurements.

All ten outputs were finite on 161 reference windows, including digital silence. The largest absolute difference from the independent feature pipeline was 0.00044. Whole-graph fp16 conversion had produced nonfinite values on quiet input. The release stores only large learned kernels in fp16 and keeps spectral analysis in float32.

**Real flat.** No owner-supplied recordings were present at the final field-data check. There is no measured one-home, one-phone knock or bell result. CHiME and DEMAND contribute only negative exposure.

[M1 report](RESULTS-M1.md) · [M1 matched replay](metrics/m2-matched-m1.csv) · [M2 validation](metrics/m2-val.csv) · [M2 test events](metrics/m2-test.csv) · [False-alert timestamps](metrics/m2-test-alerts.csv) · [Runtime and parity](metrics/m2-runtime.json) · [Android contract](CONTRACT.md)
