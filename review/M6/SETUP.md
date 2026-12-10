# M6 setup on the Asus

Everything is installed in user space; nothing needed sudo. Scripts are in `tools/asus/`.

## Start here (W1, W2, W3)

From your worktree, after `git merge master`:

```bash
. tools/asus/env.sh
```

```bash
w=w1                                    # your worker: w1, w2 or w3
export ANDROID_SERIAL=$(lf_serial $w)   # always set this, see "Gotchas"
tools/asus/emu-start.sh $w              # prints the serial; about 100 s from cold
```

```bash
tools/asus/gradle.sh assembleDebug testDebugUnitTest assembleDebugAndroidTest
```

```bash
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w com.littyl.listenfor.test/androidx.test.runner.AndroidJUnitRunner
```

```bash
tools/asus/mic-check.sh $w              # records in the app, injects a knock, exit 0 if heard
```

```bash
tools/asus/emu-stop.sh $w
./gradlew --stop
```

## Scripts

| Script | What it does |
| --- | --- |
| `env.sh` | JDK, SDK, ports, `lf_serial <w>`, `lf_grpc <w>`. Source it. |
| `cpu.sh <w> [seconds]` | CPU of the listening app, and whether audio is arriving at real-time speed. |
| `emu-start.sh <w> [29\|37] [--no-anim] [--wipe]` | Boots `lf_<w>` hidden, waits for boot and for the 90 s settle time, prints the serial. |
| `emu-stop.sh <w>` | Stops the emulator. |
| `inject.sh <w> <file> [gain_db]` | Plays a sound into that emulator's microphone. Something in the guest must be recording. |
| `record.sh <w> <out.mp4> [seconds]` | Screen video (no sound), joined past the 180 s limit. |
| `mic-probe.sh <w> [seconds]` | Prints the level the app's process records, second by second. |
| `mic-check.sh <w> [wav]` | `mic-probe` plus one injection; pass or fail. |
| `isolation-test.sh <a> <b> <wav>` | Records on two emulators, injects into one, both ways. |
| `avd-create.sh <w> [29]` | Creates the AVD if missing (`emu-start.sh` calls it). |
| `setup-grpc.sh` | One-off Python environment for injection (already run). |
| `gradle.sh <tasks>` | Gradle with the shared-machine memory limits. |
| `ui.py <w> texts\|tap\|wait\|shot` | Small uiautomator driver; use with `--no-anim`. |
| `make-sounds.py`, `seed-profile.sh`, `soak.py` | Test sounds (in `~/lf-evidence/sounds/`), a taught door without the UI, the long listening run. |

Ports: w0 5560, w1 5562, w2 5564, w3 5566; gRPC is the console port + 3000.
AVDs: `lf_w0`, `lf_w1`, `lf_w2` (Android 17 / API 37, Pixel 8, 4 GB data) and `lf_w0_api29`.

## Audio injection

`inject.sh` uses the emulator's gRPC `injectAudio` on 127.0.0.1 with the per-boot token. It goes to one emulator
only and is digital: a knock injected at 0 dB gain reads -3.9 dBFS in the app, silence reads -84.3. There is no
room, speaker or microphone in the path, so results say nothing about real-world detection range.

Isolation evidence: `review/M6/W0/tests/audio-isolation.txt` (4 of 4 pass, recorded with the first PulseAudio setup
and not rerun since). With no host audio, an emulator cannot
hear the PC or another emulator at all.

What to know:

- **Settle time.** A recording opened in the first seconds after boot never receives injected audio and stays silent
  for as long as it runs. `emu-start.sh` waits for 90 s of guest uptime. After `adb reboot`, wait the same.
- **Nothing recording, nothing consumed.** `inject.sh` then waits about 15 s longer than the file and exits 124.
  Start listening (and give it a few seconds) before injecting.
- Only the most recently opened capture stream receives the audio. Don't run `mic-probe` while testing the
  listening service.
- **No host audio** (`QEMU_AUDIO_DRV=none`, since 2026-12-10 afternoon). The first version of `emu-start.sh` used the
  PulseAudio backend; it leaked file descriptors in the desktop's `pipewire-pulse` until that hit its 1024 limit,
  which stops any new program on the PC from playing sound. **If you started an emulator before merging this,
  stop it (`emu-stop.sh`) and start it again.** Stopping it releases the descriptors.
- **The emulator's microphone sometimes runs faster than real time** (seen up to 4x), with the guest logging
  `timeout waiting for tinyalsa` or `RecordThread: buffer overflow`. Detections, timings and CPU measured then are
  wrong. Check with `tools/asus/cpu.sh <w> 20` while listening; it prints the factor. Stopping and starting
  listening gets it back to 1.0x.
- **API 29:** injection has not been shown to reach the app on `lf_w0_api29`. Use it for install and UI checks.

## Gotchas

- The adb server is shared by all workers. Without `ANDROID_SERIAL`, `gradlew installDebug` and
  `connectedAndroidTest` act on **every** running emulator.
- The emulator runs with `-qt-hide-window` on the logged-in desktop (`DISPLAY=:0`), rendering on the Intel GPU
  (`-gpu host`). If the desktop session is gone, `-no-window` with `LF_GPU=swiftshader_indirect` boots, but
  injection is untested there.
- API 37 raises the guest to 4 GB of RAM despite `-memory 2048`; each emulator costs about 4.6 GB on the PC.
  Expect room for two at once beside a build, not three. `emu-start.sh` waits until 6 GB is free.
- `NotificationTest` fails on a fresh install without `POST_NOTIFICATIONS`; `adb install -g` grants it. Install
  without `-g` when testing first-run permission screens.
- `tinycap` in the guest needs `adb root`.

## Versions

Ubuntu, Linux 6.14, i5-12450H, 22 GB RAM, KVM through the user's ACL. Temurin JDK 21.0.13.1 (`~/tools/jdk-21`),
SDK in `~/Android/Sdk`: cmdline-tools 24.0, platform-tools 37.0.3, emulator 37.3.10, platform android-37.0,
build-tools 36.0.0 and 37.0.0, system images android-37.0 google_apis x86_64 r8 and android-29 r13.
Gradle 9.3.1, AGP 9.1.1, Kotlin 2.2.10, PipeWire 1.2.7.

## Baseline build and tests (master at 2fc82ec)

- `assembleDebug testDebugUnitTest assembleDebugAndroidTest`: success, 4 min 19 s cold.
- JVM tests: 17 of 17 pass.
- Instrumentation on API 37: 14 of 14 pass (`review/M6/W0/tests/instrumentation-api37.txt`).
- Debug APK: 41,155,680 bytes.
