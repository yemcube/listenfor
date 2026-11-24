# Listen For · Doorlight palettes

[Compare the four screens](compare.png) · [Compare the app icons](compare-icons.png) · [View Cobalt paper’s dark Home](cobalt-paper/home-dark.png)

**My pick is On air.** On standby, the light through the doorway is grey. Starting the microphone turns just that light and the live controls red. A knock fills the entire alert plate or video banner with the same red. That progression suits a listener watching a film in a dark room.

## Contrast at a glance

Ratios use WCAG relative luminance in sRGB. Each screen was rendered offline in headless Chrome at 412 × 915 CSS pixels and 1× density. Text met 4.5:1, including large type. Essential control boundaries, icons and keyboard focus indicators met 3:1. The screen layouts and type metrics match the source export.

| Palette | Primary text / canvas | Supporting text / canvas | Start label / button | Alert and banner text / signal | Control edge¹ | Focus ring² |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Exit sign | 17.91:1 | 10.21:1 | 7.06:1 | 7.06:1 | 4.07:1 | 6.04:1 |
| On air | 16.14:1 | 9.63:1 | 11.95:1 | 5.30:1 | 4.24:1 | 5.30:1 |
| Cobalt paper | 17.69:1 | 7.09:1 | 6.43:1 | 6.43:1 | 3.91:1 | 5.68:1 |
| Cobalt paper · dark | 16.59:1 | 10.29:1 | 7.33:1 | 7.33:1 | 4.01:1 | 6.57:1 |
| Pure mono | 19.03:1 | 10.13:1 | 14.63:1 | 19.03:1 | 4.14:1 | 12.75:1 |

¹ Lower of the outline against its panel and against the canvas. ² Lowest ring contrast across canvas, panel and banner. The banner uses its own text colour for the ring.

Small text was checked from browser-computed colours. For the video caption, the caption was hidden in a second capture and its text colour compared with the pixels underneath each text run. The lowest caption contrast on the banner screen was **15.87:1**. All four use the export’s original colour film frame and the same neutral scrim.

## Palette values

Each pair below lists the surface followed by its foreground. The door illustration retains the original engraving, open leaf and shaft of light.

### Exit sign

An illuminated exit sign lends the familiar white doorway and green field of a marked way out.

| Role | Default |
| --- | --- |
| Canvas / primary text | `#101916` / `#FFFFFF` |
| Panel / supporting text | `#1A2823` / `#B5C8BF` |
| Control edge / link | `#71897D` / `#52D695` |
| Start button / label | `#15BA70` / `#071B11` |
| Live control, alert plate and banner / text | `#15BA70` / `#071B11` |

| Door state | Field | Arch lines | Door leaf | Doorway light |
| --- | --- | --- | --- | --- |
| Idle | `#334B40` | `#93B7A3` | `#162A21` | `#B3D9C6` |
| Live | `#14B56B` | `#084E32` | `#063721` | `#F6FFFA` |
| Alert | `#0B5939` | `#8BEAB6` | `#072B1B` | `#FFFFFF` |

App icon tile and mark use `#0B633E` and `#FFFFFF` (7.32:1). Both sizes use the original arched mark on the same rounded tile.

[Open Exit sign](exit-sign/index.html) · [Full colour tokens](exit-sign/tokens.json)

### On air

A recording booth’s on-air lamp gives red a single job. It lights when the microphone is live or a knock interrupts.

| Role | Default |
| --- | --- |
| Canvas / primary text | `#171819` / `#F3F4F4` |
| Panel / supporting text | `#222426` / `#BCBFC2` |
| Control edge / link | `#81868A` / `#D3D6D8` |
| Start button / label | `#D3D6D8` / `#181A1C` |
| Live control, alert plate and banner / text | `#F0473B` / `#170707` |

| Door state | Field | Arch lines | Door leaf | Doorway light |
| --- | --- | --- | --- | --- |
| Idle | `#3B3E41` | `#A3AAAE` | `#191B1D` | `#C7CED0` |
| Live | `#303134` | `#AAAAAF` | `#111214` | `#FF574B` |
| Alert | `#F0473B` | `#5C1514` | `#260C0C` | `#FFF7F7` |

App icon tile and mark use `#C3322A` and `#FFFFFF` (5.51:1). Both sizes use the original arched mark on the same rounded tile.

[Open On air](on-air/index.html) · [Full colour tokens](on-air/tokens.json)

### Cobalt paper

Cobalt ink on cool white paper recalls a building plan, with the open door reading like a printed architectural detail.

| Role | Light · default | Dark |
| --- | --- | --- |
| Canvas / primary text | `#F9FAFF` / `#10141C` | `#121722` / `#F3F6FF` |
| Panel / supporting text | `#EDF1FA` / `#4B566B` | `#1C2534` / `#B9C5D9` |
| Control edge / link | `#697992` / `#204BEB` | `#74839B` / `#89A6FF` |
| Start button / label | `#204BEB` / `#FFFFFF` | `#89A6FF` / `#101A36` |
| Live control, alert plate and banner / text | `#204BEB` / `#FFFFFF` | `#89A6FF` / `#101A36` |

| Door state | Field | Arch lines | Door leaf | Doorway light |
| --- | --- | --- | --- | --- |
| Idle | `#DDE6F8` | `#5272BB` | `#173777` | `#FFFFFF` |
| Live | `#234BE0` | `#D1DBFF` | `#101F50` | `#FFFFFF` |
| Alert | `#1532A6` | `#B2C6FF` | `#081947` | `#FFFFFF` |
| Dark idle | `#27344E` | `#97B0E5` | `#101A32` | `#A6BEFF` |

App icon tile and mark use `#204BEB` and `#FFFFFF` (6.43:1). Both sizes use the original arched mark on the same rounded tile.

[Open Cobalt paper](cobalt-paper/index.html) · [Full colour tokens](cobalt-paper/tokens.json)

### Pure mono

A black-and-white darkroom door sign supplies the visual language. Inverting the field gives the knock the scale of a posted notice.

| Role | Default |
| --- | --- |
| Canvas / primary text | `#101010` / `#FFFFFF` |
| Panel / supporting text | `#222222` / `#BDBDBD` |
| Control edge / link | `#828282` / `#E6E6E6` |
| Start button / label | `#E6E6E6` / `#151515` |
| Live control, alert plate and banner / text | `#FFFFFF` / `#101010` |

| Door state | Field | Arch lines | Door leaf | Doorway light |
| --- | --- | --- | --- | --- |
| Idle | `#393939` | `#A7A7A7` | `#171717` | `#BDBDBD` |
| Live | `#DEDEDE` | `#747474` | `#151515` | `#FFFFFF` |
| Alert | `#FFFFFF` | `#6B6B6B` | `#111111` | `#DADADA` |

App icon tile and mark use `#111111` and `#FFFFFF` (18.88:1). Both sizes use the original arched mark on the same rounded tile.

[Open Pure mono](pure-mono/index.html) · [Full colour tokens](pure-mono/tokens.json)

## Reading the states

Starting the microphone fills the “Mic on” pill, replaces the play triangle with a stop square and reveals the room meter and elapsed time. The full-screen interruption uses the export’s larger headline and knock marks. The banner repeats the knock message and offers both actions over the film.

Pure mono moves from a graphite idle print to a pale listening print and a white alert plate. The three knock strokes darken in sequence once, and the banner’s knock icon settles once. Reduced motion displays the final ink immediately. The words, inversion and scale carry the alert in a still image.

Each palette folder contains a local interactive HTML file, its colour tokens, an SVG app icon and its full-size screen PNGs. Use the header theme button to switch modes. The comparison sheet uses 206 × 458 pixel previews, with the half-pixel height rounded up.
