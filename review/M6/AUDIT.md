# M6 baseline audit (W0)

Build: debug, master at 2fc82ec code (app unchanged). Device: `lf_w0`, Android 17 / API 37 emulator, Pixel 8
profile. Sound is injected digitally, so nothing here measures real-room detection. Findings are added as they are
confirmed; numbers are stable. Severity: crash / stops listening / wrong behaviour / jank / polish.
Evidence paths are under `review/M6/W0/audit/` unless they start with `~`.

## Findings

### F1. The field log grows by about 11 MB per listening hour and is never deleted
- Area: storage. Severity: wrong behaviour.
- Steps: start listening and wait. `run-as com.littyl.listenfor ls -l files/field-test`.
- Measured: 460,693 to 654,404 bytes in 60 s (about 35 MB per 3-hour film, 1 GB per 90 hours). The rows are
  accelerometer bins, 20 per second. No session file is ever removed.
- Also in release builds: only the Field test *screen* is gated by `BuildConfig.DEBUG`; the writes are not.
- Code: `LiveListening.kt:265-291` (motion bins), `FieldEvidence.kt:189-206` (`log`, `measurements`).

### F2. Listening costs about 0.4 of a CPU core in the background and 1.3 with the screen on the app
- Area: battery. Severity: polish (battery; confirm on a real phone with a release build).
- **Corrected the same day.** The first figures here (123% and 77% in the background) were most likely taken while
  the emulator's microphone was running faster than real time (see SETUP.md). The figures below were each checked
  at 1.0x with `tools/asus/cpu.sh`.
- Background, as installed: 36 to 46% of one core. Screen off after `cmd package compile -m speed`: 40%.
- Listening screen visible: 126 to 132%. Detection is about 40 of that; the rest is drawing (`RenderThread` and the
  main thread animate the whole time).
- Background threads: capture/detect 38%, `HeapTaskDaemon` (garbage collection) 10%, main 7%.
- x86 emulator, debug build. Evidence: `cpu.txt`, `cpu-threads-listening-background.txt`.
- Suspects: the animation while visible; per-packet allocation in `DoorListening.feed` and
  `LiveListening.kt:231-262`; the TFLite doorbell model (W1 reports about 60% of listening CPU, not re-measured here).

### F3. Tab changes and opening Hearing check or Train at your seat drop frames
- Area: smoothness. Severity: jank.
- Steps: `tools/asus/gfx.sh` around each action (animations on).
- Measured (janky %, p90, p99): tab switching 11%, 61 ms, 400 ms; open/close Hearing check 16%, 32 ms, 200 ms;
  open/close Train at your seat 18%, 32 ms, 150 ms. Scrolling Home, Settings and History: 4 to 6%, p99 25 to
  81 ms. Full table in `baseline.json`.
- Evidence: `screens-run.txt`, `gfx/*.txt`.
- Emulator frame times are not phone frame times; compare before and after on the same emulator only.

### F4. Doorbell entries in History ask "Not a knock"
- Area: History. Severity: wrong behaviour (wrong words).
- Steps: let a doorbell alert, open History.
- Evidence: `09-history.png` (Doorbell row, buttons "Yes, it was" / "Not a knock").
- Code: `History.kt:93` hardcodes the label; `Alerts.kt:38` already picks "False alert" for other sounds.

### F5. Full storage while listening crashes the app
- Area: stability. Severity: crash.
- Steps: start listening; fill `/data` with `fallocate` until writes fail.
- Result: `ListenForMic: closed`, then `FATAL EXCEPTION` `IOException: write failed: ENOSPC` at
  `FieldEvidence.measurements` (`FieldEvidence.kt:204`) from `LiveListening.kt:340`; crash dialog.
- The first failed write ends the capture loop; the `finally` block then writes the same motion rows again and
  throws with nothing to catch it. F1 makes a full disk more likely.
- With about 3 MB free, listening and alerts still worked.
- Evidence: `crash-disk-full.txt`, `survival-storage.txt`, `~/lf-evidence/w0/disk-full-logcat.txt`.

### F6. A phone call, even unanswered, ends listening for good
- Area: background survival. Severity: stops listening.
- Steps: start listening; `adb emu gsm call 5551234`; cancel 8 s later without answering. Also answered, then ended.
- Result: service and notification gone at the first ring (audio mode 1); a knock afterwards gets no alert. Nothing
  resumes when the call ends.
- Evidence: `survival-2.txt`, `survival-3.txt`.
- Code: `PhoneMicrophone.kt:142-146` (`audio.mode == MODE_NORMAL` or stop), `LiveListening.kt` `fail`.

### F7. Another call-style recorder ends listening for good
- Area: background survival. Severity: stops listening.
- Steps: start listening; `tools/asus/other-recorder.sh w0 7 8` (a second app recording `VOICE_COMMUNICATION` 8 s).
- Result: stops with "Microphone muted or in use by another app"; not resumed after the other app lets go.
  A plain `MIC` recorder (source 1) was silenced itself and ours carried on.
- Evidence: `survival-2.txt`.
- Code: `PhoneMicrophone.kt:155-165` (`isClientSilenced`).

### F8. When listening stops by itself, you are not told
- Area: background survival. Severity: stops listening.
- The only notice is a toast (logcat: `Toast already killed`), and the Listening notification simply disappears.
  Opening the app shows the reason under Start listening only for stops the app itself decided on (F6, F7).
- After these it says "Ready to listen." with no hint anything was lost: process killed (`kill -9`, standing in for a
  low-memory kill; not restarted, `START_NOT_STICKY`), reboot, notification permission revoked, microphone
  permission revoked.
- Evidence: `survival-2.txt`, `survival-3.txt`, `survival-killed.txt`, `survival-reboot.txt`.
- Code: `AndroidSurfaces.kt` `SessionService.onStartCommand`, `LiveListening.fail`. No `onTaskRemoved`,
  `onTrimMemory`, boot receiver or "last session ended unexpectedly" record exists.

### F9. With alerts blocked the app says "Listening" and the alert goes nowhere
- Area: alerts. Severity: wrong behaviour.
- Steps: (a) turn off "Show notifications" on the Gentle alerts channel; or (b) revoke notifications, reopen, start
  listening. Inject a knock.
- Result: logcat `posted Knock`, no notification appears, Home shows no warning.
- Evidence: `survival-3.txt`, `15-alert-without-notifications.png`, `17-channel-blocked.png`.
- Code: `AndroidAlerts.kt` (posts without checking `areNotificationsEnabled` or the channel's importance).

### F10. Disk reads on the main thread
- Area: smoothness / start-up. Severity: jank.
- Steps: build with a temporary StrictMode `penaltyLog` in `ListenFor.onCreate` (not committed), run the monkey.
- Worst: the first `preferences` access during the first composition took 601 ms once (`Foundation.kt:159` from
  `MainActivity.kt:147`). `RoomChecks.sessions()` lists the disk inside composition every time (`RoomScreens.kt:182`,
  `:209`; 18 hits), and `RoomChecks`, `FieldEvidence` and `SelfTests` read on first use from the main thread.
- Evidence: `strictmode.txt`, `~/lf-evidence/w0/monkey/logcat-*.txt`.

### F11. In landscape the main button is off screen
- Area: layout. Severity: polish.
- The brand row and large title take the whole height: on Home, "Start listening" needs scrolling; Settings shows
  one checkbox.
- Evidence: `landscape-contact.png`, `rotation/`.

### F12. Rotating closes the "Use the phone speaker?" dialog
- Area: Room check. Severity: polish.
- Also lost after process death. You land back on Train at your seat and must press Start again.
- Evidence: `lifecycle.txt` (`room-confirm`).
- Code: `RoomScreens.kt` (dialog state is not saved).

### F13. APK size (corrected: nothing in it is unused)
- Area: size. Severity: polish.
- **An earlier version of this finding was wrong. Do not remove the TFLite model or libraries.** `DoorListening.kt:14`
  constructs `ModelDetector` (`Detector.kt:74`), which loads `listener-v2.tflite`, is fed every packet and supplies
  the generic Doorbell alert and score. My search matched `Detector(` and missed `ModelDetector(`. Caught by W1.
- Debug APK 41.8 MB: native TensorFlow Lite libraries 20.0 MB (four ABIs), code 10.3 MB (not minified), detector
  assets 9.7 MB (the model is 9.2 MB), room prompts 0.4 MB, other 0.6 MB.
- Only possible saving seen: the two x86 libraries (12.9 MB) are dead weight in an APK installed on a phone; Play
  delivers one ABI anyway.

### F14. One "samples were lost" check ends listening for good
- Area: background survival. Severity: stops listening.
- Seen once, in the 2-hour soak: 64.6 minutes in, about 4 minutes after a clean start, logcat shows
  `ListenForMic: closed` and `Microphone samples were lost. Start a new listening session.` The service stopped and
  nothing restarted it; the next 12 knocks (the remaining 56 minutes) got no alert. The process stayed alive.
- Trigger unknown. This emulator's microphone sometimes runs fast, which may be it, so how often a phone would do
  this is not known. Pausing the app process for 2 s and for 6 s did not reproduce it (`pause-2s.txt`).
- The response is the app's own: one failed comparison tears the session down, with no retry. The recorder buffer is
  about 0.5 s (`maxOf(min * 2, hz)` bytes at 48 kHz mono).
- Evidence: `soak-2h/logcat.txt`, `soak-2h/trials.csv`.
- Code: `PhoneMicrophone.kt:158-172` (the `getTimestamp` check), `LiveListening.kt:325-336` (any exception stops).

## Detection soaks
Knock and confusers are digital injections (CC0 recording), at 0 and -20 dB.

| Run | While listening | Knocks alerted, 0 dB / -20 dB | Confusers alerted | Latency (s) | PSS (MB) | CPU, one core |
| --- | --- | --- | --- | --- | --- | --- |
| 2 h, app behind Chrome playing video | first 64.6 min only (F14) | 7 of 7 / 5 of 6 | 0 of 13 | median 1.0, max 1.2 | 104 to 115 | median 38% |
| 30 min, screen off | the 4 trials in the first 15 min | 2 of 2 / 2 of 2 | 0 of 6 over 30 min | 0.57 to 0.69 | 105 to 124 | 25% |

- Latency includes about 0.2 s of injection start-up. The two runs used different host audio setups, so do not
  compare their latencies.
- The one miss was a -20 dB knock at minute 45, with the microphone at real time.
- Screen-off run: after about 16 minutes the emulator microphone ran about 4x fast, so its last three knock trials
  (none, heads-up, heads-up) and its later CPU figures say nothing about the app. The field log reached 12 MB in 31
  minutes (F1).
- 2-hour run: the script restarted listening twice for fast emulator audio (minutes 40 and 60).
- Evidence: `soak-2h/`, `screen-off-30/`.

## Survived (no finding)
Each kept the service, recorded unsilenced and alerted on a knock afterwards: screen off 60 s, `deviceidle
force-idle`, standby buckets rare and restricted, battery saver, `am kill`, `send-trim-memory RUNNING_CRITICAL`,
swipe from recents, locale, time zone and dark mode changes, a plain second recorder, about 3 MB free storage.
`force-stop` ends it, as Android intends. Evidence: `survival.txt`, `survival-2.txt`.
Monkey: seeds 1 and 2, 20,000 events each, and seed 3 for 4,546 (it stopped on a System UI screenshot hang, not
ours): no app crash or ANR. Rotation and process death on 13 screen states (`lifecycle.txt`): no crash, and all
but F12 came back where they were.
Not tested: plugging or pairing headphones (the code stops on an input route change, `PhoneMicrophone.kt`).

## UX first look (first launch to first alert)
Observations from fresh installs (`contact-first-run.png`, `first-run.mp4`, `07-alert.png`), not findings with a
severity. Time to listening: three onboarding screens, two system dialogs, one tap on Start listening. In the video
a scripted run taps through and a knock is injected about 7 s after listening starts; the heads-up arrives at once.

- The three steps are clear and short; the privacy line is where it matters.
- The Back arrow on step 1 does not go back: it skips the whole of onboarding and lands on Home, with neither
  permission asked.
- Nothing lets a new user find out whether it hears **their** door before relying on it. "Hearing check" and "Train
  at your seat" sit on Home with equal weight and no explanation of which to do first, or why.
- Nothing says you can leave the app or lock the phone, or that a call will end listening (F6).
- The first alert reads "The sound has stopped" with a "Resume" button; it does not say resume what.
- A few seconds after an alert, Home looks as before: no "knock heard at 3:05". It is only in History.
- The "Listen for" chips are cut off by the bottom bar on the first Home view.
- History opens with a count and then "Unanswered" on every row, which reads like a missed call.
- "alerts this week" sits off the baseline of its large number (`09-history.png`).
