# M4 · Custom sounds

Listen For 0.4.0 (build 5) can save, arm and detect a sound by its taught name. On Android 15 the final build detected a taught chime at 14% of its enrollment level while Chrome played a video, posted the “Entry chime” notification and recorded the same name in History. The model still falls short of the owner's reliability targets on some sounds.

## What broke in Teach

The previous app wrote the three WAVs directly to a directory derived from the name, wrote a separate label file and published the name through an asynchronous preferences update. The audio and index could get out of sync. An interrupted replacement could also damage an earlier take, and the UI rejected re-teaching an existing name. Rotation could discard the current review. Even a successful save could look like a failure because Home and the listening service filtered for the two built-in sounds. The detector had no stream for a saved profile. The owner's original handset state was unavailable, so the exact failure on that device remains unknown.

Teach now records into a separate draft. The app validates all three examples, commits the new generation through an atomically replaced profile index and then confirms that the sound is saved and active. A failed replacement keeps the previous generation available. Complete legacy recordings can be recovered from their label and files. An incomplete legacy profile stays visible for re-teaching. Names containing “knock” migrate as knocks and other legacy names migrate as tonal sounds. Re-teaching allows an explicit type choice. Settings supports renaming, disabling and forgetting individual sounds.

Nearby mode explains one tap and one normal ring or knock sequence, counts down three seconds and stops shortly after activity or at eight seconds. Solo mode waits 20 seconds, records for up to 60 seconds, then finds and plays the candidate for confirmation. Both show the recorded waveform, the selected interval, a quality verdict and a retry action. Accepted examples and a review already on screen survive recreation. A capture interrupted before review can be retried.

## Matcher results

Each armed profile has its own scoring, alert threshold, rearm and cooldown. Chimes and alarms use pairs of spectral peaks with pitch and timing checks. Knocks combine impact resonance and rhythm with the generic knock score. “That alert was wrong” associates the original event window with its profile and retains up to five negative examples. The Android implementation was checked against Python for per-hop scores, alert onsets and suppression after negative feedback. [V4 contract and references](../../model/CONTRACT.md)

| Evaluation at +5 dB | Recall (target ≥95%) | Mean false alerts/h per enrollment (target ≤0.2) | Worst enrollment, false alerts/h |
|---|---:|---:|---:|
| One installed bell, held-out takes | 10/12 (83.3%) | 0.141 | 0.375 |
| One door, held-out knock takes | 3/4 (75.0%) | 0.141 | 0.188 |
| 24 Visualfy alarm patterns | 847/888 (95.4%) | 0.078 | 1.126 |

Of the 24 Visualfy profiles, 21 reached both targets. Pattern 17 detected only 5/37 takes. Competing alarm patterns triggered the wrong profile in 207/20,424 comparisons. Each enrollment used the same 5.328 hours of negative audio. The deployed operating point was selected during development on these sources. [Full results and trial ledger](../../model/RESULTS.md)

## Build and verification

- The debug APK passed signature verification. Android accepted an in-place update over M3c. APK SHA-256 is `4e2bc13cac2c419bcc7e6f850915afa6c797ee6f7462d8dd82dbb187e5d59052`. The signing certificate SHA-256 matches M3c at `3ad6ba29694f9afdff7598cda15dfb1345d780b62a21fa41ad48f57ab31422bb`. [Installable APK](../../app/build/outputs/apk/debug/app-debug.apk)
- All 12 JVM tests and all 7 Android instrumentation tests passed on the final build. Lint reported 0 errors and 41 warnings. One earlier run timed out waiting for the notification action. That test passed in the final suite.
- The emulator lifecycle checks covered a new name, three examples, save, Home and Settings, two armed sounds, restart, process death, same-name replacement, rename and forget. Back abandoned the draft. A quiet early finish and a microphone privacy interruption both allowed retry. Rotating the reviewed example and killing the background process preserved the selection. Instrumentation injected a full-storage write failure and an incomplete replacement, then reopened the store and verified the previous three examples.
- The nearby video teaches a three-note chime. The solo video includes an uninterrupted 60.04-second microphone capture with the first knock at 27.52 seconds, then two nearby examples to complete enrollment. All six saved WAVs matched their injected sources by normalized cross-correlation (0.67–0.90 for chimes and 0.50–1.00 for knocks). The knock fixture repeats a strike from grizzlypwn’s CC0 recording. [Nearby Teach](teach-here.mp4) · [Solo Teach](teach-alone.mp4) · [Knock source](https://freesound.org/s/347944/)
- The Chrome test injected the same three-note tune about 17.1 dB below enrollment. The final profile scored 1.00 at sample 169312 against its 0.84 threshold. Chrome remained visible and its playback clock advanced through the alert. This exercises concurrent playback on an emulator. Actual speaker-to-microphone leakage and room SNR depend on the phone and the room. The review videos contain emulator speaker output, amplified for audibility. [Quiet chime over Chrome](custom-detect.mp4)
- Field test opened the Android share sheet. The validated zip contained device information, both profiles’ metadata, six taught WAVs and detector log entries, including the named Chrome alert. Field test logs scored near misses within 0.10 of a personal threshold. Instrumentation verified the two-hour cutoff, event-aligned negative feedback and the audio allowlist. Normal listening audio is transient. Explicitly saved Field test and self-test recordings have their own exports.
- The read-only USB pull script uses `run-as` and `logcat -d`. An emulator smoke test produced a readable private-data tar with the profile index and WAVs plus a nonempty logcat file. The default destination is `model/data/real/phone-<timestamp>/`. [Phone pull script](../../tools/pull-phone-data.ps1)
- The test AVD, recordings, datasets, build caches and QA workspace were on E:. The Android emulator briefly registered its running process under the Windows user temp directory on C:. That locator disappeared on shutdown.

## What needs the owner's phone

There were no owner recordings in `model/data/real/` and no physical phone was available. Install the APK as an update to check migration of the owner's existing profile, teach the actual door or bell, and count separate real events and listening hours at the usual watching position. Mark incorrect alerts and missed events in Field test. **Settings → Field test → Share diagnostics** exports the preceding two hours of scores with the taught examples. The USB pull can also collect deliberately saved Field test clips when a missed event needs acoustic analysis. These measurements are needed to establish household recall and false alerts per hour.
