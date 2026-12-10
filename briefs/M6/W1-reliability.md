# W1: reliability + engine (branch `m6-reliability`)

Read `briefs/M6/PLAN.md` first; its rules apply. Then read `review/M5b/STATUS.md`, `review/M5a/STATUS.md` and `docs/field-test.md`, and the code: `LiveListening.kt`, `DoorListening.kt`, `PhoneMicrophone.kt`, `Detector.kt`, `PersonalMatcher.kt`, `Alerts.kt`, `AndroidAlerts.kt`, `AndroidSurfaces.kt`, `MissedCapture.kt`, `RoomChecks.kt`, `MainActivity.kt` and the manifest.

Start by planning from the code while W0 sets up the Asus. **Don't build or start an emulator until `~/projects/ListenFor/.m6/SETUP-DONE` exists.** Then `git merge master` to get `tools/asus/*`, and read `review/M6/SETUP.md`. W0 keeps adding findings to `review/M6/AUDIT.md`: re-read it every hour and own every finding about background behaviour, crashes, the service, audio and detection.

Goal: **listening never silently stops.** If Android stops it, the user knows within seconds and can fix it with one tap.

## Must cover
1. **Foreground service lifecycle** on API 26–37:
   - Correct FGS type and while-in-use rules (Android 14/15).
   - `onTaskRemoved`, sticky restarts, process death.
   - Low memory and trim.
   - Doze, app standby buckets (including `restricted`) and battery saver.
   - **Reboot:** a microphone FGS can't start from BOOT_COMPLETED on 14+, so post a "Tap to resume listening" notification (and do whatever is allowed on older versions).
   - Force-stop: document what's possible.
2. **Health detection** into `HealthBus` (the shared API in PLAN.md), with a persistent, honest ongoing notification state:
   - mic permission missing
   - notifications blocked
   - full-screen alerts not allowed (strong mode)
   - battery restricted (app standby bucket, or `isIgnoringBatteryOptimizations` where relevant)
   - **mic silenced by another app** (`AudioManager.AudioRecordingCallback` / `isClientSilenced`), with automatic recovery when the mic is free again
   - stopped by the system
   - storage low
   - no door sound taught
3. **Audio pipeline robustness:**
   - AudioRecord errors (`ERROR_DEAD_OBJECT`, read errors) → reopen with backoff.
   - Route changes, and BT headset connect/disconnect (emulate what you can; read the code paths for the rest).
   - Audio-focus edge cases during alerts.
   - The ring buffer stays memory-bounded.
   - No allocations on the audio thread in steady state.
4. **Crash and ANR safety:**
   - A local crash recorder: an uncaught exception handler writes a small file on the device, which Share diagnostics includes. No network.
   - An ANR watchdog log.
   - In debug builds: StrictMode (fix every violation) and LeakCanary (debugImplementation only; fix leaks).
   - Monkey runs: 50k events, several seeds, with **zero crashes**.
5. **Detector CPU.** 0.6.0 used ~440 CPU-s per listening hour on the emulator, against 238 on 0.5.0. Profile it (simpleperf or method tracing) and cut it to **≤ 250 CPU-s/h** without changing any score: the parity tests must stay bit-exact or within their stated tolerances. Likely wins: event gating, FFT/plan reuse, avoiding boxing/allocations, sharing features across profiles, and a lower-cost idle path when the room is silent.
6. **Soak (the proof):**
   - **8 h on `lf_w1`**, listening in the background with a screen-off cycle, Doze forced twice, Chrome playing video for part of it.
   - A knock or bell injected every 10 min at varied levels, plus confusers.
   - Report:
     - alerts delivered vs expected, and the latency distribution
     - false alerts
     - service restarts
     - crashes and ANRs (must be 0)
     - the memory trend (must be flat)
     - CPU-s/h
   - Repeat the key survival cases from the audit list on **API 29** as well.

## Tests and evidence
- Unit and instrumentation tests for every recovery path you add (fake AudioRecord / clock where needed).
- Screen recordings:
  - the reboot resume flow
  - the mic-taken-by-another-app flow
  - permission revoked while listening
  - a kill/restart
- Soak charts (PNG) and the raw JSON.

Merge `master` in again before finishing, and resolve any conflicts in your own files.

Write `review/M6/W1/STATUS.md`: plain words, a table of each audit finding → fixed / not fixable (why), the soak numbers, the CPU before and after, and the evidence links. LAST, create `review/M6/W1/DONE.txt`.
