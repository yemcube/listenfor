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
