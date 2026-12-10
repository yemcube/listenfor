# W0: setup and audit

Done. No app code changed; the only addition under `app/` is a test file, `MicProbe.kt`.

## What there is
- Test setup for the other workers: `review/M6/SETUP.md` and `tools/asus/`.
- 14 numbered findings: `review/M6/AUDIT.md`. Numbers: `review/M6/baseline.json`. Evidence: `review/M6/W0/audit/`.
- Tests on the untouched app: 17 of 17 JVM, 14 of 14 instrumentation.

## Worst things first
1. **Full storage while listening crashes the app** (F5).
2. **Listening ends and stays ended** after a phone call, even an unanswered one (F6), after another app takes the
   mic call-style (F7), or after one "microphone samples were lost" check (F14).
3. **You are not told** when it stops (F8), and with alerts blocked it still says "Listening" (F9).

## The 2-hour soak did not pass
Listening stopped by itself at minute 64.6 (F14) and the last 56 minutes heard nothing. Before that: 12 of 13 knocks
alerted, 0 of 13 household noises did, about 1 s to the alert, memory flat at 104 to 115 MB. What set off F14 is not
known and may be the emulator's microphone.

## Not verified
- Anything about a real room, a real phone, or Bluetooth headphones: sound is injected digitally into an emulator.
- Isolation between two emulators passed 4 of 4 with the first audio setup. It was not rerun after the switch to no
  host audio.
- Unplugging or pairing headphones.
- `tools/asus/seed-profile.sh` has never been run.
- No clean 2-hour run exists, so nothing is known about memory or CPU beyond about an hour.

## Things to know
- The emulator microphone sometimes runs up to 4x faster than real time. Check the pace (`tools/asus/cpu.sh`) before
  trusting a detection or CPU result.
- The first emulator audio setup leaked file handles in the desktop's sound server until desktop audio broke. Fixed in
  `emu-start.sh` (no host audio). W1 confirmed the fix; I could not confirm W2 or W3 got the notice, so any emulator
  started with the old script should be restarted.
- Temporary capture files from setup are still in my session's scratch folder. A safety check refused the command that
  deleted them, so I left them; they are harmless.
