# M2 release status

**Keep Balanced experimental.** On identical held-out audio, M2 detected more faint knocks and doorbells and reduced false alerts from 36 to 10. It missed all three recall targets and exceeded the false-alert budget. Detector latency met the target on the events it recognized. [Full report and ablations](RESULTS.md)

| Held-out measure | M1 | M2 Balanced | Shipping target |
|---|---:|---:|---:|
| Knock recall, +10 dB | 0/32 | 13/32 (40.6%) | ≥90% |
| Knock recall, +5 dB | 0/32 | 10/32 (31.2%) | ≥70% |
| Knock recall, 0 dB | 1/32 | 6/32 (18.8%) | Report only |
| Knock recall, −5 dB | 0/32 | 3/32 (9.4%) | Report only |
| Doorbell recall, +5 dB | 6/46 | 13/46 (28.3%) | ≥95% |
| False alerts in 5.33 h | 36 (6.76/h) | 10 (1.88/h) | ≤0.50/h |
| Longest first-impact-to-alert time among SNR-ladder hits | 1.73 s | 1.32 s | <1.50 s |

All 66 detected knock trials and 76 detected bell trials on the six-level SNR ladder met the latency target. Median latency was 0.77 s for knocks and 0.51 s for bells. Clean bell recall remains a weakness. On unaltered, original-timing recordings, M2 detected 18/46 doorbells compared with M1's 25/46. With +5 dB noise added to those recordings, M2 detected 20/46 compared with M1's 11/46. [Recall curves](plots/m2-curves.png) · [Matched M1 replay](metrics/m2-matched-m1.csv) · [Held-out M2 events](metrics/m2-test.csv)

All ten false alerts occurred in two hours of stitched household audio. Four knock alerts landed on surface taps, two on footsteps and two on hammering. Music and a ringtone each triggered one bell alert. Three decision windows spanned a source join. The remaining 3.33 hours, including TV and continuous kitchen and living-room recordings, produced zero alerts. [Alert timestamps and source IDs](metrics/m2-test-alerts.csv)

The v2 graph occupies 8.80 MiB. Graph inference on one desktop CPU thread took 14.73 ms median and 16.14 ms p95 per 160 ms hop. The graph and reference agreed within 0.00044 across 161 windows. The v2 integration fixture exercises both alerts, and the original v1 model and fixture remain available. [V2 graph](artifacts/listener-v2.tflite) · [V2 contract and settings](CONTRACT.md) · [Reference detector](reference/stream_detect.py) · [V1 contract](CONTRACT-v1.md)

**Field evidence is pending.** No owner recordings arrived under `data/real/`. The positive results above use simulated scenes or public recordings. The owner's closed-door recall, mid-range Android runtime, capture-to-notification latency and continuous power use remain unmeasured. The next field test is an independent replay of the owner's timestamped recordings, reported as one home and one phone. [Data and licenses](DATA.md) · [Reproduction](README.md)
