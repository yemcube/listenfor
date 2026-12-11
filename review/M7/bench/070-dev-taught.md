# 0.7.0 on dev, taught

- Knock visits (780): heard 67%, full alert 65%, full alert in the first burst 62%.
- Doorbell visits (120): heard 24%, full alert 24%.
- False on 3.0 h of household audio: 0.0 heads-ups/h, 0.67 full alerts/h (called knock 0, doorbell 2).
- Confuser clips: 2 of 180 raised something, 1 a full alert.

## By pattern (all levels and doors, %)

| pattern | visits | heard | full alert | alert in first burst | s to heard | s to alert | called doorbell |
| --- | --- | --- | --- | --- | --- | --- | --- |
| single | 60 | 0 | 0 | 0 | - | - | 0 |
| double | 60 | 48 | 42 | 42 | 0.31 | 0.3 | 0 |
| three | 60 | 63 | 62 | 62 | 0.55 | 0.55 | 0 |
| four | 60 | 88 | 85 | 85 | 0.51 | 0.5 | 0 |
| five | 60 | 87 | 87 | 87 | 0.57 | 0.57 | 0 |
| slow3 | 60 | 15 | 15 | 15 | 3.23 | 3.23 | 0 |
| haircut | 60 | 93 | 90 | 90 | 0.41 | 0.41 | 0 |
| repeat5 | 60 | 93 | 93 | 78 | 0.48 | 0.51 | 0 |
| repeat15 | 60 | 78 | 77 | 65 | 0.65 | 0.66 | 0 |
| repeat40 | 60 | 88 | 87 | 75 | 0.49 | 0.49 | 0 |
| soft3 | 60 | 67 | 63 | 63 | 0.55 | 0.58 | 0 |
| softfirst | 60 | 70 | 67 | 67 | 0.61 | 0.61 | 0 |
| knock_bell | 60 | 82 | 80 | 78 | 0.54 | 0.56 | 2 |
| bell1 | 60 | 22 | 22 | 22 | 0.58 | 0.58 | 0 |
| bell2 | 60 | 27 | 27 | 27 | 0.71 | 0.71 | 0 |

## Pattern x level: heard / full alert (%)

| pattern | near | hall | seat12 | far20 | far30 |
| --- | --- | --- | --- | --- | --- |
| single | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| double | 58 / 42 | 25 / 25 | 58 / 50 | 58 / 50 | 42 / 42 |
| three | 58 / 58 | 67 / 67 | 50 / 50 | 75 / 67 | 67 / 67 |
| four | 92 / 92 | 83 / 83 | 92 / 83 | 92 / 83 | 83 / 83 |
| five | 75 / 75 | 75 / 75 | 100 / 100 | 92 / 92 | 92 / 92 |
| slow3 | 8 / 8 | 25 / 25 | 8 / 8 | 17 / 17 | 17 / 17 |
| haircut | 92 / 92 | 92 / 92 | 100 / 92 | 92 / 92 | 92 / 83 |
| repeat5 | 83 / 83 | 83 / 83 | 100 / 100 | 100 / 100 | 100 / 100 |
| repeat15 | 75 / 67 | 75 / 75 | 75 / 75 | 83 / 83 | 83 / 83 |
| repeat40 | 83 / 83 | 83 / 75 | 83 / 83 | 100 / 100 | 92 / 92 |
| soft3 | 75 / 75 | 67 / 67 | 33 / 25 | 75 / 67 | 83 / 83 |
| softfirst | 67 / 67 | 75 / 75 | 67 / 67 | 67 / 50 | 75 / 75 |
| knock_bell | 83 / 83 | 92 / 83 | 75 / 75 | 83 / 83 | 75 / 75 |
| bell1 | 17 / 17 | 17 / 17 | 25 / 25 | 8 / 8 | 42 / 42 |
| bell2 | 17 / 17 | 8 / 8 | 17 / 17 | 25 / 25 | 67 / 67 |
| all knock patterns | 65 / 64 | 65 / 64 | 65 / 62 | 72 / 68 | 69 / 69 |

## Pattern x door: heard / full alert (%)

| pattern | wood_hollow | wood_solid | metal |
| --- | --- | --- | --- |
| single | 0 / 0 | 0 / 0 | 0 / 0 |
| double | 30 / 30 | 70 / 70 | 45 / 25 |
| three | 80 / 75 | 50 / 50 | 60 / 60 |
| four | 100 / 90 | 75 / 75 | 90 / 90 |
| five | 75 / 75 | 95 / 95 | 90 / 90 |
| slow3 | 10 / 10 | 15 / 15 | 20 / 20 |
| haircut | 100 / 100 | 85 / 85 | 95 / 85 |
| repeat5 | 85 / 85 | 100 / 100 | 95 / 95 |
| repeat15 | 90 / 85 | 55 / 55 | 90 / 90 |
| repeat40 | 100 / 95 | 75 / 75 | 90 / 90 |
| soft3 | 50 / 45 | 85 / 85 | 65 / 60 |
| softfirst | 95 / 85 | 50 / 50 | 65 / 65 |
| knock_bell | 95 / 90 | 75 / 75 | 75 / 75 |
| bell1 | 25 / 25 | 20 / 20 | 20 / 20 |
| bell2 | 15 / 15 | 30 / 30 | 35 / 35 |
| all knock patterns | 70 / 66 | 64 / 64 | 68 / 65 |

## Confusers: clips that raised anything / a full alert

| category | clips | anything | full alert |
| --- | --- | --- | --- |
| footsteps | 15 | 0 | 0 |
| footsteps_walk | 15 | 1 | 0 |
| door_close | 15 | 1 | 1 |
| cupboard | 15 | 0 | 0 |
| dishes | 15 | 0 | 0 |
| table_tap | 15 | 0 | 0 |
| phone_down | 15 | 0 | 0 |
| speech | 15 | 0 | 0 |
| tv | 15 | 0 | 0 |
| music | 15 | 0 | 0 |
| bang | 15 | 0 | 0 |
| typing | 15 | 0 | 0 |

Household false events by what was playing: speech 1, door_close 1.

## Real distant recordings (not held out from earlier work)

| recording | strikes | heard | full alert | s to heard |
| --- | --- | --- | --- | --- |
| 372230 | 8 | no | no | - |
| 372231 | 7 | no | no | - |
| 372232 | 6 | no | no | - |

