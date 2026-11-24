# Listen For · Milestone 1

The debug APK runs the complete Doorlight UI with simulated listening, sound events and recordings. The foreground service, ongoing notification, Quick Settings tile, Android permission dialogs, local storage and launcher icon are native. The installed package is `com.littyl.listenfor`, with minSdk 26 and compile/target SDK 37.

## Review files

| Deliverable | Location |
| --- | --- |
| Installable debug APK | [app-debug.apk](../../app/build/outputs/apk/debug/app-debug.apk) |
| Round 3 and emulator side by side | [compare.png](compare.png) |
| Full-resolution emulator captures | [screenshots/](screenshots/) |
| Start, simulated knock, Gentle alert, feedback and Resume | [motion-listening.mp4](motion-listening.mp4) |
| Name, quiet sample, retry, three accepted examples and Home | [motion-teach.mp4](motion-teach.mp4) |
| Chitti source references, tokens and interaction map | [motion-engine.md](../../docs/motion-engine.md) |

The comparison pairs all 66 light and dark reference PNGs with screenshots, including the Strong pulse and the ends of the 200% scroll views. Android screenshots are 824 × 1830 pixels at 320 dpi, equivalent to 412 × 915 dp. The time, simulated session length, wallpaper, launcher arrangement and notification chrome come from the emulator. The two videos are raw Android `screenrecord` captures.

The listening recording runs 15.5 s and the Teach recording runs 19.7 s. The reviewed APK has SHA-256 `0d19c650c3d820c08948ed1f5375766472cd2660c8e5251a2ff3d395bfaeae0f`.

## What works

- Three onboarding screens request microphone and notification access. Home starts and stops a simulated session, shows a room-level envelope and elapsed time, lists enabled sounds, and opens teaching or Settings. Debug builds expose **Simulate knock** during a session.
- Gentle shows an in-app notification preview over the licensed film frame. Open leads to the alert, Yes or No updates the matching history event, and Resume returns to Home. Strong has a distinct plate, a single 1.25-second pulse and an explicit label. Settings can also exercise the Strong notification fallback.
- Teach validates the name and walks through three recordings. The first attempt at the first example is intentionally quiet. Retry, early finish, re-record, save and Home all work. Missed sound holds up to 30 seconds of simulated session time and saves a labelled entry.
- DataStore persists the seeded history, new events, feedback and missed-sound metadata. Profiles, sound switches, sensitivity, alert options, onboarding and appearance persist locally. Disabling the last armed sound stops listening. Settings includes playback choices, battery help, privacy, launcher masks and the system tile-add prompt.
- The ongoing notification has a chronometer and Stop action. Home, the service and the two-state tile share one session controller. The notification can appear on the lock screen when its Android channel and lock-screen settings allow it.
- Cobalt paper is the initial theme. The header switches to Cobalt dark. Both fonts and their SIL Open Font Licenses ship in the APK. The adaptive and monochrome launcher layers use the exported mark. Original Android source uses the MIT license. Bundled assets retain their separate notices.

## Motion and fidelity

The implementation uses Compose, as Chitti does. Controls spring to 96.5% under the finger. Navigation follows depth and layout direction, and predictive back follows the gesture. The six breathing arches and recording meter redraw on Canvas. At zero animator scale the continuous effects and Strong pulse stop, while text still communicates the state.

The first emulator comparison led to adjustments to header spacing, 200% headline sizing and the film viewport. A second pass corrected a transition captured before the banner settled, clipped the engraving to its plate, and kept the Strong actions on an opaque surface through the pulse. Native font metrics still produce different line breaks and scrolling distances, especially at 200%. The large-type end captures show the reachable controls.

Chitti's shared title travel and staggered section entrances are absent here. The emulator establishes the interaction sequence. Haptic strength, frame pacing on low-end phones and the comfort of the Strong pulse still need physical-device review.

## Verification

- Built with the Gradle wrapper using `gradlew.bat :app:assembleDebug :app:lintDebug`. Lint completed with zero errors and 35 warnings, including dependency updates, bundled icon resources and Compose API conventions.
- Ran the app on an isolated Android 15 / API 35 phone emulator in both themes, with the system font scale at 1.0 and 2.0. Exercised teaching, both alert strengths, the fallback, feedback, missed sounds and persistence across process restart.
- Checked the empty armed list, recovery after re-enabling a sound, microphone denial, reduced-motion alert feedback and the notification Stop action. Verified the tile starts the foreground service and the ongoing notification is visible in the shade and on the lock screen.
- Inspected the APK manifest for package, SDK levels and permissions. The APK contains no `INTERNET` permission. Build outputs are ignored by Git. The implementation and review commits exclude `model/`.

## Milestone 2 handoff

1. Implement `ListeningController` and `SoundEventSource` with a session-owned built-in-microphone capture path, measured room levels, timestamps, class names and counts. Replace the M1 special-use service type with the microphone foreground-service type and permissions. Validate start, stop and interruptions on current Android versions.
2. Connect the on-device detector to the armed profiles and sensitivity. Supply live hearing updates through `AlertPresenter`. Implement playback interruption, headphone chime, vibration, notification actions, lock-screen eligibility, fallback and resume. Verify that session startup preserves the headset's playback route and codec quality.
3. Replace `ExampleRecorder` with real sample capture and quality checks. Persist accepted examples by profile, and use the held clip ID to associate a bounded audio window with a saved missed-sound label. The M1 stores contain metadata only.
4. Validate routing with physical Bluetooth headphones, test denied or revoked permission and OEM background behavior, and measure battery impact, latency, false positives and accessibility on hardware.
