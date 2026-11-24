# Run a field-test evening

1. Pair your Bluetooth headphones, start a movie at your usual volume and leave the phone in its usual listening spot. Open Listen For, enable Knock and Doorbell in Settings and note the sensitivity. Start with Balanced.
2. Open **Settings → Field test** and tap **Start listening** if needed. The debug APK shows Field test by default. In a release build, tap the version under Settings → Privacy seven times, then scroll back to Field test. Seven more taps hides it again.
3. Check Diagnostics. Look for the built-in mic, Normal audio mode, your headphones under Media output and a session silencing value of No. The mic source and capture rate depend on the phone. Return to your movie and let the phone listen for at least 30 seconds.
4. Have someone knock softly, normally and firmly from outside the closed door. Leave time between trials to return to Field test and tap **Real knock just now** after each one, even when an alert was missed. Repeat with the actual bell and **Real doorbell just now**. A mark includes the 30 seconds before the tap, or the available audio in a newer session. Keep the phone in position and mark promptly.
5. Keep watching through ordinary household noise. If an alert fires for something else, tap **That alert was wrong** as soon as possible. At the end, stop listening on Home or in the ongoing notification. Reopen Field test and tap **Export**. Choose your own transfer app in Android’s share sheet, or save the zip locally if your phone offers that action. For a locally saved zip, connect the phone by USB, select **File transfer** and copy it from the phone using File Explorer.
6. On the PC, place the zip in `E:\Software\Projects\ListenFor\model\data\real\`. Keep the archive intact so each label stays with its WAV. A field-test clip can include nearby conversations or movie audio from the room. Choose the intended recipient in the share sheet.

## Reading the zip

Each mark has a matching mono PCM16 WAV and JSON file. Sample offsets count from session start at 16,000 Hz. The start offset is inclusive and the end offset exclusive. The sidecar records the tap time, model digest, app version, sensitivity, phone and microphone details, window RMS in dBFS, the last posted detector alert if available, and every detector hop ending in the window. A silent window reads −120 dBFS at the reporting floor.

A session JSONL file records every alert, continuation, episode end, disarmed or cooldown hit, and candidate while field testing is available. A candidate has a final class score within 0.10 below the selected threshold, or above it with an unmet evidence gate. The gate and armed flags explain those cases. Doorbells use tonal evidence and have zero knock impacts. The screen shows the four newest rows from the session. The zip retains the full journal, including sessions where you never marked audio.

Diagnostics measures latency from the first model-estimated sound onset to the app’s first notification post. Android controls when a banner becomes visible. On Android 8 and 9, the system does not report whether capture is silenced. If listening has stopped, the card identifies the last microphone session. Media output follows Android’s selected media route.

During field testing, the rolling audio stays in memory until you mark a clip. The app stores test files privately. Export includes all completed field-test files through the time you tap, gives the chosen app temporary read access to the zip and leaves the originals on the phone.
