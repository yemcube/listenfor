# M7 quick check: 0.7.0 against W1's `m7-knock` (5708a4b)

Taken 2026-12-11, 10:43. JVM detector and TFLite doorbell on simulated seat-level (+12 dB) audio, no emulator.
"Heard" means at least a heads-up. "s to full" is the median time from the first knock to the full alert.

## Taught door (how the owner uses it)

| pattern (21 each) | 0.7.0 heard % | W1 heard % | 0.7.0 full % | W1 full % | 0.7.0 s to full | W1 s to full |
| --- | --- | --- | --- | --- | --- | --- |
| single knock | 5 | 57 | 5 | 5 | 0.2 | 0.2 |
| 2 fast | 38 | 57 | 38 | 38 | 0.3 | 0.3 |
| 3 even | 62 | 76 | 57 | 62 | 0.5 | 0.4 |
| 5 fast | 81 | 81 | 71 | 81 | 0.3 | 0.3 |
| slow 3 (2 to 2.5 s gaps) | 0 | 76 | 0 | 71 | - | 4.2 |
| burst, 20 s, burst | 76 | 90 | 71 | 86 | 0.5 | 0.6 |
| doorbell once | 19 | 19 | 19 | 19 | 0.6 | 0.6 |

False per hour on 3 h of household audio:

| | 0.7.0 | W1 |
| --- | --- | --- |
| full alerts | 0.3 | 0.7 |
| heads-ups | 0.3 | 0.7 |

## Not taught

W1's change does not touch this route: every number is the same before and after. Knocks are heard on 0 to 10% of
visits for every pattern, the doorbell on 19%. False per hour: 1.0 full, 0.3 heads-up.

## Read this before trusting it

- **W1 is a clear gain on slow knocks, lone knocks (a tick) and repeat bursts.** Two fast knocks still get a full
  alert only 38% of the time, and three only 62%.
- False alerts went up, but on tiny counts: 1 to 2 full alerts and 1 to 2 heads-ups in 3 h. That cannot tell 0.3/h
  from 0.7/h apart.
- 21 visits per pattern, so one visit is 5 points.
- The knocks are 19 held-out recordings with added door resonance, room and noise. 56 of 126 knock visits come from
  recordings with too few strikes to keep teaching and testing apart, which flatters the taught figures.
- The doorbell figure is the generic model on a small set of mixed recordings (it also hears only 5 of 15 clean
  dev doorbells).
- Not checked on a device or emulator, and nothing here comes from the owner's door.

## Rerun for a new commit (about a minute)

```bash
Q=~/lf-evidence/M7/quick
~/tools/bench-venv/bin/python tools/bench/app_runner.py $Q/set taught $Q/new.jsonl --ref <commit>
~/tools/bench-venv/bin/python tools/bench/quick.py score $Q/set $Q/0.7.0-taught.jsonl $Q/new.jsonl
```

The `070-dev-*` files beside this one are from the parked full bench, made before teaching and testing strikes were
separated. Do not quote them.
