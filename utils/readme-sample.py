#!/usr/bin/env python3
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
"""The sample data of the README pictures: real photographs, album covers made from them, three documents.

    utils/readme-sample.py OUT      (needs Pillow and the network once; photos are kept in ~/.cache/ordo-readme)

The photographs come from Unsplash through picsum.photos; docs/screenshots/CREDITS.md names every photographer.
"""
import pathlib
import sys
import urllib.request

from PIL import Image, ImageDraw, ImageFont

ROOT = pathlib.Path(__file__).resolve().parents[1]
CACHE = pathlib.Path.home() / '.cache/ordo-readme'
FONT = ROOT / 'app/src/main/res/font/ordo_display.ttf'

# The nine holiday photos: picsum id, German and English name. "Bergsee" is the one the editor opens.
HOLIDAY = [(292, 'Abendessen am See', 'Dinner by the lake'), (63, 'Café am Morgen', 'Morning coffee'),
           (49, 'Ferienhaus', 'Holiday house'), (227, 'Herbstwald', 'Autumn forest'), (308, 'Altstadt', 'Old town'),
           (77, 'Steg', 'Pier'), (195, 'Markt am Abend', 'Evening market'), (177, 'Wanderweg', 'Hiking trail'),
           (128, 'Bergsee', 'Mountain lake')]
# The camera roll: picsum id and days before the capture, so the timeline shows several days.
CAMERA = [(287, 0), (124, 0), (237, 0), (174, 1), (164, 1), (102, 1), (235, 4), (249, 4), (211, 4), (188, 9), (179, 9),
          (40, 9), (110, 16), (306, 16), (29, 16)]
# cover, picsum id, album, artist, where the title stands (None: the photograph alone)
COVERS = [('aurora', 120, 'Aurora Drift', 'Nordlicht Ensemble', 'bottom'), ('blue', 249, 'Blue Hours', 'Mara Lind', 'top'),
          ('desert', 184, 'Desert Bloom', 'Sandglass', 'top'), ('tide', 179, 'Midnight Tide', 'Okeanos', None),
          ('neon', 158, 'Neon Avenue', 'Kito & The Lights', 'bottom'), ('paper', 287, 'Paper Planes', 'Juno Park', 'top')]


# The documents, German and English: a title page with a photograph and a few pages of lines.
DOCUMENTS = [('Reiseplan Italien', 'Italy itinerary'), ('Rechnung Dezember', 'December invoice'), ('Kochbuch', 'Cookbook'),
             ('Mietvertrag', 'Rental agreement'), ('Notenblatt Klavier', 'Piano sheet')]


def photo(number, width=2400):
    CACHE.mkdir(parents=True, exist_ok=True)
    file = CACHE / f'{number}-{width}.jpg'
    if not file.exists():
        request = urllib.request.Request(f'https://picsum.photos/id/{number}/{width}/{width * 3 // 4}.jpg',
                                         headers={'User-Agent': 'ordo-readme'})
        with urllib.request.urlopen(request, timeout=60) as response:
            data = response.read()
        file.write_bytes(data)
    return Image.open(file).convert('RGB')


def cover(out, name, number, album, artist, place):
    size = 1000
    image = photo(number)
    left = (image.width - image.height) // 2
    image = image.crop((left, 0, left + image.height, image.height)).resize((size, size), Image.LANCZOS)
    if place:
        shade = Image.new('L', (1, size))
        for y in range(size):
            distance = y / size if place == 'top' else 1 - y / size
            shade.putpixel((0, y), int(150 * max(0, 1 - distance * 2.2)))
        image.paste(Image.new('RGB', (size, size), 'black'), mask=shade.resize((size, size)))
        draw = ImageDraw.Draw(image)
        title = 110
        while draw.textlength(album, ImageFont.truetype(str(FONT), title)) > size - 140:
            title -= 4
        y = 64 if place == 'top' else size - 90 - title - 60
        draw.text((70, y), album, 'white', ImageFont.truetype(str(FONT), title))
        draw.text((74, y + title + 22), artist, (255, 255, 255), ImageFont.truetype(str(FONT), 40))
    image.save(out / f'{name}.jpg', quality=90)


def main(out):
    out.mkdir(parents=True, exist_ok=True)
    for row in COVERS:
        cover(out, *row)
    photos, camera, scans = (out / name for name in ('photos', 'camera', 'scans'))
    for folder in (photos, camera, scans):
        folder.mkdir(parents=True, exist_ok=True)
    for number, *names in HOLIDAY:
        for name in names:
            photo(number).save(photos / f'{name}.jpg', quality=88)
    (out / 'names.txt').write_text(''.join(f'{de}|{en}\n' for _, de, en in HOLIDAY))
    rows = []
    for i, (number, days) in enumerate(CAMERA):
        photo(number).save(camera / f'IMG_{1000 + number}.jpg', quality=88)
        rows.append(f'IMG_{1000 + number}.jpg|{days}|{i}\n')
    (out / 'camera.txt').write_text(''.join(rows))

    # Three documents for the vault: a scan as JPEG and PDF (grey lines on white) and a text file.
    page = Image.new('RGB', (800, 1100), 'white')
    draw = ImageDraw.Draw(page)
    for y in range(120, 1000, 60):
        draw.rectangle([80, y, 720 - (y * 7) % 200, y + 18], fill=(200, 205, 215))
    page.save(scans / 'Scan 0314.jpg', quality=80)
    page.save(scans / 'Scan 0502.pdf')
    (scans / 'Backup-Codes.txt').write_text('A1B2-C3D4\nE5F6-G7H8\n')

    for language in (0, 1):
        folder = out / 'documents' / ('de', 'en')[language]
        folder.mkdir(parents=True, exist_ok=True)
        for index, names in enumerate(DOCUMENTS):
            pages = []
            for number in range(4 + 5 * index):
                page = Image.new('RGB', (1240, 1754), 'white')
                draw = ImageDraw.Draw(page)
                if number == 0:
                    page.paste(photo(HOLIDAY[index][0]).resize((1240, 930)), (0, 0))
                    draw.text((110, 1010), names[language], (20, 26, 40), ImageFont.truetype(str(FONT), 84))
                for y in range(1180 if number == 0 else 150, 1620, 46):
                    draw.rectangle([110, y, 1130 - (y * 13 + number * 71) % 380, y + 12], fill=(196, 202, 214))
                pages.append(page)
            pages[0].save(folder / f'{names[language]}.pdf', save_all=True, append_images=pages[1:])


if __name__ == '__main__':
    main(pathlib.Path(sys.argv[1]))
