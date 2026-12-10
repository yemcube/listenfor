# Haptics in Listen For

Every vibration the app can make, and when. The code is `app/src/main/java/com/littyl/listenfor/Haptics.kt`; the alert channels are in `AndroidSurfaces.kt`.

## Rules

- **Interface feedback** uses `View.performHapticFeedback`, so Android's own touch-feedback setting applies.
- **Moments** use `VibrationEffect.Composition` primitives when the phone says it supports all of them (`areAllPrimitivesSupported`). Otherwise they use the waveform in the table, with amplitudes where the motor can do them. `THUD`, `SPIN` and `LOW_TICK` need Android 12.
- Compositions and waveforms played in the app are sent as *touch* vibrations, so Android 13+ silences them when touch feedback is off. On older versions the app checks that setting itself.
- The one exception is the quiet *maybe a knock* tick (`MaybeTick`). It has to reach the user with the app in the background, so it is sent as a *notification* vibration. The in-app Haptics switch still turns it off.
- **Settings → Feel → Haptics** turns all of the above off.
- **Door alerts** vibrate through their notification channel. They follow Android's notification settings and Do Not Disturb, not the Haptics switch: they are the alert.
- Debug builds log each event: `adb logcat -s ListenForHaptics`.

## Setup's *Try it*

- Each knock the microphone picks up gives one `Press` tick as its dot fills. The tick would shake the accelerometer that the detector uses to reject phone movement, so motion samples from the 120 ms of each tick are ignored (`Haptics.impact`, `MotionSamples`). Counting stops once the detector fires.
- The knock that is heard gives `Success`. Setup posts a test notification, which vibrates through its channel; the app adds its own `Knock` only when notifications are off.

## Map

Scale is the primitive's strength; "+40" is the pause in ms before it. Waveforms read `off/on` in ms @ amplitude (0–255).

| Event | Moment | Primitives | Waveform fallback |
|---|---|---|---|
| `Press` | Any button, tab, row or card | `CLOCK_TICK` constant | system |
| `ToggleOn` / `ToggleOff` | A switch, checkbox or radio choice | `TOGGLE_ON` / `TOGGLE_OFF` (34+), else `CONTEXT_CLICK` | system |
| `Confirm` | "Yes, that's my door", save a missed sound | `CONFIRM` (30+), else `VIRTUAL_KEY` | system |
| `Reject` | "Not a knock", a name that can't be used | `REJECT` (30+), else `LONG_PRESS` | system |
| `ListenOn` | Start listening | QUICK_RISE 0.7, CLICK 1.0 +40 | 20@60, 30@180 |
| `ListenOff` | Stop listening | QUICK_FALL 0.6, LOW_TICK 0.8 +40 | 30@140, 15@60 |
| `Captured` | A teach example recorded well | TICK 0.8, TICK 1.0 +70 | 12@120, 18@180 |
| `Accepted` | A teach example kept | QUICK_RISE 0.5, CLICK 0.8 +30 | 15@80, 24@170 |
| `Success` | Permission granted in setup, third example saved, first knock heard | QUICK_RISE 0.6, CLICK 1.0 +60, TICK 0.6 +110 | 18@90, 30@220, 12@100 |
| `Error` | Recording too quiet or noisy, a save that failed | THUD 0.8, THUD 0.6 +90 | 45@200, 45@150 |
| `Knock` | Knock-knock, pause, knock-knock: previews, tapping the door on Home | CLICK 1.0, CLICK 0.8 +110, CLICK 1.0 +260, CLICK 0.8 +110 | 35@255, 30@190, 35@255, 30@190 |
| `MaybeTick` | A "maybe a knock" heads-up, and its preview | LOW_TICK 0.8, LOW_TICK 0.5 +120 | 14@90, 12@60 |
| `Flourish` | Setup finished | SLOW_RISE 0.7, SPIN 0.6 +40, CLICK 1.0 +80, TICK 0.6 +90 | rising 40/40/40 then 30@255, 14@110 |

## Alert channels

| Channel | Pattern (off, on, … ms) |
|---|---|
| `gentle_v3` | 0, 45, 90, 45, 260, 45, 90, 45 (knock-knock … knock-knock) |
| `strong_v3` | 0, 180, 110, 180, 360, 180, 110, 180, 600, 180, 110, 180, 360, 180, 110, 180 (twice, longer) |
| `maybe-door` | silent; the app plays `MaybeTick` itself |

A channel's vibration can't change after it is created, so the knock-knock patterns use new ids and the `_v2` channels are deleted. Anyone who had customised the old channels gets the defaults again.
