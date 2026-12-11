# M6 W1: reliability and engine

Branch `claude/m6-reliability-e2280d`, with W2 merged in. Everything below ran on `lf_w1` (emulators on the Asus,
with sound injected digitally), so none of it says anything about range or accuracy in a real room, or about
what a particular phone maker's battery manager does.

## In short

Listening now rides out the interruptions that used to end it, and when Android does end it, the phone says so and
offers one tap to start again. In an 8-hour run all 48 knocks and bells alerted, none of 48 household noises did,
and there were no crashes. The emulator's microphone faulted 7 times in that run, and **the test script, not the
app, restarted listening each time**. The app now has its own check for that fault, but **it has not met the real
fault yet**: it never happened in a 3-hour follow-up run, so the check has only been unit tested and forced.
Background CPU is 37 to 41% lower than 0.6.0, short of the brief's target of 43%. The detector's scores are
unchanged.

## 8-hour soak

Android 17, release-style build, screen off except an hour of Chrome playing video, deep Doze forced twice for 30
minutes, a knock or doorbell every 10 minutes at four levels and a household noise between each
(`soak/run8h/soak.png`, raw data beside it). It ran the build from **before** the merge with W2 and before the
audio pace check.

| Measure | Result |
| --- | --- |
| Alerts delivered / expected | 48 / 48 (knock 24/24, doorbell 24/24; 0, -10, -20 and -30 dB 12/12 each) |
| Delay from the sound | median 0.8 s, 90th percentile 1.2 s, slowest 1.8 s (includes about 0.2 s of injector start-up) |
| False alerts | 0 / 48 |
| Process or service restarts by Android | 0 |
| Crashes, ANRs | 0 |
| Memory (PSS) | 98 MB at start and end, +0.5 MB per hour |
| CPU | 621 CPU-s per listening hour (screen off; 707 while Chrome played) |

### The 7 audio faults

The emulator's microphone sometimes delivers audio 1.6 to 4.5 times faster than real time. Detection hears
nonsense then (an earlier dry run missed a chime this way).

**(a) Recovered by the app itself: 0.** The app had no check for this fault, and its lost-samples check cannot see
it, because the emulator's frame counter races along with the audio. The app's log shows no fault of its own.

**(b) The test script stepped in: 7** (minutes 0.6, 62, 72, 192, 195, 207, 350). It stopped and started listening,
about 6 s deaf each time. Without it the app would have gone on saying "Listening" while hearing sped-up audio, for
as long as the fault lasted; another emulator on this PC stayed fast for 15 minutes.

**(c) Counted only where the script had not stepped in since the previous knock or bell: 42 of 42 alerted.** The
other 6 also alerted. No sound was played during a faulted minute (`soak/run8h/split.txt`).

**Can it happen on a real phone?** A microphone's own clock cannot run fast, so I do not expect it. A stuck vendor
audio driver that returns without waiting would look the same, and I cannot rule that out. The related fault that
real phones do have, samples lost under load, already reopens the microphone (F14).

**So the app now checks.** If audio arrives faster than 1.1x real time for six 10-second slices in a row it reopens
the microphone and logs the rate. Audio that arrives after a gap in reading (stall, Doze, processor asleep) is not
counted, so catching up cannot trip it. Unit tests with a made-up clock: steady and slow audio, backlog after gaps and
short fast spells do not trip it; 1.2x, 2x and 4x do. It fired 0 times in the device tests and survival runs.

### Follow-up run on the merged build, script restarts off

3 hours with the same plan on a shorter clock: 48 knocks and bells and 48 household noises, Doze twice, an
hour's share of Chrome video (`soak/followup3h/`).

| Measure | Result |
| --- | --- |
| Alerts delivered / expected | 48 / 48 |
| False alerts | 0 / 48 |
| Delay from the sound | median 0.8 s, slowest 1.3 s |
| Crashes, ANRs, process restarts, microphone reopenings | 0 |
| Audio pace | 1.00x in all 181 samples |
| **Times the pace check fired** | **0** |
| Deaf time | none |
| CPU | 597 CPU-s per listening hour |
| Memory (PSS) | 105 MB at the start, 114 MB at the end |

**The pace check fired 0 times because the fault did not happen**, so this run shows only that it does not fire on
healthy audio. To see it work on a device, a throwaway build with the limit set to 0.9x was run once: it fired after
60 s each time (twice), the microphone was closed for about 0.35 s, and a knock afterwards alerted
(`soak/paceguard-forced.txt`). With the real limit, a fault would mean about 60 to 70 s of degraded hearing, then
that short reopening.

**Memory rises, then stops.** The app keeps the audio behind each of the last 48 alerts for the "Right?" question,
about 7 MB when full (`LiveListening.kt`, `LruCache(48)`), and drops to 8 clips when Android asks for memory. This
run had 48 alerts in 3 hours, so it filled quickly; comparing heap dumps from the start and the end showed those
clips as the growth. Nothing else grew by more than a third of a megabyte.

## What happens now

| What happens to the phone | Before (0.6.0) | Now |
| --- | --- | --- |
| Phone call, answered or not | Listening ended for good | Pauses, says "Paused during a call", resumes |
| Another app takes the mic | Listening ended for good | Says "Not hearing: mic in use", resumes by itself |
| Mic errors, dead audio server, lost samples, route change | Listening ended | Reopens the mic, waiting longer after each failure |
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
| F2 | High CPU, much of it garbage collection | Much better, not gone: 41% less in the background. See CPU below |
| F3 | Dropped frames on tab changes and two screens | W2's (screens) |
| F4 | Doorbell history entries ask "Not a knock" | W2's (words) |
| F5 | Full storage crashes the app | Fixed |
| F6 | A phone call ends listening for good | Fixed |
| F7 | A call-style recorder ends listening for good | Fixed |
| F8 | You are not told when listening stops | Fixed. With notifications off there is no way to post one, so the app says why when next opened |
| F9 | Alerts blocked, app still says "Listening" | Fixed: the notification says so, and Home shows W2's card |
| F10 | Disk reads on the main thread | Fixed. A few small state files are still read at startup, in one explicitly allowed step; saved Room checks and sound changes moved off the main thread |
| F11 | Landscape hides the main button | W2's (layout) |
| F12 | Rotating closes the phone-speaker dialog | W2's (screens) |
| F13 | APK size | No change needed from me. The older TensorFlow Lite model is in use (it gives the doorbell alert), so it cannot be removed |
| F14 | One "samples were lost" check ends listening for good | Fixed. Like every microphone fault except a removed permission, it now reopens the microphone (`RecoveryTest.onlyARemovedPermissionEndsTheSession` covers each fault) |

## CPU

CPU seconds per hour of listening with two taught sounds, release-style build, each run 3 minutes with the audio
checked to arrive at real-time speed. The figures move with the load on this PC, so compare only within a row.

| When and what | 0.6.0 | This branch | Change |
| --- | --- | --- | --- |
| **Merged build**, app in the background, silence (two runs each) | 951, 928 | 597, 580 | **37% less** |
| **Merged build**, listening screen showing (one run each) | 2531 | 1433 | **43% less** |
| Before the merge, background, silence (two runs each) | 1495 | 883 | 41% less |
| Before the merge, background, household noise (two runs each) | 1618 | 948 | 41% less |
| Before the merge, debug build, background, silence (two runs each) | 1810 | 1193 | 34% less |

Raw output: `cpu/results-merged.txt`, `cpu/results.txt`, `cpu/results-noise.txt`.

**The brief's target is not quite met.** It asked for 440 to come down to 250 or less in the background, a cut of
43%; this is 37 to 41%. The absolute numbers cannot be compared: 0.6.0 itself reads far above 440 on this PC. What is
left is mostly the older TensorFlow Lite doorbell model (about 60% of listening CPU in a profile), and running it
less often or differently would change scores. A first measurement had shown a 49% cut; the emulator's microphone
was running fast then, and those numbers are discarded. Leaving the listening screen showing costs about 2.4 times
as much as the background.

## Detector scores are unchanged

The old and new detector were fed the same 30 minutes of synthetic audio in three modes and gave bit-identical
scores, alerts and room thresholds (`detector/equivalence.txt`). The Kotlin parity tests pass on the JVM and on both
Android versions, and the Python reference regenerates the same fixtures they check against (`parity.txt`). A packet
longer than the app ever sends could crash the old detector; that is fixed and has a test.

## Tests

| Check | Result |
| --- | --- |
| JVM tests, merged build | 50 passed |
| Device tests, Android 17, final build | 37 passed, plus the denied-permissions test |
| Device tests, Android 10 (API 29), final build | 36 passed |
| Survival cases, merged build, Android 17 | Call (unanswered, answered), second recorder, mic taken, kill, permission removed, reboot: each ended listening or ready to resume with one tap, and a knock alerted afterwards |
| Survival cases, Android 10 | Background, kill, call, Doze, reboot: listening again by itself and a knock alerted. Permission removed: says so |
| Monkey, 5 seeds of 50,000 events (before the merge) | 0 app crashes, ANRs, stalls, StrictMode reports or leaks |
| Monkey, 1 seed of 50,000 events on the merged build (debug) | 0 app crashes, ANRs, stalls, StrictMode reports or leaks |

On the Android 10 emulator image, Google's own hotword recorder holds the microphone, and Android silences the app
while it does: the app says "Not hearing: mic in use", which is true. That recorder was switched off for the cases
there (`api29/run.sh`).

## The merge with W2

Conflicts were in `build.gradle.kts` (one `benchmark` build type kept; release signing untouched),
`AndroidAlerts.kt`, `AndroidSurfaces.kt`, `Foundation.kt` and `RoomScreens.kt`. What the merge broke or exposed,
all fixed:

- While listening was paused, W2's card showed "Try again", which was the Home toggle and **stopped listening**.
  It also said "Another app has the microphone" during a call or with the mic switched off. It now shows the real
  reason with no button, and Home no longer says "Listening." while it is not.
- Four of W2's card tests failed, because the real publisher overwrote their made-up problems. The publisher now
  has a test seam, and a new test takes a real stop to the card and its Dismiss button.
- The reason for a stop reaches the card with Resume, and Dismiss calls `changeSession(context, false)`
  (`survival/merged-results.txt`, `survival/merged/`).

## Not verified

- Bluetooth connecting or disconnecting, and plugging headphones, during listening. The emulator cannot do either.
  The recovery path is covered with a fake microphone only.
- Anything a phone maker adds on top of Android (aggressive task killers).
- The audio pace check against a real fast microphone (see the follow-up run).
- The 5-minute watchdog alarm firing on its own: in every kill test Android restarted the service first.
- The audio thread is not free of allocations. Garbage collection fell from about 11 s to under 0.5 s of CPU in a
  3-minute window, but small per-packet objects remain.

## Notes for whoever releases

- New in `build.gradle.kts`: LeakCanary in debug builds only, and the `benchmark` build type. Neither build asks for
  internet (`permissions.txt`); the two storage permissions in the debug build come from LeakCanary.

## Evidence

All under `review/M6/W1/`.

| What | Where |
| --- | --- |
| 8-hour soak: chart, raw data, who handled the faults | `soak/run8h/` |
| Follow-up soak on the merged build | `soak/followup3h/` |
| Pace check forced to fire | `soak/paceguard-forced.txt` |
| Reboot, then tap to resume (video) | `evidence/reboot-resume.mp4`, `evidence/reboot-notification.png` |
| Another app takes the mic (video) | `evidence/mic-taken.mp4` |
| Permission removed while listening (video) | `evidence/permission-revoked.mp4` |
| App killed, then tap to resume (video) | `evidence/kill-restart.mp4` |
| The audit's background cases (before the merge) | `survival/results.txt` |
| Short cases on the merged build, with screenshots | `survival/merged-results.txt`, `survival/merged/` |
| Android 10 (API 29) cases and tests | `api29/` |
| CPU | `cpu/` |
| Monkey | `monkey/results.txt` |
| Device tests | `instrumentation-api37.txt`, `api29/instrumentation.txt` |

The videos show the screens from before the merge with W2.
