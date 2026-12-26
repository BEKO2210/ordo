#!/usr/bin/env python3
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
"""Puts the new and the classic design of a screen side by side for the README, on a transparent ground.

    utils/readme-pairs.py            every pair below, German and English, into docs/screenshots/{de,en}/pairs/*.webp

Reads what utils/readme-shots.sh wrote: docs/screenshots/{de,en}/new/NAME.png and docs/screenshots/{de,en}/NAME.png.
"""
import pathlib

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = pathlib.Path(__file__).resolve().parents[1]
SHOTS = ROOT / 'docs/screenshots'
FONT = ROOT / 'app/src/main/res/font/ordo_display.ttf'
NAMES = ('home', 'home-dark', 'files', 'storage', 'gallery', 'gallery-selection', 'editor-light', 'editor-looks', 'editor-curves', 'analysis',
         'cleanup', 'library-albums', 'album', 'player', 'player-dark', 'sound', 'video-library', 'vault', 'backup', 'settings', 'appearance',
         'ai', 'tablet-home', 'tablet-analysis')
LABELS = {'de': ('Neu', 'Klassisch'), 'en': ('New', 'Classic')}
BLUE, SLATE = '#2563EB', '#475569'
SCALE = 3  # drawn larger, then reduced: smooth corners


def framed(path, width):
    """The screenshot in a slim dark frame with round corners."""
    shot = Image.open(path).convert('RGB')
    height = round(shot.height * width / shot.width)
    rim, corner = round(width * 0.022), round(min(width, height) * 0.1)
    size = (width + 2 * rim, height + 2 * rim)

    def rounded(box_size, radius):
        mask = Image.new('L', (box_size[0] * SCALE, box_size[1] * SCALE))
        ImageDraw.Draw(mask).rounded_rectangle([0, 0, mask.width - 1, mask.height - 1], radius * SCALE, fill=255)
        return mask.resize(box_size, Image.LANCZOS)

    body = Image.new('RGBA', size)
    body.paste(Image.new('RGB', size, '#0B0F18'), mask=rounded(size, corner + rim))
    edge = Image.new('RGBA', (size[0] * SCALE, size[1] * SCALE))
    ImageDraw.Draw(edge).rounded_rectangle([SCALE, SCALE, edge.width - SCALE - 1, edge.height - SCALE - 1], (corner + rim) * SCALE,
                                           outline=(148, 163, 184, 150), width=2 * SCALE)
    body.alpha_composite(edge.resize(size, Image.LANCZOS))
    body.paste(shot.resize((width, height), Image.LANCZOS), (rim, rim), rounded((width, height), corner))
    return body


def pill(text, colour):
    font = ImageFont.truetype(str(FONT), 26 * SCALE)
    left, top, right, bottom = font.getbbox(text)
    image = Image.new('RGBA', (right - left + 52 * SCALE, 48 * SCALE))
    draw = ImageDraw.Draw(image)
    draw.rounded_rectangle([0, 0, image.width - 1, image.height - 1], 24 * SCALE, fill=colour)
    draw.text((image.width / 2, image.height / 2), text, 'white', font, anchor='mm')
    return image.resize((image.width // SCALE, image.height // SCALE), Image.LANCZOS)


def pair(language, name):
    sources = [SHOTS / language / 'new' / f'{name}.png', SHOTS / language / f'{name}.png']
    if not all(source.exists() for source in sources):
        print('left out, a picture is missing:', language, name)
        return
    with Image.open(sources[0]) as first:
        width = 400 if first.height > first.width else 760
    phones = [framed(source, width) for source in sources]
    margin, gap, foot = 26, 34, 84
    canvas = Image.new('RGBA', (sum(p.width for p in phones) + gap + 2 * margin, max(p.height for p in phones) + margin + foot))
    x = margin
    for phone, label, colour in zip(phones, LABELS[language], (BLUE, SLATE)):
        shadow = Image.new('RGBA', canvas.size)
        shadow.paste((0, 0, 0, 90), (x, margin // 2 + 10), phone.getchannel('A'))
        canvas.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(11)))
        canvas.alpha_composite(phone, (x, margin // 2))
        sign = pill(label, colour)
        canvas.alpha_composite(sign, (x + (phone.width - sign.width) // 2, margin // 2 + phone.height + 24))
        x += phone.width + gap
    target = SHOTS / language / 'pairs' / f'{name}.webp'
    target.parent.mkdir(exist_ok=True)
    canvas.save(target, quality=84, method=6)
    print(target.relative_to(ROOT), canvas.size, target.stat().st_size // 1024, 'kB')


if __name__ == '__main__':
    for language in LABELS:
        for name in NAMES:
            pair(language, name)
