# M7: read every knock, and a glow over the film

Owner feedback on 0.7.0 (2026-12-11): "The app is great, but door knocks are the main blocker." Even after teaching, knocks are missed. People knock once, twice, three times, fast, slow, or again after a pause. Every pattern must be read properly. New feature: with the overlay permission, a subtle orb glow from a top corner over Netflix etc., with a cool animation saying someone is knocking or ringing.

## Why knocks fail today (read the code, confirm)

- `listenfor/v51/Detector.kt`, route `wave-head`: an impact only scores when it **pairs** with an earlier impact 80 ms to 1.5 s before it. Score = min of the two × similarity. So:
  - a single knock never scores
  - slow knocks (gaps over 1.5 s) never pair
  - one soft impact in a pair sinks the pair
- Each detector crossing has a 2 s refractory.
- `listenfor/v51/DoorEvents.kt`: the first crossing gives only **HeadsUp** (a quiet tick, the film keeps playing). The full **Alert** needs a second crossing ≥ 2 s later within the window (60 s), or a "hard" score. So a normal "knock-knock-knock", one burst, usually gets only a tick. If the visitor never knocks again, the owner never gets a full alert.
- `model\data\real\` is still empty. Every number so far comes from simulated rooms. Real recordings from the owner's seat are being requested separately. Use them the moment they land in `~/lf-data/real/`.

## Workers and branches

| Worker | Session | Branch | Job |
|---|---|---|---|
| W0 | lf-w0-setup | master (only new files under `tools/bench/`, `review/M7/bench/`) | Independent knock-pattern bench + baseline + end-to-end checks. Grader, not builder. |
| W1 | lf-w1-reliability | new `m7-knock` from master | Knock reader v6: per-impact scoring + visit evidence, pattern-free. Teach from the seat. |
| W2 | lf-w2-experience | new `m7-orb` from master | Overlay permission + corner orb glow + alert pill. |

Master is at 3ebd70b (M6 W1 + W2 merged, shipped as 0.7.0). Start new branches from it.

## Shared rules (same as M6, still binding)

- No INTERNET permission. No analytics. Data leaves the phone only through the owner's own share tap.
- Built-in mic only. Never SCO, `setCommunicationDevice` or `MODE_IN_COMMUNICATION`.
- Never add, print or commit keystores, passwords or secrets. Runway signing config stays intact.
- Never commit `model/data/` or anything under `~/lf-data/`. Sound sets are at `~/lf-data/model-data/` (fsd50k, demand, scenes, m5, m51/reality, source metadata). If code expects `model/data`, symlink it in your worktree, keep it gitignored, and say so in STATUS.
- Kotlin/Python detector parity stays green for every route you keep.
- RAM: one emulator per worker, `-memory 2048`. Start one only when `free -g` shows ≥ 6 GB available. Run `./gradlew --stop` before emulator runs. At most two emulators at once across workers.
- Disk: keep ≥ 18 GB free on `/`.
- Evidence goes in `review/M7/<worker>/STATUS.md`, with `DONE.txt` last. Big files go in `~/lf-evidence/M7/`.
- Plain words in every report. Say what was not verified.

## W0: knock-pattern bench (independent grader)

1. **Pattern matrix.** Build it from licence-clean clips: knock impacts from fsd50k and the m5/m51 material, rooms and IRs from the existing lab, household noise from DEMAND and scenes.
   - Patterns:
     - single knock
     - 2 (fast, 150–300 ms)
     - 3, 4, 5 (even)
     - slow 3 (1–3 s gaps)
     - "shave and a haircut"
     - one burst then a second burst after 5, 15, 40 s
     - soft-only
     - mixed soft/hard (first soft)
     - knock + doorbell
     - doorbell 1×, 2×
   - Levels: near door, hall, seat at +12 dB EBR (the M5 reality check), far +20/+30 dB.
   - At least 3 door types (wood hollow, wood solid, metal/security) with per-door resonance kept consistent within a visit.
   - Confusers: footsteps (incl. regular cadence), cupboard and door closes, dishes, table taps, phone set down, speech, TV/film sound, music, a single loud bang.
2. **Split.** A fixed dev split for W1 and a held-out test split that only W0 scores. Don't give W1 the test seeds or audio. Write the split rule in `review/M7/bench/README.md`.
3. **Scoring, per visit:**
   - detected (any tier) and full alert
   - time from the first impact to heads-up and to full alert
   - impacts counted vs true count
   - false heads-ups and false full alerts per hour on 3 h+ of household audio
   - results per pattern × level × door, not only averages
4. **Baseline.** Score 0.7.0 (master) on dev and test now, so every later number has a before.
5. **End-to-end.** Pick about 30 patterns across levels and play them into the emulator mic in real time through `tools/asus/inject.sh`, on the 0.7.0 APK. Check that the bench and the device agree.
6. When dev is ready, message W1 (`local_0ec4743e-41ea-4683-af82-1f60965bb0e5`) with the path and scorer command. Write `review/M7/bench/BASELINE.md`, end your turn and report.
7. Later rounds: score each W1 candidate on test when the boss asks, on the bench and end-to-end.

## W1: knock reader v6 (engine)

Goal: every pattern is read. A burst of 2–5 knocks gives a full alert in the **first** burst. A lone single knock at the seat gets at least a heads-up. Slow knocks and repeated bursts all work. False alerts must not go up.

Design to start from. Improve it with evidence, and explain any change of direction in STATUS.
1. **Impact score.** Score every transient the front end emits, with no pair requirement. Combine generic knock-likeness (the semantic head) with the door match when a door is taught (coherence/shape). Calibrate each to a log-likelihood ratio (knock vs household impact) on dev. Keep the per-impact motion veto.
2. **Visit evidence.**
   - Impacts join an open visit while the gap since the last impact is ≤ about 4 s. The visit closes after about 8 s of quiet. Tune both on dev.
   - Evidence = calibrated LLR sum, plus consistency: impacts in one visit share the door's resonance (spectral similarity between impacts), and the inter-onset intervals are plausible (about 80 ms – 3 s). No rhythm template, no fixed count.
   - Use features that separate footsteps, which have a regular cadence and changing timbre and level, rather than hand rules where you can.
3. **Tiers from evidence.** Heads-up at E ≥ T1, full alert at E ≥ T2, escalating inside the same visit the moment E crosses T2. A new visit within 60 s of a heads-up starts with a prior boost, because the knocker is returning. Decide within about 300 ms of the decisive impact. Replace `DoorEvents`' "second crossing" rule.
4. **Output a visit read-out:** impact count and impact times. W2's orb will replay the rhythm as ripples, and Home/History can say "3 knocks".
5. **Teach from the seat.**
   - Check how Quick teach and Guided check capture today.
   - Teaching must work with the phone left at the seat while the owner knocks at the door any way they like. Use a listen window of about 30 s with a voice cue in the headphones, as Room check does. Collect every impact automatically, of any count. Two or three rounds with different patterns.
   - Build far-field variants of the taught impacts for the door match.
6. **Doorbell.** Keep the tonal/TFLite routes working. Re-check bell detection on the bench, and the knock + bell pattern.
7. **Python reference and Kotlin port, with parity tests.**
   - CPU ≤ 0.7.0 (measure as in M6).
   - No allocations added on the audio thread.
8. **Evaluation.** Report on W0's dev split:
   - per pattern × level × door, with DET curves
   - the operating point you pick and why
   - before (0.7.0) vs after
   Ask the boss for a held-out test score; W0 runs it. Don't tune on test.
9. Device tests on lf_w1: the existing suite plus new tests for visit grouping (fake clock and fake impacts) and the teach flow.

End your turn after the design + first dev numbers (before the Kotlin port) for boss review.

## W2: orb glow over other apps

1. **Permission.** "Display over other apps" (SYSTEM_ALERT_WINDOW):
   - In setup it's an optional "Glow over your film" choice in the Alert style step, with a live preview. Also in Settings → Alerts.
   - Denied or revoked → everything else still works (tick, notification, pause). HealthBus shows a non-blocking "Glow over apps is off".
2. **Window.** Added from the listening foreground service via WindowManager:
   - `TYPE_APPLICATION_OVERLAY`, small, anchored to the top-end corner. It follows the rotation, cutout and safe insets (portrait and landscape).
   - Never focusable. It never takes input or focus from the film; touches outside the orb and pill pass through.
   - Respect Android 12+ untrusted-touch rules: keep the window small, and opacity ≤ 0.8 wherever it could cover touches. Prove with `input tap` that the video app beneath still gets touches.
   - The window is removed when idle, so it costs zero when nothing is happening.
3. **Look and motion.**
   - Knock: a soft cobalt glow bleeding in from the corner, like light under a door. One ripple ring per heard impact, replaying the visit's real rhythm from W1's read-out (fake it from alert time until W1 lands).
   - Heads-up: faint, one slow breath (about 1.2 s).
   - Full alert: the glow grows, ripples play, and a small pill slides out of the orb: "Someone's knocking · Pause / Not a knock", or "Paused your film · Resume" when it paused playback. The pill is touchable and can be swiped away. It fades after about 12 s if not answered.
   - Doorbell: its own hue and a gentle chime shimmer.
   - Colours grounded in the cobalt brand; the owner rejects amber/olive/beige "AI-look" palettes.
   - Haptics in sync with the ripples (the existing Haptics module). Reduce-motion version too.
4. **Engine.**
   - RenderThread-friendly drawing: a cached path or RenderNode, with animation through layer properties. Target 60/120 Hz and < 2 ms per frame.
   - If you use Compose in the overlay, give it a proper lifecycle/saved-state owner and dispose it with the window.
5. **Fallbacks.**
   - Lock screen and screen off → the existing notification / full-screen path.
   - Some players may hide other apps' overlays, so the notification + tick always fire too.
6. **Tests on lf_w2.**
   - Over a fullscreen landscape video: a local sample video in a fullscreen player. Netflix can't be signed in on the emulator; say so.
   - Also over the home screen and another app.
   - Rotation mid-alert, permission revoked mid-alert, two visits in a row, knock then bell.
   - Touch pass-through, gfxinfo jank, and CPU during an alert.
7. **Checkpoint.** Before polishing, end your turn with a screen recording (heads-up, full 3-knock alert, doorbell, over the fullscreen video, landscape) plus stills, for boss review.
