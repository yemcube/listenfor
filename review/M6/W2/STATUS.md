# W2 experience: status

Branch `claude/m6-experience-3e59f5`, with `master` merged in. Everything below was checked on the `lf_w2` emulator (Pixel 8, API 37). Nothing was tried on a real phone, so haptic feel and real-room hearing are unverified.

## Review fixes

| # | Fix | Evidence |
|---|---|---|
| 1 | The step total is one number for the run: /10, or /11 with Strong. It changes only at the moment Strong is ticked. Unit tests cover both. | `storyboard/*-09s*`, `*-11s*` |
| 2 | Each setup step has its own picture, each with a still version | `storyboard/`, `recordings/onboarding-*.mp4` |
| 3 | Try it shows live room rings, two knock dots with a tick each, and "heard something, but not a knock" | `storyboard/*-10b*`, `10c`, `10d` |
| 4 | One status component that doesn't look like a choice | any `storyboard/` status line |
| 5 | New copy, and the same privacy wording in Settings | `storyboard/*-03*`, `*-02*` |
| 6 | The Try it alert is labelled Test, pauses nothing and writes no History | `storyboard/light-13-history-after-try-it.png` |
| 7 | After Quick teach, step 7 says the door is taught. Try it matches the built-in knock and "My door". | `storyboard/light-08b*`, `10e`, `10f` |
| 8 | Shared-axis steps, morphing picture, predictive back, haptics | `recordings/`, `haptics-vibrator.txt` |

## Second review round

1. **Playback wording.** "The sound has stopped", "Movie paused", "Media keeps playing" and the **Resume** button now appear only when something was playing and the alert really paused or lowered it. Otherwise the button says **Done** and nothing mentions playback. Our own chime doesn't count as something playing (`storyboard/light-17*`, `light-18*`).
2. **First use.** The Done step and the first listening notification say the phone can be locked and put face-down (`light-11*`, `light-15*`). Home keeps the last alert ("Knock at 6:54 PM · Right?") with Yes / Not a knock until answered or 12 hours old (`light-14*`). History says "No reply yet" (`light-16*`).
3. **Listening screen CPU:** below.
4. **Jank by GPU mode:** below. Still over 5%.
5. **Stop reason.** The card's headline is the reason, with Resume and Dismiss; Dismiss calls `changeSession(context, false)` and clears the message (`light-19-stopped-card.png`, from the UI test). The reason itself comes from W1's code, so a real stop shows it only after the merge.

## Listening CPU (item 3)

CPU seconds per listening hour, benchmark builds, 120 s windows, recorded room noise into the mic (`cpu/measure.sh`, `cpu/results.txt`):

| | Screen off / app hidden | Listening screen showing | Ratio |
|---|---|---|---|
| Before | 1781 | 4820 | 2.7× |
| After | 1822 | 2083 | **1.14×** |

- Target was 1.5× or less. This branch doesn't have W1's faster detector. If the screen's extra 261 CPU s stays the same on the merged build (background about 880), the ratio would be about 1.3×. That is an estimate, not a measurement.
- How: level meter and breathing arches tick 20 times a second, only while the app is visible; the arches are cached textures that only change opacity and size.
- Screen off: 0 frames drawn in 20 s (`cpu/screen-off.txt`).
- The first "after" run in `results.txt` had the mic at 2.13× real time, so it is marked unusable; `after2` is the number above.

## Frame timing (item 4): still over 5%

Janky frames, four open/close cycles each, same script and benchmark builds:

| Renderer | Hearing check | Train at your seat |
|---|---|---|
| Intel host GPU, before this round | 16.5% | 13.6% |
| Intel host GPU | 17.7% | 14.8% (before the first-frame change) |
| NVIDIA RTX 3050, before the change | 16.9% | 14.0% |
| NVIDIA RTX 3050, final build, run 1 | 16.6% | 15.9% |
| NVIDIA RTX 3050, final build, run 2 | 15.9% | 14.5% |
| Software (SwiftShader) | 91.5% | 92.0% |

- **Earlier numbers called "host GPU" were the Intel GPU.** `-gpu host` renders GLES on Intel on this laptop. NVIDIA needs `__NV_PRIME_RENDER_OFFLOAD=1 __GLX_VENDOR_LIBRARY_NAME=nvidia __EGL_VENDOR_LIBRARY_FILENAMES=/usr/share/glvnd/egl_vendor.d/10_nvidia.json` (check `emulator.log`).
- Load was 9 to 11 for the earlier runs and about 2 for the two final ones; the percentage barely moved.
- Of 19 to 20 late frames in each final dump, 2 to 5 had over 8 ms of the app's own work (`jank/late-frames.txt`). The others wait on GPU issue and buffer swap.
- Software mode can't keep up at all (about 110 ms a frame, 35 to 40 ms of it in the swap), so it says nothing about a phone.
- First-frame work: on Train at your seat the voice engine now starts after the page has arrived and the audio-route query no longer runs on every recomposition. Repeat opens went from 18 to 26 ms of app work to 4 to 7 ms. The overall percentage didn't move. Hearing check has nothing heavy to defer. The heaviest app frame left is Home being rebuilt on Back, 20 to 37 ms.
- **Listening, still:** the Intel and NVIDIA runs count about 98% of frames as janky, up from 0.15%. A lone frame at 20 fps gets a 16.7 ms deadline and finishes at about 17.0 ms, nearly all of it the emulator's swap; at 60 fps the queue gave each frame 50 ms. Each frame is done long before the next tick. Not checked on a phone.

## Bugs fixed along the way

- **A crash I introduced earlier on this branch:** the door art's crop could throw on some plate sizes and take Home down. It showed up in the jank run; there is now a unit test.
- Back from Home's "Train at your seat" climbed Room checks → Field test → Settings. It now returns Home (old behaviour in the baseline too).
- At 200% font the numbered step badges clipped their digits.
- UI tests could not run on Android 17 (Espresso updated to 3.7.0).
- Audit F4, F9 (screen side), F10, F11, F12.

## Frame timing, first round (Intel host GPU)

| Journey | Baseline | After round one |
|---|---|---|
| Tab switching | 8.9% | 3.4% |
| Teach a sound open/close | 3.8% | 4.2% |
| Home scroll | 3.2% | 3.2% |
| Settings scroll | 2.7% | 2.6% |

The under-1% target is not met, and F3 is only partly fixed.

## Accessibility, motion, haptics

- Labels and 48 dp targets: 0 problems on all 12 setup steps, Home, History and Settings, at font 1.0 and 2.0 (`a11y.py`, `talkback/audit.md`, `large-text/`). This reads the accessibility tree; **TalkBack was not listened to**.
- At 200% font, pages scroll and buttons move below the fold. Nothing is cut off for good.
- Text contrast passes AA in both themes (computed from the palette).
- Remove animations: `recordings/onboarding-reduce-motion.mp4`.
- Haptics: `docs/haptics.md`, `haptics-vibrator.txt`.

## Tests

- JVM unit tests pass.
- UI tests: 26 pass (`tests/instrumentation-api37.txt`), plus the denied-permissions run (`tests/instrumentation-denied.txt`).
- Resume after the process is killed: `tests/process-death.txt`.

## Recordings

- `recordings/onboarding-light.mp4` (51 s), `onboarding-dark.mp4`, `onboarding-reduce-motion.mp4`
- `recordings/main-screens.mp4`, `health-card.mp4`

## For the merge

- `AndroidSurfaces.kt`: W1 moved the listening notification into `notification(selfTest)`. Keep W1's version and add, at the end of its builder, `.apply { if (!recording && pause == null && warning == null && engine.rooms.progress.value == null && lockHint) setContentText(LOCK_HINT) }`, with the `lockHint`, `TOLD_LOCK` and `LOCK_HINT` lines from this branch.
- `AndroidAlerts.kt`: this branch adds `playing`, `interrupted`, `alertDetail`, `closeLabel` and `chimeUntil`; W1 changes the focus listener and wraps `playChime` in try/catch. Keep both, with the `chimeUntil = …` line inside W1's try, after `track.play()`.
- `NotificationTest.kt` now expects "Done", not "Resume", when nothing is playing.
- `MotionSamples.kt` now ignores samples during a Try it tick (`Haptics.shakingFrom/shakingUntil`). W1 may have edited the same file.
- `Foundation.kt` has a `rehearsing` flag that keeps Try it events out of History.
- `app/build.gradle.kts` gains a `benchmark` build type signed with the debug key. Release signing is untouched.

## Left, not done

- Jank is over 5% on both screens on every renderer here. A real phone is needed.
- Nothing was run with a film actually playing, so "paused" wording after a real pause is covered by the unit test and the code only.
- The merged CPU ratio is estimated.
