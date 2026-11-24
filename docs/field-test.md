# Field test

In 0.6.0 the Hearing check shows a short heads-up line and a tall full-alert line. Field test lists the score and both cutoffs. A quiet tick means the phone heard a possible door sound. A second separate cue within one minute raises a full alert. Tap **Play what it heard** in the quiet notification to hear the previous five seconds. History keeps the answer. Feedback can train the profile while that event’s audio is still in memory.

Open a saved Room check and tap **Re-score with v5.2** to inspect the current profiles against its recorded audio and motion. **Tune to this spot** tries both cuts against the labelled responses and confusers. Open a step for its peak score and before/after verdicts. The original 0.5.0 results stay available. A room with overlapping door and background scores keeps the previous settings. To try longer-term room adaptation, tap the version seven times in Settings and open Advanced listening. The setting starts off.



1. Pair your Bluetooth headphones, start a movie at your usual volume and leave the phone in its usual listening spot. Open Listen For, enable Knock and Doorbell in Settings and note the sensitivity. Start with Balanced.
2. Open **Settings → Field test** and tap **Start listening** if needed. The debug APK shows all field tools. In a release build, Room checks are always available. Tap the version under Settings → Privacy seven times to show the extra tools. Seven more taps hides the extra tools.
3. Check Diagnostics. Look for the built-in mic, Normal audio mode, your headphones under Media output and a session silencing value of No. The mic source and capture rate depend on the phone. Return to your movie and let the phone listen for at least 30 seconds.
4. Have someone knock softly, normally and firmly from outside the closed door. Leave time between trials to return to Field test and tap **Real knock just now** after each one, even when an alert was missed. Repeat with the actual bell and **Real doorbell just now**. A mark includes the 30 seconds before the tap, or the available audio in a newer session. Keep the phone in position and mark promptly.
5. Keep watching through ordinary household noise. If an alert fires for something else, tap **That alert was wrong** as soon as possible. At the end, stop listening on Home or in the ongoing notification. Reopen Field test and tap **Export**. Choose your own transfer app in Android’s share sheet, or save the zip locally if your phone offers that action. For a locally saved zip, connect the phone by USB, select **File transfer** and copy it from the phone using File Explorer.
6. On the PC, place the zip in `E:\Software\Projects\ListenFor\model\data\real\`. Keep the archive intact so each label stays with its WAV. A field-test clip can include nearby conversations or movie audio from the room. Choose the intended recipient in the share sheet.

## Testing alone

1. Open **Settings ? Field test ? Self-test**. Put the phone where you usually watch, with the microphone uncovered. If you want to test during a movie, start it on your Bluetooth headphones first.
2. Tap **Start self-test**. Once the recording clock starts, you can lock the phone or leave the app. The built-in mic records continuously, and the usual knock and doorbell alerts stay on. The notification says **Recording self-test**.
3. Go outside and close the wooden door. Do **three soft knock groups**, then **three normal groups**, then **three hard groups**. Finish by **ringing the bell three times**. Leave about ten seconds between groups and between rings.
4. Come back inside, then leave the room as you normally would. Allow five minutes of movement and ordinary household noise. Tap **Stop** in Self-test or its notification. Stop ends listening and saves the recording. The app also stops automatically at 20 minutes.
5. In Self-test, tick only the steps you actually did. If you want to label individual sounds, open **Review sounds**, play a timestamp and tap **Knock**, **Bell** or **Other**. Tap a selected tag again to clear it. You can return to the recording later.
6. Tap **Export**. To use USB, save the zip on the phone through a file-saving app in the share sheet, connect a USB cable, select **File transfer** on the phone and copy the zip with File Explorer. Or choose **Quick Share** (formerly Nearby Share), select your PC and accept the transfer there. Put the intact zip in `E:\Software\Projects\ListenFor\model\data\real\`.

Each self-test zip contains only the selected session. `recording.wav` is the complete 16 kHz mono recording, including any conversations within earshot. `session.json` pairs the checklist and optional tags with detector decisions, notification posts, microphone and media routes, and input levels. Event end samples and tag positions count from the start of this WAV. Divide by 16,000 for seconds. A notification post records the app?s request to Android and whether notifications were enabled. Android controls banner visibility. The recordings stay private on the phone until you choose a share destination.

## Reading the zip

Each mark has a matching mono PCM16 WAV and JSON file. Sample offsets count from session start at 16,000 Hz. The start offset is inclusive and the end offset exclusive. The sidecar records the tap time, model version and digest, app version, sensitivity, phone and microphone details, window RMS in dBFS, the last posted detector alert if available, and every detector hop ending in the window. A silent window reads −120 dBFS at the reporting floor.

A session JSONL file records alerts, continuations, episode ends, disabled classes reaching threshold, hits suppressed by cooldown or quiet rearming, and candidates within 0.10 of threshold. Version 2 sidecars include the final score, threshold and physical score (verified impact pair or sustained tonal score). The v2 graph reports a knock series without an exact impact count. The screen shows the four newest rows. Export includes the full journal.

Diagnostics measures elapsed time from the exclusive end of the decision window to the app’s first notification post. Android controls when a banner becomes visible. On Android 8 and 9, the system does not report whether capture is silenced. If listening has stopped, the card identifies the last microphone session. Media output follows Android’s selected media route.

During field testing, the rolling audio stays in memory until you mark a clip. The app stores test files privately. Export includes all completed field-test files through the time you tap, gives the chosen app temporary read access to the zip and leaves the originals on the phone.

## Train at your seat

Open **Train at your seat** on Home. Leave the phone where you watch. Choose the sound, spot and distance. The phone microphone records the room. The instructions use your media headphones. If you choose the speaker, the app turns up the media volume for the steps, gives you extra time and restores the previous volume at the end if you left it alone.

Follow the countdown. Tap **I’m back** when you reach the phone. **Pause** leaves a gap out of the saved check. Resume repeats that step. **Stop and keep** opens the partial report. The ongoing notification also has a Stop action.

Open a step in the report to see its waveform and play what happened. Tap **I didn’t do this one** if you skipped it. The overall count includes completed knock and bell windows. **Use these to improve** saves your positive response windows with the sound, including misses. Build 6 keeps these examples for the next detector update.

Your checks are under **Settings → Field test → Room checks**. **Share Room check** opens Android’s share sheet with the native microphone recording, detector audio, timed steps, results and motion data. A check can include conversations in the room. **Share diagnostics** includes check summaries. It includes the three original Teach recordings for each completed taught profile. The Room check recordings stay in the selected Room check export.

## Catch a miss

While listening, tap **Missed a sound** on Home, in History or in the listening notification. The app freezes up to three minutes from memory. Play a candidate, select each sound you meant, choose its profile and tap **Save selected sounds**. You can also name a new sound. Teach it three examples to arm it with the current detector. **None of these** records the time of the miss and saves no audio.

Open **Hearing check** on Home or **Test it from your seat** after Teach. Start listening and knock. The loudness meter shows the room level and estimated noise floor. The dots show recent activity. Each sound has a score bar and an alert line. To move the line for one sound, tap its name on Home or open its sensitivity in Settings.
