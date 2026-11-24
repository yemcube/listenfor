# Android streaming contract v4 · personal profiles

The generic knock and doorbell streams still follow v2. V4 adds one independent, named stream per enrolled household sound. A profile has a type (tonal or knock), three positive WAVs and up to five event-aligned negative WAVs. Enrollment is explicit. The active profile list survives process death. Rebuild fingerprints from the original 16 kHz mono PCM16 WAVs. Divide signed samples by 32768. [Python reference](reference/listener_v4.py) · [Android port](../app/src/main/java/com/littyl/listenfor/PersonalMatcher.kt)

### Analysis and enrollment

Use 512-sample symmetric Hann windows at 320-sample strides and squared unnormalized real FFT magnitudes. RMS uses the unwindowed samples. Define total power as the sum of bins 2 through 223, floored at 1e−18 for division. The dominant peak is the strongest local maximum in bins 4 through 223. Require a strict rise on the left and a non-strict fall on the right. Break ties towards the lower frequency. Concentration is the dominant peak power divided by total power.

Within each half-open band bounded by [4,16,32,64,128,224], retain the strongest local peak above 12% of band power and 0.1% of total power. A query can also offer the second strongest local peak when it exceeds 6% of band power and 0.03% of total power. For a valid peak at bin k, take the natural logs L, M, R of its left, middle and right powers, floored at 1e−24. The fractional shift is 0.5(L−R)/min(L−2M+R,−1e−12), clipped to ±0.5. Encode the peak as floor(8(k+shift)+0.5). Zero means absent. For resonance, sum power in the eight bands bounded by [2,5,9,16,28,48,80,128,224]. The feature in each band is the square root of its fraction of total power.

Right-pad short enrollment clips to 11,712 samples. Compute E(s), the sum of squared RMS over 36 frames from start s. For a single section choose the earliest maximum E. For tonal takes with room for two sections, choose the earliest maximum of min(E(s), E(s+32)). Use the two sections when that minimum is at least 14% of the single-section maximum and both supply at least three tonal anchors. Otherwise keep the single section. A maximum RMS below 0.00018 yields an empty print. Within that run:

* **Tonal.** Choose the earliest maximum of RMS × concentration in each successive six-frame block. Keep anchors with RMS ≥7% of the run peak and concentration ≥0.055. Require three anchors. Between consecutive anchors index every pair of valid frequency codes u and v at their separation d in frames. For Android lookup, quantize frequency codes to cells of width 16. Index all cells within ±12 codes of each enrolled endpoint and frame separations within ±2 of d. The packed key for cells i,j and separation dt is (i << 17) | (j << 6) | (dt+2). The finer frequency and frame checks below disambiguate nearby peaks. An anchor has a harmonic comb when at least three primary octave peaks are within max(3,0.012u) codes of an integer multiple of its lowest primary octave peak.
* **Knock.** Consider frames in descending RMS, earliest first on ties. Require ≥14% of peak RMS, RMS ≥1.4 times the minimum from three frames back through the current frame, and ≥5 frames from all previously selected impacts. Keep up to four and sort by time. Require two impacts. Retain the resonance features and frame offsets of the individual impacts.

### Streaming match

Use the v2 window ends and hop clock. Each 15,712-sample window contains 48 complete analysis frames. Reuse the 40 overlapping frames. Slide the 36-frame print over offsets 0 through 12. At each anchor search ±1 frame for tones or ±2 for knocks, clipped to the aligned start and the end of the available window. Ignore query frames below 0.00018 RMS.

For a tonal query frame require concentration ≥0.035. Let p indicate dominant FFT bins within one bin of each other. A primary enrolled frequency code u matches either query peak in its band within max(2 if p else 4, min(12, 0.007u)) codes. Let m count matching bands, n the number of valid enrolled bands, and F indicate that the query’s dominant bin falls within 0.85 bins of any enrolled primary octave peak. A frame with zero matches votes zero. Define pure-tone evidence as n=1, p true and query concentration ≥max(0.12,0.4 × anchor concentration). The vote is 0.56 min(1,m/min(n,3)) + 0.19 [m≥2 or pure-tone evidence] + 0.25 F. For a harmonic comb, multiply by clip((C−0.55)/0.38,0,1) × (1 if p else 0.82), where C is the dot product of the resonance vectors. This adds a timbre check on combs also found in speech and music.

Keep the largest vote per anchor. Each consecutive pair earns a landmark vote when its observed frequency cells and frame separation hit the enrolled pair index at the common alignment. The Python reference computes the equivalent pair vote from the fine endpoint and offset tests. The section score is 0.35 × fraction of matched adjacent landmarks + 0.65 × mean anchor vote. Keep the maximum across alignments. For a two-section take, score the earlier part four 160 ms hops in the past and the later part now. Use the geometric mean, with zero until both windows exist. This tests the order of the pitch steps and the longer timing pattern.

For a knock query require the current v2 temporal knock score G ≥0.30. At an impact candidate require two preceding frames and RMS ≥1.5 times their minimum. Given the dot product C of the two eight-band resonance vectors, the vote is clip((C−0.72)/0.28,0,1). Keep the best vote at each expected impact offset. The alignment score is 0.8 × mean vote + 0.2 min(1,G/0.65). The expected offsets enforce the enrolled rhythm.

Use the maximum alignment score for each take. Let P and N be the highest positive and negative take scores respectively, with zero for an empty set. The personal score is float32(max(0,P−max(0,N−0.60))). Use the v2 alert state machine with threshold **0.84 for tonal profiles or 0.87 for knock profiles**, independent of generic sensitivity. A new capture creates fresh state. Field test records near misses within 0.10 of the threshold. Feedback uses the 15,712 samples ending at the original custom alert in the marked clip. Deduplicate by event ID and evict the oldest beyond five. Updating, renaming or deleting a profile refreshes the live model list.

The parity fixture enrolls two regions of the existing CC0 conformance WAV, divides the replay PCM16 by four with truncation toward zero and checks every score and alert. It also enrolls each positive as a negative and verifies suppression. [Fixture generator](reference/conformance_v4.py) · [Expected scores](../app/src/androidTest/assets/personal-v4.json) · [Android parity and storage tests](../app/src/androidTest/java/com/littyl/listenfor/PersonalProfileTest.kt)

# Android streaming contract v3

Use v3 explicitly for the experimental generic detector and per-home Teach profiles. The complete v2 contract follows below and is also archived byte-for-byte. [V3 LiteRT graph](artifacts/listener-v3.tflite) · [Frozen operating points](artifacts/settings-v3.json) · [V2 contract](CONTRACT-v2.md)

### Capture and inference

Use 16 kHz mono normalized PCM, dividing signed PCM16 samples by 32768. At startup wait for 15,712 samples. Invoke once per 2,560 subsequent samples. Use the exclusive end sample for alert timestamps. Reset history, cooldown and rearm on a capture gap or route change. Keep the saved per-home profile across restarts.

| Ordinal | Type and shape | Contents |
|---|---|---|
| Input 0 | float32 [15712] | Oldest to newest PCM |
| Output 0 | float32 [1,10] | Single impact, paired impact, tonal support, tonal classifier, generic knock/bell/other, group knock/bell/other |
| Output 1 | float32 [1,128] | Unit embedding for this exact window |

The two semantic networks each produce a three-way softmax. V3 averages their probabilities. The graph computes the impact, tonal and group outputs using the M2 acoustic stages. The embedding combines the student's 64-dimensional pre-activation representation with its 64-band peak spectrum. Center and normalize the spectrum, suppress its half for a spectral range below 0.01 dB, concatenate with 0.65 times the normalized learned representation, then normalize the concatenation. Clients consume the exported embedding directly.

For each label compute the generic decision score G with the mode in the v3 settings and the equations in the v2 score table below. The additional ablation “semantic temporal” applies the same 13-hop history calculation directly to the generic class probability. Read generic threshold T for the requested sensitivity from the v3 settings. Profile matching and generic detection share one cooldown and one quiet counter per label.

Both v3 labels use temporal mode. The v3 Balanced thresholds are 0.7425846457481384 for knock and 0.8282579183578491 for doorbell. The manifest binds the graph and settings by SHA-256 and declares both output shapes. [V3 deployment manifest](artifacts/deployment-v3.json)

### Teach and feedback

A new home stores schema version 3 and independent state for knock and doorbell. Each label has an ordered queue of up to three Teach vectors, one optional confirmed vector, a queue of up to five wrong-alert vectors and an integer offset initially zero. Preserve vector order. Use float32 dot products and Euclidean normalization. Reject nonfinite vectors or norms below 0.000001.

* **Teach** records one unit embedding per take, appending to the Teach queue and evicting the oldest beyond three.
* **Yes** adds confirmed evidence. Initialize the confirmed vector to the event vector Z, or replace it with unit(0.8 × previous + 0.2 × Z). Reduce a positive offset by one.
* **No / That alert was wrong** appends Z to the wrong-alert queue, evicts the oldest beyond five, and increments the offset up to +4.
* **Missed** applies the same confirmed-vector update as Yes and decrements the offset down to −4.

For a Yes or No at a known alert, select the exact 15,712 samples ending at that alert. When only a tagged clip is available, including a Teach or Missed example, divide it into successive 800-sample cells, include the final partial cell, and choose the earliest maximum of summed squared PCM. Center the window at 800 × cell index + 400. Clamp the start to [0, max(0, clip length − 15712)]. Right-pad a short clip with zeroes. Reject empty clips and clips with peak absolute amplitude below 0.00001. Store only the unit embedding. Serialize updates per home and replace the profile atomically. An optional unique feedback ID makes retries idempotent within a FIFO of the last 64 applied IDs, shared across labels.

For each hop let δ = 0.01 × offset. Generic evidence is G / max(0.000001, T + δ). With no Teach or confirmed vector use this value directly. Otherwise form P as the unit sum of all Teach vectors and the optional confirmed vector, each receiving one vote. For the current embedding E compute S = dot(E, P). If wrong-alert vectors exist, subtract max(0, max over wrong vectors W of dot(E, W) − 0.80). The personal evidence is max(0, S − 0.76) / max(0.000001, 0.95 + δ − 0.76). The final score is the larger of personal and generic evidence. It represents a threshold ratio and can exceed one. Apply the v2 alert state machine with inclusive threshold 1.0, strict quiet threshold 0.4 and a two-second per-label cooldown.

### Reference and conformance

~~~powershell
& .venv/Scripts/python -I reference/stream_detect.py teaching.wav --version 3 --profile home.json --feedback teach --label doorbell
& .venv/Scripts/python -I reference/stream_detect.py session.wav --version 3 --profile home.json
& .venv/Scripts/python -I reference/stream_detect.py session.wav --version 3 --profile home.json --feedback no --label doorbell --sample 128352 --feedback-id alert-17
~~~

The existing reference default is v1. A v3 invocation without a profile runs the generic detector. At Balanced the fixture emits a knock at exclusive sample 25,952 and a bell at 125,792. It checks raw outputs, embeddings, event timestamps, a positive prototype match and suppression by a wrong-alert example. The profile trace enrolls the window ending at 125,792, then replays the fixture after Teach and again after No on that vector. Compare CPU values with absolute tolerance 0.005 and compare alert samples exactly on the fixture. The runtime ledger records numerical parity, single-thread timings and the release SHA-256. [Reference](reference/listener_v3.py) · [Fixture WAV](reference/conformance-v2-alerts.wav) · [V3 expectations](reference/conformance-v3.json) · [Runtime](metrics/m3-runtime.json)

# Android streaming contract v2

The M2 detector takes a single window of mono PCM and returns ten scores. The flatbuffer contains the spectral analysis, short-impact classifier, rhythm and tonal features, group verifier and fine-tuned PANNs MobileNetV1. The host owns the rolling window, short score history and per-label notification state. Use the graph and settings from the same release. [M2 waveform model](artifacts/listener-v2.tflite) · [M2 settings](artifacts/settings-v2.json) · [Reference decisions](reference/listener_v2.py)

Existing integrations can continue using the v1 model, settings, fixture and API. The reference CLI defaults to v1 for existing callers. Select M2 explicitly with `python -I reference/stream_detect.py reference/conformance.wav --version 2 --sensitivity Balanced`. [V1 contract](CONTRACT-v1.md) · [V1 model](artifacts/context.tflite)

## Capture and tensors

Use the built-in mic, mono PCM at 16,000 Hz. Convert signed PCM16 by dividing by 32,768. Continuously resample first if capture runs at another rate. Feed unmodified normalized samples into the graph. Reset buffers, score history and alert state on a route change, capture restart or lost audio.

| Ordinal | Shape and type | Contents |
|---|---|---|
| Input 0 | [15712] float32 | Chronological PCM, oldest sample first |
| Output 0 | [1,10] float32 | Copy this vector after each invocation |

The first window ends at exclusive sample 15,712 (0.982 s). Advance exactly 2,560 samples (160 ms) per invocation. Retain overlap across recorder reads of arbitrary size. Discard an incomplete final window. Never pad at startup. Timestamp an emitted event with the exclusive window end divided by 16,000.

| Output index | Value |
|---:|---|
| 0 | Strongest individual impact probability |
| 1 | Verified impact pair with timing and regularity penalty |
| 2 | Maximum fraction of tonal frames in a short sustained group |
| 3 | Short tonal classifier probability |
| 4, 5, 6 | MobileNet probabilities for knock, doorbell, other |
| 7, 8, 9 | Group verifier probabilities for knock, doorbell, other |

## Decision scores

Read the two entries of `modes` in label order, knock then doorbell. Let I, P, T and B denote outputs 0–3. Let K and D denote outputs 4 and 5. Let Gk and Gb denote outputs 7 and 8. Set U = B × min(1, 1.5 × T).

| Mode | Knock | Doorbell |
|---|---|---|
| frame (lab control) | I | B |
| physical | P | U |
| mobile | K | D |
| combined | sqrt(P × K) | sqrt(U × D) |
| group | cbrt(P × K × Gk) | cbrt(U × D × Gb) |
| temporal | History-adjusted group knock score | History-adjusted group bell score |

For a temporal mode, let g[t] be that label's group score at hop t, with zero before startup. Compute sqrt(g[t] × max(g[t−1], g[t−2])) × (1 − 0.85 × max(g[t−12], …, g[t−8])). Keep twelve past group scores per temporal label. Other modes use only this hop. The Python reference uses float32 for these score combinations.

## Alert state

Select the mode-specific pair of sensitivity thresholds from the keys `Low`, `Balanced` (default) or `High`. Each label starts armed with quiet count 10 and last-alert sample −32,000. Apply the following once per complete window in knock-then-doorbell order.

1. If the decision score is strictly below 0.4 × the threshold, increment the quiet count.
2. Otherwise, emit if the score reaches the threshold, at least 32,000 samples have passed since the last alert for this label, and the quiet count is at least three. On emission, set last-alert to the exclusive end sample and quiet count to zero.
3. On any other nonquiet hop, reset a quiet count below three to zero. A count of three or greater stays armed until an emission.

A class can fire again exactly at the cooldown boundary. Sustained confusers can generate a first false alert. Rearming requires three consecutive quiet hops, which limits repeat alerts from continuing activity. Both classes may fire in one hop.

## Validated operating point

Knocks use **temporal** and doorbells use **temporal**. Compare scores inclusively against the stored thresholds.

| Sensitivity | Knock | Doorbell |
| --- | --- | --- |
| Low | 0.86080082654953 | 0.9409708380699158 |
| Balanced | 0.76800137758255 | 0.9016180634498596 |
| High | 0.721921294927597 | 0.847520979642868 |

The graph occupies 9,224,684 bytes. Its SHA-256 is `550da163bd9f894464a48028136bf99c351847f50454ccc515633fe4db9ea78a`. Measured CPU graph time was 14.73 ms median and 16.14 ms p95. [Machine-readable deployment](artifacts/deployment-v2.json)

## Runtime and integration checks

At Balanced, the positive v2 fixture emits a knock at exclusive sample **25,952** and a doorbell at **128,352**. Both timestamps are measured from the beginning of the fixture. The older fixture exercises every raw channel and produces zero v2 alerts. [Positive v2 WAV](reference/conformance-v2-alerts.wav) · [Expected events, scores and credits](reference/conformance-v2.json)

Use the standard LiteRT CPU interpreter with builtin operators. The graph uses RFFT2D, complex magnitude, convolution, reduction and gather operations. Large learned kernels use fp16 storage with explicit dequantization. Spectral floors, timing logic and external tensors use float32. Compare the complete sequence of window end samples, raw output vector, decision scores and alerts on the v1 CC0 WAV against the v2 trace. Tiny numerical differences near empirical thresholds can change a decision on a different delegate. [Fixture](reference/conformance.wav) · [V2 trace](reference/conformance-v2.json) · [Artifact digest and measured CPU](metrics/m2-runtime.json) · [Performance and release decision](RESULTS.md)
