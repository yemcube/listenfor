# Listen For: Round 2 brief (from the product lead)

Good work in round 1. **Doorlight wins.** Leave Soundprint and Matinee on the canvas untouched. Do all Round 2 work in Doorlight, in the same Studio project (canvas https://mayjuneserver.taild23e3.ts.net:8466/c/cPclLlZI7u), as new revisions or experiments to the right. Record these decisions with record_feedback.

Honest critique of round 1: the three directions were mostly one wireframe in three skins, and Teach, History and Settings were nearly identical across them. Take Doorlight deeper so it feels like a real Android app that could ship.

## Fix and push Doorlight
1. **Home (off):** there's a big dead gap between the sound chips and Start listening. Use that space on purpose, without adding clutter. Options: a taller door hero, a one-line summary of the alert style ("Pause + chime") that taps through to Settings, or "Last heard: Knock · 9:16 PM". Keep Start within thumb reach.
2. **Home (listening):** right now only the illustration's colour changes. Listening must look alive and clearly different at a glance. Use calm motion from the door, like soft knock rings breathing outward, plus a live room-level meter. It shouldn't feel busy or anxious. Put the real motion in the HTML prototype, respect prefers-reduced-motion, and capture a representative frame as the PNG.
3. **Alerts must match what Android can actually do:**
   a. The banner over a fullscreen video is an Android **heads-up notification** drawn by the system. Redesign it to follow the real Android 14/15 heads-up layout: small app icon, "Listen For · now", bold title "Someone's knocking", one text line ("3 knocks · movie paused"), and up to 3 text action buttons ("Open", "Not a knock", "Resume"). Our styling can only show in the icon, the accent colour and the wording.
   b. The full-screen alert is our own app screen. It opens when the notification is tapped, or on its own in "Strong" mode. Fill its empty middle with useful information: what was heard ("3 knocks"), when ("just now" plus the time), and a live "Still hearing it…" indicator if the knocking continues. Keep "Yes, that's my door", "Not a knock" and "Resume".
   c. Add a setting, **Alert strength:** Gentle (notification + pause + chime) or Strong (full screen + screen flash + long vibration, good for Deaf users). Default is Gentle.
4. **Required Android surfaces (new screens):**
   - The **persistent "Listening" notification** Android requires while the mic is on, in the notification shade and on the lock screen. Include a Stop action and the elapsed time.
   - A **Quick Settings tile** to start and stop listening from the pull-down shade, in both the on and off states.
   - The **launcher icon**: adaptive icon on round, squircle and square masks; the monochrome themed-icon version; and how it looks on a home-screen grid next to other apps at real size. The door mark must still read at 48dp.
5. **Settings:** use Android switches instead of checkboxes for each sound. Add Alert strength. Group into Alerts / Sounds / Battery / Privacy.
6. **Accessibility pass:** check that the Instrument Serif headlines stay comfortable at low brightness. Render Home, the full-screen alert and Settings at 200% font scale (or the closest simulation), and fix any clipping or overflow. If the fine serif fails, change the headline weight or font (your call) and say why.
7. **Light theme:** render Home (off), Home (listening), the full-screen alert and Settings in light. It should hold up as well as dark.
8. **Consistency:** one 8dp spacing grid, one corner-radius scale, one icon style. Fix anything that drifts.

## Process
Same as before: publish, run review_experiment, look at the PNGs, critique hard, then publish at least one improved revision before you report.

## Output
- Copy the final PNGs at 412×915 (icons on a sensible canvas) to `E:\Software\Projects\ListenFor\design\round2\`. Use clear names: `home-off.png`, `home-listening.png`, `heads-up.png`, `alert-full.png`, `ongoing-notification.png`, `lockscreen.png`, `qs-tile.png`, `icon-masks.png`, `icon-homescreen.png`, `settings.png`, `home-200pct.png`, `alert-200pct.png`, `settings-200pct.png`, the `-light` versions, plus onboarding, teach and history.
- Write `round2\README.md` with: the canvas link and preview link, what changed and why, the font decision, and any weak spots that remain.
- Export the final Doorlight design ZIP to `round2\ListenFor-Doorlight-r2.zip`.
- LAST step: create the empty file `E:\Software\Projects\ListenFor\design\round2\DONE.txt`.

Final reply: the links, the PNG list, what changed, and open questions. Don't print secrets.
