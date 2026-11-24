# M3b phone-test build

Install the **debug APK** for the field evening. Listen For 0.3.1 (version code 3) ships the experimental v2 knock and doorbell detector. Field test is enabled by default in this build. [Phone installation](../../docs/install.md) · [Field test guide](../../docs/field-test.md)

| Build | Local APK | SHA-256 |
| --- | --- | --- |
| Debug | [app-debug.apk](../../app/build/outputs/apk/debug/app-debug.apk) | `1901899fc7da1e2e7d2653c656d42371360b5108ef96a7f8de173a2f0cd8de40` |
| Release-like | [app-release.apk](../../app/build/outputs/apk/release/app-release.apk) | `6ca2f6e7d86c1de0b3bab88bbc8e9d56542a2406fe773a1f0be1ac08300592ed` |

Both APKs passed signature verification. The release variant uses the local debug signing key for this review. Both package the same model, settings, PANNs licence, notice and four source attribution ledgers. Field test diagnostics and schema 2 JSON sidecars report `CONTRACT v2 / listener-v2.tflite`. The graph in both APKs and the saved field sidecar have SHA-256 `550da163bd9f894464a48028136bf99c351847f50454ccc515633fe4db9ea78a`.

## Recorded emulator run

On an Android 15 x86_64 emulator, Chrome played a stereo test video while the stock debug APK listened in the background on Balanced with vibration-only alerts. The video clock advanced from 56.27 to 78.27 seconds during the cue sequence. The review MP4 combines the screen recording, the synchronized mono audio saved by Field test and selectable cue captions. [Watch the 23-second recording](e2e-v2.mp4)

| Injected cue | Result over Chrome | Onset to notification |
| --- | --- | --- |
| Seven seconds of living-room noise | No alert | — |
| Single table tap within that room noise | No alert | — |
| Three knocks on a wooden door | Knock notification, score 0.945 | ~0.66 s |
| Doorbell | Doorbell notification, score 0.953 | ~0.75 s |

The 44.1 kHz stereo WAV fed the emulator's virtual built-in microphone. The app captured mono at 48 kHz through `VOICE_RECOGNITION` and resampled it to 16 kHz. Correlations between the source and the saved microphone window were 1.000 for room tone, 0.972 for the tap, 0.997 for the first knock and 0.989 for the bell. This confirms that the negative controls reached the detector. The emulator used a larger audio capture buffer to reduce host scheduling dropouts.

Latency runs from the first audible knock or bell to the Android notification post. Relative to the virtual microphone rewind, the input onsets were 11.01 s and 17.20 s, and logcat recorded posts at 11.666 s and 17.947 s. The detector fired at resampled session positions 1,226,592 and 1,326,432. Cross-correlation located the two onsets at session positions 76.015 s and 82.214 s. The rewind and capture clocks support precision of tens of milliseconds. An earlier cold-start pass detected the knocks and missed the bell. Handset performance still needs the field evening.

**CPU was about 20% higher than v1 on this emulator.** During 60.20 s of background listening with Chrome playing and the fixture looping, the app used 4.14 CPU seconds, equivalent to **4.13 CPU seconds per listening minute**, or 6.9% of one core. At 100 ticks/s, process 2815 advanced from 996 to 1,376 user ticks and from 354 to 388 system ticks. M2 measured 3.45 CPU seconds per minute over a shorter 24.32 s interval. These measurements cover the app process on the emulator. [M2 measurement](../M2/STATUS.md)

## Detector and verification

- The existing streaming detector interface accepts irregular 16 kHz PCM reads. V2 runs one inference per 2,560 new samples after its initial 15,712-sample window. The graph supplies the acoustic, impact/rhythm and tonal evidence. The app applies v2 temporal verification, sensitivity thresholds, cooldown and rearming. [Frozen v2 contract](../../model/CONTRACT-v2.md)
- The Android conformance tests compare all ten graph outputs and both final scores with v2 reference traces at each hop, with absolute tolerance 0.001. Alert labels and sample positions match exactly. Both fixtures passed at Low, Balanced and High across irregular reads, covering 62 and 83 windows per setting. [Instrumentation test](../../app/src/androidTest/java/com/littyl/listenfor/ConformanceTest.kt)
- Debug and release builds succeeded. All nine JVM tests and all three Android instrumentation tests passed. Lint completed with zero errors and 38 warnings. [Lint report](../../app/build/reports/lint-results-debug.html)

## Recording credits

The adapted review audio track is available under CC BY-SA 3.0. Its room excerpt uses seconds 20–27 of DLIVING, channel 1, by Joachim Thiemann, Nobutaka Ito and Emmanuel Vincent. [DEMAND collection](https://zenodo.org/records/1227121) · [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/)

The isolated table impact comes from zembacraftworks' *Tap on Wooden Table*. The knock series is grizzlypwn's *Knocking on wooden door* and the bell is pac007's *Bell2.wav*. All three are CC0. The fixture crops, mixes and resamples the sources. [Table tap](https://freesound.org/s/427393/) · [Door knocks](https://freesound.org/s/347944/) · [Bell](https://freesound.org/s/331569/)
