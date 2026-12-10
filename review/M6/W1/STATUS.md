# M6 W1: reliability and engine

Branch `claude/m6-reliability-e2280d`. Everything below ran on `lf_w1` (Android 17 / API 37 emulator on the Asus,
with sound injected digitally), so none of it says anything about range or accuracy in a real room, or about
what a particular phone maker's battery manager does.

## In short

Listening now rides out the interruptions that used to end it, and when Android does end it, the phone says so and
offers one tap to start again. Background CPU use is 41% lower than 0.6.0, and the detector's scores are unchanged.

<!-- SOAK-SUMMARY -->

## What happens now

| What happens to the phone | Before (0.6.0) | Now |
| --- | --- | --- |
| Phone call, answered or not | Listening ended for good | Pauses, says "Paused during a call", resumes |
| Another app takes the mic | Listening ended for good | Says "Not hearing: mic in use", resumes by itself |
| Mic errors, dead audio server, stuck read, route change | Listening ended | Reopens the mic, waiting longer after each failure |
| Android kills the app | Nothing, no notice | "Listening stopped", Resume button |
| Phone restarts, app is updated | Nothing | "Listening is off", Resume button |
| Mic permission removed | Notification vanished | "Microphone access is off", within seconds |
| Alerts switched off in Android | Said "Listening", alerts went nowhere | Listening notification says "Alerts are blocked in settings" |
| Storage full | Crashed | Keeps listening and says storage is nearly full |

Android 11 and later never let an app start the microphone from the background or from boot, which is why those
cases end in a notice with a button and not in an automatic restart. On Android 10 and earlier the app restarts
listening by itself.

**Force stop** (App info, or "Stop" in the task manager): nothing of the app can run afterwards, no notification and
no alarm, until the owner opens it. It then says listening stopped. This is Android's design and has no workaround.

## Audit findings

| # | Finding | Result |
| --- | --- | --- |
| F1 | Field log grows 11 MB per listening hour | Fixed. Written only when the Field test screen is available, which is also the only way to share it; capped at 3 days and 64 MB |
| F2 | 77 to 123% of a core, much of it garbage collection | Much better, not gone: 41% less in the background. See CPU below |
| F3 | Dropped frames on tab changes and two screens | Not mine (screens, W2) |
| F4 | Doorbell history entries ask "Not a knock" | Not mine (words, W2) |
| F5 | Full storage crashes the app | Fixed |
| F6 | A phone call ends listening for good | Fixed |
| F7 | A call-style recorder ends listening for good | Fixed |
| F8 | You are not told when listening stops | Fixed. With notifications off there is no way to post one, so the app says why when next opened |
| F9 | Alerts blocked, app still says "Listening" | Fixed in the notification and in `HealthBus`; the in-app card is W2's |
| F10 | Disk reads on the main thread | Fixed. A few small state files are still read at startup, in one explicitly allowed step; saved Room checks and sound changes moved off the main thread |
| F11 | Landscape hides the main button | Not mine (layout, W2) |
| F12 | Rotating closes the phone-speaker dialog | Not mine (screens, W2) |
| F13 | APK size | No change needed from me. The older TensorFlow Lite model is in use (it gives the doorbell alert), so it cannot be removed |
| F14 | One "samples were lost" check ends listening for good | Fixed. Like every microphone fault except a removed permission, it now reopens the microphone (`RecoveryTest.onlyARemovedPermissionEndsTheSession` covers each fault) |

## CPU

CPU seconds per hour of listening with the app in the background and two taught sounds, on `lf_w1`. Every figure
is two runs of 3 minutes, with the audio checked to arrive at real-time speed (`cpu/measure.sh`).

| Build and input | 0.6.0 | Now | Change |
| --- | --- | --- | --- |
| Release-style, silence | 1495 | 883 | 41% less |
| Release-style, household noise | 1618 | 948 | 41% less |
| Debug, silence | 1810 | 1193 | 34% less |

**The brief's target is only nearly met.** It asked for 440 to come down to 250 or less, a cut of 43%; this is 41%.
The absolute numbers cannot be compared: 0.6.0 itself reads far above 440 on this PC. What is left is mostly the
older TensorFlow Lite doorbell model (about 60% of listening CPU in a profile), and running it less often or
differently would change scores. A first measurement had shown a 49% cut; the emulator's microphone was running
fast then, and those numbers are discarded.

For W2: the audit (F2) measures about three times more CPU with the listening screen visible than in the
background. That is the screen's animation, not the detector.

## Detector scores are unchanged

The old and new detector were fed the same 30 minutes of synthetic audio in three modes and gave bit-identical
scores, alerts and room thresholds (`detector/equivalence.txt`). The Kotlin and Python parity tests pass. A packet
longer than the app ever sends could crash the old detector; that is fixed and has a test.

## Tests

<!-- TESTS -->

## Not verified

- Bluetooth connecting or disconnecting, and plugging headphones, during listening. The emulator cannot do either.
  The recovery path is covered with a fake microphone only.
- Anything a phone maker adds on top of Android (aggressive task killers).
- The 5-minute watchdog alarm firing on its own: in every kill test Android restarted the service first.
- The audio thread is not free of allocations. Garbage collection fell from about 11 s to under 0.5 s of CPU in a
  3-minute window, but small per-packet objects remain.

## For W2 and whoever merges

- `HealthBus` is published from `Reliability.kt` and refreshed whenever an activity resumes.
- `StoppedBySystem` stays until listening starts again. A "dismiss" button can call `changeSession(context, false)`.
- `app.listening.error` now carries the stop reason, so Home can show it.
- Small edits in files W2 also changes, so expect to check the merge: `MainActivity.kt` (sound switch),
  `ExampleScreen.kt` (rename and forget), `RoomScreens.kt` (loading saved checks), `AndroidSurfaces.kt`,
  `AndroidAlerts.kt`, `AndroidManifest.xml`, `build.gradle.kts`.
- New in `build.gradle.kts`: a `benchmark` build type (release code, debug key) for soak and CPU runs, and
  LeakCanary in debug builds only. Release signing is untouched. Neither build asks for internet
  (`permissions.txt`); the two storage permissions in the debug build come from LeakCanary.

## Evidence

All under `review/M6/W1/`.

| What | Where |
| --- | --- |
| Reboot, then tap to resume | `evidence/reboot-resume.mp4`, `evidence/reboot-notification.png` |
| Another app takes the mic | `evidence/mic-taken.mp4` |
| Permission removed while listening | `evidence/permission-revoked.mp4` |
| App killed, then tap to resume | `evidence/kill-restart.mp4` |
| The audit's background cases | `survival/results.txt` (runner: `survival/run.sh`) |
| Monkey | `monkey/results.txt` (runner: `monkey/run.sh`) |
| Soak | `soak/` |
