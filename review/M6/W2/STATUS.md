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

1. "The sound has stopped", "Movie paused" and "Media keeps playing" now appear only when something was playing and the alert really paused or lowered it.
2. The Done step and the first listening notification say the phone can be locked and put face-down. Home keeps the last alert ("Knock at 3:05 · Right?") with Yes / Not a knock until answered or 12 hours old. History says "No reply yet".
3. Listening screen: see *Listening CPU* below.
4. Jank by GPU mode: see *Frame timing* below.
5. When listening stops by itself, the card's headline is the reason, with Resume and Dismiss (`changeSession(context, false)`, which also clears the message). The reason comes from W1's code, so end to end it works only after the merge; the screen side has a UI test.

## Bugs fixed along the way

- **A crash I introduced earlier on this branch:** the door art's crop could throw on some plate sizes and take Home down. It showed up in the jank run; there is now a unit test.
- Back from Home's "Train at your seat" climbed Room checks → Field test → Settings. It now returns Home (old behaviour in the baseline too).
- At 200% font the numbered step badges clipped their digits.
- UI tests could not run on Android 17 (Espresso updated to 3.7.0).
- Audit F4, F9 (screen side), F10, F11, F12.

## Frame timing: the under-1% target is not met

Same script, same emulator, benchmark builds, other workers running (load 5 to 12). Janky frames:

| Journey | Before | After |
|---|---|---|
| Tab switching | 8.9% | 3.4% |
| Hearing check open/close | 15.2% | 16.5% |
| Train at your seat open/close | 10.6% (69 frames) | 13.6% (30 frames) |
| Teach a sound open/close | 3.8% | 4.2% |
| Home scroll | 3.2% | 3.2% |
| Settings scroll | 2.7% | 2.6% |
| Listening, still | 0.15% | 0.15% |

- **F3 is only partly fixed.** Tabs improved; opening Hearing check did not.
- The seat percentages are not comparable: the old build goes back through three more screens, which adds many cheap frames. Late frames fell from 69 to 30.
- In late frames the app's own work (input, animation, layout, record) is about 1 to 3 ms. The time is in GPU issue and buffer swap, about 15 ms of a 16.7 ms budget on this emulator (`jank/after/*.txt`). A real phone is needed to say whether any of it is visible.

## Accessibility, motion, haptics

- Labels and 48 dp targets: 0 problems on all 12 setup steps, Home, History and Settings, at font 1.0 and 2.0 (`a11y.py`, `talkback/audit.md`, `large-text/`). This reads the accessibility tree; **TalkBack was not listened to**.
- At 200% font, pages scroll and buttons move below the fold. Nothing is cut off for good.
- Text contrast passes AA in both themes (computed from the palette).
- Remove animations: `recordings/onboarding-reduce-motion.mp4`.
- Haptics: `docs/haptics.md`, `haptics-vibrator.txt`.

## Tests

- JVM unit tests pass.
- UI tests: 24 pass (`tests/instrumentation-api37.txt`), plus the denied-permissions run (`tests/instrumentation-denied.txt`).
- Resume after the process is killed: `tests/process-death.txt`.

## Recordings

- `recordings/onboarding-light.mp4` (51 s), `onboarding-dark.mp4`, `onboarding-reduce-motion.mp4`
- `recordings/main-screens.mp4`, `health-card.mp4`

## For the merge

- `AndroidSurfaces.kt`: W1 moved the listening notification into `notification(selfTest)`. Keep W1's version and add, at the end of its builder, `.apply { if (!recording && pause == null && warning == null && engine.rooms.progress.value == null && lockHint) setContentText(LOCK_HINT) }`, with the `lockHint`, `TOLD_LOCK` and `LOCK_HINT` lines from this branch.
- `AndroidAlerts.kt`: this branch adds `playing`, `interrupted` and `alertDetail`; W1 changes the focus listener and `playChime`. Keep both.

- `MotionSamples.kt` now ignores samples during a Try it tick (`Haptics.shakingFrom/shakingUntil`). W1 may have edited the same file.
- `Foundation.kt` has a `rehearsing` flag that keeps Try it events out of History.
- `app/build.gradle.kts` gains a `benchmark` build type signed with the debug key. Release signing is untouched.

## Left, not done

- A real alert says "The sound has stopped" even when nothing was playing. Only the Try it alert was changed.
- From the audit's first-use notes: nothing says you can lock the phone; Home shows no "knock at 3:05" after an alert; History rows read "Unanswered".
