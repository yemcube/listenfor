# "Listening is stopped but the notification is still running" (branch `m7-stop`)

## What was wrong

When you stop, Android takes the "Listening" notification down at once, before the app's service has
finished closing. The app was still watching for changes during that gap, and every stop causes one
(the health check runs again). So it posted the notification a second time. That copy belonged to
nothing: it said "Listening", its timer kept running, its Stop button did nothing, and the mic was
already off.

Reproduced on master 78206c7: 4 of 6 plain button stops left it behind (`before-orphan.txt`,
`before-orphan.png`, `before-orphan-expanded.png`).

## Fixed

- All updates go through one gate that closes before Android is told to stop, and every stop path
  cancels the notification as well (`OngoingNotice`, `SessionService.stop`).
- All posts and cancels use one notification manager. With two, Android ignored a cancel in testing.
- A leftover is cleared the next time the app looks (opening it, the tile, the 5-minute check).
- A stop that arrived before the service had started crashed the app
  (`ForegroundServiceDidNotStartInTimeException`). Found by the new tests.
- The "Try it" test alert used the same id as the "Listening stopped" notice (103), and could post
  after a stop. Now 104, and cancelled by a stop.
- A mic capture that is closing down can no longer report a pause after a stop.

## Tests

- `./gradlew testDebugUnitTest`: 66 pass (63 before, 3 new in `OngoingNoticeTest`).
- `StopTest` (on a device): 4 tests. All 4 failed on the old code (`tests-before-fix.txt`), all pass
  three runs in a row with the fix.

## Stop matrix

Run on the release-code build (`assembleBenchmark`) on lf_w1. Every stop was checked at 5 s and 65 s:
no Listen For notification, no `SessionService`, mic free, no overlay window; then Home shows "Start
listening". Rows are in `results.tsv`, raw state in `states.log`, the harness is `matrix.py`.

All 88 checks pass (75 on Android 17 / API 37, 13 on Android 10).

| # | Stop path | API 37 | Android 10 |
|---|---|---|---|
| 1 | Home Stop button | pass | pass |
| 2 | Notification Stop | pass | pass |
| 3 | Quick Settings tile | pass | pass |
| 4 | With the glow and alert showing; after "False alert" on the pill or in the shade; after Done/Resume; after swiping the alert away | pass | not run |
| 5 | During Hearing check, Try it (tile and notification) and Room check (button and notification) | pass | not run |
| 6 | Self-test ending at its own 20-minute limit | pass | not run |
| 7 | Screen off: tile (sent by command), then notification | pass | not run |
| 8 | Swiped from recents (keeps listening), then notification Stop | pass | not run |
| 9 | 30 fast start/stop toggles: button, then tile; no crash | pass | not run |
| 10 | Start, stop, start: one notification, timer from zero; then stop | pass | not run |
| 11 | Mic permission revoked: only the "Listening stopped" notice, no "Listening" left | pass | not run |
| 12 | Paths 1–3 on Android 10 | – | pass |
| + | Stop while paused because another app has the mic | not run | pass |

Try it rows have no "Home shows Start listening" check, because the app is still in setup there.

Updating over the old build with the stuck notification already showing removes it, before the app is
even opened (`upgrade-clears-stuck-notice.txt`). `StopTest` also passes on Android 10
(`device-tests-android10.txt`).

## Not tested, and limits

- No real phone; emulators only. Android 11 to 16 were not run.
- On Android 10 only paths 1–3 and the paused case ran. The old build did not get stuck there in 6
  button stops, so the bug itself was reproduced only on API 37.
- The heads-up alert style was not exercised on its own. "Resume" and "Done" are the same action.
- A tile tap on a locked screen was not tested; the screen-off row uses the shell's `click-tile`.
- `click-tile` was sometimes ignored or delivered late by the emulator's system UI, so the tile rows
  use real taps (30 of 30 toggles arrived).
- Unchanged by design: if Android or a force-stop kills the app while it is listening, a quiet
  "Listening stopped" notice appears the next time it runs. That is not the stuck notification.
- Rows where the harness itself failed (wrong screen or tap position) were re-run and removed from
  `results.tsv`.
