# First run: old and new

Counted from the code (`SetupStep` before and after) and from the setup tests. Taps are what a
new user does on the default path, choosing the built-in knock and skipping every optional step.

| | Old | New |
|---|---|---|
| Setup screens | **12** (13 when Strong alerts is on, Android 14+) | **2** (Welcome, one question) |
| Screens before Home is live | 12, then Home | 2, then Home (already listening) |
| Taps to listening, nothing pre-allowed | **16** (14 in the app + 2 system dialogs) | **4** (2 in the app + 2 system dialogs) |
| Taps to listening, permissions already allowed | 12 | 2 |
| Separate explainer screens before a system dialog | 2 (Microphone, Notifications) | 0 |
| Listening on when setup ends | only if the last screen's "Start listening" is tapped | yes, automatically (microphone allowed) |
| Questions asked | alert style, glow, lock screen, battery, seat, plus the teach choice | 1 (is your door normal?) |

## Old path, tap by tap

1. Welcome: Get started
2. How it works: Next
3. Microphone: Allow microphone, system dialog (While using the app), Next
4. Notifications: Allow notifications, system dialog (Allow), Next
5. Headphones: Next
6. Spot: Next
7. Teach: Use built-in knock for now
8. Alert style: Next
9. Glow: Skip for now
10. (Lock screen: only with Strong alerts on Android 14+)
11. Battery: Skip for now
12. Try it: Skip for now
13. Done: Start listening

That is 16 taps on 12 screens.

## New path, tap by tap

1. Welcome: Start listening
2. System dialog: While using the app
3. System dialog: Allow
4. The question: Yes, a normal knock or doorbell

Home opens with listening on and "Vinu is listening." An unusual door takes "No, it's different"
at step 4 instead: Quick teach follows (name, three examples, done), and it has "Skip, teach later".

Not measured on a person: no stopwatch times, only the counts above. The instrumented test
`aNormalDoorIsThreeScreensToListening` walks the new path in about 1.3 s on the emulator.
