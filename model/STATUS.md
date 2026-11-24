# M5-r2 release status

**Hold v5.1 from default release.** At +12 dB the development-selected detector reached 45.7% seat-taught knock recall, 87.4% seat-taught tone recall and 19.0% generic knock recall. At +30 dB it reached 59.3%, 83.5% and 20.5%. Worst false rates were 1.57, 3.94 and 1.05/h. The held-out threshold bounds show that scalar calibration cannot meet the targets with these scores. Room-tail adaptation remains opt-in. Kotlin and Python parity passed. No owner session was available. [Handoff](../review/M5-model-r2/STATUS.md) · [Comparison and DET figures](RESULTS.md) · [Implementation contract](CONTRACT.md)

# M5 release status

**Hold v5 for research.** On separate takes from three door series, taught knock recall at +6 dB was 0/270 for near enrollment and 0/270 for seat enrollment. Generic knock found 2/345 at +6 dB and produced 1.68 false alerts/hour. At +3 dB the tonal matcher found 50.6% near and 64.3% seat-taught. Of 84 taught enrollments, 62 met the per-profile false-alert point target on 5.36 h of negative audio. The deployed v4 default remains the appropriate baseline for comparison.

The v5 Python stream, Kotlin trainer, portable weights, signed-PCM fixtures and Room check analyser are ready for engineering parity work. Python and Kotlin agree on the seeded training fixtures. Host compute fell from 488 to 16.9 CPU seconds per listening hour in the one-profile comparison. Physical-handset timing, power and owner-room reliability remain unmeasured. [Results and failure diagnosis](RESULTS.md) · [Port contract](CONTRACT.md) · [Handoff, tests and reproduction](../review/M5-model/STATUS.md)

# M3 release status

**Keep Balanced experimental.** The curated test and same-door trial do not support a default-on release. V3 supplies generic scores, a 128-dimensional embedding, Teach matching and bounded feedback for opt-in field testing.

| Balanced operating point | Target | M1 | M2 | M3 |
|---|---|---|---|---|
| Knock +10 dB | ≥90% | 0/17 (0.0%) | 8/17 (47.1%) | 8/17 (47.1%) |
| Knock +5 dB | ≥70% | 0/17 (0.0%) | 5/17 (29.4%) | 5/17 (29.4%) |
| Doorbell +5 dB | ≥95% | 2/23 (8.7%) | 3/23 (13.0%) | 5/23 (21.7%) |
| False alerts / hour | ≤0.50 | 6.76 (36/5.33 h) | 1.88 (10/5.33 h) | 0.75 (4/5.33 h) |
| Latest curated ladder hit | <1.50 s | 1.73 s | 0.99 s | 0.97 s |

Personal doorbell recall with one example at +5 dB was **5/12 (41.7%)** on separate takes of one installed bell. Its profiles averaged 14.09 (3.38–36.41) false alerts/hour (range in parentheses).

The audit retained 17 single-source knock schedules and 23 bell schedules from the original 32 and 46. Nine knock and 23 bell sources failed provenance review. Six additional knock schedules borrowed hits from other sources.

The hybrid graph occupies 9,376,948 bytes (8.94 MiB). On one i9-12900KS CPU thread, LiteRT took 18.54 ms median and 32.98 ms p95 per 160 ms hop, averaging 17.50 ms of thread CPU. The standalone student with the acoustic heads occupies 745,720 bytes and took 5.79 ms median, 13.51 ms p95. The hybrid matched eager outputs within 0.00078 for scores and 0.00033 for embeddings on 108 windows including silence. No physical mid-range Android handset was available. Sustained handset time, power and capture-to-notification delay remain unmeasured.

No owner audio was present. [Full results, external tests and ablations](RESULTS.md) · [Data and licenses](DATA.md) · [V3 artifact](artifacts/listener-v3.tflite) · [V3 contract](CONTRACT.md) · [Reference CLI](reference/stream_detect.py)
