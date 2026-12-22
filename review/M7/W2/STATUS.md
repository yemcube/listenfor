# M7 W2: glow over other apps

## Polish: setup step, privacy wording, listening wave (m7-polish), 11 Dec 12:00

- Setup has an optional "See it over your film" step after Alerts, with the real light looping in a card ([still](stills/10-setup-light.jpg)). Allow and return was run on the emulator. A Home reminder appears only if the permission was seen and then removed (run).
- Privacy wording on Welcome, Microphone and Settings. Checked: the built APK has no INTERNET permission; alert audio is held in memory and written only when you answer an alert, add a missed sound, teach or run a check. Added Settings > Privacy > Delete saved recordings (run; taught sounds stay). Removed two storage permissions a library implied.
- A thin wave under the Home headline ([still](stills/11-home-wave.jpg)). It replaces the small "Room level" bars; the rings stay.
- **Not run:** device (instrumentation) tests, reduce motion, dark theme, large text, the knock lift, CPU before/after.

## Redesign: one body of light (m7-orb2), 11 Dec 11:20

Replaces the corner glow. Light blooms from the middle over the film, pulses once per knock, then gathers into a pill at top centre ([bloom](stills/8-light-bloom.jpg), [pill](stills/9-light-pill.jpg)). While it shows, the notification goes to a quiet channel: no banner, in the shade, and the app plays the buzz in rhythm.

- AGSL shader on Android 13+; layered gradients before that (**not run**).
- Impact times and strength aren't in the alert: three even pulses (one if the count is 1), sized by overall confidence.
- Frame time is **over the 2 ms target** on the emulator: median GPU time 15 ms, 1.7 % janky frames over one alert. Not measured on a phone.
- A tap on the film under the light reached the film. Not run this round: heads-up, reduce motion, rotation, instrumentation tests.
- The "from the top" variant and recordings were dropped for time. The notes below describe the earlier corner glow.

## MVP update (boss: build in 30 minutes), 11 Dec 10:45

- Settings → Alerts: "Glow over other apps" switch with live status, and "Show me" (a preview; nothing is paused or saved).
- Ripples: W1's single/pair tag isn't published yet (`m7-knock` has no commits). The glow reads the event's count: 1 gives one ripple, anything else three.
- Fixed: pill off the edge on a portrait screen, pill hidden behind Android's expanded banner, shrunken glow with reduce motion.
- Checked: "Show me", a real alert over the [home screen](stills/7-home-screen.jpg), reduce motion (still arcs), JVM tests.
- One alert in the first run after a cold boot drew no glow. Two later runs of the same steps did. The log now names the reason (`ListenForOrb: no glow`).
- The recording and the other stills below are from the checkpoint build, before these changes.

## Checkpoint

Branch `m7-orb` (from master `6a49073`). No `DONE.txt` yet.

## What to look at

- [demo.mp4](demo.mp4) (25 s, landscape, over a fullscreen film): heads-up, 3-knock alert answered with Resume, doorbell swiped away.
- Stills: [heads-up](stills/1-heads-up.jpg), [knock ripples](stills/2-knock-ripples.jpg), [replay](stills/3-knock-replay.jpg), [doorbell](stills/4-doorbell-rings.jpg), [doorbell settled](stills/5-doorbell-settled.jpg), [pill with Pause](stills/6-pause-pill.jpg).

The film is a stand-in app (`tools/asus/otherfilm`): Netflix can't be signed in on the emulator. It pauses on audio focus loss and on the media pause key, as streaming apps do. The picture is the app's own film still (Tears of Steel, CC BY 3.0). The recording has a lower frame rate than the screen, so judge smoothness on a phone.

Alerts in the recording are posted on demand by a debug-only receiver (`OrbDemo`). They go through the real presenter (pause, chime, notification, haptics, glow). No sound was injected into the microphone for this checkpoint.

## What it does

- **Heads-up:** one faint breath from the top corner, about 1.5 s. The film keeps playing.
- **Knock:** the glow arrives, then one ring per knock in rhythm, with a tap of haptics for each; the rings replay once, then the glow breathes. A pill slides out beside it.
- **Doorbell:** the same shapes in aqua, a double ring per note and a short shimmer.
- **Pill:** "Paused your film · Resume · Not a knock", or "Pause · Not a knock" if nothing was paused. Swipe to dismiss. Gone after 12 s.
- **Rhythm is a placeholder:** every knock shows 3 even rings. `Rhythm` in `Orb.kt` is the one line to change when W1's read-out lands.
- **Permission:** "Glow over other apps" in Settings → Alerts, opening Android's "Display over other apps" page. Off until chosen.
- **Not shown** when our app is on screen, the screen is off or the phone is locked. The notification and chime are unchanged and always fire.

Two windows: the glow (240 dp square, never takes touches, opacity 0.8) and the pill. Both are removed when idle.

## Checked on lf_w2 (API 37, RTX 3050 renderer, debug build)

| Check | Result |
|---|---|
| Touches under the glow reach the film | yes, at 3 points; Android flags them "obscured" |
| Resume in the pill | film plays again |
| Pause in the pill ("Vibrate only" setting) | film pauses (media pause key) |
| Not a knock in the pill | alert notification removed, glow gone |
| Swipe the pill | pill and glow gone, alert stays |
| Permission revoked mid-alert | no crash; later alerts show no glow |
| JVM unit tests | pass |

Frame time while the glow animates (first 2.6 s of one knock alert, 135 frames):

| | p50 | p90 |
|---|---|---|
| UI thread | 0.5 ms | 6.0 ms |
| Render thread | 1.7 ms | 5.0 ms |

The 2 ms target is met at the median, not at p90. `gfxinfo` over whole alerts marked 4–7 % of frames janky. This is a debug build on an emulator; a release build has not been measured.

## Not done yet

- Setup's Alert style step: the choice and live preview.
- Health card "Glow over apps is off".
- Rotation mid-alert, two visits back to back, lock screen behaviour.
- CPU during an alert; release-build frame times.
- Instrumentation tests not rerun since the Settings row was added.

## Decisions for review

1. **Android's own banner.** It drops in with the same words as the pill, so the pill sits about 110 dp down in landscape and 180 dp upright to stay clear of it. Hiding the banner when the glow shows would need a second, quiet notification channel; then the pill could sit next to the orb.
2. **Two buzzes.** The notification's own pattern plays at once; the rhythm taps follow 0.7 s later with the rings.
