# Listen For 0.5.0 · Train at your seat

Build 6 adds a guided Room check, a three-minute missed-sound review, a live Hearing check and Low, Normal or High sensitivity for each sound. On the full emulator run, the app reported **Heard 0 of 8** for the deliberately quiet knock and bell prompts. All eight cues reached the recording inside their labelled response windows. The M4 detector and its existing examples remain in use. The new positive examples are stored for M5b.

## Install

| Item | Verified value |
| --- | --- |
| APK | [ListenFor-0.5.0-debug.apk](ListenFor-0.5.0-debug.apk) |
| Build output | [app/build/outputs/apk/debug/app-debug.apk](../../app/build/outputs/apk/debug/app-debug.apk) |
| APK SHA-256 | `c47b405f34e147f6a736db1489fec301b53d26bf6b5014157fd31a1cdbcf8a15` |
| Signing certificate SHA-256 | `3ad6ba29694f9afdff7598cda15dfb1345d780b62a21fa41ad48f57ab31422bb` |
| M4 compatibility | The certificate matches M4. Android accepted an in-place update on the Android 15 emulator, and the existing profile index was byte-identical immediately after the M4 update. |
| Detector graph SHA-256 | `550da163bd9f894464a48028136bf99c351847f50454ccc515633fe4db9ea78a` in both APKs |

## What the owner can do

- Start **Train at your seat** from Home. Choose the sound, the watching spot and the distance. Follow the spoken steps on media headphones, or accept the loud-speaker warning. Pause repeats the interrupted step on resume. Stop keeps the partial check.
- Open any step in the report to play its response window and see the waveform. Mark a step you skipped, save positive windows for a sound, or share that check. Find it again under **Settings → Field test → Room checks**.
- Tap **Missed a sound** on Home, in History or in the ongoing notification. The app freezes up to three minutes of 16 kHz mono audio in RAM. Play and select candidates, then choose a sound or give a new one a name. Only the selected clips become examples. **None of these** logs the miss time without saving audio.
- Use **Hearing check** from Home or after Teach to see the room level, noise floor, activity dots, scores and alert lines. Tap a sound on Home or its sensitivity in Settings to adjust its threshold. Low adds 0.05, Normal adds zero and High subtracts 0.05 from that sound’s threshold.

## Emulator and bundle evidence

The filmed Room check used the Android microphone foreground service, the virtual built-in microphone, normal audio mode and `VOICE_RECOGNITION`. The emulator reported no unprocessed source support. It captured stereo PCM16 at 48 kHz and the exact mono 16 kHz stream fed to v4.

| Full session | Result |
| --- | --- |
| Recording | 336.10 seconds, 16 spoken steps and 2,095 detector hops |
| Input verification | All six knock variants, both bell prompts and four confuser windows matched their injected waveforms by normalized cross-correlation within the labelled windows (0.55–0.88). |
| Audio alignment | Independently downmixing and resampling the native WAV reproduced all 5,377,600 detector samples exactly. |
| Motion and touch | 33,610 consecutive 10 ms bins. Injected motion reached 6.89 m/s² after gravity removal. An in-app tap set the touch flag. |
| Live results | No alerts. Peak built-in scores across response windows were 0.337 for knock and 0.366 for bell. Six knock windows and two bell windows were saved from the report. |
| Share | The app-created ZIP passed the v1 schema, WAV, clock, sensor coverage, prompt/result pairing, alert and peak-score checks. |

[Watch Room check](room-check.mp4) · [Watch missed-sound review](missed-one.mp4) · [Watch Hearing check](hearing-check.mp4) · [Open the emulator export](listenfor-roomcheck-20261124-182427.zip)

In the missed-sound video, the listening notification opens the timeline. The tester played a candidate and checked two rows. The app saved two WAVs for Knock in the same selection, with per-candidate detector scores. A subsequent **None of these** recorded only the time. The Hearing check video shows the injected audio, the noise floor and the score bars for the two built-in and two existing taught sounds.

The separate four-second sample contains generated audio and illustrative scores. The model engineer’s Room check analyser read it and produced its HTML and JSON reports. [Synthetic sample](sample-roomcheck/) · [JSON schema](../../docs/roomcheck-v1.schema.json) · [Validator](../../tools/validate-roomcheck.py)

The full Room check and Hearing check videos used the shipping capture pipeline before the last checkbox styling and release-settings edits. The missed-sound video uses the signed delivery APK. The video audio combines emulator media output and injected cues. Missed-sound playback is amplified in the review video.

On the delivery APK, a second Room check selected the migrated **Entry chime** profile, Desk and Far end. Pausing, resuming and stopping produced a 5.70-second check containing both attempts. All three exported Teach WAVs matched the profile originals. Diagnostics contained 24 Room summary files and no Room audio. The read-only USB pull reproduced all eight members of the full built-in Room check byte for byte.

## Checks and handset follow-up

The JVM suite passed 15 tests, the Android instrumentation suite passed 10, and the host format suite passed three. Android lint reported zero errors and 41 warnings. Tests cover script timing and filtering, ring wrap and frozen offsets, separated candidate sounds, selected and empty saves, sensitivity across restart and rename, native/mono export, and recovery of an interrupted recording. The APK manifest contains no Internet permission.

The owner’s phone still needs a full run from his usual seat. Verify the physical built-in mic’s native channels and rate, A2DP playback while walking to the door, offline speech and speaker volume, screen-off operation, and the strength of the actual door and bell at that distance. The emulator establishes capture and label alignment. Reliability at the owner’s seat requires his recording. [Field-test instructions](../../docs/field-test.md)
