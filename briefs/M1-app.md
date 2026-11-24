# Listen For: App Milestone 1 brief (UI, motion, foundation)

You're the Android engineer on **Listen For**, building it from scratch in `E:\Software\Projects\ListenFor\`. The product lead (Claude) reviews your work, and the owner is Harsha.

## Product in one paragraph
People wearing headphones (usually Bluetooth) while watching or listening on their phone miss door knocks and the doorbell. Listen For runs on that same phone and listens with the phone's **built-in mic**. When it hears a knock or doorbell, it pauses the movie, plays a chime in the headphones, vibrates and shows an alert. It's a general app for anyone: free, open source, fully on-device (no account, **no INTERNET permission**), works out of the box, and people can teach their own sounds and give Yes/No feedback. Headphone audio quality must never change.

## Design (source of truth)
- Final design: `E:\Software\Projects\ListenFor\design\round3\` (PNGs, `README.md`, `overview.png`, `overview-dark.png`) and the export `round3\ListenFor-r3.zip` (HTML/CSS with the exact tokens, fonts and icon). Interactive canvas: https://mayjuneserver.taild23e3.ts.net:8466/c/cPclLlZI7u?frame=_nr-pANssV
- Palette **Cobalt paper**: light by default, with Cobalt dark. Doorlight layout: door line-art with knock rings, serif headlines. Match it closely. Fonts come from the export, and their OFL licenses ship with the app.
- Do NOT reuse anything from `E:\Software\Projects\Listenfor Old` (old prototype; this is a from-scratch build).

## Part 1: motion engine, inspired by Chitti
The owner wants the same feel as his **Chitti** app: great feedback, smoothness, animation and responsiveness. Chitti lives at `E:\Software\Projects\chitti`. **READ-ONLY:** another session is actively working there, so don't edit files, run git checkout or switch, build, or commit anything in that folder.
1. Study how Chitti does motion and interaction: its UI stack, any motion/animation engine or helpers, spring specs, press/release feedback, haptics, list and screen transitions, gesture handling, frame pacing, and anything that makes it feel responsive.
2. Write `ListenFor\docs\motion-engine.md`: what Chitti does (with file references), what Listen For adopts, and the exact motion tokens (springs, durations, easing, haptic map per interaction). Include reduced-motion behaviour.
3. Implement it as a reusable motion module in Listen For (re-implement or port; it's the owner's own code, so porting is fine). Every tap gets immediate visual and haptic feedback, screens move with springs, and listening state changes animate. The knock rings breathe while listening, and the alert has an energetic entrance.
Use the same UI stack as Chitti if that's what makes its motion work. Otherwise use Kotlin + Jetpack Compose. Explain the choice in the doc.

## Part 2: app foundation and all screens (UI only, fake data)
- Package `com.littyl.listenfor`, app name "Listen For", minSdk 26, current target SDK. Kotlin, Gradle wrapper.
- Design system from the export: colours (light and dark), type scale, spacing grid, radii, icons, door illustration and knock-ring drawing (vector/Canvas, not bitmaps where possible), adaptive launcher icon plus the monochrome themed icon.
- Build every screen in the round3 design with navigation and motion: onboarding (3), Home (ready, listening, custom sound), Gentle alert, Strong full-screen alert, Teach flow (name, 3 examples, too quiet, sound added), History, Missed sound, Settings (alert strength, sounds, sensitivity, battery help, privacy), plus 200% font scale working.
- In this milestone, listening, levels, alerts and recordings are **simulated** behind clean interfaces, so the real audio engine plugs in later without UI changes: `ListeningController`, `SoundEventSource`, `AlertPresenter`, `HistoryRepository` (Room or DataStore), `SoundProfileStore`. Add a debug "Simulate knock" control.
- Stub the Android surfaces whose real logic comes in Milestone 2, but make them real where cheap: the ongoing "Listening" notification (foreground-service shape), Quick Settings TileService, notification channels.
- Never declare INTERNET permission.

## Part 3: check your own work
- Build a debug APK. Run it on an emulator (412×915-ish phone, light and dark). Capture screenshots of every screen, then make `ListenFor\review\M1\compare.png`: design PNG next to the app screenshot for each screen, labelled. Fix big differences before you report.
- Record 2 short screen videos with `adb shell screenrecord`: one of tapping Start listening, waiting, Simulate knock, the alert and Resume; one of the Teach flow. Save them as `review\M1\motion-*.mp4`.
- Report honestly which parts of the motion don't yet match Chitti's feel.

## Repo
- `git init` in `E:\Software\Projects\ListenFor`. Commit the app, docs, briefs and design PNGs (the design ZIP is fine). `.gitignore` must exclude build outputs and `model/data/`. Another agent is working in `ListenFor\model\` at the same time: don't touch or commit anything under `model/`.
- Small, clear commits. End each commit message with the line `Co-Authored-By: Codex <noreply@openai.com>`.

## Finish
Write `ListenFor\review\M1\STATUS.md`: what's built, the motion choices, the compare sheet path, video paths, APK path, known gaps, and what Milestone 2 (real audio engine) needs. LAST step: create the empty file `ListenFor\review\M1\DONE.txt`. Final reply: a short summary with those paths. Don't print secrets.
