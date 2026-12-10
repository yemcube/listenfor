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

### F2. Listening costs 77% to 123% of one CPU core, a quarter to a third of it garbage collection
- Area: battery. Severity: polish (battery; confirm on a real phone with a release build).
- Steps: start listening, press Home, wait 30 s, read the process's CPU ticks over 60 s.
- Measured: 123% of one core as installed (96% capture/detect thread, 35% `HeapTaskDaemon`); 77% after
  `cmd package compile -m speed` (81% and 23% in the per-thread sample). x86 emulator, debug build.
- Evidence: `cpu-threads-listening-background.txt`.
- Suspects (allocation per audio packet): `DoorListening.feed` (`tail += pcm`, `copyOf`, `copyOfRange`),
  `LiveListening.kt:231-262` (per-frame lists, `Decision.trace` builds a row per class and `log` then drops
  most), the JSON motion rows of F1.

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

## Survived (no finding)
Each kept the service, recorded unsilenced and alerted on a knock afterwards: screen off 60 s, `deviceidle
force-idle`, standby buckets rare and restricted, battery saver, `am kill`, `send-trim-memory RUNNING_CRITICAL`,
swipe from recents, locale, time zone and dark mode changes, a plain second recorder, about 3 MB free storage.
`force-stop` ends it, as Android intends. Evidence: `survival.txt`, `survival-2.txt`.
Not tested: plugging or pairing headphones (the code stops on an input route change, `PhoneMicrophone.kt`).
