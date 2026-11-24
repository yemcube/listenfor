# M3c · Solo field testing

Install **Listen For 0.3.2 (4)** over M3b and open **Settings → Field test → Self-test**. The app records the same 16 kHz mono PCM that the detector receives, for up to 20 minutes. Stop from the screen or ongoing notification, tick the steps you completed, then export. **Review sounds** lets you play and label individual moments before sharing. [Testing alone and transferring the zip](../../docs/field-test.md#testing-alone)

| Build | SHA-256 |
| --- | --- |
| [Debug APK](../../app/build/outputs/apk/debug/app-debug.apk) | `18144febff9efb9a37b30fc61ca87ff0bfcec1497bb6d49af01bb501774de032` |

The APK is at `E:\Software\Projects\ListenFor\app\build\outputs\apk\debug\app-debug.apk`. Android accepted the update over 0.3.1 with existing settings and field recordings intact. APK signature verification passed. The signing certificate SHA-256 matches M3b at `3ad6ba29694f9afdff7598cda15dfb1345d780b62a21fa41ad48f57ab31422bb`.

## Why M3b missed the cold-start doorbell

The M3b microphone WAV contains **ten runs of digital silence, 14.8–15.4 ms each**, in the first two seconds of the bell. The bell began around 17.33 s. At 18.422 s the armed doorbell detector reached **0.8268**, below the Balanced threshold of **0.9016**. The saved sidecar classified the window as a candidate. The earlier knock used a separate cooldown. [Detector and rearm logic](../../app/src/main/java/com/littyl/listenfor/Detector.kt)

I replayed the saved audio through the Android v2 detector at the original 160 ms hop alignment. For the clean control I replaced the three-second bell interval with the original injected sound at the captured gain. For the gap control I applied only the ten measured silent intervals to that clean control. Each input ran twice, once from a fresh detector and once with 64 extra silent hops (10.24 s) before it.

| Bell input at identical hop alignment | Fresh detector peak | With extra warm-up | Doorbell alert |
| --- | ---: | ---: | --- |
| Archived cold capture | 0.8268 | 0.8268 | No |
| Clean bell substituted | 0.9606 | 0.9606 | Yes |
| Clean bell with the archived gaps | 0.8294 | 0.8294 | No |

The gaps in the emulator capture were sufficient to reproduce the miss. Both classes start armed, the first inference ends at 0.982 s, and temporal verification can first fire at 1.142 s. The trace and replay rule out warm-up, cooldown and rearming for this bell. The archived evidence does not identify which host or emulator audio layer introduced the gaps. No detector change was warranted.

## Emulator recording and export

On Android 15, the first M3c debug build recorded **182.15 s** from a cold start. All nine injected knock groups and three rings reached the WAV. Six knock groups alerted and all three rings were missed on Balanced. The filmed run used the final APK and started the self-test **14.65 s into ordinary listening**. The video shows this second run, the recording notification, the checklist, a timestamped preview and tag, and the Android share sheet. The selectable captions identify injected cues. [Watch the session](self-test.mp4) · [Inspect the exported emulator WAV and JSON](emulator-self-test.zip)

| Check on the filmed run | Observed |
| --- | --- |
| WAV | 3,251,200 mono PCM16 samples at 16,000 Hz, **203.20 s**. The notification-shade check extended the run past three minutes. |
| Input | Built-in mic, `VOICE_RECOGNITION`, 48 kHz before resampling. Speaker output, Bluetooth inactive. |
| Levels | Independently decoded RMS **−30.55 dBFS** and peak **26,630** agree with the JSON. |
| Cue alignment | All twelve positive cues located in the WAV. First knock at 10.555 s, detector decision at 11.132 s. First ring at 120.699 s, decision at 121.692 s. Last ring at 158.755 s, score 0.881. |
| Live results on Balanced | **5 of 9 knock groups and 2 of 3 rings alerted.** All seven notification posts have matching detector identities. The session also contains 24 candidates, nine continuations and seven episode ends. |
| Export | Both entries pass ZIP CRC. The WAV matches the private recording byte for byte. All 47 event rows match the independent Field test journal after subtracting the 234,400-sample listening offset. Five checklist steps and the Knock tag at sample 149,440 survived export. After an app restart, exporting again produced identical WAV and JSON contents. |

The preview tag locates a review clip that contains the first knock group. The sample position marks the suggested review moment. The zip contains synthetic emulator evidence. The owner's flat and Bluetooth headset remain untested.

## Build and checks

- Debug assembly, JVM tests, Android test assembly and debug lint completed. **Nine JVM tests and four Android instrumentation tests passed.** Lint reported **zero errors and 40 warnings**.
- The recording boundary test fed a packet past 20 minutes and verified the exact sample count, final sample, RIFF length, level statistics and exclusion of out-of-range events. It also checked a Bluetooth route change and the offset when joining an existing listening session. [Recording boundary test](../../app/src/androidTest/java/com/littyl/listenfor/SelfTestRecordingTest.kt)
- The Android notification Stop action closed the microphone service and finalized a recording that could be reviewed in the app. Detector conformance passed on all three sensitivity settings. The packaged model digest matches M3b.

## Recording credits

The review audio mixes and resamples a living-room excerpt from DLIVING by Joachim Thiemann, Nobutaka Ito and Emmanuel Vincent with knock and bell cues. The adapted audio is available under CC BY-SA 3.0. [DEMAND collection](https://zenodo.org/records/1227121) · [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/)

The door knocks are grizzlypwn’s *Knocking on wooden door* and the bell is pac007’s *Bell2.wav*. Both recordings are CC0. [Door knocks](https://freesound.org/s/347944/) · [Doorbell](https://freesound.org/s/331569/)
