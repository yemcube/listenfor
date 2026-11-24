# Listen For · Doorlight

Cobalt paper is the default. Cobalt dark is available from the moon in the app header. Doorlight revision 6 combines the two briefs in the original Studio project.

[Project canvas](https://mayjuneserver.taild23e3.ts.net:8466/c/cPclLlZI7u) · [Final interactive frame](https://mayjuneserver.taild23e3.ts.net:8466/c/cPclLlZI7u?frame=_nr-pANssV) · [Standalone Studio preview](<Studio preview.url>) · [Portable Studio export](ListenFor-r3.zip)

[Light overview](overview.png) · [Dark overview](overview-dark.png)

## Try the design

- Start listening on Home. The room meter, elapsed clock and breathing door arches share one plate. Use **Alert strength** to open Settings. The phone microphone and detection results are simulated.
- Select **Preview an alert** with Gentle active to see the notification over the film. Open it, mark the knock, then resume. History records the answer. Strong previews the app-owned full-screen treatment. **Android previews → Strong notification fallback** demonstrates the tap-through case.
- While listening, open **Settings → Android previews** for the shade or lock screen. Stop removes the ongoing notification. The Listen For tile shares its state with Home. The gesture bar returns to the app.
- **Teach a sound** takes a name and three examples. The first simulated recording is quiet, so the retry can be exercised. **Missed one?** holds up to the previous 30 seconds from the current simulated session and asks for a label.
- Extract the ZIP and open `index.html` for offline use. To open a particular capture state directly, append the PNG basename as a fragment, for example `#alert-strong-dark` or `#settings-200pct`. The standalone Studio shortcut opens on the Studio network.

## What changed from round 1

| Surface | Decision and reason |
| --- | --- |
| Home, mic off | The engraved door has a taller plate and a caption naming the phone microphone. A tappable Alert strength row occupies the gap below the sound chips. Start stays above bottom navigation at the reference size. |
| Home, listening | The aperture lights up, six arch strokes breathe outward, and the caption becomes a room meter with a session clock. Stop, elapsed time and the listening headline also communicate the state with motion disabled. |
| Heads-up and full-screen alerts | The branded film banner became an Android-style system notification with app icon, timestamp, title, one detail line and three text actions. The opened alert uses the full Doorlight design. It gives the knock count, event time and current hearing status, then Yes, Not a knock and Resume. In the sample, continued knocking ends after 18 seconds. |
| Gentle and Strong | Gentle defaults to notification, pause and chime. Strong adds a single 1.25-second cobalt-to-white screen pulse and specifies a long vibration. Text sits on opaque surfaces through the pulse. A high-contrast plate and an explicit Strong label distinguish the quiet frame. Reduced motion removes the pulse. |
| Android system surfaces | The ongoing notification shows elapsed mic time and Stop on both the shade and lock screen. The two-state Quick Settings tile controls the same session. System surfaces use neutral backgrounds, platform-style typography and a cobalt accent. |
| Settings and teaching | Alerts, Sounds, Battery and Privacy each have a section. Each sound has an Android-style switch with a labelled row target. Playback options and battery help expand in place. Three labelled recording steps distinguish the current example from the saved examples. |
| Icon and consistency | The original arch and open leaf share one silhouette. The mask study shows round, squircle, square and monochrome treatments. The neighbouring launcher apps provide a 48 dp reference. App sections use an 8 dp spacing grid, 8/16/24 dp corner steps and the same rounded-stroke interface icons. Platform controls keep their native shapes. |

## Cobalt paper tokens

| Role | Light | Dark |
| --- | --- | --- |
| Canvas / primary text | `#F9FAFF` / `#10141C` | `#121722` / `#F3F6FF` |
| Panel / supporting text | `#EDF1FA` / `#4B566B` | `#1C2534` / `#B9C5D9` |
| Control outline / link and focus | `#697992` / `#204BEB` | `#74839B` / `#89A6FF` |
| Primary control, live caption and Gentle plate / foreground | `#204BEB` / `#FFFFFF` | `#89A6FF` / `#101A36` |
| Strong resting plate / foreground | `#10141C` / `#F9FAFF` | `#F3F6FF` / `#121722` |
| System notification / text / action | `#FBFBFD` / `#191B20` / `#204BEB` | `#282A2E` / `#F5F5F7` / `#89A6FF` |

| Engraving | Field | Arches | Leaf | Light |
| --- | --- | --- | --- | --- |
| Idle, light | `#DDE6F8` | `#5272BB` | `#173777` | `#FFFFFF` |
| Idle, dark | `#27344E` | `#97B0E5` | `#101A32` | `#A6BEFF` |
| Listening | `#234BE0` | `#D1DBFF` | `#101F50` | `#FFFFFF` |
| Alert | `#1532A6` | `#B2C6FF` | `#081947` | `#FFFFFF` |

The launcher mark is white on `#204BEB` in both themes. The monochrome specimen uses the primary text and canvas pair to show the same silhouette with a launcher-provided tint.

### Measured contrast

Ratios use WCAG relative luminance in sRGB. Labels for controls and supporting text clear 4.5:1, and essential control edges and focus indicators clear 3:1 in both themes.

| Pair | Light | Dark |
| --- | ---: | ---: |
| Primary text / canvas | 17.69:1 | 16.59:1 |
| Supporting text / canvas | 7.09:1 | 10.29:1 |
| Supporting text / panel | 6.53:1 | 8.84:1 |
| Primary control label / fill | 6.43:1 | 7.33:1 |
| Control outline / panel | 3.91:1 | 4.01:1 |
| Link or focus ring / panel | 5.68:1 | 6.57:1 |
| Link or focus ring / canvas | 6.17:1 | 7.65:1 |

## Type, review and export

Instrument Serif stays on headlines and the wordmark. A subtle stroke reinforces the headlines. DM Sans carries actions, counts, instructions and status. In the dimmed dark captures the serif title remained legible, while the functional text carried the details. At the 200% setting, the alert gives up its illustration and uses a smaller display type tier before enlargement. Both “Someone’s” and “knocking.” fit as whole words. Home, alert and Settings scroll vertically, with additional end-of-scroll captures showing the reachable controls.

Revision 4 was the first combined publication. Its captures exposed mid-word breaks at large type, a live Home that just exceeded the available height, and too little distinction between resting Gentle and Strong. Revision 5 corrected those, increased the contrast of the knock strokes and labelled the recording steps. Revision 6 adjusted the idle engraving to fit its frame at narrow widths.

Studio passed all 20 interaction checks on revision 6. Layout checks reported zero overflow at 320, 390, 480, 768, 1024, 1440 and 1920 CSS pixels. The Studio accessibility scan reported zero violations or incomplete checks on the reviewed entry screen. I also inspected both sheets, the phone-size screens and the final Studio capture. Local checks against the exported HTML covered all 29 base views in both themes, visible text on solid surfaces, the quiet-sample retry, saving a custom sound, saving a missed event, mic permission denial, an empty armed list, live and reduced motion, and scrolling to the end at 200%.

The 66 phone PNGs are 412 × 915. Each overview uses 206 × 458 thumbnails of all 29 base views. Unsuffixed files use light. Dark adds `-dark`. The extra `alert-strong-pulse` and `*-200pct-end` files document the pulse and the scrolled positions. The Studio ZIP contains the exact reviewed interactive document, embedded artwork and fonts, identity, tokens and licence notices.

## Weak spots and open questions

- **Strong on a locked device.** Android 14/15 can restrict full-screen intents for this type of app. The design includes the notification fallback. The native build needs to verify channel settings, full-screen eligibility and OEM lock-screen visibility. [Android 14 guidance](https://developer.android.com/about/versions/14/behavior-changes-14#secure-fsi) · [Notification visibility](https://developer.android.com/develop/ui/compose/notifications/create-notification)
- **Brightness and vibration.** A dimmed render and a browser simulation of doubled type cannot establish reading comfort on a physical display. Can Deaf and hard-of-hearing listeners distinguish the Strong cue comfortably on a dim phone, including with motion reduced? The vibration, microphone, audio focus and playback interruption are simulated.
- **Launcher and notification variation.** The mask and system UI studies model a stock Android-style phone. Mask insets, wallpaper tints, tile chrome and lock-screen actions depend on the launcher, OEM and user settings.

The film frame is from *Tears of Steel*, © Blender Foundation, CC BY 3.0. The portable document contains attribution for the crop and the SIL Open Font Licenses for DM Sans and Instrument Serif. [Film source](https://media.xiph.org/tearsofsteel/tearsofsteel-1080-png/README.txt) · [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/)

