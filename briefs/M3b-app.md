# Listen For: App Milestone 3b brief (ship detector v2 for the phone test)

You're the Android engineer on **Listen For** (`E:\Software\Projects\ListenFor`). M3a is accepted. The owner is about to install the app on his phone for a real test evening, so it should use the **better v2 detector**.

- The model team finished v2: `model\artifacts\listener-v2.tflite` with `model\CONTRACT.md` (v2) and `model\reference\stream_detect.py`. Read `model\STATUS.md` and the M2 section of `model\RESULTS.md`. Compared with v1: false alerts 6.76 → 1.88/h, and knocks at +10 dB 0% → 40.6%. It's still experimental.
- The model agent is now working on M3 inside `model\`. **Read only** from `model\`, and don't edit or commit anything there.

## Do
1. Integrate v2 exactly per CONTRACT v2 (windowing, hop, pre-processing, every stage including the impact/rhythm and tonal paths, thresholds per sensitivity). Replace v1 in assets, with licences and notices updated. Keep the `Detector` interface so v3 can drop in later.
2. Update the conformance test to v2's reference traces (generated with `stream_detect.py` on its fixtures, written into the app's test assets, not into `model/`). It must pass with irregular read sizes.
3. Re-run the emulator end-to-end with injected audio (room noise, table tap, knock series, doorbell, with Chrome video playing). Record `review\M3b\e2e-v2.mp4` and log latency and CPU per listening minute. If CPU is much higher than v1, say so (v2 runs a 14.7 ms desktop inference per 160 ms hop).
4. Show the model version in Field test diagnostics and in the JSON sidecars.
5. Build debug and release-like APKs, and run the unit tests and lint. Update `docs\install.md` if anything changed.

Commit in small commits, excluding `model/`, each ending with the line `Co-Authored-By: Codex <noreply@openai.com>`.

## Finish
`review\M3b\STATUS.md` (the APK path and its SHA-256 included), then LAST create the empty file `review\M3b\DONE.txt`. Final reply: a short summary with the paths. Don't print secrets.
