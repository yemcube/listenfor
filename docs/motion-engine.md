# Motion in Listen For

Listen For uses Kotlin and Jetpack Compose. The Android view that receives a tap can perform the platform haptic, the same interaction source drives the pressed state, and a Canvas can redraw the door independently of its surrounding layout. These are also the mechanisms used in Chitti. There is no separate animation runtime.

## Chitti source study

Paths below are relative to `E:\Software\Projects\chitti\app\src\main\java\com\littyl\chitti\ui\`. The study used source inspection only.

| Source | Behavior |
| --- | --- |
| `theme/Theme.kt`, `ChittiMotion` | A quick spring uses damping ratio 0.8 and stiffness 700. Content uses 0.92 and Compose's medium-low stiffness of 400. The lively spring uses 0.58 and 420. A snap handles immediate state changes. |
| `Components.kt`, `pressScale` | An interaction source feeds press and release into one spring. Scale falls to 0.965 under the finger. The graphics layer applies the transform without changing the target's measured size. |
| `theme/Haptics.kt` | The view dispatches ticks, toggles, confirmations and rejections using Android's haptic constants. API 34 distinguishes switching on from switching off. |
| `Motion.kt`, `Entrance`, `sharedTitle`, `AnsweringWave` | Newly visible sections lift 18 dp with a 40 ms lead and 38 ms stagger. A 450 ms admission window prevents late-scrolled sections from replaying. Shared title bounds travel between screens. The answering wave updates its drawing with a changing phase. |
| `MainActivity.kt`, `pushTransition` | Forward navigation moves a new page in from the trailing edge while the old page recedes a quarter width and scales to 0.94. Back reverses depth. The predictive gesture follows the finger and springs back after cancellation. |
| `Controls.kt`, `Cat.kt` | The selected segment moves on a graphics layer. The character uses `awaitEachGesture` and one `withFrameNanos` clock, caps a long frame delta at 0.2 s and stops the clock for a still pose. |

## Listen For tokens

Reusable control, screen and gesture behavior lives in `Motion.kt`. The Canvas engraving lives in `Door.kt`. All durations below are at Android's 1× animator speed.

| Interaction | Visual feedback | Haptic |
| --- | --- | --- |
| Ordinary action, navigation, back, disclosure, theme, menu choice | Native ripple and a 1 → 0.965 → 1 scale, spring 0.8 / 700 on press and release | Clock tick on activation |
| Start and Stop, sound switch, strength or sensitivity choice | Same press response. The session label, clock, caption and arched plate follow the shared session state | Toggle on/off on API 34+, context click on 26–33. Radio selection uses on. |
| Save example, save sound, save missed sound, Yes | Press spring and immediate state change | Confirm on API 30+, virtual key on 26–29 |
| Invalid sound name or negative feedback | Error message or updated hearing status and press response | Reject on API 30+, long press on 26–29 |
| Simulated recording result | Flat meter becomes a quiet or good sample, with a text result and the next action | Reject for quiet, confirm for good |
| Forward/back navigation | 0.92 / 400 spring. Incoming content travels one eighth width and outgoing content one sixteenth, mirrored in RTL and reversed when moving up the hierarchy. Entry fade 180 ms, exit fade 110 ms, Compose FastOutSlowIn easing | Initiating control's haptic |
| Predictive back | Up to 18 dp of horizontal travel from the touched edge and scale down to 0.94. Cancellation returns with 0.8 / 700 | System owns the gesture |
| Listening state | Plate aspect ratio springs between 1.6 and 400/199. Four engraving inks interpolate over 220 ms, FastOutSlowIn. Six of 24 arches breathe independently around (194, 167), with a cosine phase over 4.8 s, scale 0.98–1.025 and alpha 0.28–0.91. The simulated room envelope updates at 10 Hz. | Start/Stop haptic |
| Recording | A 4.8 s phase moves the bars while recording. Ready, quiet and saved samples have fixed heights. The fake recorder completes after 2.4 s or on Finish. | Record and Finish give a tick |
| Alert | Spring 0.58 / 420 starts at 0.94 scale and one sixteenth screen-height lower. Strong adds one cobalt-to-white background pulse over 1,250 ms. White is reached at 52%, then opacity falls to zero. Opaque surfaces keep text readable. | M1 simulates the alert output. Chime and long vibration belong to the M2 presenter. |

Haptics use the view's normal settings-respecting dispatch. Android owns text entry, permission dialogs, notifications, the launcher and Quick Settings interactions.

## Reduced motion and frame work

A content observer tracks the global animator duration scale. At zero, page and color transitions snap, the back gesture keeps content still, the strong pulse is skipped and the six arches and room meter hold still. The recording label, sample quality, elapsed time, Start/Stop control and hearing status still change. An idle door has no repeating transition. Paths are constructed once, ring phase is read in the draw pass, and press scale is read in the graphics layer. The elapsed-time label owns its once-per-second update. The envelope collection is lifecycle-aware.

The shorter page travel keeps the door plate in view during app navigation. Listen For does not reproduce Chitti's traveling title bounds, staggered list entrances or character-specific gesture vocabulary. The emulator recordings show the timing and state changes. Haptic strength, Bluetooth playback continuity and physical-device frame pacing still need hardware evaluation.
