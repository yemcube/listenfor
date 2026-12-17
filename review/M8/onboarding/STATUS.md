# M8 onboarding: a welcome and one question

Branch `m8-onboarding`, off `89b5483`. Nothing pushed. Code commit `9365abb`.

The first run is now two screens, then Home with listening already on. It was 12.

- Flow sheet: `flow-sheet.png` (light theme, plus 200% text). Single shots are in `shots/`.
- Old vs new counts and taps to listening: `old-vs-new.md` (12 screens to 2; 16 taps to 4).
- Debug APK: `app/build/outputs/apk/debug/app-debug.apk` (git-ignored, 42,201,799 bytes,
  SHA-256 `11d421f324e903f01eb3035a6639ca3a346f300d02c4b3d859b6e01005d5579b`), built from the app
  code in `9365abb`. Version name and code are not touched. Debug-signed only; nothing to do with
  Play.

## What the owner sees

1. **Welcome.** Same art and three facts, including "Works completely offline". One button,
   **Start listening**. It shows Android's microphone dialog, then the notification dialog
   (Android 13+), with no explainer page before either. If the microphone is refused: one line
   ("Vinu can't hear your door without the microphone."), **Allow microphone** (or **Open settings**
   once Android has stopped asking) and **Not now**. **Skip setup** is still there.
2. **The question.** "Does your door sound like most doors?"
   - *Yes, a normal knock or doorbell*: finish with the built-in sounds.
   - *No, it's different*: straight into Quick teach (name filled in as "My door", three examples),
     with **Skip, teach later** on its first screen. Teaching ends on "Sound added" with
     **Start listening**.
   - *Not sure*: same as Yes. Teach stays on Home.
   - One line at the bottom: "Leave your phone where you sit."
3. **Home, listening.** Listening starts when the microphone is allowed. A "Vinu is listening."
   note shows for a few seconds. With no microphone, nothing starts and Home's "Needs attention"
   card says what is missing.

## What moved where

| Was in setup | Now |
|---|---|
| How it works | Dropped. The Welcome facts cover it. (Not reachable elsewhere.) |
| Microphone, Notifications | The two system dialogs after Start listening. Anything refused is a blocking card on Home, as before. |
| Headphones, Spot | One line on the question screen. The seat choice still lives in Train at your seat (its `spot` pref is untouched). The test tick is Settings > Preview an alert. |
| Teach (Guided check / Quick teach / built-in) | The question. Guided door check and Train at your seat stay on Home and in Settings. |
| Alert style | Today's defaults (Gentle, Pause + chime, quiet tick on). Settings > Alerts, unchanged. |
| Glow over the film | Settings row (was already there). A one-time Home card "See it over your film" (turn on / Not now), only after the new setup. The "light can't show" card is unchanged. |
| Lock screen (full screen) | Home card "Full-screen alerts are off" when Strong alerts is on, Android 14+ and it is off (already reported by the health check). **New Settings row** "Over the lock screen" under Alert strength, with Open settings. |
| Battery | Home card "Your phone may stop listening" when Android actually restricts the app (already reported). Settings > Battery help is unchanged. |
| Try it | Home tile "Try it now" until it hears a knock, plus Settings > Alerts > "Try it with a real knock". It is the old step's screen with a back arrow. |
| Done | Gone. Home says it. |

The Home "Teach your door" card (was "It doesn't know your door yet") shows for anyone who has no
taught sound, so it follows Yes, Not sure and Skip, teach later. It was already reported for every
phone with only the built-in sounds; I changed its title to match the owner's words.

## Upgrades

- Finished the old setup (`onboarded`): opens on Home, never setup. Their taught doors, History
  and settings are untouched. Nothing new is offered to them (Try it tile and glow card need
  `setup-v2`, which only the new setup sets).
- Part-way through the old setup (`onboarded` false, a saved `setup-step`): they continue at the
  question if the microphone is allowed, otherwise at the welcome (which asks for it).
- No pref key was renamed. New keys: `setup-v2`, `tried-it`. `setup-skipped` keeps the names it
  had (`Teach`, `FullScreen`, `Battery` still mean the same reminders; the others are ignored).
  `SetupStep` shrank to `Welcome`, `Door`; those reminders moved to a small `Later` enum.
- The existing-user case is `aPhoneThatFinishedBeforeNeverSeesSetup`; the mid-setup case is
  `aPhoneMidwayThroughTheLongerSetupLandsOnTheQuestion` plus a unit test over every old step name.

## Tests run

All on this PC. Emulator `vinu_pc` (API 35, x86_64, Google APIs), headless, software GPU.

| Suite | Result |
|---|---|
| `:app:testDebugUnitTest` | **67 passed**, 0 failed (was 66) |
| `SetupGrantedTest` (11 tests) | **11 passed** |
| `SetupDeniedTest` (1 test, fresh install) | **1 passed** |
| `HealthCardTest` (7 tests) | **7 passed** when the app is installed with notifications allowed (`adb install -g`). On a plain Gradle install on this emulator it failed 4 of 7 (the ones that wait for "Worth a look" or "Stopped listening."). The test only grants the microphone, and a phone with notifications off shows a blocking "Notifications are off" card instead. I did not capture the failing screen to prove that; the `-g` run passing is the evidence. It passed on my first run most likely because the app was still installed with notifications granted from the screenshot pass. |
| `StopTest` (4 tests) | **4 passed** |

Unit tests changed. Removed 5 that tested the old flow (`fullScreenStepAppearsOnlyForStrongAlertsOnAndroid14`,
`stepsWalkForwardsAndBack`, `setupResumesWhereItWasLeft`, the two `theStepCountHolds…`). Added 6
(`firstRunIsTwoScreens`, `setupResumesWhereItWasLeft`, `aPhoneMidwayThroughTheLongerSetupLandsOnTheQuestion`,
`whatTheLongerSetupLeftForLaterStillMeansTheSame`, `tryItAndTheGlowAreOnlyOfferedAfterTheShorterSetup`,
`theGlowIsAnOfferAtTheEndOfTheCardNeverAFault`). In two more, `SetupStep.Battery/Teach` became
`Later.Battery/Teach`; nothing else in them changed. The other 61 are untouched.

`SetupGrantedTest` covers: a normal door to listening; Not sure; an unusual door then Skip, teach
later (and the app listening afterwards); back from Quick teach; recreate and resume; back from the
question; Skip setup; an existing user; a mid-setup upgrader; the Try it tile; replay from Settings.
`SetupDeniedTest` covers both dialogs refused, the inline note, Not now, Yes, and Home's cards.

## Not checked

- **Real phone.** Everything ran on one emulator. No Bluetooth headphones, no real microphone input,
  no Samsung or Xiaomi battery screens. The emulator has a virtual microphone only.
- **The 36 emulator.** The brief asked for `android-36;google_apis;x86_64`. That image is only a
  failed-install stub on this PC (no `system.img`), and I did not download it. `vinu_pc` uses
  `android-35;google_apis;x86_64`, which is installed. AVD is on `D:\Android\avd\vinu_pc.avd`.
- **Android 12 and lower, and Android 13** (separate notification dialog on 13+; on 12 and below
  there is none). The code branches on `SDK_INT >= 33`; only 35 was run.
- **A full Quick teach with real knocks.** I ran into the screen and out via Skip, and back out via
  Back. The three recorded examples and "Sound added → Start listening" were not driven.
- **An install over a real 0.9.0.** The upgrade cases are simulated by writing the old prefs, not by
  installing this APK over the Play build.
- **Dark theme, TalkBack, landscape and the Home Try-it flow end to end with a real knock.** Large
  text (200%) was checked on the two new screens only.
- **Release build / R8.** Debug only.
- **Other instrumented suites** (Notification, Recovery, Conformance, Field, SelfTest, etc.) were not run.
- **Not run on purpose:** nothing touched Play, signing, keystores or `model/data`.

## Things to know

- The old setup art (`MicScene`, `BellScene`, `HeadphoneScene`, `RoomScene`, `AlertsScene`,
  `LockScreenScene`, `ScreenOffScene`, `DoneScene`, `SetupScene`, `SetupBar`) is now unused. I left
  it in place to keep this diff to the flow; deleting it is a safe follow-up.
- A test that launches `MainActivity` while the app sits on a setup screen can hang in
  `ActivityScenario.launch` (the door art animates forever, so the main thread never idles for the
  runner). It showed up as a 10-minute hang when `StopTest` ran after `SetupGrantedTest`, and went
  away once `SetupGrantedTest` left the app on Home. `StopTest` alone, and after `HealthCardTest`,
  never hung. I did not check whether the old setup tests could do the same.
- `review/M8/onboarding/sheet.py` re-takes the screens on any emulator (it clears the app's data);
  `make_sheet.py` builds `flow-sheet.png` from them.
- No `INTERNET` permission, no SCO, no `setCommunicationDevice`, no `MODE_IN_COMMUNICATION`: the
  merged manifest has none of that and the diff adds none.
