# Room check bundle format v1

Shared by the app (writer) and the model tools (reader). If you must change the format, bump `format_version` and write the change here.

## Files
Zip name: `listenfor-roomcheck-<yyyyMMdd-HHmmss>.zip`. It contains one folder, `roomcheck-<yyyyMMdd-HHmmss>/`, with these files:

| File | Contents |
|---|---|
| `manifest.json` | `format_version: 1`, `app_version`, `build`, `created_utc`, `duration_s`, `spot: {label, distance: "same_room"\|"next_room"\|"far"}`, `sounds_selected: ["knock","bell",<profile ids>]`, `profiles: [{id, name, kind: "knock"\|"tonal", sensitivity}]`, `headphones: {connected, kind: "a2dp"\|"wired"\|"none"}`, `prompt_voice: "tts"\|"bundled"\|"speaker"` |
| `device.json` | `manufacturer`, `model`, `android_release`, `sdk`, `audio_source`, `unprocessed_supported`, `sample_rate_hz`, `channels`, `routed_input: {type, id}`, `audio_mode`, `output_route_type` |
| `audio_raw.wav` | PCM16 at the native rate, 1 or 2 channels, exactly as captured from the built-in mic |
| `audio_16k.wav` | PCM16 mono 16 kHz: exactly what the detector consumed, with the same t = 0 |
| `prompts.json` | One entry per prompt (see below) |
| `detector.jsonl` | One line per detector hop: `{t_s, version, scores: {<class or profile id>: x}, thresholds: {...}, alerts: [ids]}` |
| `sensors.csv` | Header `t_s,accel_mag_max,touched`. One row per 10 ms. `accel_mag_max` is m/s² with gravity removed, max within the row. `touched` is 0/1 for a screen touch in the app. |
| `result.json` | One entry per prompt: `{id, heard, max_score: {<id>: x}, alerts: [{t_s, id}]}` |
| `profiles/<id>/example_<n>.wav` | The taught examples of the selected profiles |

Each `prompts.json` entry has:
- `id`
- `kind`: `"walk"`, `"silence"`, `"knock"`, `"bell"`, `"confuser_far"`, `"confuser_near"` or `"return"`
- `variant: {count, pace: "normal"|"fast"|"slow", force: "normal"|"soft"|"any", presses}`
- `text`
- `prompt_start_s` and `prompt_end_s`: when the spoken instruction plays
- `window_start_s` and `window_end_s`: the response window. `window_start_s` equals `prompt_end_s`.
- `user_flag`: `null`, `"skipped"` or `"wrong"`

All times are seconds from the audio's t = 0.

## Default script
The windows below are defaults. The app may tune them, but it records the exact times. A knock-only or bell-only session drops the other kind's prompts.

| # | kind | Spoken text | Window |
|---|---|---|---|
| 1 | walk | "Leave the phone here. Walk to the front door now." | 25 s |
| 2 | silence | "Stand still and stay quiet." | 15 s |
| 3 | knock (normal) | "Knock like a visitor would." | 10 s |
| 4 | knock (count 2) | "Knock two times." | 8 s |
| 5 | knock (count 5, fast) | "Knock five times, quickly." | 8 s |
| 6 | knock (count 3, soft) | "Knock softly, three times." | 8 s |
| 7 | knock (count 3, slow) | "Knock three times, slowly, about one second apart." | 10 s |
| 8 | knock (any) | "Knock with your fist or palm, any way you like." | 8 s |
| 9 | bell (presses 1) | "Ring the doorbell once." | 12 s |
| 10 | bell (presses 2) | "Ring the doorbell twice." | 14 s |
| 11 | confuser_far | "Walk around near the door for a few seconds." | 10 s |
| 12 | confuser_far (optional) | "Open and close the door gently." | 10 s |
| 13 | return | "Walk back to the phone now." | ends on the "I'm back" tap, or after 60 s |
| 14 | confuser_near | "Tap the table next to the phone twice." | 8 s |
| 15 | confuser_near | "Put something down on the table, like a cup." | 8 s |
| 16 | silence | "Sit still for 20 seconds." | 20 s |
