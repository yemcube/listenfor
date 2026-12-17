#!/usr/bin/env python3
"""Lay the screens from sheet.py out as one flow sheet: review/M8/onboarding/flow-sheet.png."""

import os

from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
SHOTS = os.path.join(HERE, "shots")

# Cobalt paper, as in the app. No warm tones.
PAPER = (246, 249, 255)
INK = (16, 23, 38)
MUTED = (84, 98, 125)
COBALT = (32, 75, 235)
LINE = (205, 214, 235)

ROWS = [
    (
        "The way in: one button, two system dialogs, one question. Four taps to listening.",
        [
            ("01-welcome", "1  Welcome. Tap Start listening."),
            ("02-system-microphone", "Android asks for the microphone"),
            ("03-system-notifications", "then for notifications"),
            ("04-question", "2  The one question. Tap Yes."),
            ("06-home-listening", "3  Home, already listening"),
        ],
    ),
    (
        "Around it: an unusual door, a refused microphone, and what Home keeps for later.",
        [
            ("05-quick-teach", "No, it’s different: Quick teach, with a way out"),
            ("11-welcome-microphone-refused", "Microphone refused: a note, Allow or Not now"),
            ("12-home-microphone-off", "Not now: Home says what is missing"),
            ("07-home-cards", "Home: Try it now tile, Teach card"),
            ("08-try-it", "Try it now, opened from Home"),
        ],
    ),
    (
        "Moved to Settings, and large text (200%) on the two new screens.",
        [
            ("10-settings-lock-screen-row", "Settings: lock-screen row, Try it link"),
            ("13-welcome-large-text", "Welcome at 200% text"),
            ("14-question-large-text", "Question at 200% text"),
            ("15-question-large-text-end", "Question at 200%, scrolled to the end"),
        ],
    ),
]

W, H = 1080, 2400
THUMB_W = 330
THUMB_H = THUMB_W * H // W
GAP = 28
PAD = 40


def font(size, bold=False):
    for name in ("arialbd.ttf" if bold else "arial.ttf", "segoeuib.ttf" if bold else "segoeui.ttf"):
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            continue
    return ImageFont.load_default()


def wrap(draw, text, face, width):
    words, line, out = text.split(), "", []
    for word in words:
        trial = (line + " " + word).strip()
        if draw.textlength(trial, face) <= width:
            line = trial
        else:
            out.append(line)
            line = word
    out.append(line)
    return out


def main():
    columns = max(len(shots) for _, shots in ROWS)
    width = PAD * 2 + columns * THUMB_W + (columns - 1) * GAP
    caption_h = 70
    title_h = 80
    row_h = title_h + THUMB_H + caption_h + GAP
    height = PAD * 2 + 90 + len(ROWS) * row_h
    sheet = Image.new("RGB", (width, height), PAPER)
    draw = ImageDraw.Draw(sheet)
    draw.text((PAD, PAD), "Vinu first run: 2 screens, then Home (light theme)", font=font(40, True), fill=INK)
    y = PAD + 90
    for title, shots in ROWS:
        draw.rectangle((PAD, y, width - PAD, y + 3), fill=COBALT)
        for i, line in enumerate(wrap(draw, title, font(24), width - 2 * PAD)[:2]):
            draw.text((PAD, y + 14 + 30 * i), line, font=font(24), fill=MUTED)
        top = y + title_h
        for i, (name, caption) in enumerate(shots):
            x = PAD + i * (THUMB_W + GAP)
            image = Image.open(os.path.join(SHOTS, name + ".png")).convert("RGB")
            image = image.resize((THUMB_W, THUMB_H), Image.LANCZOS)
            sheet.paste(image, (x, top))
            draw.rectangle((x - 1, top - 1, x + THUMB_W, top + THUMB_H), outline=LINE, width=2)
            for j, line in enumerate(wrap(draw, caption, font(21, True), THUMB_W)[:2]):
                draw.text((x, top + THUMB_H + 10 + 26 * j), line, font=font(21, True), fill=INK)
        y += row_h
    out = os.path.join(HERE, "flow-sheet.png")
    sheet.save(out, optimize=True)
    print(out, sheet.size)


if __name__ == "__main__":
    main()
