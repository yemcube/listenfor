# Listen For: Milestone 4 brief (custom sounds that actually work)

You're the engineer on **Listen For** (`E:\Software\Projects\ListenFor`), working across both `app\` and `model\` for this milestone. Read `review\M3c\STATUS.md`, `review\M2\STATUS.md`, `model\STATUS.md`, `model\CONTRACT.md` (v2 and v3) and `docs\motion-engine.md` first.

Storage rule: C: is nearly full. Put any emulator, QA temp files, datasets and caches on **E:** (e.g. `E:\Software\QA-Temp\ListenFor-M4\`). AVDs already live on E: through a junction.

## What the owner reported after testing on his real phone
1. "I added a custom sound and trained it, but I could not save it properly." → there's a **save bug** in Teach / custom profiles.
2. "It does not say whether I should tap once or tap twice, or how I should record." → the **Teach flow has no clear instructions**.
3. "Sometimes it works, sometimes it doesn't. The identification is really poor." → detection is unreliable. Note: M2 STATUS says personal matching is still **pending**, so a taught sound is never actually listened for. The UI promises something the app doesn't do.
4. He tests **alone**: he can't stand at the door ringing the bell and tap Record in his room at the same time.

## 1. Find and fix the save bug
Go through the full custom-sound lifecycle on an emulator and with unit/instrumentation tests: new name → 3 examples → save → appears on Home and in Settings → survives app restart and process death → re-teach the same name → rename → forget → teach several sounds. Also cover the edge cases: back button mid-flow, rotation, mic interrupted mid-recording, low storage, a quiet example retried, finishing early. Fix the root cause or causes, and write down what was broken in STATUS.

## 2. A Teach flow that tells people exactly what to do
In the app's design language (Cobalt paper / Doorlight, motion per `docs\motion-engine.md`, plain short copy):
- Before recording, explain clearly: "Tap **Record** once. Then make the sound one time, the way it normally happens (ring the bell once, or knock like a visitor would: 3–4 knocks). Recording stops by itself."
- **Two ways to record:**
  - **I'll make the sound here:** 3-2-1 countdown, then records up to ~8 s, auto-stops shortly after the sound ends.
  - **I'm alone — give me time:** "Recording starts in 20 s and runs for 60 s. Put the phone where you watch, go to the door, and ring or knock." The app then **finds the sound in the recording by itself** (onset/energy and tonal scan), shows the found part highlighted on the waveform, plays it back, and asks "Is this the sound?" (Yes / Try again).
- After each example: show the captured waveform with the sound highlighted, a play button, and a clear quality verdict ("Good", or "Too quiet: move closer or make it louder", or "Too much noise: try again"). Re-record is always possible.
- Progress "Example 1 of 3" with a clear Save at the end, plus confirmation that it's saved and **active**, with the profile visible on Home.

## 3. Personal matching that really detects taught sounds
Design it, prove it in `model\`, then implement it in the app (the app must match the Python reference):
- **Doorbells, alarms, timers, chimes (tonal, repeatable):** an **audio fingerprint** of spectral-peak landmarks (Shazam-style constellation hashing, robust to noise and level), plus a check of the tonal pattern (pitch steps and timing). A specific doorbell tune should match even when quiet and noisy, and almost never false-match.
- **Knocks on the user's own door:** the per-impact spectral and resonance template from their examples, plus the rhythm check, combined with the generic knock score.
- The v3 embedding prototype can be a supporting signal, but on its own it gave **14 false alerts/hour**. Don't ship it alone.
- Negatives: clips saved through "That alert was wrong" become negative examples for that profile.
- Evaluate in `model\` on: the Visualfy alarm patterns, separate takes of the same installed bell (from M3), the owner's taught examples if present, and the long negative audio. **Targets for a taught sound:** ≥ 95% recall at +5 dB on different takes, ≤ 0.2 false alerts/hour. Report honestly in `model\RESULTS.md` (an M4 section).
- Write the maths and parameters into `model\CONTRACT.md` as v4 (personal profiles), and the reference into `model\reference\`. Implement it in the app with a parity test on fixtures.
- Each custom profile on Home shows that it's armed. History shows which profile fired.

## 4. Help us see why detection is flaky on the real phone
- Every alert and every near-miss is logged with scores in Field test (already partly there). Add an in-app **"Share diagnostics"** button in Field test that exports the last 2 hours of the detector log, profile metadata, taught example WAVs and device info as a zip via the share sheet. No audio of normal listening is included except taught examples, Field test clips and self-test recordings. The owner will send it to the PC.
- Write a pull script `tools\pull-phone-data.ps1` that, with a USB-connected phone and USB debugging on (debug build), copies the app's private data (`run-as com.littyl.listenfor`) and `logcat` into `E:\Software\Projects\ListenFor\model\data\real\phone-<date>\`. Read-only on the phone: nothing gets deleted there.

## Check your own work
Unit and instrumentation tests; an emulator run of both Teach modes with injected audio (a doorbell tune and knocks), then detection of the taught doorbell at reduced level with a video playing in Chrome. Record `review\M4\teach-here.mp4`, `review\M4\teach-alone.mp4` and `review\M4\custom-detect.mp4`. Build the debug APK (same signing, so it installs as an update). Commit in small commits (app and model, never `model/data/`), each ending with the line `Co-Authored-By: Codex <noreply@openai.com>`.

## Finish
`review\M4\STATUS.md`: the save bug's root cause, what changed, matcher numbers against the targets, the APK path and SHA-256, and what still needs the owner's phone. LAST create the empty file `review\M4\DONE.txt`. Final reply: a short summary with the paths. Don't print secrets.
