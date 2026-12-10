# Listen For: App Milestone 3a brief (motion polish + field-test mode)

You're the Android engineer on **Listen For** (`E:\Software\Projects\ListenFor`). M2 is reviewed and accepted. The real mic route, alerts and end-to-end video are excellent. Read `review\M2\STATUS.md`, `review\M1\STATUS.md` and `docs\motion-engine.md` first.

The model agent is still working in `model\` and will publish a better detector later (CONTRACT v1 stays, or a v2 with a new artifact). Don't touch `model/`. Don't integrate a new model in this milestone.

## 1. Close the motion gap with Chitti
M1 STATUS says Chitti's **shared title travel** and **staggered section entrances** are missing. Add both, following Chitti's own implementation (`E:\Software\Projects\chitti` is **READ-ONLY**: don't edit, build, run git checkout or commit there). Also review every screen for any interaction that lacks instant press feedback or haptics, and fix it. Keep reduced-motion behaviour correct. Update `docs\motion-engine.md`.

## 2. Field-test mode (so the owner can collect real evidence with the app itself)
Add a **Field test** screen under Settings, visible in debug builds and behind a hidden toggle in release (e.g. tap the version number 7 times):
- While listening, it logs every detector event (class, confidence, impact count, time) plus every candidate that came close to the threshold.
- Big buttons: **"Real knock just now"**, **"Real doorbell just now"**, and **"That alert was wrong"**. Each one saves the last 30 s ring-buffer window as a WAV with the label and a JSON sidecar (detector trace, sensitivity, app and model version, phone model, mic source used, measured level).
- **Export** button: zips all field-test files and opens the Android share sheet, so the owner can send them to his PC. This is the only way data leaves the phone, and only through the user's own tap. Still no INTERNET permission.
- A **Diagnostics** card: routed input device, audio source (UNPROCESSED or VOICE_RECOGNITION), audio mode, sample rate, current output device (e.g. the Bluetooth headset name/type), whether the session is silenced, and the last alert's latency.
- Write a short `docs\field-test.md`: how the owner runs a test evening (knock soft/normal/hard from outside the closed door at his normal spot, ring the bell, watch a movie on Bluetooth headphones, press the buttons), then exports and copies the zip to `E:\Software\Projects\ListenFor\model\data\real\`.

## 3. Install readiness for the owner's phone
- A release-like build variant that's installable side by side, or a clear debug install path. Plain-language steps in `docs\install.md` for installing the APK on his Android phone (USB/ADB or file transfer). Don't sign with any secret keys. A debug keystore is fine for now.

## Check your own work
Build, run unit tests and lint, and run it on the emulator. Record `review\M3a\motion-*.mp4` (title travel and staggered entrances, light and dark) and `review\M3a\field-test.mp4` (log, mark, export flow). Commit in small commits, excluding `model/`, each ending with the line `Co-Authored-By: Codex <noreply@openai.com>`.

## Finish
`review\M3a\STATUS.md`, then LAST create the empty file `review\M3a\DONE.txt`. Final reply: a short summary with the paths. Don't print secrets.
