# Listen For M5 plan: hear it from your seat, in any pattern

## What the owner found with 0.4.0 at home
- From his seat, far from the door, detection fails.
- A different variation fails: a double knock, or knocks timed differently from what he taught.

## Why it fails (from CONTRACT v4)
- The knock matcher scores votes at the **enrolled impact offsets**. "The expected offsets enforce the enrolled rhythm." So a double knock, or a slower knock, can't match a taught triple knock.
- A hard gate on the generic knock score (G ≥ 0.30) blocks quiet far knocks, which the generic model scores low.
- Examples taught near the door sound different from what the seat hears: the far sound is quieter, duller (highs lost through walls and distance) and more echoey.
- The rules use absolute energy, so far sounds near the room's noise floor fail.

## Principles of the new design
1. **The door is the fingerprint, not the rhythm.** Every knock on one door excites the same wood resonances. Match each impact on its own; leave the count and timing free.
2. **Learn the sound where you listen.** Examples captured at the seat include the real path (distance, walls, echo). Teaching at the door is a fallback.
3. **Gain-free front end.** PCEN (per-channel energy normalisation) was built for far-field keyword spotting. It removes level and steady noise and keeps transients.
4. **Event-first cascade.** A cheap always-on onset finder, and the heavier model only on candidate events. This saves battery and allows richer per-event models.
5. **Train on the phone.** Turn a few examples into many variants:
   - Cut single impacts out of the user's takes.
   - Re-sequence them into 1–6 knocks with random spacing and force.
   - Place them in the room's own background at many levels.
   - Train a small per-sound classifier on the phone in seconds, against a bundled negative bank plus the user's room background and "wrong" alerts.
6. **Every miss teaches.** "I missed one" grabs the last 3 minutes from memory. The user picks the sound, and it becomes a positive example from the exact listening spot.
7. **Real data, collected solo.** A guided **Room check** speaks instructions through the Bluetooth headphones while the phone records at the seat: "Knock twice", "Knock softly", "Ring the bell"…
   - Labels come from the prompt times.
   - It also collects near-phone confusers (tapping the table) as labelled negatives.
   - The same session doubles as teaching and calibration.
8. **Use what the phone knows.**
   - The accelerometer and screen touches veto taps from handling the phone.
   - Use a second built-in mic when it helps.

## Milestones
- **M5a app** (runs in parallel with M5 model): Room check, "I missed one", Hearing check, per-sound sensitivity, mic and sensor logging. Ships 0.5.0. The owner runs a Room check and sends the zip.
- **M5 model** (in parallel): research, v5 design, a far-distance and variation benchmark, the Python reference, and the Room-check analyser.
- **M5b app:** v5 in Kotlin, the on-device trainer, and calibration from Room check. Ships 0.6.0.
- **M6:** tune on the owner's real Room check data.
