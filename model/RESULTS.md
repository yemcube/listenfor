# M5b · Two-tier door visits

With seat enrollment at +12 dB, 91/162 taught knocks gave at least a cue and 73/162 gave a full alert. For tones the counts were 472/516 and 451/516. Generic knocks gave 73/342 and 62/342. The shared event rearm changes a few outcomes at the frozen alert cut. Worst held-out heads-up/full rates per hour were 4.72/2.62 for taught knock, 7.09/4.72 for tone and 0/1.05 for generic. Arming a taught door, installed bell and generic knock together gave up to 11.31 heads-ups and 8.15 full alerts/h over the same 3.803 h. [Synchronized multi-route replay](metrics/m52-test-joint.csv) The development cue limit did not transfer. [Burst counts](metrics/m52-test-bursts.csv) · [Per-profile rates](metrics/m52-test-rates.csv)

| Knock visits | One burst, any / full | Two bursts, any / full | Three bursts, any / full |
|---|---:|---:|---:|
| Near +12 | 24.1% / 18.0% | 41.8% / 32.8% | 53.5% / 42.0% |
| Seat +12 | 54.6% / 45.2% | 77.5% / 69.8% | 87.4% / 81.9% |
| Near +30 | 39.6% / 30.9% | 59.0% / 48.6% | 73.1% / 62.8% |
| Seat +30 | 68.9% / 59.3% | 88.3% / 82.9% | 95.2% / 91.9% |

Each cell resamples 3,240 visits, keeping the door, path and enrollment fixed. Each burst draws a new force/pattern rendition and an 8–30 s gap. Nominal +12 jitters to 6/12/18 dB with probabilities ¼/½/¼. At the upper grid boundary nominal +30 draws +18 with probability ¼ and +30 otherwise. The 60-second deadline starts at the first physical strike or bell onset. A knock counts from its second strike, as in the frozen burst labels. Adding a lever bell before two knocks gave 96.8% full recall at seat +12. The simulation reuses recordings and one bell installation. False rates use separate continuous negatives over 3.810 h per enrollment (3.803 h for generic). [All visit counts](metrics/m52-test-visits.csv) · [Development comparison](metrics/m52-dev-visits.csv)

# M5-r2 · Knock detection at measured room levels

**Keep v5.1 experimental.** At +12 dB the selected detector heard 74/162 taught knock bursts with seat enrollment, 451/516 taught tones and 65/342 generic knocks. The worst held-out rates were 1.57, 3.94 and 1.05 false alerts/h respectively. At +30 dB, taught seat knock recall rose to 96/162. No route reached its joint recall and false-alert target. [Review handoff](../review/M5-model-r2/STATUS.md) · [Frozen design decision](../review/M5-model-r2/FREEZE.md)

![Held-out recall across all six EBR rows](plots/m51/held-out-recall.png)

### What a distant knock measured

We measured 66 attacks from five licensed recordings in three setups. Each observation uses 800 samples after an annotated attack at 16 kHz. With only the received mixture available, the estimated foreground power is the active-window power minus the median power of selected 50 ms local background windows. EBR is 10 log₁₀ of that foreground power divided by the background power. Replacing the background median with either quartile gives the sensitivity bounds in the ledger. The closer benchmark match for a burst is the union of the same attack masks. [Measurements and per-file licenses](metrics/m51-real-ebr.csv) · [Burst measurements](metrics/m51-real-burst-ebr.csv)

| Receiving position | Attacks | Individual attack EBR, min / median / max | Whole-burst EBR |
|---|---:|---|---|
| About 10 m, as described by ragamuffin | 41 | 23.5 / 29.9 / 37.2 dB | 26.2–34.3 dB across eight bursts |
| Opposite side of an office door, Paul Sinnett | 4 | 29.3 / 29.8 / 31.3 dB | 30.1 dB |
| Inside the room, away from the door, three mixed takes by EFlexTheSoundDesigner | 8, 7, 6 | Medians 12.5, 12.2, 11.4 dB. Combined range 8.6–13.2 dB | 12.5, 11.6, 11.2 dB |

![Attack-window and burst EBR in the five recordings](plots/m51/received-ebr.png)

Use **+12 dB** for the interior mixed takes and **+30 dB** for the two clearer physical perspectives. Between-strike reverberation raises the estimated background in the mixed takes. +6 dB is below every measured attack in this sample. Five selected recordings cannot establish the level a particular person barely hears in their room. The tone rows use the same nominal contrast levels for comparison. We have no corresponding measured in-room doorbell distribution. [10 m recording](https://freesound.org/s/186517/) · [Office door](https://freesound.org/s/413742/) · [Mixed take 1](https://freesound.org/s/372230/) · [Take 2](https://freesound.org/s/372231/) · [Take 3](https://freesound.org/s/372232/)

### Protocol and operating points

The development bank contains **3.126 h** of household recordings and unique read speech. Test contains **3.810 h** of different recordings, including later through-wall TV, phone contact, other doors and field audio. Generic exposure is 3.803 h after excluding genuine knocks on other doors. The prior exploratory TV sessions are a separate 1.549 h stress set. File paths and constituent source IDs were audited for overlap. The receiving paths and five background types are shared simulation conditions. Some historical material appeared in M5 round 1. [Data and provenance](DATA.md) · [Per-stream exposure](metrics/m51-negative-partition.csv)

Each source series uses its first three takes for enrollment. All renditions of a remaining take go to one partition. Each EBR has 750 development and 858 test waveforms. Near and seat enrollment replay the same query, including the identical enrollment condition on direct paths. These paired trials and repeated renditions are correlated. The set has three personal door series, one installed bell and 24 Visualfy alarms. The personal knock, personal tone and generic test denominators are 162, 516 and 342 per EBR and enrollment arm. Visualfy variants and losses are balanced across takes. The physical door and installed-bell takes cross every programmed loss. The evaluation-only alarm templates are ephemeral. Visualfy and through-wall TV positives do not choose the global weights, routes or phone defaults. [Grid](m51_grid.py) · [Trial ledger](../review/M5-model-r2/TRIALS.md)

For each score and enrollment, maximize development recall with no more than 0.2 false alerts/h. This allows zero development false alerts. The search retains the two-second refractory interval and tests all attainable positive breakpoints above the largest negative. Rates count emitted alerts. An impact burst earns credit from its second impact to 1.9 s beyond the stimulus end; tones earn credit from onset. The default route selection averages equally over licensed profile, enrollment and realistic-EBR cells. All three routes won under either individual or transferable cuts. The decision and all cuts were committed in `dae2cd1` before the held-out replay. [Selection scores](metrics/m51-selection.csv) · [Per-enrollment results](metrics/m51-all-profile-points.csv.gz)

### Comparison on the same held-out grid

Cells are recall percentages. Taught columns give near/seat. The last column gives the worst observed false alerts/h over enrollment configurations for knocks, tones and generic respectively. Every row uses its own development-calibrated profile cut. All ablations, positive-only prototypes, near/seat cuts, and counts at each EBR are available in the operating-point file. [Operating points](metrics/m51-operating-points.csv) · [Per-profile counts and hours](metrics/m51-all-profile-rates.csv.gz)

| System | Knock +12 | Tone +12 | Generic +12 | Knock +30 | Tone +30 | Generic +30 | Worst FA/h, K / T / G |
|---|---:|---:|---:|---:|---:|---:|---|
| Original v4 impact landmarks | 2.5/1.9 | -- | -- | 1.9/2.5 | -- | -- | 1.05 / -- / -- |
| v4.1, distinct onsets and soft gate | 1.9/1.2 | 74.8/83.9 | 6.7 | 1.2/2.5 | 66.5/76.2 | 21.9 | 1.31 / 4.20 / 2.10 |
| Round 1 v5, recalibrated | 3.7/9.9 | 70.5/85.7 | 3.8 | 3.7/22.8 | 71.3/87.2 | 9.6 | 3.67 / 13.91 / 2.37 |
| v5 with refitted head | 3.1/13.6 | 70.5/85.7 | 8.8 | 3.1/26.5 | 71.3/87.2 | 6.7 | 3.94 / 13.91 / 0.26 |
| YAMNet prototypes | 0.0/0.6 | 9.7/11.4 | 0.0 | 0.6/1.2 | 10.7/9.5 | 0.0 | 1.57 / 3.67 / 1.31 |
| M3 student prototypes | 0.0/0.0 | 1.9/1.7 | 0.0 | 0.0/0.0 | 4.8/4.5 | 0.0 | 1.05 / 6.04 / 0.00 |
| EfficientAT MN40 prototypes | 0.0/3.1 | 18.4/25.8 | 0.0 | 0.6/4.3 | 16.5/19.2 | 0.0 | 5.25 / 17.32 / 0.00 |
| MN40 native AudioSet logits | 0.6/0.6 | 3.5/3.5 | 0.6 | 3.1/3.1 | 7.6/7.6 | 2.3 | 1.31 / 0.79 / 1.31 |
| MN40 tiled long-context logits | 0.6/0.6 | 3.5/3.5 | 0.9 | 8.0/8.0 | 4.5/4.5 | 8.2 | 1.05 / 0.00 / 1.05 |
| MN40 supervised readout | 0.6/0.6 | 4.5/4.5 | 0.9 | 0.0/0.0 | 3.1/3.1 | 0.0 | 0.79 / 1.05 / 0.79 |
| Burst tree | 7.4/12.3 | -- | 12.6 | 11.7/16.0 | -- | 19.9 | 1.31 / -- / 0.26 |
| CNN-assisted taught knock | 13.0/40.7 | -- | -- | 30.2/65.4 | -- | -- | 1.84 / -- / -- |
| Fixed-v5 and waveform fusion | 9.3/31.5 | 77.1/90.5 | -- | 13.6/49.4 | 78.3/91.3 | -- | 4.72 / 13.91 / -- |
| Development bank and waveform fusion | 11.7/33.3 | 78.7/90.3 | -- | 14.2/49.4 | 80.2/91.5 | -- | 4.72 / 7.61 / -- |
| Selected v5.1 routes | 17.9/45.7 | 85.3/87.4 | 19.0 | 30.9/59.3 | 81.8/83.5 | 20.5 | 1.57 / 3.94 / 1.05 |

The v5 refit used 18,497 positive and 111,503 negative events with balanced batches. The best validation loss was 0.535 at epoch 9. A monotone score expansion alone preserves the ordering of events. The CNN-assisted route surpassed the selected taught-knock route on the +30 dB seat test cell. The fixed-v5 fusion also recovered more seat tones while producing 13.91 false alerts/h on its worst profile. Both were evaluated under the original freeze. The offline MN40 comparison included native, tiled long-context and supervised readouts. On the same audio the small enrolled detector recovered many events the teacher missed. The teacher results characterize these readouts and training data. They cannot establish a physical upper limit on detection. [Refit history](metrics/m51-fit.json) · [Teacher fit](metrics/m51-teacher-fit.json) · [Development ablations](../review/M5-model-r2/TRIALS.md)

### Separating threshold transfer from score overlap

![Held-out recall against worst profile false alerts per hour at +12 and +30 dB](plots/m51/selected-det.png)

The dots mark the frozen decisions. Each curve sweeps the same offset around each enrollment's own development cut. At +12 dB, respecting the observed false-alert budgets on that sweep yields at most **30.9% seat knock, 57.6% seat tone and 15.2% generic**. The gallery covers every scorer and component at 0, +3, +6, +12, +18 and +30 dB, on development and test. The separate raw-threshold curves show what one transferable cut does. [All 22 curve pages](plots/m51/README.md) · [Profile-centered DET data](metrics/m51-det.csv.gz) · [Raw-threshold DET data](metrics/m51-transfer-det.csv.gz)

**Threshold transfer failed, and the scores also overlap.** Only 1/9 taught knock configurations and 29/75 taught tone configurations met 0.2/h on the long test negatives using their individual development cuts. The mean rates were 0.76/h and 0.67/h. Generic produced four alerts in 3.803 h. Across taught configurations, surface taps caused 14 knock alerts and phone contact another seven. TV accounted for 73 tonal alerts. One physical incident can trigger several enrollments. Even zero observed alerts in 3.810 h has a one-sided 95% Poisson upper rate of 0.79/h under a stationary-rate assumption. [Chosen rates](metrics/m51-chosen-rates.csv) · [False-alert attribution](metrics/m51-chosen-alerts.csv)

A second calculation gives each enrollment advance knowledge of its test negatives. It finds the lowest threshold that satisfies its test alert budget, then credits every crossing on positive clips even if cooldown would suppress the alert. This is an **upper bound** on recall achievable by changing scalar thresholds on those frozen scores. At +12 dB all 162 taught-knock and all 516 taught-tone trials in each arm contained a candidate. Even so, the selected scores could admit at most **11/162 near and 55/162 seat knocks**, **415/516 near and 427/516 seat tones**, and **71/342 generic knocks**. At +30 dB the respective limits were 21/162, 73/162, 409/516, 418/516 and 93/342. Here the limiting evidence is score overlap with background, especially for near-trained doors and partial tones. [Independent threshold bounds](metrics/m51-threshold-ceiling.csv) · [Diagnosis by scorer, arm and EBR](metrics/m51-diagnosis.csv)

At +12 dB the seat knock upper bounds for v4.1, refitted v5, YAMNet, student and MN40 prototypes were 1.9%, 6.2%, 0.6%, 0.6% and 1.9%. Among the three offline teacher readouts, the best seat knock bound was 0.6%. Even choosing the best measured score after the fact, seat knock bounds across the six increasing EBRs were 27.8%, 32.1%, 37.0%, 43.8%, 58.0% and 66.7%. The analogous seat tone bounds were 74.4%, 79.3%, 81.8%, 87.6%, 90.7% and 92.1%. Generic bounds were 1.5%, 4.7%, 10.5%, 20.8%, 26.0% and 27.5%. None reaches the brief's target anywhere on this grid. These retrospective bounds were used only to diagnose failures.

### Patterns, calibration and latency

At +12 dB with seat teaching, the chosen knock route heard 15/27 matched triples, 4/27 two-hit bursts, 12/27 varied triples and 16/27 six-hit bursts. It heard 10/27 at 1.2 s spacing and 16/27 irregular bursts. Within-burst force variation yielded 9/45 hits. The 0, 18 and 35 dB loss cells gave 19/54, 27/54 and 28/54. Each cell fixes *received* EBR by scaling the bed, so the loss comparison also reflects coloration and candidate selection. Uniform gain changes across a whole burst are partly removed by that normalization. Independent generic hand-style probes heard 0/9 palm-on-open-door, 0/9 mixed fist/palm and 2/9 knuckle renditions at +12 dB. Each style description belongs to one source. [All strata](metrics/m51-test-strata.csv) · [Hand-style probe](metrics/m51-hand-style.csv)

At +12 dB the seat tonal route heard 123/129 single, 127/129 double and 128/129 held renditions, but only **73/129 cut-short** renditions. At +30 dB cut-short recall fell to 55/129. The installed lever contributed 54/60 seat hits at +12 and 48/60 at +30. The remainder are alarm patterns, and the synthetic held press extends part of a recorded take. Optional single-knock mode heard 0/27 near and 6/27 seat at each realistic EBR with zero false alerts in the long test. Among the 170 detected seat knock bursts across those two EBRs, the latest alert was 97 ms after the last impact. At +12 the median alert preceded the last impact by 208 ms and the 90th percentile followed it by 92 ms. These are capture-clock delays conditional on detection. [Trial-level decisions and latency](metrics/m51-chosen-trials.csv.gz)

A fresh phone enrollment uses a transferable default. At +12 dB those defaults heard 26/162 near and 57/162 seat knocks, and 385/516 near and 428/516 seat tones. At +30 dB they heard 44/162 and 84/162 knocks, and 370/516 and 409/516 tones. Worst rates were 1.05/h for knocks and 2.89/h for tones. The enrollment-specific figures above require an exact profile bound to an offline development cut. [Both policies and room-adapted recall](metrics/m51-chosen-recall.csv)

### Adaptive room threshold

We gave each enrollment the first 40% of every long recording as room evidence, then applied its fitted cut to the remaining 60% and to the held-out queries. All selected test profiles accumulated enough evidence for a GPD fit. Each suffix comparison uses the same samples with and without adaptation. Background evidence from different sources is pooled as a heterogeneous surrogate room. A live implementation updates after scoring each block. [Per-profile warmup and suffix counts](metrics/m51-cfar.csv)

| Route | Worst suffix FA/h, global → adaptive | Seat or generic recall at +12, global → adaptive |
|---|---:|---:|
| Taught knock | 2.19 → 0.87 | 45.7% → 38.3% |
| Taught tone | 4.81 → 7.00 | 87.4% → 88.0% |
| Generic | 1.31 → 0.00 | 19.0% → 0.0% |

Keep room adaptation opt-in. The nominal 0.2/h return level suppressed the generic stream and increased false alerts for several tones. On the separate previously seen TV stress set, the worst fixed profile emitted 0.65 knock alerts/h and 27.12 tonal alerts/h. [TV stress replay](metrics/m51-development-tv-audit.csv) · [Room estimator and persistence contract](CONTRACT.md)

### Engineering checks

Python and Kotlin agreed on every fixture alert sample and every final score, including irregular pushes, phone motion and warmed adaptive state. Maximum training-template difference was 1.05×10⁻¹⁵ and maximum tail-fit difference was 5.56×10⁻¹⁷. Three-take training took at most 58 ms in the final desktop JVM run. A separate replay matched 20 development trace comparisons exactly. On this host, one-minute replays extrapolated to 5.6 CPU s/audio h for generic, 12.2 with a taught knock and 50.6 with a taught tone added. The earlier v4 host benchmark reported 488 CPU s/h. Mid-range Android training time, battery drain and end-to-end notification latency remain unmeasured. [Contract and JVM command](CONTRACT.md) · [Fixtures](fixtures/v5_1/) · [Trace parity and timing](metrics/m51-reference-check.json)

The analyzer heard both synthetic knocks and one of two synthetic tones. The one-prompt app fixture had a replay miss despite the captured app reporting a hit. On the M5a emulator bundle the generic route missed all six deliberately quiet knock prompts, and the bell had insufficient teaching support for replay. The original emulator test used injected audio. The owner directory contained no bundles at handoff. [Synthetic replay](../review/M5-model-r2/synthetic/index.html) · [App sample](../review/M5-model-r2/app-sample/index.html) · [Emulator capture](../review/M5-model-r2/app-capture/index.html)

# M5 · Far-field and pattern variation

**Keep v5 experimental.** At the frozen thresholds, all three taught door profiles were silent on both the +6 dB knock trials and the long negatives. Seat enrollment helped tones substantially, but the installed bell and alarm profiles still missed the recall target. These are audio-clock results on simulated paths. No owner session or physical mid-range handset was available.

### Reproducing the reported failures in v4

In the fixed-room replay every held-out source supplied the same triple knock at both spacings. The fan recording and gain stayed fixed within a distance sweep. With near enrollment, v4 heard **9/15** triples at the taught 0.30 s spacing on the direct path, **1/15** at 1.20 s spacing on that path, and **3/15** at the taught spacing after 35 dB loss. It heard **0/15** slow triples after that loss. Median received EBR moved from +30.0 to −5.3 dB. This reproduces the two reported failures with separate recording takes. [Fixed-room trials](metrics/m5-v4-fixed-room.csv)

| Component | Counterfactual on the same held-out waveform |
|---|---|
| Rhythm offsets | At +6 dB on a direct-path slow mark646 triple, forcing G=1 gave 0.594 peak against the 0.87 cut. An oracle allowed each anchor to find its best rising frame anywhere in the known burst, giving 0.960. This upper bound can reuse a frame and is unsuitable as a detector. |
| Generic gate | On Ligidium’s +6 dB, 35 dB-loss matched triple the gate opened on 71.4% of response hops, with a 0.904 personal peak. It opened on 0% for the slow triple. Its score went from zero to 0.986 when G was forced to one. The double scored 0.915 with the actual gate. |
| Absolute RMS | For the +12 dB far Ligidium double, 57.1% of response frames cleared 0.00018 RMS. Applying another −24 dB of common recording gain kept EBR fixed and reduced that fraction to zero. With G fixed at one, the alert disappeared. |
| Tonal landmarks | On the 35 dB-loss lever-bell single, valid primary codes/frame fell from 1.68 at +12 dB to 1.43 at 0 dB. Bands/frame recovering any enrolled code, allowing a secondary query peak, fell from 1.80 to 1.51. The alarm-01 series did not show that decline. |
| Near templates | At +6 dB alarm 01 scored 0.906 on the direct path and 0.804 on the 35 dB-loss path with the same near templates. The cut was 0.84. Seat templates scored 0.990 on that same far query. |

The oracle comparisons isolate score mechanisms. G=1 also saturates the fusion term. Full continuous alert counts can move differently from peak scores when an earlier alert consumes cooldown. [v4 measurements](metrics/m5-v4-diagnosis.csv) · [Reproduction](m5_diagnose.py)

### Frozen v5 results

| Operating case | 0 dB | +3 dB | +6 dB | +12 dB | Target |
|---|---:|---:|---:|---:|---|
| Taught 2+ knocks, near | 0/270 | 0/270 | 0/270 | 0/270 | 85% at +3, 95% at ≥+6 |
| Taught 2+ knocks, seat | 0/270 | 0/270 | 0/270 | 3/270 (1.1%) | Same |
| Generic 2+ knocks | 0/345 | 1/345 | 2/345 (0.6%) | 8/345 (2.3%) | 80% at ≥+6 |
| Taught tonal, near | 38.2% | 1,404/2,772 (50.6%) | 60.0% | 66.6% | 95% at +3 |
| Taught tonal, seat | 48.3% | 1,783/2,772 (64.3%) | 76.0% | 84.3% | Same |

At +6 dB the median personal knock peak was 0.879 near and 0.887 at the seat. The respective maxima were 0.933087 and 0.953535, both below the frozen 0.953636 cut. The 24-unit generic head and the local positive/negative classifier supplied insufficient separation at the chosen validation false-alert budget. The two successful generic trials used the same source, 151088. [Personal trial ledger](metrics/m5-personal.csv) · [Generic trials](metrics/m5-generic.csv)

**Pattern variation.** At +6 dB each enrollment condition missed all 45 doubles, 90 triples and 45 trials each with four, five and six impacts. Per enrollment the 0.10, 0.30, 0.65 and 1.20 s gaps and irregular gaps had 45, 90, 45, 45 and 45 trials respectively, all missed. The optional single mode missed 45/45 at each EBR and enrollment condition. Over +6 and +12 dB the taught pattern scored 0/90 in each condition. Other patterns scored 0/450 near and 3/450 at the seat. A nominal drop of zero cannot establish rhythm invariance with this recall. The generic auxiliary fist/palm, palm-strike and knuckle recordings each scored 0/9 at +6 dB. Hand styles within a single taught series lack labels. [Recall by count, spacing, force, path loss, EBR, background, profile and enrollment](metrics/m5-recall.csv) · [Hand-style trials](metrics/m5-hand-style.csv)

| Tonal response at +3 dB | Near enrollment | Seat enrollment |
|---|---:|---:|
| Single press | 383/747 (51.3%) | 479/747 (64.1%) |
| Double press | 388/675 (57.5%) | 501/675 (74.2%) |
| Held approximation | 348/675 (51.6%) | 444/675 (65.8%) |
| Cut short | 285/675 (42.2%) | 359/675 (53.2%) |
| Installed lever bell alone, all variants | 22/108 (20.4%) | 69/108 (63.9%) |

At +3 dB, near/seat tone hits by path loss were 578/578 at 0 dB, 408/601 at 18 dB and 418/604 at 35 dB, each out of 924. At zero loss both arms intentionally reuse the near profile. The +3 and +6 dB knock recall was zero at every distance. The benchmark varies absolute signal gain independently of EBR. Each query reuses its path and noise segment across EBR settings. [Full stratification](metrics/m5-recall.csv)

### False alerts and latency

Each of 84 personal enrollments heard **5.3595 h**. All nine knock enrollments recorded zero alerts. All three mechanical-bell enrollments exceeded 0.2/h, with 23, 30 and 30 alerts (4.29, 5.60 and 5.60/h). Of 72 Visualfy enrollments, 53 met the point target. The worst recorded 81 alerts (15.11/h). **62/84** personal enrollments met the per-profile false-alert target. Generic knock emitted **9 alerts (1.68/h)** against a target of ≤0.5/h. A zero count in this duration has a one-sided 95% Poisson upper bound of 0.56/h even under a constant-rate assumption. Stitched audio and reused clips further limit inference about a home. [Per-profile counts and rates](metrics/m5-rates.csv) · [Every continuous stream](metrics/m5-negative.csv)

The three successful taught knock queries alerted 0.325–2.137 s **before** the last impact. Among generic hits, the latest alert came 72 ms after the last impact. Among tonal hits, the latest came 1.378 s after the end of the foreground. These successful trials satisfy the 1.5 s audio-clock goal. Most knock trials had no notification, and no handset end-to-end latency was measured.

### Protocol, runtime and field evidence

Generic fitting used 4,065 matched impacts from the M2 train scenes and 28,658 negative impact candidates. A fixed 100-epoch training budget stopped the MLP optimizer before convergence. Threshold selection used one hour of validation negatives, two train-source personal profiles, the upper validation score and declared floors. We froze the operating point before scoring M5 queries. The three personal knock series provided 15 held-out takes, the installed bell provided nine, and Visualfy provided 888. Each unique source is repeated across controlled conditions. Hit eligibility starts at the second impact for a default burst, the single impact for optional singles, and the first foreground sample for a tone. It ends 1.9 s after the stimulus end, clipped to available audio. Each trial starts a fresh capture. Negative state continues across input blocks within each recorded stream. [Source and split details](DATA.md) · [Benchmark](m5_evaluate.py) · [Metric aggregation](m5_report.py)

On one i9-12900KS, replaying the same minute with generic knock and one taught knock profile consumed a median 8.141 CPU seconds for v4 and 0.281 for v5. That projects to **488 versus 16.9 CPU seconds per audio hour** (29× difference). V4 used batched overlapping windows and v5 received 160 ms pushes. Across the longer corpus, v5 emitted 50,148 impact and 124,926 tone candidates in 5.3595 h. This comparison excludes a separate legacy generic doorbell stream, Android capture, UI, wakeups and radio power. It provides a compute estimate only. [Timing measurements](metrics/m5-timing.json) · [Candidate exposure](metrics/m5-compute.json)

The two runtime JSON assets total less than 44 kB before compression. The phone trainer uses a deterministic logistic fit and an event extractor written in Kotlin. Three-shot training on four JVM fixture runs took **29–125 ms** on the host. The maximum absolute difference from Python across weights, spectral prototypes and peak codes was **5.33×10⁻¹⁵**. Two seeds were tested, including room audio, labelled feedback and a Room check confuser. Python training on the 84 benchmark enrollments took 0.040 s median, 0.063 s p95, 2.91 s maximum including first compilation. The physical mid-range Android target of 15 s and battery drain remain unverified. [Kotlin verification entry point](reference/v5/kotlin/TrainerParity.kt) · [Python enrollment timings](metrics/m5-training-time.csv)

The synthetic format-v1 Room check replay heard all four prompted responses and stayed silent on the quiet and handling windows. Removing motion produced an extra taught-door alert at sample 114592. The separate M5a sample has a logged app alert on its double knock. V4 Balanced replay and the v5 generic head both missed it. Its single prompt cannot calibrate a threshold. Both reports include the original app result, independent replays, per-prompt images and EBR estimates. No owner audio was present in the final field-data check. [Synthetic report](../review/M5-model/synthetic-roomcheck/index.html) · [M5a sample report](../review/M5-model/app-sample/index.html)

# M4 household sound profiles

At +5 dB the personal matcher found 847 of 888 held-out Visualfy alarms, 10 of 12 installed-bell takes and 3 of 4 knock takes. The targets are ≥95% different-take recall and ≤0.2 false alerts per hour for each taught sound. Of 24 alarm patterns, 21 met both. The bell and knock series missed the recall target. [Per-take scores, enrollment IDs and per-profile alert counts](metrics/m4-personal.json)

| Three-example enrollment | Held-out recall at +5 dB | False alerts summed across enrollments | Mean false alerts/h per enrollment | Worst enrollment, false alerts/h |
|---|---:|---:|---:|---:|
| Installed lever bell, 12 rotations | 10/12 (83.3%) | 9 | 0.141 | 0.375 |
| Same-door knocks, 4 rotations | 3/4 (75.0%) | 3 | 0.141 | 0.188 |
| Visualfy, 24 alarm patterns | 847/888 (95.4%) | 10 | 0.078 | 1.126 |

Each enrollment heard the same 5.328 h of held-out negative recordings from the M3 test cache. The rate counts personal alert onsets after cooldown and rearm. The denominator for the mean is the number of enrollments times 5.328 h. One false alert in this test amounts to 0.188/h. The table covers one bell installation and one knock series, so it cannot establish performance across homes.

For the M3 installed bell and the four mark646 knock takes, each rotation enrolled the next three takes cyclically and queried the excluded take. The query used the M3 receiver simulation with 20 dB attenuation and +5 dB SNR. Bell takes 196370 and 196375 and knock take 209223 were missed. The enrollment tested on bell take 196375 also fired twice on the long negatives.

For each Visualfy pattern, the first three sorted takes formed the profile. Each of the remaining 37 takes was mixed with DEMAND living-room noise at +5 dB clip RMS. Patterns 17 and 23 had recall of 5/37 and 32/37. Patterns 15 and 23 produced six and three background false alerts respectively. Testing each query against all 23 *other* alarm identities also produced a wrong-profile alert in 207/20,424 comparisons (1.01%). These are counts per competing query. Pattern 24 alone fired on 49 competing queries.

The shipped cuts are 0.84 for tones and 0.87 for knocks. Design and threshold comparisons used this benchmark before the final run. These are development estimates. The M3 embedding prototype produced 14.09 false alerts/h under its own evaluation. M4 uses independent profile alert streams and a different enrollment protocol. This evaluation used no negative feedback and no owner recordings. [Reproduction script](m4_evaluate.py) · [Scoring contract](CONTRACT.md) · [Source and license notes](DATA.md)

# M3 held-out evaluation

| Balanced operating point | Target | M1 | M2 | M3 |
|---|---|---|---|---|
| Knock +10 dB | ≥90% | 0/17 (0.0%) | 8/17 (47.1%) | 8/17 (47.1%) |
| Knock +5 dB | ≥70% | 0/17 (0.0%) | 5/17 (29.4%) | 5/17 (29.4%) |
| Doorbell +5 dB | ≥95% | 2/23 (8.7%) | 3/23 (13.0%) | 5/23 (21.7%) |
| False alerts / hour | ≤0.50 | 6.76 (36/5.33 h) | 1.88 (10/5.33 h) | 0.75 (4/5.33 h) |
| Latest curated ladder hit | <1.50 s | 1.73 s | 0.99 s | 0.97 s |

M2 dry knock recall moves from 20/32 (62.5%) on raw positives to 12/17 (70.6%) on curated trials. Its dry bell recall moves from 16/46 (34.8%) to 5/23 (21.7%). Weak labels and duplicate edits distort the former benchmark. Genuine installed bells and verified knocks still produce misses on dry audio.

## Source audit and matched SNR ladder

The source review rejected 9/32 knock and 23/46 bell recordings. Six more otherwise accepted knock schedules contain a second door. Each strict trial uses one accepted source, one vote per SNR. Twelve of the 23 retained bells are takes of one lever bell. The number of independent installations is smaller than the number of files. [Per-source audit](m3-door-audit.csv) · [Licenses and inclusion criteria](DATA.md)

| M2 dry stage | Curated knock | Curated bell | FA/h |
|---|---|---|---|
| frame at 0.5 | 12/17 (70.6%) | 10/23 (43.5%) | 562.48 |
| mobile at 0.5 | 14/17 (82.4%) | 16/23 (69.6%) | 649.19 |
| Balanced | 12/17 (70.6%) | 5/23 (21.7%) | 1.88 |

On genuine clean bells the semantic stage sees more rings at 0.5 than Balanced can retain under false-alert control. Curating the labels alone cannot resolve this precision–recall tradeoff.

### Raw positives

| Condition (dB) | Event | M1 | M2 | Small student | M3 |
|---|---|---|---|---|---|
| dry | knock | 0/32 (0.0%) | 20/32 (62.5%) | 14/32 (43.8%) | 21/32 (65.6%) |
| dry | doorbell | 21/46 (45.7%) | 16/46 (34.8%) | 17/46 (37.0%) | 20/46 (43.5%) |
| 20 | knock | 0/32 (0.0%) | 18/32 (56.2%) | 13/32 (40.6%) | 24/32 (75.0%) |
| 20 | doorbell | 12/46 (26.1%) | 19/46 (41.3%) | 21/46 (45.7%) | 26/46 (56.5%) |
| 15 | knock | 0/32 (0.0%) | 16/32 (50.0%) | 8/32 (25.0%) | 18/32 (56.2%) |
| 15 | doorbell | 11/46 (23.9%) | 18/46 (39.1%) | 19/46 (41.3%) | 27/46 (58.7%) |
| 10 | knock | 0/32 (0.0%) | 13/32 (40.6%) | 7/32 (21.9%) | 15/32 (46.9%) |
| 10 | doorbell | 7/46 (15.2%) | 17/46 (37.0%) | 16/46 (34.8%) | 24/46 (52.2%) |
| 5 | knock | 0/32 (0.0%) | 10/32 (31.2%) | 2/32 (6.2%) | 10/32 (31.2%) |
| 5 | doorbell | 6/46 (13.0%) | 13/46 (28.3%) | 14/46 (30.4%) | 19/46 (41.3%) |
| 0 | knock | 1/32 (3.1%) | 6/32 (18.8%) | 1/32 (3.1%) | 6/32 (18.8%) |
| 0 | doorbell | 4/46 (8.7%) | 6/46 (13.0%) | 6/46 (13.0%) | 16/46 (34.8%) |
| -5 | knock | 0/32 (0.0%) | 3/32 (9.4%) | 1/32 (3.1%) | 4/32 (12.5%) |
| -5 | doorbell | 3/46 (6.5%) | 3/46 (6.5%) | 4/46 (8.7%) | 9/46 (19.6%) |

### Curated positives

| Condition (dB) | Event | M1 | M2 | Small student | M3 |
|---|---|---|---|---|---|
| dry | knock | 0/17 (0.0%) | 12/17 (70.6%) | 8/17 (47.1%) | 13/17 (76.5%) |
| dry | doorbell | 6/23 (26.1%) | 5/23 (21.7%) | 5/23 (21.7%) | 5/23 (21.7%) |
| 20 | knock | 0/17 (0.0%) | 11/17 (64.7%) | 9/17 (52.9%) | 14/17 (82.4%) |
| 20 | doorbell | 4/23 (17.4%) | 5/23 (21.7%) | 5/23 (21.7%) | 9/23 (39.1%) |
| 15 | knock | 0/17 (0.0%) | 10/17 (58.8%) | 5/17 (29.4%) | 11/17 (64.7%) |
| 15 | doorbell | 3/23 (13.0%) | 5/23 (21.7%) | 5/23 (21.7%) | 9/23 (39.1%) |
| 10 | knock | 0/17 (0.0%) | 8/17 (47.1%) | 3/17 (17.6%) | 8/17 (47.1%) |
| 10 | doorbell | 2/23 (8.7%) | 4/23 (17.4%) | 4/23 (17.4%) | 8/23 (34.8%) |
| 5 | knock | 0/17 (0.0%) | 5/17 (29.4%) | 0/17 (0.0%) | 5/17 (29.4%) |
| 5 | doorbell | 2/23 (8.7%) | 3/23 (13.0%) | 3/23 (13.0%) | 5/23 (21.7%) |
| 0 | knock | 1/17 (5.9%) | 2/17 (11.8%) | 0/17 (0.0%) | 2/17 (11.8%) |
| 0 | doorbell | 1/23 (4.3%) | 1/23 (4.3%) | 0/23 (0.0%) | 4/23 (17.4%) |
| -5 | knock | 0/17 (0.0%) | 1/17 (5.9%) | 0/17 (0.0%) | 2/17 (11.8%) |
| -5 | doorbell | 1/23 (4.3%) | 0/23 (0.0%) | 0/23 (0.0%) | 2/23 (8.7%) |

Dry uses the direct path at +30 dB. The six noisy conditions use the same M2 schedule and receiving-path simulation with 20 dB source attenuation. The correct class must alert from the first attack through 480 ms beyond the labeled end. The full streams run causally from startup with cooldown and quiet rearm. [Matched counts](metrics/m3-recall.csv) · [M1 events](metrics/m2-matched-m1.csv) · [M2 events](metrics/m2-test.csv) · [M3 events](metrics/m3-test.csv)

### Dependence on one installation

| Generic bell +5 dB | M1 | M2 | M3 |
|---|---|---|---|
| 1890-house lever bell | 0/12 (0.0%) | 0/12 (0.0%) | 1/12 (8.3%) |
| Other curated bell recordings | 2/11 (18.2%) | 3/11 (27.3%) | 4/11 (36.4%) |

### Original recording timing

Each source plays through with its own timing. All 23 accepted knock recordings qualify here, including six whose programmed schedules borrowed hits.

| Event | Population | M1 | M2 | Small student | M3 |
|---|---|---|---|---|---|
| knock | raw | 1/32 (3.1%) | 13/32 (40.6%) | 10/32 (31.2%) | 15/32 (46.9%) |
| knock | accepted sources | 1/23 (4.3%) | 12/23 (52.2%) | 10/23 (43.5%) | 13/23 (56.5%) |
| doorbell | raw | 25/46 (54.3%) | 18/46 (39.1%) | 12/46 (26.1%) | 14/46 (30.4%) |
| doorbell | accepted sources | 5/23 (21.7%) | 3/23 (13.0%) | 3/23 (13.0%) | 4/23 (17.4%) |

## Zero-shot teachers

| Model / context | Dry knock | Dry bell | +10 knock | +10 bell | +5 knock | +5 bell |
|---|---|---|---|---|---|---|
| Cnn14-10s | 11/17 | 14/23 | 2/17 | 6/23 | 2/17 | 4/23 |
| Cnn14 | 11/17 | 15/23 | 2/17 | 7/23 | 2/17 | 4/23 |
| dymn10_as-10s | 11/17 | 16/23 | 5/17 | 2/23 | 3/17 | 1/23 |
| dymn10_as | 1/17 | 4/23 | 0/17 | 0/23 | 0/17 | 0/23 |
| mn10_as-10s | 11/17 | 11/23 | 4/17 | 2/23 | 4/17 | 1/23 |
| mn10_as | 0/17 | 0/23 | 0/17 | 1/23 | 0/17 | 1/23 |
| mn20_as-10s | 12/17 | 11/23 | 4/17 | 4/23 | 3/17 | 1/23 |
| mn20_as | 13/17 | 7/23 | 9/17 | 0/23 | 6/17 | 0/23 |
| MobileNetV2-10s | 10/17 | 15/23 | 4/17 | 10/23 | 3/17 | 4/23 |
| MobileNetV2 | 12/17 | 14/23 | 5/17 | 7/23 | 3/17 | 4/23 |
| YAMNet | 6/17 | 4/23 | 1/17 | 3/23 | 1/17 | 2/23 |

Cells count crops placing Knock, or the better of Doorbell and Ding-dong, in the top five AudioSet classes. Each pretrained tagger receives the same two-second clip beginning 200 ms before the scheduled attack (clamped at file boundaries). Audio is resampled from the 16 kHz benchmark. The 10s control tiles that identical clip five times to match AudioSet training context. MN10 saturates on short inputs. YAMNet uses its native 15,600-sample windows and max-pools four overlapping positions. These are oracle-localized tagging probes. The streaming detector must also localize the event and reject hours of confusers. The per-model ledgers include segment offsets and separate class probabilities for Knock, Doorbell, Ding-dong, Door, Tap, Wood, Chime, Buzzer and Ding. [Raw and curated class ranks, mean probabilities and 0.10 cutoff for every SNR](metrics/m3-zero-shot.csv)

## Distillation and ablations

EfficientAT MN20 supplied temperature-2 targets for 1,806 clean training sources. The 64-dimensional student learns the 527-way soft target on matched-source noisy windows alongside a three-class hard-label loss. It receives 9,414 household windows with only the soft loss. Source-level pairing preserves source identity but does not guarantee the exact same attack. Validation compared the student, adapted PANNs MobileNetV1 and a 50/50 probability blend. The blend won for both labels before final graph calibration. The compact-only test was inspected before this second validation comparison, so a fresh external or field holdout matters for shipping. [Validation selection](metrics/m3-validation-fusion.csv) · [Small student test](metrics/m3-compact-test.csv)

On all 51,620 validation windows, the final graph's three class probabilities exactly matched the arithmetic mean of the two separately exported networks. Its seven acoustic and group outputs exactly matched the corresponding v2 outputs.

Every ablation below receives its own validation threshold with the same false-alert budget. Physical uses impact pairing or tonal support alone. Mobile uses the averaged semantic probabilities. Semantic temporal adds temporal confirmation to that semantic score. Group fuses the impact or tonal evidence, semantic evidence and group verifier. Temporal adds background contrast and confirmation to group.

| Path | Knock +10 | Knock +5 | Bell +5 | FA/h |
|---|---|---|---|---|
| physical | 2/17 (11.8%) | 0/17 (0.0%) | 0/23 (0.0%) | 1.88 |
| mobile | 0/17 (0.0%) | 0/17 (0.0%) | 2/23 (8.7%) | 0.19 |
| semantic temporal | 3/17 (17.6%) | 2/17 (11.8%) | 7/23 (30.4%) | 0.75 |
| group | 2/17 (11.8%) | 0/17 (0.0%) | 1/23 (4.3%) | 1.13 |
| temporal without physical | 5/17 (29.4%) | 3/17 (17.6%) | 4/23 (17.4%) | 0.94 |
| temporal without group | 11/17 (64.7%) | 7/17 (41.2%) | 5/23 (21.7%) | 1.31 |
| temporal | 8/17 (47.1%) | 5/17 (29.4%) | 5/23 (21.7%) | 0.75 |
| Balanced | 8/17 (47.1%) | 5/17 (29.4%) | 5/23 (21.7%) | 0.75 |

Removing physical evidence drops the explicit impact pair or tonal-sustain factor while retaining the learned group verifier. Removing the group verifier retains the explicit physical and semantic factors. Both use geometric means and keep the same causal history. [Independent cuts and held-out ablations](metrics/m3-ablations.csv)

## Negative exposure and latency

The final graph produced 4 false alerts in 5.328 hours (0.75/h, descriptive 95% Poisson interval 0.20–1.92/h). Reused snippets and bursts within a home limit the independence assumption. [Alert source and timestamp ledger](metrics/m3-test-alerts.csv)

| Negative material | Hours | Knock FAs | Bell FAs |
|---|---|---|---|
| reel | 2.000 | 2 | 2 |
| field | 0.167 | 0 | 0 |
| extra | 0.580 | 0 | 0 |
| tv | 2.581 | 0 | 0 |

| Alert class | Source at decision time | Alerts |
|---|---|---|
| doorbell | ringtone | 1 |
| knock | hammer | 1 |
| doorbell | music | 1 |
| knock | footsteps | 1 |

| Curated ladder | Hits | Misses | Median | p95 | Max | Hits <1.5 s |
|---|---|---|---|---|---|---|
| knock | 42 | 60 | 0.68 s | 0.84 s | 0.97 s | 42 |
| doorbell | 37 | 101 | 0.56 s | 0.81 s | 0.81 s | 37 |

Latency begins at the scheduled first impact and ends at the exclusive window end. Missed events have no finite latency. Notification delivery and handset capture add unmeasured time.

## Same-door enrollment and wrong-alert feedback

| Query | Shots | Profile | +10 dB | +5 dB | 0 dB | Mean FA/h (range) | No updates |
|---|---|---|---|---|---|---|---|
| knock | 0 | generic | 3/4 (75.0%) | 2/4 (50.0%) | 2/4 (50.0%) | 0.75 (0.75–0.75) | 0 |
| knock | 1 | teach | 3/4 (75.0%) | 3/4 (75.0%) | 3/4 (75.0%) | 40.35 (30.03–48.23) | 0 |
| knock | 3 | teach | 3/4 (75.0%) | 3/4 (75.0%) | 3/4 (75.0%) | 49.08 (47.11–50.86) | 0 |
| knock | 1 | reviewed | 3/4 (75.0%) | 2/4 (50.0%) | 2/4 (50.0%) | 0.56 (0.56–0.56) | 4 |
| knock | 3 | reviewed | 3/4 (75.0%) | 2/4 (50.0%) | 2/4 (50.0%) | 0.56 (0.56–0.56) | 4 |
| doorbell | 0 | generic | 7/12 (58.3%) | 5/12 (41.7%) | 1/12 (8.3%) | 0.75 (0.75–0.75) | 0 |
| doorbell | 1 | teach | 7/12 (58.3%) | 5/12 (41.7%) | 1/12 (8.3%) | 14.09 (3.38–36.41) | 0 |
| doorbell | 3 | teach | 7/12 (58.3%) | 5/12 (41.7%) | 1/12 (8.3%) | 21.40 (7.69–37.91) | 0 |
| doorbell | 1 | reviewed | 7/12 (58.3%) | 4/12 (33.3%) | 1/12 (8.3%) | 0.75 (0.75–0.75) | 12 |
| doorbell | 3 | reviewed | 7/12 (58.3%) | 4/12 (33.3%) | 1/12 (8.3%) | 0.75 (0.75–0.75) | 12 |

Each query is a different unmodified source take embedded in a receiving-room mixture. The next one or three recordings in cyclic order provide clean enrollment. Queries retain original timing and use no donor hits. The knock series has four takes and the old-house mechanical bell has twelve. Each profile is replayed on the same 5.33 hours of negatives. The table averages the rates across profiles without counting the repeated audio as additional independent hours. Reviewed profiles receive up to five simulated No responses on true false alerts in separate validation streams, at most one per stream, before frozen testing. Generic refers to these same query mixtures. [Per-query hits and latency](metrics/m3-personal-events.csv) · [Per-profile exposure and feedback timing](metrics/m3-personal-exposure.csv)

All enrollment and query recordings have distinct source hashes. The largest absolute lag-aligned full-waveform correlation between two source takes was 0.601 for the lever bell and 0.286 for the knock series. [Pairwise checks](metrics/m3-personal-pairs.csv)

## External and owner audio

| Independent external slice | Dry knock | Negative hours | FAs | FA/h |
|---|---|---|---|---|
| ESC-50 | 9/14 (64.3%) | 0.085 | 0 | 0.00 |
| Visualfy | — | 0.444 | 0 | 0.00 |
| AID | — | 0.383 | 1 | 2.61 |

On the same 14 independent ESC-50 knock clips, M1 detected 2/14 (14.3%) and M2 detected 8/14 (57.1%). [Baseline events](metrics/m3-esc-baselines.csv)

Across all 40 ESC-50 knock clips, including known uploader/source overlap, recall was 25/40 (62.5%). The independent slice above is the appropriate generalization check. Negatives are concatenated in category order and carry cooldown across joins.

Visualfy's anonymous pattern test gives 879/888 (99.0%) with one example and 881/888 (99.2%) with three, using personal matching alone on dry clips. All 24 alarm identities contribute 37 queries. A pattern match cannot establish that the source is a home doorbell. [External stream ledger](metrics/m3-external-events.csv) · [Pattern trials](metrics/m3-visualfy-patterns.csv)

| Shots | Same pattern recall | Wrong pattern alerted | Mean unwanted FA/h per profile |
|---|---|---|---|
| 1 | 879/888 (99.0%) | 1562/20424 (7.6%) | 6.09 |
| 3 | 881/888 (99.2%) | 1663/20424 (8.1%) | 6.66 |

Wrong-pattern trials present the other 23 alarm identities to the enrolled profile. The unwanted rate uses the same 0.444 hours for each profile and the shared alert state machine. [Specificity ledger](metrics/m3-visualfy-specificity.csv)

The final scan found zero files in data/real/. No Real flat recall, false-alert exposure or end-to-end phone latency can be estimated.

## Runtime and release decision

The hybrid graph occupies 9,376,948 bytes (8.94 MiB). On one i9-12900KS CPU thread, LiteRT took 18.54 ms median and 32.98 ms p95 per 160 ms hop, averaging 17.50 ms of thread CPU. The standalone student with the acoustic heads occupies 745,720 bytes and took 5.79 ms median, 13.51 ms p95. The hybrid matched eager outputs within 0.00078 for scores and 0.00033 for embeddings on 108 windows including silence. No physical mid-range Android handset was available. Sustained handset time, power and capture-to-notification delay remain unmeasured.

**Keep v3 in opt-in field testing and retain the current app default.** The hybrid reduced generic false alerts while missing the recall and false-alert targets. On the same twelve bell takes, one Teach example delivered the same +5 dB hit count as the generic detector and raised the false-alert rate. Reviewed profiles traded additional recall for fewer alerts. [V3 contract](CONTRACT.md) · [Runtime and digest](metrics/m3-runtime.json) · [M2 report](RESULTS-M2.md) · [M1 report](RESULTS-M1.md)
