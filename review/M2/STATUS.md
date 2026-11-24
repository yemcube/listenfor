# Listen For · Milestone 2

The app now listens through the phone microphone, runs the exported knock and doorbell model locally, and delivers native Android alerts over another app. The detector is experimental. In the model team's held-out evaluation at handoff, Balanced caught 8 of 128 distant programmed knocks and produced 17 false alerts in 2.17 hours. The recordings below exercise the Android pipeline. Household detection accuracy needs separate testing.

| Review item | File |
| --- | --- |
| Installable debug APK | [app-debug.apk](../../app/build/outputs/apk/debug/app-debug.apk) |
| Room noise, single tap, knock, doorbell and two Resume actions during stereo video playback | [e2e-stereo.mp4](e2e-stereo.mp4) |
| Freeze the microphone window, label it and see the entry in History | [e2e-missed.mp4](e2e-missed.mp4) |
| Per-hop detector parity test and its reference WAV and trace | [ConformanceTest.kt](../../app/src/androidTest/java/com/littyl/listenfor/ConformanceTest.kt) · [fixtures](../../app/src/androidTest/assets/) |
| PCM, episode and Android notification tests | [PipelineTest.kt](../../app/src/test/java/com/littyl/listenfor/PipelineTest.kt) · [NotificationTest.kt](../../app/src/androidTest/java/com/littyl/listenfor/NotificationTest.kt) |

APK SHA-256 `ada4bb35ec4b91d07bbf38cecfc75c30a4435a51460963e3d10074c22d445648`. Package `com.littyl.listenfor`, minimum API 26, target 37. The packaged manifest has the microphone foreground-service, record-audio, notifications, vibration and full-screen-intent permissions. It contains no Internet permission.

## Capture and storage

- Home starts a microphone foreground service while the app is visible. On a tile start with no visible activity, a translucent activity supplies the visible start on Android 11 and later. A tile tap stopped the current session and a second tap successfully started a fresh, routed recorder over Chrome on Android 15.
- Capture prefers a built-in input, starts AudioRecord, checks the actual routed device and checks normal audio mode throughout the session. The source is UNPROCESSED where advertised and VOICE_RECOGNITION otherwise. The recording is mono PCM16. A continuous low-pass resampler supplies 16 kHz to the detector and the rolling buffer. Home and Teach read the measured microphone level.
- With LE Audio headphones connected, playback follows Android's selected output. The app requests only the built-in input. It leaves communication mode, SCO, headset input and output selection alone. If Android gives it a different input, it closes capture and explains the stop. LE codec and simultaneous LE playback behavior still need a physical headset.
- Up to 30 seconds of PCM stay in RAM. **Missed one?** freezes a copy at the tap. Saving writes `files/missed/<event-id>.wav` and a History entry with the label and time of the tap. The measured file had 480,000 samples, mono PCM16 at 16 kHz. A normal listening session does not write a continuous recording.
- Teach checks sample length, RMS and peak level. An early Finish reached the retry screen. Saving three accepted examples produced three 76,844-byte WAVs and `label.txt` in the profile's private directory. Settings identifies personal matching as pending. The built-in knock and doorbell are the armed classes.

## Detector and alerts

The completed contract available at integration selected `context.tflite`, SHA-256 `75a9a3272234298fc745ac913c1a275bc2c3036261eca0f35199fcda95edad7e`. Verified this digest inside the APK alongside the YAMNet licence, notice and sensitivity settings. The Android port uses a one-thread LiteRT interpreter with XNNPACK, a 15,600-sample initial window and 3,840-sample hops. Low, Balanced and High read the shipped thresholds. Each class has a two-second detector cooldown. Qualifying windows in one continuous episode update the same alert identity.

Gentle posts a high-importance notification with Open, rejection and Resume actions. It requests transient focus for Pause, ducking focus for Lower volume, or vibration alone for Vibrate only. The chime uses the current media output. Strong uses its long-vibration channel and attaches a full-screen intent when eligible. The alert screen respects reduced motion. Android controls actual heads-up and lock-screen presentation.

Chrome 124.0.6367.219 resumed the playing HTML video automatically after focus returned, both from the Resume action and on alert timeout. The held focus expires after 18 seconds. Other players decide how to handle transient focus loss and gain. Their behavior is unmeasured here. [Android audio focus](https://developer.android.com/media/optimize/audio-focus)

## End-to-end measurements

An isolated API 35 x86-64 emulator ran Chrome in front of the microphone service. Chrome played a ten-minute H.264 video with an AAC stereo track. The emulator's authenticated `injectAudio` RPC fed mono PCM through its virtual microphone. Android Screen Recorder captured the entire screen and device audio. The review MP4 has mono recorded output. Its selectable subtitles identify microphone cues. The actual output contains the 784 Hz and 1,175 Hz chime partials at both alerts.

The input cycle was seven seconds of DEMAND living-room audio, with one cropped table tap at four seconds, followed by the two scenes from the conformance WAV with extra silence between them. Matching the UI-saved microphone window to the injected clips verified that the negative controls reached AudioRecord. The room/tap cross-correlation was 0.957. No alert fired during that interval. The excerpt starts before the negative controls and includes both subsequent alerts in the same uninterrupted session.

| Captured sound in the review cycle | Input onset on session clock | Detector decision | Notification posted | Onset to notification |
| --- | ---: | ---: | ---: | ---: |
| Knock series | 57.42 s | sample 933,360 / 58.335 s | 58.435 s | ~1.02 s |
| Doorbell | 66.41 s | sample 1,090,800 / 68.175 s | 68.273 s | ~1.87 s |

The held window ended at sample 1,220,000. Onsets use waveform alignment with the source scenes and their first annotated impact or bell start. Notification times use logcat relative to route confirmation. The emulator occasionally inserted silence, so allow tens of milliseconds for alignment. Across the three repeated input cycles before saving the window, the detector fired on all three knock series and on the third bell. Earlier harness runs that returned success but delivered silent PCM were excluded.

Chrome's media clock paused at 155.98 s for the knock and 164.35 s for the bell. After tapping each heads-up Resume, it advanced to 156.83 s and 165.21 s respectively at the next observations. The debug Simulate control was unused. Two notification-test entries already existed in the emulator's History before the four live detections.

| Route or lifecycle check | Observed evidence |
| --- | --- |
| AudioRecord after start | `route=TYPE_BUILTIN_MIC id=8 mode=0 source=6 hz=48000` |
| Android audio system | AudioFlinger reported `AUDIO_DEVICE_IN_BUILTIN_MIC`. AudioService reported actual and requested `MODE_NORMAL`, mono VOICE_RECOGNITION at 48 kHz and `silenced:false`. |
| Foreground service | `isForeground=true`, microphone type `0x00000080` |
| Competing recorder | Opening the stock camera and recording video changed Listen For to `silenced` while Camera2's CAMCORDER stream was active. Listen For closed the microphone and displayed its interruption message. |
| Privacy and restart | Disabling microphone access in Quick Settings stopped capture. Revoking RECORD_AUDIO during a separate session killed the process. Reopening the app and accepting the Android permission prompt started a new built-in-mic session. |

**CPU and battery.** During 24.32 seconds of background listening with Chrome in front, the process used 1.40 CPU seconds, or **5.8% of one emulator core**. The counters came from `/proc/<pid>/stat` at 100 ticks/s, with user ticks 532 → 653 and system ticks 495 → 514. For a rough sizing estimate, assume 0.3–0.8 W for one busy handset core, 0.03–0.12 W for capture and a 5,000 mAh, 3.85 V battery. Applying the measured duty cycle gives roughly **0.25–0.9% of battery capacity per listening hour** above baseline. Handset CPU efficiency, wake time, Bluetooth and deep-sleep behavior can change that estimate substantially.

## Build and verification

- The wrapper completed `:app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest :app:lintDebug`. Six JVM tests passed. Lint reported zero errors and 37 warnings.
- The Android parity test checked every one of the 41 reference windows with irregular 701-sample reads. Both evidence booleans and the complete alert sequence matched. Balanced fired at exactly 46,320 and 142,320 samples. The test also checks semantic scores, pair weights and alert confidences within its declared numeric tolerances.
- The Android notification test checked channel, actions, full-screen eligibility, Open, Yes, No and Resume. Feedback preserved the original event timestamp. The suite ran with full-screen access granted and the notification test ran again with access denied. The recordings precede a final change to retain the delivered alert's strength and ignore stale audio-focus callbacks. The final APK was rebuilt and its notification paths and model parity were retested.

The input recordings remain attributed to their respective creators. The seven-second room excerpt uses channel 1 of DLIVING at source seconds 20–27, from Joachim Thiemann, Nobutaka Ito and Emmanuel Vincent's DEMAND collection (CC BY-SA 3.0). The isolated tap is from zembacraftworks' *Tap on Wooden Table* (CC0), resampled and cropped around its strongest impact. The positive scene credits are in the reference JSON. [DEMAND collection](https://zenodo.org/records/1227121) · [Table tap](https://freesound.org/s/427393/) · [Positive fixture credits](../../app/src/androidTest/assets/conformance.json)

## Owner's physical-phone checklist

- Play stereo media on classic Bluetooth and LE Audio headphones. Compare the negotiated codec, channel configuration and audible quality before, during and after listening. Confirm the chime plays in the headphones. Disconnect and reconnect the headset, start a call, then restart listening.
- Try the owner's usual music and video players in Pause, Lower volume and Vibrate only. Check Resume, rejection and timeout with the screen locked and unlocked. Record which players restart automatically.
- Check Gentle and Strong haptics, lock-screen full-screen access and fallback, reduced-motion suppression of the flash, Do Not Disturb and the phone's channel settings.
- Listen screen-off for at least an hour, then repeat a matched idle run. Measure incremental battery drain and check the notification, tile and microphone after Doze, OEM battery management and process removal.
- Test actual knocks at several distances, different knock rhythms, the household doorbell and ordinary activity. Record misses and false alerts with labels. Personal matching and reliable distant detection remain open.
