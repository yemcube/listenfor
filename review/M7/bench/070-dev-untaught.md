# 0.7.0 on dev, untaught

- Knock visits (780): heard 2%, full alert 2%, full alert in the first burst 1%.
- Doorbell visits (120): heard 24%, full alert 24%.
- False on 3.0 h of household audio: 0.0 heads-ups/h, 0.67 full alerts/h (called knock 0, doorbell 2).
- Confuser clips: 2 of 180 raised something, 2 a full alert.

## By pattern (all levels and doors, %)

| pattern | visits | heard | full alert | alert in first burst | s to heard | s to alert | called doorbell |
| --- | --- | --- | --- | --- | --- | --- | --- |
| single | 60 | 0 | 0 | 0 | - | - | 0 |
| double | 60 | 0 | 0 | 0 | - | - | 0 |
| three | 60 | 0 | 0 | 0 | - | - | 0 |
| four | 60 | 2 | 2 | 2 | 0.99 | 0.99 | 0 |
| five | 60 | 0 | 0 | 0 | - | - | 0 |
| slow3 | 60 | 2 | 2 | 2 | 0.06 | 0.06 | 0 |
| haircut | 60 | 2 | 2 | 2 | 0.93 | 0.93 | 0 |
| repeat5 | 60 | 0 | 0 | 0 | - | - | 0 |
| repeat15 | 60 | 0 | 0 | 0 | - | - | 0 |
| repeat40 | 60 | 2 | 2 | 2 | 0.41 | 0.41 | 0 |
| soft3 | 60 | 0 | 0 | 0 | - | - | 0 |
| softfirst | 60 | 0 | 0 | 0 | - | - | 0 |
| knock_bell | 60 | 18 | 18 | 2 | 4.4 | 4.4 | 17 |
| bell1 | 60 | 22 | 22 | 22 | 0.58 | 0.58 | 0 |
| bell2 | 60 | 27 | 27 | 27 | 0.71 | 0.71 | 0 |

## Pattern x level: heard / full alert (%)

| pattern | near | hall | seat12 | far20 | far30 |
| --- | --- | --- | --- | --- | --- |
| single | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| double | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| three | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| four | 0 / 0 | 0 / 0 | 8 / 8 | 0 / 0 | 0 / 0 |
| five | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| slow3 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 8 / 8 |
| haircut | 8 / 8 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| repeat5 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| repeat15 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| repeat40 | 8 / 8 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| soft3 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| softfirst | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| knock_bell | 33 / 33 | 17 / 17 | 8 / 8 | 8 / 8 | 25 / 25 |
| bell1 | 17 / 17 | 17 / 17 | 25 / 25 | 8 / 8 | 42 / 42 |
| bell2 | 17 / 17 | 8 / 8 | 17 / 17 | 25 / 25 | 67 / 67 |
| all knock patterns | 4 / 4 | 1 / 1 | 1 / 1 | 1 / 1 | 3 / 3 |

## Pattern x door: heard / full alert (%)

| pattern | wood_hollow | wood_solid | metal |
| --- | --- | --- | --- |
| single | 0 / 0 | 0 / 0 | 0 / 0 |
| double | 0 / 0 | 0 / 0 | 0 / 0 |
| three | 0 / 0 | 0 / 0 | 0 / 0 |
| four | 0 / 0 | 0 / 0 | 5 / 5 |
| five | 0 / 0 | 0 / 0 | 0 / 0 |
| slow3 | 0 / 0 | 0 / 0 | 5 / 5 |
| haircut | 5 / 5 | 0 / 0 | 0 / 0 |
| repeat5 | 0 / 0 | 0 / 0 | 0 / 0 |
| repeat15 | 0 / 0 | 0 / 0 | 0 / 0 |
| repeat40 | 5 / 5 | 0 / 0 | 0 / 0 |
| soft3 | 0 / 0 | 0 / 0 | 0 / 0 |
| softfirst | 0 / 0 | 0 / 0 | 0 / 0 |
| knock_bell | 10 / 10 | 25 / 25 | 20 / 20 |
| bell1 | 25 / 25 | 20 / 20 | 20 / 20 |
| bell2 | 15 / 15 | 30 / 30 | 35 / 35 |
| all knock patterns | 2 / 2 | 2 / 2 | 2 / 2 |

## Confusers: clips that raised anything / a full alert

| category | clips | anything | full alert |
| --- | --- | --- | --- |
| footsteps | 15 | 0 | 0 |
| footsteps_walk | 15 | 0 | 0 |
| door_close | 15 | 1 | 1 |
| cupboard | 15 | 0 | 0 |
| dishes | 15 | 0 | 0 |
| table_tap | 15 | 1 | 1 |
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

