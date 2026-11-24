# Android streaming contract

The shipping candidate is [context.tflite](artifacts/context.tflite). Its two classifiers share one quantized YAMNet backbone. Implement the whole stream contract alongside the flatbuffer. The decision logic uses past audio and the shape of the impacts. The normative Python implementation is [stream_detect.py](reference/stream_detect.py) with [impacts.py](reference/impacts.py).

## Capture and cadence

Use the built-in microphone, mono linear PCM at 16,000 Hz. Convert signed PCM16 with division by 32,768. Honor the recorder's actual sample rate. If necessary, continuously resample to 16 kHz before counting samples. Reset all buffers and histories when capture starts, changes route or loses samples. Route selection and platform notification delivery are app responsibilities.

Keep a 15,600-sample window. The first decision ends at sample 15,600 (0.975 s). Advance exactly 3,840 samples (240 ms) per inference. Keep the overlap across reads of any size. One decision uses only samples already captured. Do not pad incomplete starting or final windows. Time zero is the first captured sample, and the alert timestamp is the exclusive end sample divided by 16,000.

Let **x** be the unfiltered float PCM window. The two evidence gates and the impact verifier see **x**. The network receives **x × min(256, 0.65/max(max(abs(x)), 1e−8))**. YAMNet's framing, spectrum, mel coefficients and quantization are inside the file.

## Tensors and state

All external tensors are float32. The scores in each of the two classifier outputs have label order **knock, doorbell, other**. The embedding has 1,024 elements, in graph order. Use output ordinals; tensor storage IDs are internal.

| Direction / ordinal | Name | Shape | Value |
|---|---|---|---|
| Input 0 | waveform_binary | [15600] | Level-adjusted PCM |
| Input 1 | background_embedding | [1,1,1,1024] | Mean of three earlier embeddings |
| Output 0 | scores | [1,3] | Contextual head softmax |
| Output 1 | embedding | [1,1,1,1024] | Current dequantized backbone embedding |
| Output 2 | single_window_scores | [1,3] | Single-window linear head softmax |

For window **t**, average the embeddings from **t−5, t−4 and t−3** elementwise. Substitute the first window's embedding for any negative index. On startup, invoke once with a zero background, read output 1, fill all five history entries with that embedding, and invoke again on the same PCM with this initialized background. Only the second pass participates in decision logic. Thereafter shift in output 1 once per hop. Copy outputs before the next invocation.

The semantic knock score is contextual knock to the power 0.67 times single-window knock to the power 0.33. The semantic bell score is single-window doorbell. Smooth independently as **0.8 × current + 0.2 × previous raw semantic score**. On the first frame use the current value. Store each smoothed knock score in a separate five-hop history. For unavailable entries use the first smoothed score.

## Knock evidence

1. Divide the first 15,520 samples into 97 non-overlapping 160-sample cells. Use RMS with 1e−12 added before the square root. For cell **p ≥ 5**, mark a rise when its RMS exceeds 1.65 times the median RMS at cells p−5 through p−2 and reaches at least 9% of the maximum window cell RMS.
2. Keep the first index of each run of consecutive marked cells, subject to an eight-cell refractory interval. Scan chronologically and start a new group whenever neighboring retained rises are outside 10–70 cells inclusive (100–700 ms). Pass if any group currently contains 2–5 rises and its last rise is at cell 48 or later. Decisions occur while listening. A subsequent sixth impact cannot retract a delivered event.
3. Compute a separate pair-consistency weight from the same raw PCM. The following details and the reference define it exactly.

**Candidate impacts.** Take each complete 256-sample symmetric Hann frame with an 80-sample hop. Sum unnormalized real FFT power over contiguous bin ranges with edges [1,3,5,8,12,18,27,40,61,90,129], stopping before the right edge. Envelope E is the square root of the sum of the first six bands plus 1e−12. A candidate p must be at least as high as all E values from p−3 to p+3, exceed twice the median from p−12 to p−5 and exceed 6.5% of the largest E. Require p ≥ 12 and p < frame_count−10. In descending E order, break ties toward the earlier index and retain at most ten peaks with separation ≥14 frames. Sort retained peaks by time.

**Candidate pairs.** Check consecutive retained peaks i,j with a gap of 20–140 frames inclusive and j ≥ 76. For each peak p, form the nonnegative ten-band difference between mean power at p−1 through p+3 and mean power at p−12 through p−6. Let T be the sum plus 1e−12. Its distribution vector is the square root of each band divided by T, with the square root applied to the ratio. L is first-five-band power divided by T. Attack A is E[p] divided by median E[p−12:p−4] plus 1e−6 in the denominator. Decay D uses mean E[p+5:p+10] plus 1e−6. Slice expressions with a colon exclude the end index.

**Pair selection.** Similarity S is the dot product of the two distribution vectors clipped to [0,1]. Let L be the smaller peak L, B the smaller peak E divided by the larger, A the smaller of the two attack ratios and D the smaller decay ratio. Transform A to clamp(log2(max(A,1))/5,0,1) and D to clamp(log2(max(D,1))/4,0,1). For each peak p, take 640 PCM samples starting at 80p−32, average each nonoverlapping group of five, and subtract the mean of the resulting 128-vector. C is the maximum absolute cross-correlation over lags −32…+32 divided by the product of vector L2 norms plus 1e−12. Select the pair maximizing **(0.1+C) × S⁴ × sqrt(L×B) × (0.1+A) × (0.2+D)**. Use the earliest pair on ties. Its final weight is **S¹⁶ × min(1,C)**; use zero if no pair qualified.

The final knock score is **smoothed knock × (1 − min(smoothed knock[t−5], smoothed knock[t−3])) × pair weight**. Apply the rise-group gate from steps 1–2 as a Boolean requirement. This reference uses float32 for scores and PCM, and float64 for spectral power in the gate. Small FFT and delegate differences near a threshold can change an event.

## Doorbell evidence

Use 400-sample symmetric Hann windows on the raw PCM with 160-sample hop. Compute a 512-point real FFT and squared magnitudes. Consider bins 8–112 inclusive (250–3500 Hz). Mark a frame tonal when its strongest in-band bin exceeds 17% of the sum of all frame bins plus the reference epsilon, and its in-band sum exceeds 2% of the maximum total frame power in the window. Add 1e−14 to each denominator-equivalent total before multiplying by the fraction. Pass if at least 11 of any 15 consecutive frames are tonal, considering groups starting at frame 32 or later. The final bell score is the smoothed semantic bell score.

## Alerts and sensitivity

Use an inclusive score comparison and the corresponding evidence gate. Maintain a separate cooldown of 32,000 samples (2.00 s) per label. The first qualifying window may fire. A later alert for the same label can fire exactly at the cooldown boundary. Either or both labels can fire in a window, in knock-then-bell order. Other has no notification. [Machine-readable thresholds](artifacts/settings.json)

| Mode | Knock | Doorbell |
|---|---:|---:|
| Low | 0.8221631646156311 | 0.9107315540313721 |
| Balanced (default) | 0.6443263292312622 | 0.8214631080627441 |
| High | 0.6263566613197327 | 0.7332239747047424 |

## Runtime

Use the standard LiteRT Interpreter with builtin operators, including RFFT2D and ComplexAbs. The reference uses a single interpreter thread and the XNNPACK CPU delegate. The shipped graph retains the original int8 convolutional backbone with float input, float embedding output and float heads. See the measured CPU time, graph digest and test vectors below.

The file is **4,385,848 bytes (4.18 MiB)**. Its SHA-256 is `75a9a3272234298fc745ac913c1a275bc2c3036261eca0f35199fcda95edad7e`. On the Windows i9-12900KS, one single-threaded TFLite invocation took **3.29 ms median / 6.95 ms p95**. The complete Python scoring and decision step took **5.28 / 11.55 ms** per 240 ms hop, excluding audio I/O. Measurements cover 300 consecutive windows after 30 warm-ups. Handset latency, battery draw and thermal stability remain unmeasured. [Measurement record](metrics/verification.json)

## Conformance

Play [conformance.wav](reference/conformance.wav) through the streaming path without adding or trimming silence. At Balanced the knock alert ends at **sample 46,320 (2.895 s)** and the doorbell alert ends at **sample 142,320 (8.895 s)**. Compare semantic scores, both evidence booleans, the pair weight and the event sample on each hop against [conformance.json](reference/conformance.json). The fixture uses four CC0 recordings with individual credits in the trace. It is an integration test chosen to exercise both output paths.
