# W2: experience (branch `m6-experience`): onboarding, motion, haptics, delight

Read `briefs/M6/PLAN.md` first; its rules apply. Then read:
- `docs/motion-engine.md`: our motion engine, modelled on the owner's favourite app "Chitti". He loves its feedback, smoothness and responsiveness.
- `review/M5b/STATUS.md`, `review/M5a/STATUS.md`
- the UI code: `Design.kt`, `Motion.kt`, `MotionSamples.kt`, `Home.kt`, `Settings.kt`, `HearingScreen.kt`, `RoomScreens.kt`, `Teaching.kt`, `ExampleScreen.kt`, `ProfileScreen.kt`, `FieldTestScreen.kt`, `SelfTestScreen.kt`, `MainActivity.kt`

The look is **Doorlight in the Cobalt paper palette**: light-first, cobalt on cool white, plus Cobalt dark, with Instrument Serif headlines and DM Sans body text. **Keep it.** The owner rejects beige, amber, olive and other "AI-looking" palettes.

Start by planning and storyboarding from the code while W0 sets up the Asus. **Don't build or start an emulator until `~/projects/ListenFor/.m6/SETUP-DONE` exists.** Then `git merge master` and read `review/M6/SETUP.md`. W0 keeps adding findings to `review/M6/AUDIT.md`: re-read it every hour and own every UX, jank or polish finding.

The owner's words: the app must be **"butter smooth"**, with a **great engine**, **haptics**, and users must **feel delighted every time they use it**. Plus a **very good, detailed, focused onboarding**.

## 1. Onboarding (first run; it can be replayed from Settings)
Focused: one idea per screen, plain short words, and progress shown. It resumes where the user left off if they leave. Each step can be skipped where that's safe, and skipped steps show later as gentle reminders. Suggested flow (improve it if you can):
1. **Welcome.** What Listen For does, in one line: "Hear your door while you wear headphones." Plus the promise: your music and movie sound never changes; the phone's own mic listens.
2. **How it works:** a short animated scene showing the phone at your seat, the door, a knock, and a tick in your headphones.
3. **Permissions, one at a time, each with a "why" first:**
   - microphone
   - notifications
   - full-screen alerts (if the user picks strong alerts)
   - background/battery: show the right path for the device maker, in plain steps, and verify the result live
4. **Headphones:** detects whether Bluetooth or wired headphones are connected, and explains that alerts and the tick play through them.
5. **Your spot:** where you usually watch (Sofa, Bed, Desk…).
6. **Teach your door:** a choice between the guided Room check, a quick Teach, or "Use built-in knock detection for now".
7. **Alert style:** a tick for "maybe" plus pause or lower the volume for "sure". Preview each one, with haptics.
8. **Try it:** Hearing check, "knock or tap near the phone now", with live feedback and a celebratory success moment.
9. **Done:** listening turns on, and the ongoing notification is explained in one line.

Use `HealthBus` (the shared API in PLAN.md) for the live state. Also render it on Home as a calm "needs attention" card, with one-tap fixes for each `HealthIssue`.

## 2. Motion engine and "butter smooth"
- Audit every screen and transition against `docs/motion-engine.md`: spring physics, shared-element title travel, staggered entrances, interruptible animations, and press feedback on every tappable element.
- Android 14+ **predictive back**, with animated previews.
- 120 Hz friendly: no layout thrash. Profile recompositions (Layout Inspector counts or composition tracing) and remove needless ones. Use stable state, `derivedStateOf`, `remember`, and lazy lists with keys.
- Respect **Remove animations** and reduce-motion: honour `ANIMATOR_DURATION_SCALE = 0` with instant but still clear transitions.
- Measure jank per screen (`dumpsys gfxinfo … framestats`) before and after. The target is < 1% janky frames on the emulator for every scripted journey.

## 3. Haptics language
- A small `Haptics` module built on `VibrationEffect.Composition` primitives (CLICK, TICK, LOW_TICK, THUD, QUICK_RISE, SLOW_RISE, SPIN), where the device supports them (`areAllPrimitivesSupported`), with tuned waveform fallbacks, and `View.performHapticFeedback` constants for standard UI feedback.
- Map them to moments:
  - toggle listening on and off
  - press feedback
  - teach step captured
  - example accepted
  - success
  - error
  - a "knock-knock" pattern for a door alert and a softer one for the "maybe" tick
  - an onboarding completion flourish
- Respect the system haptic settings, plus an in-app "Haptics" toggle.
- Log every haptic event in debug builds. Verify on the emulator with `dumpsys vibrator_manager` history; the emulator can't be felt. Write the full map into `docs/haptics.md`.

## 4. Delight and polish
- Micro-interactions: listening "breathing" on Home, the knock rings on the door illustration, satisfying confirmations, and friendly empty states.
- Consistent spacing and type.
- Copy that is plain and warm.
- Everything reachable in one or two taps.
- Accessibility:
  - TalkBack labels and order
  - font scale up to 200% without clipping
  - touch targets of 48 dp or more
  - contrast AA in light and dark

## Checkpoint with the boss
When the onboarding storyboard exists, post it to `review/M6/W2/storyboard/` and **commit**:
- PNG per step, light and dark (render Compose previews to images, or take emulator screenshots)
- a one-page `storyboard.md` with the copy

Then keep implementing. The boss may send feedback by message; apply it when it arrives.

## Tests and evidence
- Compose UI tests for onboarding (all paths: grant, deny, skip, resume after process death) and for the health card actions.
- Screen recordings:
  - full onboarding, light and dark
  - every main screen journey
  - health-card fixes
  - reduce-motion mode
- A jank table before and after.

Merge `master` in before finishing.

Write `review/M6/W2/STATUS.md` in plain words, with the evidence links. LAST, create `review/M6/W2/DONE.txt`.
