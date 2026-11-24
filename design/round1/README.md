# Listen For · Round 1

Three interactive design directions for an Android phone at 412 × 915. Each includes the seven requested screen groups, a light Home, a custom-sound Home and both forms of alert. The canvas retains three revisions per direction. The rightmost frame is the reviewed design. [Open the project canvas](https://mayjuneserver.taild23e3.ts.net:8466/c/cPclLlZI7u)

## Try the designs

The frame links open the interactive canvas on the Studio network. The Windows shortcuts open the corresponding standalone Studio previews. Doorlight also has a portable Studio export; extract it and open index.html to try the design offline. [Doorlight export](Doorlight-Studio.zip)

| Direction | Interactive canvas frame | Standalone Studio preview |
| --- | --- | --- |
| Doorlight | [Open Doorlight](https://mayjuneserver.taild23e3.ts.net:8466/c/cPclLlZI7u?frame=342KBDhI0T) | [Windows shortcut](<doorlight/Studio preview.url>) |
| Soundprint | [Open Soundprint](https://mayjuneserver.taild23e3.ts.net:8466/c/cPclLlZI7u?frame=ZJcM1wVnB1) | [Windows shortcut](<soundprint/Studio preview.url>) |
| Matinee | [Open Matinee](https://mayjuneserver.taild23e3.ts.net:8466/c/cPclLlZI7u?frame=fFnwL4Qd_u) | [Windows shortcut](<matinee/Studio preview.url>) |

Start on Home. Tap the sun to switch themes. In Settings, choose **Getting started** to replay onboarding or **Preview an alert** to interrupt the sample film. Open the banner, answer Yes or No, then resume. The answer appears in History. **Teach a sound** accepts a name and three examples. The first simulated recording is quiet so the retry path can be explored. **Missed one?** holds the preceding microphone clip while you label it. In the first 30 seconds of a session it offers the available duration.

## Ranking and tradeoffs

1. **Doorlight.** The amber doorway gives a first-time user a recognizable reason to start listening. Concentric arches echo a knock, and the open leaf becomes a compact launcher mark alongside the Instrument Serif wordmark. DM Sans carries instructions and controls. The dark olive ground and amber accent distinguish rest from interruption. I would develop this direction first. The fine serif needs low-vision testing under dim screen brightness.
2. **Soundprint.** Barlow Condensed Semibold gives each state a strong silhouette. Five bars form the launcher mark; an ink-blue sound print on pale blue stock illustrates a knock. Built-in and custom sound labels make the armed list easy to scan. Live Home keeps the microphone, elapsed time and stop control together. This is the easiest status display to scan, though the printed trace can suggest a technical audio tool.
3. **Matinee.** Archivo Black and an apricot ticket against oxblood tie the start action to the moment before a film. The stub holds the control, and the notched ticket becomes the launcher mark. Its banner has the most visual presence of the three. The theater reference fits music listening and household sounds less naturally, and its wider wordmark takes more vertical space in the banner.

## Review

I inspected the published phone captures, revised all three concepts, and inspected them again. Doorlight moved its main control next to the headphone reassurance. Soundprint identified its idle illustration as a sample and moved its last event into History during listening. Matinee condensed its alert illustration so the event takes priority. All three use a smaller trace and explicit retry instruction for quiet training samples. The final missed-event wording identifies the phone microphone and makes the hold-before-label behavior visible.

Studio’s built-in review uses seven fixed widths. All three final revisions passed its layout, accessibility and interaction checks. A separate Chromium run on the Studio server opened the same published revisions at exactly 412 × 915, exercised the flows and produced the PNGs below. Automated WCAG A/AA checks found no violations in the 60 captured states. Bounding-box checks of 279 visible controls and their associated tap labels found none under 48 × 48 CSS pixels. Settings has two captures at different scroll positions.

The previews simulate listening, levels, permissions, playback, feedback and saved clips. The weekly totals and event times are sample history. Recognition distance, device-specific alert presentation, Android audio routing, battery use, chime and haptic salience, system font scaling and TalkBack still need device and user testing.

## Open questions

- During a movie, should the first interruption default to the heads-up banner or the full-screen alert? The preview uses a banner with an **Open alert** action.
- When alerts only vibrate, which vibration pattern is easiest to notice with the phone on a table or in a pocket?
- Does Doorlight’s serif remain comfortable at low brightness and larger Android font sizes?

## Final PNG paths

Each link below names a 412 × 915 PNG relative to this README.

| Screen | Doorlight | Soundprint | Matinee |
| --- | --- | --- | --- |
| Onboarding welcome | [doorlight/onboarding-welcome.png](doorlight/onboarding-welcome.png) | [soundprint/onboarding-welcome.png](soundprint/onboarding-welcome.png) | [matinee/onboarding-welcome.png](matinee/onboarding-welcome.png) |
| Onboarding microphone | [doorlight/onboarding-microphone.png](doorlight/onboarding-microphone.png) | [soundprint/onboarding-microphone.png](soundprint/onboarding-microphone.png) | [matinee/onboarding-microphone.png](matinee/onboarding-microphone.png) |
| Onboarding notifications | [doorlight/onboarding-notifications.png](doorlight/onboarding-notifications.png) | [soundprint/onboarding-notifications.png](soundprint/onboarding-notifications.png) | [matinee/onboarding-notifications.png](matinee/onboarding-notifications.png) |
| Home | [doorlight/home.png](doorlight/home.png) | [soundprint/home.png](soundprint/home.png) | [matinee/home.png](matinee/home.png) |
| Home light | [doorlight/home-light.png](doorlight/home-light.png) | [soundprint/home-light.png](soundprint/home-light.png) | [matinee/home-light.png](matinee/home-light.png) |
| Home listening | [doorlight/home-listening.png](doorlight/home-listening.png) | [soundprint/home-listening.png](soundprint/home-listening.png) | [matinee/home-listening.png](matinee/home-listening.png) |
| Home custom | [doorlight/home-custom.png](doorlight/home-custom.png) | [soundprint/home-custom.png](soundprint/home-custom.png) | [matinee/home-custom.png](matinee/home-custom.png) |
| Alert banner | [doorlight/alert-banner.png](doorlight/alert-banner.png) | [soundprint/alert-banner.png](soundprint/alert-banner.png) | [matinee/alert-banner.png](matinee/alert-banner.png) |
| Alert full | [doorlight/alert-full.png](doorlight/alert-full.png) | [soundprint/alert-full.png](soundprint/alert-full.png) | [matinee/alert-full.png](matinee/alert-full.png) |
| Teach name | [doorlight/teach-name.png](doorlight/teach-name.png) | [soundprint/teach-name.png](soundprint/teach-name.png) | [matinee/teach-name.png](matinee/teach-name.png) |
| Teach example 1 live | [doorlight/teach-example-1-live.png](doorlight/teach-example-1-live.png) | [soundprint/teach-example-1-live.png](soundprint/teach-example-1-live.png) | [matinee/teach-example-1-live.png](matinee/teach-example-1-live.png) |
| Teach example 1 quiet | [doorlight/teach-example-1-quiet.png](doorlight/teach-example-1-quiet.png) | [soundprint/teach-example-1-quiet.png](soundprint/teach-example-1-quiet.png) | [matinee/teach-example-1-quiet.png](matinee/teach-example-1-quiet.png) |
| Teach example 1 good | [doorlight/teach-example-1-good.png](doorlight/teach-example-1-good.png) | [soundprint/teach-example-1-good.png](soundprint/teach-example-1-good.png) | [matinee/teach-example-1-good.png](matinee/teach-example-1-good.png) |
| Teach example 2 | [doorlight/teach-example-2.png](doorlight/teach-example-2.png) | [soundprint/teach-example-2.png](soundprint/teach-example-2.png) | [matinee/teach-example-2.png](matinee/teach-example-2.png) |
| Teach example 3 | [doorlight/teach-example-3.png](doorlight/teach-example-3.png) | [soundprint/teach-example-3.png](soundprint/teach-example-3.png) | [matinee/teach-example-3.png](matinee/teach-example-3.png) |
| Teach done | [doorlight/teach-done.png](doorlight/teach-done.png) | [soundprint/teach-done.png](soundprint/teach-done.png) | [matinee/teach-done.png](matinee/teach-done.png) |
| History | [doorlight/history.png](doorlight/history.png) | [soundprint/history.png](soundprint/history.png) | [matinee/history.png](matinee/history.png) |
| History missed | [doorlight/history-missed.png](doorlight/history-missed.png) | [soundprint/history-missed.png](soundprint/history-missed.png) | [matinee/history-missed.png](matinee/history-missed.png) |
| Settings | [doorlight/settings.png](doorlight/settings.png) | [soundprint/settings.png](soundprint/settings.png) | [matinee/settings.png](matinee/settings.png) |
| Settings battery privacy | [doorlight/settings-battery-privacy.png](doorlight/settings-battery-privacy.png) | [soundprint/settings-battery-privacy.png](soundprint/settings-battery-privacy.png) | [matinee/settings-battery-privacy.png](matinee/settings-battery-privacy.png) |

## Artwork and type

The video is a simulated transition using cropped frame 03700 from *Tears of Steel*. (CC) Blender Foundation | mango.blender.org. The doorway, wave print, ticket, interface icons and wordmarks were drawn for this exploration. [Film source and attribution](https://media.xiph.org/tearsofsteel/tearsofsteel-1080-png/README.txt) · [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/)

DM Sans, Instrument Serif, Barlow Condensed and Archivo Black are embedded subsets. The portable design includes the applicable font notices. [Google Fonts source and licenses](https://github.com/google/fonts/tree/main/ofl)
