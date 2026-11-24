# Held-out evaluation

At Balanced, contextual head + impact verification detected **8/128 far and very-far programmed knocks (6.2%)**, compared with **0/128 (0.0%)** for tuned raw YAMNet. The paired gain was 6.2 percentage points (95% uploader-cluster bootstrap interval 1.9 to 11.8). It issued **17 false alerts in 2.17 hours (7.85/h)**.

With original recording timing, the selected model detected 0/64 far and very-far knocks. The release decision for this run is in [STATUS.md](STATUS.md).

## Programmed events

Each knock bin has 64 trials from 32 source recordings. Each bell bin has 96 trials from 48 recordings. Two independent schedules or crops per source are reused across conditions. Knock trials use 2–5 placements of one extracted attack. Bell trials use a continuous excerpt. The clean bin is a close-source mix at +30 dB SNR. The across, far and very-far bins use 15, 28 and 40 dB attenuation at +20, +5 and −5 dB SNR respectively. SNR uses foreground RMS on samples above 4% of its peak and full background RMS, before the phone chain. These settings have no measured mapping to meters.

![Recall against distance simulation](plots/recall.png)

### Knock recall (%)

| Balanced, rhythm enabled | Clean | Across | Far | Very far |
|---|---|---|---|---|
| YAMNet raw | 0.0 | 0.0 | 0.0 | 0.0 |
| YAMNet + gain/related labels | 0.0 | 0.0 | 0.0 | 0.0 |
| Linear embedding head | 0.0 | 0.0 | 0.0 | 0.0 |
| Compact CNN | 3.1 | 3.1 | 0.0 | 0.0 |
| Contextual embedding head | 0.0 | 14.1 | 3.1 | 4.7 |
| Contextual head + impact verification | 14.1 | 23.4 | 9.4 | 3.1 |

### Doorbell recall (%)

| Balanced, rhythm enabled | Clean | Across | Far | Very far |
|---|---|---|---|---|
| YAMNet raw | 41.7 | 25.0 | 20.8 | 9.4 |
| YAMNet + gain/related labels | 44.8 | 18.8 | 20.8 | 9.4 |
| Linear embedding head | 47.9 | 30.2 | 22.9 | 9.4 |
| Compact CNN | 7.3 | 6.2 | 5.2 | 4.2 |
| Contextual embedding head | 44.8 | 29.2 | 18.8 | 11.5 |
| Contextual head + impact verification | 47.9 | 30.2 | 22.9 | 9.4 |

## Event stage, latency and alarm rate

Scores-only uses independently calibrated thresholds. Bypass uses the gated thresholds with all event evidence disabled, isolating the effect of enabling the stage at the same numerical setting. Gated is the deployed algorithm for that candidate. Latency is from the first injected impact or start of the cropped chime to the end of the first matching inference window. Misses are excluded from latency. A correct-label alert must fall between the annotated start and 480 ms after the foreground ends. Class-specific two-second cooldown applies throughout. Elapsed audio time excludes Android capture, inference and notification delays.

| Model | Stage | Far + very-far knock % | All bell % | False knock / bell | FA/h | Knock p50 / p90 (s) | Bell p50 / p90 (s) |
|---|---|---|---|---|---|---|---|
| B0 raw | scores | 0.0 | 26.3 | 0 / 16 | 7.38 | — | 0.86 / 1.78 |
| B0 raw | gate bypassed | 0.0 | 26.3 | 7 / 16 | 10.62 | — | 0.86 / 1.78 |
| B0 raw | gated | 0.0 | 24.2 | 3 / 14 | 7.85 | — | 0.81 / 1.63 |
| B0 matched | scores | 0.0 | 14.8 | 2 / 14 | 7.38 | — | 0.91 / 1.65 |
| B0 matched | gate bypassed | 0.0 | 25.3 | 7 / 40 | 21.69 | — | 0.81 / 1.63 |
| B0 matched | gated | 0.0 | 23.4 | 4 / 22 | 12.00 | — | 0.75 / 1.63 |
| B1 | scores | 0.0 | 21.1 | 3 / 15 | 8.31 | — | 1.02 / 1.70 |
| B1 | gate bypassed | 0.0 | 29.2 | 3 / 23 | 12.00 | — | 0.91 / 1.63 |
| B1 | gated | 0.0 | 27.6 | 3 / 13 | 7.38 | — | 0.88 / 1.63 |
| B2 | scores | 0.0 | 5.7 | 2 / 3 | 2.31 | 0.78 / 0.83 | 0.67 / 1.30 |
| B2 | gate bypassed | 0.0 | 5.7 | 2 / 3 | 2.31 | 0.78 / 0.83 | 0.67 / 1.30 |
| B2 | gated | 0.0 | 5.7 | 2 / 3 | 2.31 | 0.78 / 0.83 | 0.67 / 1.30 |
| B1 context | scores | 3.9 | 27.9 | 11 / 8 | 8.77 | 0.76 / 1.06 | 0.76 / 1.22 |
| B1 context | gate bypassed | 3.9 | 27.9 | 11 / 8 | 8.77 | 0.76 / 1.06 | 0.76 / 1.22 |
| B1 context | gated | 3.9 | 26.0 | 9 / 7 | 7.38 | 0.76 / 0.99 | 0.73 / 1.19 |
| B1 event | scores | 4.7 | 21.1 | 16 / 15 | 14.31 | 0.62 / 1.06 | 1.02 / 1.70 |
| B1 event | gate bypassed | 34.4 | 29.2 | 182 / 23 | 94.62 | 0.58 / 0.98 | 0.91 / 1.63 |
| B1 event | gated | 6.2 | 27.6 | 4 / 13 | 7.85 | 0.76 / 1.06 | 0.88 / 1.63 |

## Negative exposure and sensitivity

The stitched test uses twelve ten-minute tracks drawn from 490 held-out clips (65.8 minutes of original material). Varying gain, distant filtering and new joins extend playback to two hours. Two additional unaltered five-minute field recordings cover a kitchen and a living room. Cooldowns continue across joins. Each track starts with fresh state. The 2.17 hours contain repeated source content.

| Sensitivity | Far knock %¹ | Bell % | Stitched FAs | Field FAs | Combined FA/h | Poisson 95% interval /h |
|---|---|---|---|---|---|---|
| Low | 1.6 | 16.7 | 7 / 2.00 h | 0 / 0.17 h | 3.23 | 1.30–6.66 |
| Balanced | 6.2 | 27.6 | 17 / 2.00 h | 0 / 0.17 h | 7.85 | 4.57–12.56 |
| High | 7.0 | 34.9 | 28 / 2.00 h | 0 / 0.17 h | 12.92 | 8.59–18.68 |

¹ Far and very far combined. Poisson intervals assume independent events at a constant rate. Repeated material and clustered confusers make them descriptive. Field recordings have weak environment labels. Field alerts count as false under the assumption that no visitor arrived.

The four false knock alerts overlapped a cupboard recording (one) and a hammer recording (three). Six false bell alerts overlapped clocks, five overlapped ringtones or a ringtone join, and two overlapped slide guitar. One alarm-clock recording triggered five times. [False-alert timestamps and source IDs](metrics/false-alerts.csv)

![False alerts by sensitivity](plots/false-alerts.png)

## Original timing

The following check keeps each full held-out recording, including its original hit count, dynamics and spacing. It adds the same types of acoustic transformation and a different fixed background per source. Each cell gives knock / doorbell recall (%), over 32 / 48 recordings. Source labels are weak and include single knocks, mixed scenes and other incidental transients. A hit can be credited anywhere in the source interval plus 480 ms. This check has no verified first-impact annotations.

| Balanced, rhythm enabled | clean | across | far | very far |
|---|---|---|---|---|
| B0 raw | 6.2 / 35.4 | 0.0 / 25.0 | 0.0 / 14.6 | 0.0 / 8.3 |
| B0 matched | 6.2 / 37.5 | 0.0 / 20.8 | 0.0 / 16.7 | 0.0 / 10.4 |
| B1 | 0.0 / 47.9 | 0.0 / 25.0 | 0.0 / 18.8 | 0.0 / 12.5 |
| B2 | 6.2 / 10.4 | 9.4 / 8.3 | 0.0 / 6.2 | 0.0 / 4.2 |
| B1 context | 9.4 / 43.8 | 25.0 / 33.3 | 6.2 / 18.8 | 3.1 / 16.7 |
| B1 event | 6.2 / 47.9 | 6.2 / 25.0 | 0.0 / 18.8 | 0.0 / 12.5 |

A separate pass plays the unfiltered, unmixed source clips with one second of lead-in and tail. The per-clip outcomes appear under the native role in the event ledger.

| Native clip recall (%) | Knock | Doorbell |
|---|---|---|
| B0 raw | 9.4 | 47.9 |
| B0 matched | 9.4 | 50.0 |
| B1 | 0.0 | 54.2 |
| B2 | 3.1 | 8.3 |
| B1 context | 6.2 | 37.5 |
| B1 event | 3.1 | 54.2 |

## Model selection and interpretation

B0 raw uses Knock and the maximum of Doorbell and Ding-dong. B0 matched gives the upstream scores the same level normalization as the learned heads, with related Tap/Thump and Chime scores weighted at 0.35. B1 fits a linear 3-way head on frozen YAMNet embeddings. B2 is a separate compact log-mel CNN. B1 context learns the current embedding and its difference from a causal background embedding. B1 event fuses the two YAMNet heads for knocks and checks the timbre and waveform consistency of consecutive impacts. Its bell path uses B1. All use the same basic causal onset and tonal gates for their gated rows.

Validation uses one hour of stitched negatives. Balanced chooses the lowest per-label threshold giving zero validation false events. High allows two per label and Low halves the remaining distance from Balanced to 1. Variants and impact weights were explored on validation. Model choice weighted far knock recall 70% and all-bin bell recall 30%. The final choice and thresholds were frozen before evaluating test. Every test model uses the exported TFLite forward pass or the original YAMNet scores. There is no device-in-the-loop result.

The programmed knock test reuses one impact with gain changes. Spectral and waveform matching can benefit from this structure. The original-timing table is necessary to assess transfer. A neighboring door can have the same acoustic signature as the user's door. The short field exposure, small number of bell uploaders and absence of microphone recordings from intended handset positions limit any deployment claim.

[Validation events](metrics/val-events.csv) · [Test events](metrics/test-events.csv) · [Original timing](metrics/intact-test.csv) · [TFLite and CLI checks](metrics/verification.json)
