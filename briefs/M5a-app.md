# Listen For: M5a app brief (train at your seat, catch misses)

You're the app engineer on **Listen For** (`E:\Software\Projects\ListenFor`). Work in `app\`, `docs\`, `tools\` and `review\M5a\`.

A model engineer works in `model\` at the same time, so don't edit `model\`. Commit only your own paths. If git reports `index.lock`, wait a few seconds and retry.

Read these first:
- `briefs\M5-plan.md`
- `briefs\M5-roomcheck-format.md` (you write this format exactly)
- `review\M4\STATUS.md`, `review\M3c\STATUS.md`
- `docs\motion-engine.md`, `docs\field-test.md`
- the app's Cobalt paper / Doorlight theme

Storage: C: is nearly full. Put the emulator, QA temp files and caches on E: (e.g. `E:\Software\QA-Temp\ListenFor-M5a\`). AVDs already live on E:.

**Don't change the detector maths in this milestone.** v4 stays; v5 comes in M5b. The hard rules are unchanged:
- Built-in mic only.
- Never SCO, `setCommunicationDevice` or `MODE_IN_COMMUNICATION`.
- No INTERNET permission.
- Data leaves the phone only through the user's own share tap.

The owner reported that far from the door detection fails, and that different knock patterns fail. This release collects the real sound at his seat and gives him tools to catch and teach misses. The detection maths comes in M5b. He tests alone, and he prefers simple, plain words.

## 1. Room check ("Train at your seat")
A guided session the owner can do alone:
- The phone stays at his usual watching spot and records the room with the built-in mic.
- Instructions are spoken through his Bluetooth headphones, as media output (A2DP). Use Android TextToSpeech with an offline voice, or bundled prompt audio when TTS isn't available. Never use the headset mic.
- Without headphones, use the phone speaker at high volume with longer gaps, and warn first.

**Setup screen:**
- Which sounds: knock, doorbell, both, or a taught profile.
- Where you are: Sofa, Bed, Desk or Other, plus the rough distance to the door (same room / next room / far end).
- A "Headphones connected ✓" check.

**Script:** the prompt list in the format doc.
- Show a big countdown and the current prompt on screen too.
- Pause or Stop at any time; partial sessions are kept.

**During the session:**
- Record exactly per the format doc: native-rate raw audio (stereo if the built-in mic supports 2 channels) plus the 16 kHz mono stream the detector sees.
- Run the current detector live and log it.
- Log accelerometer magnitude every 10 ms.
- Show the ongoing notification, and follow the foreground-service microphone rules.

**After the session, a report screen:**
- Every prompt with its result: Heard ✓, Missed ✗, or Alerted wrongly.
- Playback of each window, with its waveform.
- An overall line, e.g. "Heard 5 of 7".
- A way to mark a prompt the user didn't do ("I didn't do this one").

**Actions:**
- **"Use these to improve <profile>":** adds the positive windows as extra examples for that profile, stored with the profile. In v4 they may serve as extra templates if that's straightforward; otherwise just store them for M5b.
- **"Share Room check":** a zip via the share sheet, in the format doc.
- Keep sessions in the app's private storage, listed under Settings → Field test → Room checks (play, share, delete).
- **"Do it again from another spot."**

## 2. "I missed one"
- Keep the last **3 minutes** of 16 kHz mono in a RAM ring buffer. It's memory only; nothing is written unless the user asks.
- Add a "Missed a sound" action in the ongoing listening notification, on Home and in History.

**Flow:**
1. Freeze the last 3 minutes.
2. Find candidate events: an energy/onset and tonal scan (reuse the Teach finder).
3. Show the candidates on a timeline with playback and ask "Which was it?".
4. The user picks one or more, and a profile (or a new sound).
5. Save them as positive examples for that profile, and log them with scores for diagnostics.

"None of these" saves no audio, but logs that a miss happened at that time. Say plainly that the clip stays on the phone.

## 3. Hearing check
A live screen:
- a room loudness meter against the noise floor
- live events shown as dots, with score bars per profile and the alert line
- the prompt "Knock now to test"

Add a shortcut from Home, and one after Teach ("Test it from your seat").

## 4. Sensitivity per sound
Low / Normal / High for each profile, and for the built-in knock and bell. Implement it as threshold offsets, stored as a number so v5 can map it. Put it in Settings and on the profile page.

## 5. Logging and mic
- Log the AudioSource used, the channel count, the sample rate, the routed device type, the audio mode and whether UNPROCESSED is supported. Add these to diagnostics.
- Log accelerometer magnitude (≥ 50 Hz, the max per 10 ms) during listening, Room check and Field test, into the detector log. No permission is needed at this rate, and it's cheap.
- Share diagnostics also includes Room check summaries. Room check audio goes out only when the user shares that Room check.
- Update `tools\pull-phone-data.ps1` to also pull Room checks. It must stay read-only on the phone.

## 6. Design and motion
- Cobalt paper light and dark, the Doorlight layout, and motion per `docs\motion-engine.md`.
- Plain, short copy.
- New screens consistent with Teach.

## Check your own work
- **Unit and instrumentation tests:** Room check script timing, bundle validation against the format doc (write a JSON schema in `docs\`), the ring buffer, the missed-one flow and sensitivity persistence.
- **Emulator runs, with injected audio:**
  - a full Room check, using knocks of varying counts at a low level, a bell and confusers (the TTS will be audible in the recording; that's fine)
  - the "I missed one" flow
  - the Hearing check
- **Videos:** `review\M5a\room-check.mp4`, `missed-one.mp4` and `hearing-check.mp4`.
- **Bundle checks:**
  - Validate an exported Room check zip against the format doc.
  - Put one small synthetic sample bundle, unzipped, in `review\M5a\sample-roomcheck\` for the model engineer's analyser.
- **Build:** version 0.5.0 (build 6), with the same debug signing so it installs as an update and existing profiles migrate.
- Commit in small commits, each ending with the line `Co-Authored-By: Codex <noreply@openai.com>`.

## Finish
Write `review\M5a\STATUS.md`:
- what's new
- the APK path and SHA-256
- whether the signing cert matches M4
- what still needs the real phone

LAST, create the empty file `review\M5a\DONE.txt`. Final reply: a short summary with paths. Don't print secrets.
