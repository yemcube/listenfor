# Listen For: M5b (put v5.1 in the app, with a two-tier alert, as 0.6.0)

You're the engineer on **Listen For** (`E:\Software\Projects\ListenFor`), working in `model\` first and then `app\`, `docs\`, `tools\` and `review\M5b\`. Nobody else is working in the repo now.

Never commit `model/data/`. Keep emulator, QA, data and temp files on E:.

Read these first:
- `review\M5-model-r2\STATUS.md`, `FREEZE.md` and `TRIALS.md`
- the M5-r2 section of `model\RESULTS.md`, and `model\CONTRACT.md` v5.1
- `review\M5a\STATUS.md`
- `briefs\M5-plan.md`, `briefs\M5-roomcheck-format.md`
- `docs\motion-engine.md`

The hard rules are unchanged:
- Built-in mic only.
- Never SCO, `setCommunicationDevice` or `MODE_IN_COMMUNICATION`.
- No INTERNET permission.
- Data leaves the phone only through the user's share tap.

## Why this milestone
On the benchmark, v5.1 beats v4 by a lot:

| Case | v4.1 | v5.1 |
|---|---:|---:|
| Taught knock bursts, seat, +12 dB | 0.2% | 45.7% |
| Taught tones | 71% | 87% |

It still misses the targets. One reason: the cuts were chosen so that **zero** false alerts were allowed on 3.1 h of household audio full of footsteps, hammering and taps. A single silent cut has to be very strict.

A real visit is also more forgiving than a single burst:
- Visitors knock again after 10–30 s when nobody answers, and often ring too.
- The owner sits still in a quiet room while the movie plays in his headphones.

So we change the alert design, not just the model.

## Part A (model, first): two-tier alerts and visit-level numbers
Use the existing M5-r2 score databases and policy wherever possible, so you don't need to rescore from scratch.

**1. Two tiers per route** (taught knock, taught tone, generic knock):
- **Alert:** the current frozen cut. It pauses or lowers the media, plays the chime and shows the heads-up.
- **Heads-up ("Maybe a knock"):** a soft cut chosen on dev for at most ~1 cue per hour (worst enrollment). It plays a short, quiet, distinct tick in the headphones on top of the movie, without pausing, and posts a silent notification with **"Open"**, **"Not a knock"** and **"Play what it heard"** (last 5 s from RAM).
- Report recall for each tier.

**2. Escalation:** a second heads-up or alert-level event of the same route, or of any door route (knock ↔ bell), within 60 s turns into a full alert. Choose the window on dev.

**3. Visit-level recall:** simulate realistic visits from the held-out positives:
- 1, 2 or 3 knock bursts 8–30 s apart
- optionally bell + knock
- each burst at its own force/EBR jitter

Report the share of visits that produce a full alert within 60 s of the first burst, and the share that produce at least a heads-up, at +12 and +30 dB, with near and seat enrolment. Also report false heads-ups per hour and false full alerts per hour on test negatives.

**4. Room check calibration:** make the calibrator also set the per-profile soft cut, and verify it on the synthetic and app sample bundles.

Write it into **CONTRACT v5.2** (tiers, escalation, calibration), update the Python reference, the Kotlin scorer, the parity fixtures and the analyser, and add a short M5b section to `RESULTS.md`. Choose on dev only and report test once. If the numbers show a different design is clearly better (for example, a different window), use it and say why.

## Part B (app): ship v5.1/5.2 as the detector, 0.6.0 (build 7)
1. **Port** the Kotlin trainer, streaming detector, landmark scorer, shared FFT and JSON assets from `model\reference\v5_1\kotlin` (plus your v5.2 changes) into the app. Run them off the main thread, with features shared across armed profiles.
   - Taught knocks, taught tones and generic knocks use v5.x.
   - The generic doorbell keeps its current model unless v5 has a better route.
2. **Profiles:**
   - On upgrade, retrain every existing profile on the phone from its stored WAVs, Room check positives and Missed-a-sound positives.
   - Show "Updating your sounds…" with progress.
   - Persist a versioned profile: weights, prototypes, peak codes, cuts and seed. Keep the old one until the new one is saved.
3. **Calibration:** after a Room check, offer **"Tune to this spot"**. It sets both cuts per profile from that session, and the report shows the results before and after. Each profile keeps its calibration with its spot label.
4. **Two-tier alerts and escalation**, as in CONTRACT v5.2.
   - The heads-up tick plays to the current media output at a modest level, without taking audio focus (or with a very short duck at most). It must not pause the movie.
   - Settings: "Heads-up for maybe-knocks" (on by default), and Alert strength as before.
   - History shows Heads-up and Alert entries separately, each with feedback (Yes, it was / Not a knock). Feedback feeds the profile's positives and negatives and triggers a retrain.
5. **Motion veto** from the accelerometer, per the contract. The optional single-knock mode is off by default and explained plainly.
6. **Hearing check, the Room check report and Field test** all show the v5.x scores and both lines (heads-up and alert). The 0.5.0 Room check sessions saved on the phone can be re-scored with v5.x from the report.
7. **CFAR room adaptation** stays opt-in: a hidden advanced setting, off by default.
8. **Copy:** plain and short. Keep the Cobalt paper / Doorlight design and the Chitti-style motion.

## Check your own work
- **Model:** parity of the app's Kotlin against Python fixtures (per-hop scores, both tiers, escalation and alert times) in a JVM unit test and an instrumentation test.
- **Emulator e2e with injected audio, with Chrome playing a video:**
  - a taught knock profile hears a **different pattern** than taught (2 knocks after teaching 3, slower spacing) at a low level
  - a quiet single burst gives a heads-up tick (no pause), and a second burst 20 s later escalates to a full alert
  - a taught bell rung twice
  - table taps by the phone are vetoed (with injected motion)
  - retraining on upgrade from 0.5.0 keeps the profiles
  - "Tune to this spot" on the 0.5.0 emulator Room check
- **Battery:** measure CPU time per hour on the emulator against 0.5.0, and report it as emulator-only.
- **Videos:** `review\M5b\pattern-free.mp4`, `heads-up-escalate.mp4` and `tune-spot.mp4`.
- **Build:** the same debug signing, so it installs as an update over 0.5.0. Keep the APK as small as practical, and copy it to `review\M5b\ListenFor-0.6.0-debug.apk`.
- Commit in small commits, each ending with the line `Co-Authored-By: Codex <noreply@openai.com>`.

## Finish
Write `review\M5b\STATUS.md` in plain words:
- the model numbers (tiers, visit-level, false alerts)
- what changed in the app
- the APK path and SHA-256
- whether the signing cert matches
- what still needs the owner's phone

LAST, create the empty file `review\M5b\DONE.txt`. Final reply: short, with paths. Don't print secrets.
