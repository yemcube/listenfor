# Listen For · M3a review

The installable debug APK is **0.3.0 (2)** for Android 8.0 and later. Open Settings → Field test to mark a knock, a doorbell or an incorrect alert while listening. The release build reveals the same screen after seven taps on the version under Privacy. [Install the APK](../../docs/install.md) · [Run a field test](../../docs/field-test.md) · [Debug APK](../../app/build/outputs/apk/debug/app-debug.apk)

| Recording | What to inspect |
| --- | --- |
| [Light motion](motion-light.mp4) · 7.8 s | Home → Settings → Field test and back, followed by Home → Teach a sound and back. Watch the row text travel into its destination and the sections enter in order. |
| [Dark motion](motion-dark.mp4) · 7.8 s | The same sequence in Cobalt dark, with finger-down feedback. |
| [Field test](field-test.mp4) · 22.4 s | A live microphone session with detector rows, a new knock alert, all three mark buttons, diagnostics and the Android share sheet. The final chooser frame is held for two seconds. |

## Motion and accessibility

The row and destination labels share Compose bounds. A page admits section entrances during its first 450 ms. Contact tint, press scale and completed-action haptics cover controls in scrollable pages. The name editor also shows focus and retains native text selection. With animator scale set to zero, Settings → Field test and Back worked with all content available immediately. At 200% font scale, scrolling reached Field test, Diagnostics and Export. Physical haptic strength and handset frame pacing still need hardware review. [Motion implementation notes](../../docs/motion-engine.md)

## Field evidence

The API 35 emulator received the existing conformance WAV through its virtual microphone. AudioRecord routed to the built-in input using VOICE_RECOGNITION at 48,000 Hz. The diagnostics card showed Normal mode, speaker output, an unsilenced session and 881 ms from estimated onset to the last notification post in the recording. The three mark buttons were exercised as test inputs. The false-alert mark demonstrates saving that label. The fixture and its sound credits are in [the existing Android test assets](../../app/src/androidTest/assets/conformance.json).

- The exported zip contained five WAV/JSON pairs from two test runs and two complete session journals. All 12 entries passed the zip CRC check and matched the private source files at export. The journals contained four knock alerts, one doorbell alert and thirteen candidates, along with episode updates and ends.
- The latest mark for each label contained 480,000 mono PCM16 samples at 16,000 Hz. Checked the sample bounds, the reported RMS against the decoded WAV, both classes on every expected detector hop, and the version and model digest. The sidecars also retain the last known alert identity so a delayed wrong-alert mark can be traced.
- The Android chooser displayed one zip with a temporary read-only URI grant. Closing it, restarting the app and exporting again with the microphone idle preserved the files. No recipient was selected. The packaged manifest contains no INTERNET permission.
- Candidate logging uses an absolute margin of 0.10 on the final class score and records above-threshold windows that miss the evidence gate. This changes the evidence collected while the existing alert thresholds and detector contract continue to drive alerts. Household accuracy and Bluetooth routing on the owner’s phone remain for the field evening.

## Build and checks

The Gradle wrapper completed debug and release assembly, debug Android-test assembly, debug unit tests and debug lint. **Eight JVM tests and both emulator instrumentation tests passed.** The device suite covered detector parity and native notification actions. Lint reported **0 errors and 38 warnings**. A release build signed for QA with the local debug keystore kept Field test hidden after six taps, unlocked it on the seventh, retained access across restart and hid it after seven more taps.

| File in the build | SHA-256 |
| --- | --- |
| Debug APK | `23d5d0bdbbeaa0a174b238d94b3e189fe6a3c7d8f3508e1fbba7a4fac48ca876` |
| Packaged M2 `context.tflite` | `75a9a3272234298fc745ac913c1a275bc2c3036261eca0f35199fcda95edad7e` |

