# Listen For 0.6.0 · Build 7

The update installs over 0.5.0 and keeps the owner’s sounds. A quiet tick lets the movie continue. A second separate door sound within one minute can pause it. In the held-out simulation, **two knock bursts with seat enrollment at +12 dB produced a full alert on 69.8% of visits**. The false-alert rate still exceeds the release targets.

[Install the debug APK](ListenFor-0.6.0-debug.apk) · [Watch a changed knock pattern](pattern-free.mp4) · [Watch the tick and escalation](heads-up-escalate.mp4) · [Watch Tune to this spot](tune-spot.mp4)

| Delivery | Verified value |
|---|---|
| APK | `review/M5b/ListenFor-0.6.0-debug.apk` · 41,758,265 bytes |
| APK SHA-256 | `655d935388718e7687e32c50a3a1eafd77ceef6ed7b81e94de7b6bd09bdf45af` |
| Signing certificate SHA-256 | `3ad6ba29694f9afdff7598cda15dfb1345d780b62a21fa41ad48f57ab31422bb` · matches 0.5.0 |
| Permissions | Built-in microphone capture and normal media output. The packaged manifest has no Internet permission. |

## What the detector heard

Each pair below gives the percentage with **at least a heads-up / a full alert**. The frozen alert cuts are unchanged. Cue grouping and escalation can change the full-alert count. Each EBR row has 162 personal knock trials per enrollment position, 516 taught tone trials per position and 342 generic knock trials. [Burst counts](../../model/metrics/m52-test-bursts.csv)

| Single burst or tone | +12 dB | +30 dB |
|---|---:|---:|
| Taught knock, near | 25.9 / 17.9 | 40.7 / 30.9 |
| Taught knock, seat | 56.2 / 45.1 | 69.8 / 59.3 |
| Taught tone, near | 90.7 / 85.3 | 88.2 / 81.8 |
| Taught tone, seat | 91.5 / 87.4 | 87.8 / 83.5 |
| Generic knock | 21.3 / 18.1 | 20.8 / 18.7 |

The visit simulation kept the door and path fixed. It varied force and received level between bursts, placed bursts 8–30 seconds apart and counted both tiers within 60 seconds of the first strike or ring. Each cell contains 3,240 resampled visits. The repeated renditions and single bell installation limit generalization. [Every visit count](../../model/metrics/m52-test-visits.csv) · [EBR jitter and simulation method](../../model/RESULTS.md)

| Enrollment and level | 1 burst | 2 bursts | 3 bursts | Bell then 2 bursts |
|---|---:|---:|---:|---:|
| Near +12 dB | 24.1 / 18.0 | 41.8 / 32.8 | 53.5 / 42.0 | 95.0 / 90.7 |
| Seat +12 dB | 54.6 / 45.2 | 77.5 / 69.8 | 87.4 / 81.9 | 98.3 / 96.8 |
| Near +30 dB | 39.6 / 30.9 | 59.0 / 48.6 | 73.1 / 62.8 | 96.6 / 91.4 |
| Seat +30 dB | 68.9 / 59.3 | 88.3 / 82.9 | 95.2 / 91.9 | 98.8 / 97.6 |

**False notifications per hour** count the two delivered tiers separately. The worst individual development enrollment stayed at or below 0.96 heads-ups/h on 3.126 hours. On held-out household recordings, arming several routes increased both notification rates. Each column gives its own worst enrollment over the same audio. [All individual rates](../../model/metrics/m52-test-rates.csv) · [Synchronized three-route rates](../../model/metrics/m52-test-joint.csv)

| Armed routes | Test hours | Heads-ups/h | Full alerts/h |
|---|---:|---:|---:|
| Taught knock | 3.810 | 4.72 | 2.62 |
| Taught tone | 3.810 | 7.09 | 4.72 |
| Generic knock | 3.803 | 0.00 | 1.05 |
| Taught knock, installed bell and generic knock together | 3.803 | 11.31 | 8.15 |

The route cuts and 60-second window were committed on development before held-out evaluation. The visit clock includes the gap between the first physical strike and the second strike that becomes eligible for scoring. The deadline check preserved the original development choice and all numerical cuts. Benchmark personal routes use enrollment-specific development cuts. New phone enrollments start with the transferable defaults. [Operating contract](../../model/CONTRACT.md) · [Frozen policy](../../model/artifacts/v5_2-policy.json)

## What changed on the phone

- Taught knocks, taught tones and generic knock scoring use the on-device v5.x detector. Armed profiles share feature extraction. The generic doorbell retains v2. Phone movement and screen touches veto impacts. Single-knock mode and advanced room adaptation start off.
- Migration rebuilds from the original Teach WAVs and saved Room check and missed-sound examples. Versioned profiles are saved atomically. A spot calibration belongs to the exact enrollment. The full alert still follows the selected strength and playback setting.
- Heads-ups are on by default. The silent notification offers Open, Not a knock and Play what it heard. The tick and five-second replay use media output. History records both tiers. A feedback tap can train the sound while its clip is among the last 48 events held in RAM. After the clip expires, History still saves the answer.
- Hearing check, Field test and Room reports show scores and both cutoffs. Saved 0.5.0 reports can be scored again. Tune to this spot compares the original and proposed outcomes and keeps the prior cuts if a confuser would alert. [Field instructions](../../docs/field-test.md)

## Checks

- **Upgrade and parity.** Android accepted the signed update over build 6 on the E: emulator. Entry chime, Hall knocks and the saved Sofa check survived. The JVM suite passed 17 tests, Android passed 13, and the host Room-format suite passed three. Lint reported zero errors and 45 warnings. JVM and Android replayed the Python PCM fixture, trained templates, per-hop scores, motion veto, tier decisions and exact sample ends.
- **Changed rhythm.** The emulator taught Porch knock from three microphone captures of a three-strike pattern, 0.30 s apart. A two-strike query 0.80 s apart peaked at −31.8 dBFS, about 20 dB below the teaching input. Its 0.879 score paused Chrome. A taught bell rung twice gave two full alerts, scoring 0.907 and 0.991.
- **Escalation.** The filmed scores were 0.5824 and 0.5917, with a 0.5799 heads-up cut and a 0.5996 full cut. Chrome kept playing through the first tick. The second burst arrived 20.04 s later, took transient focus and paused Chrome. The captured emulator output contains the tick. The QA waveform was selected to exercise the narrow gap between tiers. The videos use actual screen recordings. The two Chrome recordings use the emulator’s media audio and explanatory captions. Those runs preceded the final Room-report display and migration-recovery edits.
- **Motion.** The same two impacts that paused Chrome while stationary produced zero cues with injected accelerometer motion. Gravity-removed acceleration reached 6.93 m/s². An additional replay of recorded finger taps on wood also stayed quiet with 7.01 m/s² of injected motion. The parity fixture also checks the handled-phone burst with the sensor on and off. [Emulator measurements](emulator-checks.json)
- **Spot calibration.** On the synthetic bundle, Android stored and reloaded soft/full cuts of 0.2023/0.4046 for knocks and 0.1470/0.2939 for tones, matching Python. The one-prompt app sample had insufficient labels. On the 336.10-second 0.5.0 Sofa check, the retrained phone profile heard all six knock prompts and also alerted on three confusers. The strongest confuser scored 0.6701 and the weakest target 0.6559. Tune correctly kept the prior cuts. The two bell prompts did not provide three teaching clips. These in-session results include saved teaching positives.
- **CPU, emulator only.** With the app backgrounded and listening, process CPU increased from 5.96 seconds in 90.05 seconds on 0.5.0 to 11.00 in 90.03 seconds on 0.6.0. That is **238 versus 440 CPU-seconds per listening hour**, about 85% higher. This is an extrapolation of emulator process time. Battery drain on the owner’s handset remains unmeasured.

## On the owner’s phone

Run a Room check at the usual seat with the phone on its normal surface and the movie playing through the usual headphones. Check quiet double knocks, the actual bell, table taps, tick audibility, screen-off listening and battery use. The emulator establishes routing, timing and playback behavior. Sensitivity and false alerts in the owner’s room still need that recording.

