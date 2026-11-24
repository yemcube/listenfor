# Listen For: App Milestone 2 brief (real audio engine and real alerts)

You're the Android engineer on **Listen For** (`E:\Software\Projects\ListenFor`). Milestone 1 is done and reviewed. The UI matches the design very closely, so great work. Read `review\M1\STATUS.md`, `docs\motion-engine.md` and `briefs\M1-app.md` for context. **Don't change the look or motion** unless a change below needs it.

Another agent is building the detection model in `ListenFor\model\` right now. Don't edit or commit anything under `model/`.

## 1. Real microphone capture, without ever touching headphone audio (the #1 promise)
- AudioRecord on the **phone's built-in mic only**: `setPreferredDevice(TYPE_BUILTIN_MIC)`. Use the `UNPROCESSED` source when `PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED` is true, otherwise `VOICE_RECOGNITION`, so noise suppression and AGC don't erase faint knocks. Capture mono and resample to what the detector needs.
- **Never** start Bluetooth SCO, call `setCommunicationDevice`, use `MODE_IN_COMMUNICATION`, or record from a Bluetooth or LE Audio headset mic. After starting, check `getRoutedDevice()`. If it isn't the built-in mic, stop and show a clear message. Also confirm the audio mode stays `MODE_NORMAL`. Document how an LE Audio headset behaves.
- Use the `microphone` foreground-service type and permissions in place of M1's special-use type. Follow the Android 14+ while-in-use rules: start from the visible app, and check whether a Quick Settings tile start is allowed. If it isn't, the tile opens a tiny transparent activity that starts the session. Handle mic permission being revoked, another app taking the mic (Android silences concurrent capture), and stop and restart.
- A 30-second ring buffer in memory for "Missed one?". When the user labels it, save that window (WAV or features) to private app storage only.
- Measure the live room level for the UI meter.

## 2. Detector
- Put a `Detector` interface between the audio frames and `SoundEventSource`. Events carry: class, impact count, first and last time, confidence, and whether it's still being heard.
- If `model\DONE.txt` and `model\CONTRACT.md` exist when you reach this step, implement the contract exactly. Copy the exported model into app assets with its licence, match `model\reference\stream_detect.py` on the same WAV files (write a test that checks it), and wire up the Low/Balanced/High sensitivity thresholds.
- If the model isn't ready yet, ship a clearly labelled **placeholder detector** (onset energy plus a knock-rhythm check of 2–5 impacts) behind the same interface, so the full pipeline can be tested now. Leave the model integration for M3 and say so in STATUS.
- Teach a sound: real recording of 3 examples with quality checks (level and length, with the "too quiet, try again" path). Store the accepted examples privately, per profile, with their labels. The personal matcher comes later, but store what it will need.

## 3. Real alerts
- **Gentle:** a high-importance notification channel; a heads-up notification with "Open / Not a knock / Resume" actions; pause playback by requesting `AUDIOFOCUS_GAIN_TRANSIENT` (for "Lower volume" mode, use `GAIN_TRANSIENT_MAY_DUCK`); a short chime that plays into the current output (the headphones); a vibration pattern. Abandon focus on Resume, Not a knock or timeout so the player can continue. Document which players resume on their own.
- **Strong:** a full-screen intent when `canUseFullScreenIntent()` allows it, otherwise the heads-up fallback. Screen flash (respecting reduced motion) and long vibration.
- Debounce: one alert per event, with "Still hearing it…" updates instead of repeat alerts. Have a cool-down.
- Yes / No / Missed feeds History with real timestamps.

## 4. Check your own work (emulator)
- Unit tests for the pipeline pieces.
- **End-to-end on an emulator with injected mic audio** (QEMU WAV input, e.g. `-audio wav` with `QEMU_WAV_IN_PATH`). Use test clips: a knock series, a doorbell, a single desk tap that must NOT alert, and plain room noise. Play a stereo video in another app at the same time. Show the alert firing, playback pausing, the chime, and Resume continuing playback. Record it as `review\M2\e2e-*.mp4` and log the detection latency.
- Confirm the capture route is the built-in mic and the audio mode stays normal (from logs or dumpsys), and include that in STATUS.
- Measure CPU use while listening (from `dumpsys cpuinfo` or similar) and give a rough battery estimate.
- Things only a real phone can prove (Bluetooth codec quality unchanged, OEM background killing, haptics) go in STATUS as a test checklist for the owner's phone.

## Repo
Commit your work in small commits, excluding `model/`. End each commit message with the line `Co-Authored-By: Codex <noreply@openai.com>`.

## Finish
`review\M2\STATUS.md`: what's real now, test results, the route proof, latency, CPU, videos, the APK path, gaps, and the physical-phone checklist. LAST step: create the empty file `review\M2\DONE.txt`. Final reply: a short summary with the paths. Don't print secrets.
