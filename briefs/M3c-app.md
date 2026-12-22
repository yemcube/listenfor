# Listen For: App Milestone 3c brief (self-test session for one person testing alone)

You're the Android engineer on **Listen For** (`E:\Software\Projects\ListenFor`). Read `review\M3b\STATUS.md`, `review\M3a\STATUS.md` and `docs\field-test.md` first. Don't touch `model/`.

## Why
The owner is testing **alone**. He leaves the phone where he watches movies, walks to his front door, knocks from outside the closed wooden door, rings his doorbell, and comes back. That takes longer than the 30 s ring buffer, and nobody is near the phone to press "Real knock just now". We need real recordings from his flat to fix the model, so the app needs a guided **Self-test session** that records continuously.

## Build
1. **Self-test** entry in Field test (same visibility rules as Field test). A short guided screen in the app's design language (Cobalt paper, Doorlight, with motion per `docs\motion-engine.md`):
   - Step list: ① Put the phone where you usually watch, mic uncovered. ② Optional: start a movie on your Bluetooth headphones (realistic test). ③ Tap **Start self-test**. ④ Go outside, close the door, and do in this order, waiting about 10 s between groups: **3 soft knock groups, 3 normal, 3 hard, then ring the bell 3 times**. ⑤ Come back, then leave the room as normal for 5 minutes (move around, normal noise). ⑥ Tap **Stop**, tick what you actually did, and **Export**.
   - A clear consent line: "Records continuously until you stop (max 20 min). Stays on this phone until you export."
2. **Continuous recording** from the exact same capture path as listening (built-in mic, UNPROCESSED or VOICE_RECOGNITION, same route checks), saved as 16 kHz mono WAV in private storage. Auto-stop at 20 min. The ongoing notification says "Recording self-test" with a Stop action. Listening and alerts keep running during the session, so we also learn what the app caught live.
3. **Session JSON:** start time, steps ticked, every detector event and near-threshold candidate with its timestamp, alerts shown, sensitivity, model version, phone model and Android version, mic source and route, input level stats, and whether a Bluetooth output was active.
4. **Review list after stopping (nice to have):** the app finds strong impulsive and tonal moments in the recording (simple onset and energy scan) and lists them with timestamps and a play button. The owner can tag each one as Knock / Bell / Other, and the tags go into the JSON. If time is tight, skip this; we can label on the PC from the known order.
5. **Export:** zip (WAV + JSON) via the share sheet, as in Field test. Update `docs\field-test.md` with a plain-language "Testing alone" section, including how to copy the zip to `E:\Software\Projects\ListenFor\model\data\real\` (USB file transfer, or Quick Share/Nearby Share to the PC).

## Check your own work
Emulator: run a 3-minute session with injected audio (room noise, knock groups, a bell), verify the WAV duration, level and timestamps line up with the injected events, and check the export zip. Record `review\M3c\self-test.mp4`. Run unit tests and lint, and build the debug APK (same signing as before, so it installs as an update). Commit in small commits, excluding `model/`, each ending with the line `Co-Authored-By: Codex <noreply@openai.com>`.

## Finish
`review\M3c\STATUS.md` (with the APK path and SHA-256), then LAST create the empty file `review\M3c\DONE.txt`. Final reply: a short summary with the paths. Don't print secrets.
