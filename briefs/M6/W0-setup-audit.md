# W0: Asus setup + baseline audit

Read `briefs/M6/PLAN.md` first; its rules apply. Then read `review/M5b/STATUS.md`, `review/M5a/STATUS.md`, `docs/field-test.md` and `docs/motion-engine.md` to learn the app. Listen For is an Android app (Kotlin, Compose, package `com.littyl.listenfor`, minSdk 26, compile/target 37). It listens with the phone's built-in mic in a foreground service while the owner watches movies on Bluetooth headphones, and alerts on door knocks and the doorbell.

You work in `~/projects/ListenFor` on `master`.

## Part 1: toolchain and emulators (finish this fast; other workers are waiting)
The owner authorised installing the Android SDK and emulator on the Asus, including accepting the Android SDK licences. Install everything user-space, without sudo:
- **JDK:** Temurin 21 in `~/tools/jdk-21`, unless the Gradle/AGP setup needs a different version.
- **Android command-line tools** into `~/Android/Sdk`, then:
  - `platform-tools`, `emulator`, `platforms;android-37`, and the matching `build-tools`
  - system images: the target API (37, Google APIs, x86_64; use the closest available if 37 has no image) and **API 29** (older-device checks)
- Put the env setup in `tools/asus/env.sh` (JAVA_HOME, ANDROID_SDK_ROOT, PATH). Make every script source it.
- **KVM:** check that `/dev/kvm` is usable by `harsha`. If it isn't and needs sudo, stop and write exactly what the owner must run in `review/M6/W0/BLOCKED.md`.
- **Three AVDs:** `lf_w0`, `lf_w1`, `lf_w2`, on the target API, with the Pixel 8 profile, 2 GB RAM and 4 GB data.
- **Scripts:**
  - **`tools/asus/emu-start.sh <worker> [api]`:** headless emulator on the worker's AVD, with a fixed console port per worker. Use GPU acceleration if it works headless, otherwise swiftshader; say which in SETUP.md. It routes the emulator mic **input** from the worker's own Pulse/PipeWire source (`lf_<worker>` null sink + monitor/remap source; set `PULSE_SOURCE`/`PULSE_SINK`, with `XDG_RUNTIME_DIR=/run/user/$(id -u)` for SSH shells). It waits for boot, disables animations **only when asked** (`--no-anim`), and prints the adb serial.
  - **`tools/asus/inject.sh <worker> <wav> [gain_db]`:** plays a WAV into that worker's mic source.
  - **`tools/asus/emu-stop.sh <worker>`.**
  - **`tools/asus/record.sh <worker> <out.mp4> [seconds]`:** screenrecord + pull.
- Prove the isolation: inject into `lf_w1` while recording on `lf_w0`'s emulator (silence expected), and the other way round.
- **Build:** `./gradlew assembleDebug`. Run the JVM tests, and the instrumentation tests on `lf_w0`. Record the results.
- Write `review/M6/SETUP.md`: exact commands, the versions installed, and the gotchas.
- **Then create `~/projects/ListenFor/.m6/SETUP-DONE`** (not committed; add `.m6/` to `.gitignore`), and commit the scripts and docs to `master`.

## Part 2: baseline audit (keep going after SETUP-DONE)
Install the current debug build on `lf_w0`, then measure and try to break it. Write numbered findings to `review/M6/AUDIT.md` as you go, so W1 and W2 can read them early. Each finding gets: area, severity (crash / stops listening / wrong behaviour / jank / polish), steps, evidence file, suspected code.

**Background survival** (each case: does listening continue, or recover? does the user get told?):
- Screen off for 30 min.
- `dumpsys deviceidle force-idle` (Doze) and `unforce`.
- App standby buckets `rare` and `restricted` (`am set-standby-bucket`).
- Battery saver on.
- `am kill` while in the background.
- `am send-trim-memory` RUNNING_CRITICAL.
- Swipe the app away from recents (`onTaskRemoved`).
- Force-stop.
- Reboot: Android 14+ forbids starting a microphone FGS from BOOT_COMPLETED, so what does the app do?
- Revoke the mic permission while listening.
- Revoke notifications while listening.
- Delete the alert notification channel.
- Another app holds the mic (e.g. start a voice recorder via am/adb or a test app): is our capture silenced (`AudioRecordingConfiguration.isClientSilenced`), and does the app notice?
- Change locale, time zone and dark mode.
- Fill the storage to near-full.

**Crashes and ANRs:**
- `adb shell monkey` across the app, 20k events, several seeds, restricted to the package.
- Rotation and config changes on every screen.
- Process death on every screen (`am kill` while backgrounded mid-Teach, mid-Room-check, mid-Missed-sound).
- Collect `logcat -b crash`, the ANR traces and StrictMode violations (enable them via a debug flag if the app has none, and note it).

**Detection soak, 2 h:**
- Listening in the background, with Chrome playing a video.
- A knock WAV injected every 5 min at two levels, plus random household confusers.
- Count the alerts delivered, measure the latency, and check the service is still alive.
- Sample memory (`dumpsys meminfo`) and CPU (`top`/`dumpsys cpuinfo`) every 5 min.

**Smoothness baseline:**
- Per screen, `dumpsys gfxinfo <pkg> framestats`: janky-frame % and p90/p99 frame times.
- Cold and warm start time (`am start -W`).
- APK size breakdown.
- Note what the emulator can't show reliably.

**UX first look:** what's confusing, slow or unpolished on first launch through to the first alert. Record a first-run video.

Write `review/M6/W0/STATUS.md` (plain words) and `review/M6/baseline.json` (the numbers). Commit. LAST, create `review/M6/W0/DONE.txt`.
