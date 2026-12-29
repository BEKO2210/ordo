#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Check all published pages at each viewport, optionally saving contact sheets."""
import argparse
import base64
import json
from io import BytesIO

from playwright.sync_api import sync_playwright

import check
import offline

# CSS viewport, DPR, touch. The Galaxy Tab sizes are the physical panel at 2×.
SIZES = (
    (360, 740, 3, True), (390, 844, 3, True), (412, 915, 3, True),
    (430, 932, 3, True), (844, 390, 3, True), (600, 960, 2, True),
    (800, 1280, 2, True), (1280, 800, 2, True), (924, 1480, 2, True),
    (1480, 924, 2, True), (980, 2121, 1, True), (1024, 768, 1, False),
    (1366, 768, 1, False), (1440, 900, 1, False), (1920, 1080, 1, False),
    (2560, 1440, 1, False), (3440, 1440, 1, False),
)
INSPECT = (offline.HERE / 'layout.js').read_text()


def capture(session, title, frames):
    from PIL import Image
    data = session.send('Page.captureScreenshot', {
        'format': 'jpeg', 'quality': 82, 'optimizeForSpeed': True,
    })
    image = Image.open(BytesIO(base64.b64decode(data['data'])))
    image.draft('RGB', (360, 290))
    image.thumbnail((360, 290))
    frames.append((title, image))


def sheet(frames, path):
    from PIL import Image, ImageDraw
    w = max(image.width for _, image in frames) + 10
    h = max(image.height for _, image in frames) + 24
    columns = max(4, round((len(frames) * h / w) ** .5))
    rows = (len(frames) + columns - 1) // columns
    result = Image.new("RGB", (columns * w, rows * h), '#d2dae8')
    draw = ImageDraw.Draw(result)
    for i, (name, image) in enumerate(frames):
        x, y = i % columns * w + 5, i // columns * h
        draw.text((x, y + 3), name, fill='#14203d')
        result.paste(image, (x, y + 19))
    result.save(path, quality=91)


def run(browser, size, args):
    width, height, dpr, touch = size
    ctx = offline.context(browser, viewport={'width': width, 'height': height},
                          device_scale_factor=dpr, has_touch=touch)
    page = ctx.new_page()
    session = ctx.new_cdp_session(page)
    errors, frames, results = [], [], {}
    page.on('pageerror', lambda error: errors.append(str(error)))
    for i, pair in enumerate(check.PUBLISHED):
        if args.home and i:
            break
        if args.gallery and pair[0] != "bilder.html":
            continue
        for language, path in zip(('de', 'en'), pair):
            name = path or 'index.html'
            title = language + ' ' + (pair[0] or 'home').removesuffix('.html').split('-')[0]
            response = page.goto(offline.BASE + name)
            if not response or not response.ok:
                errors.append('missing page ' + name)
                continue
            record = page.evaluate(INSPECT)
            scenes = record.pop('scenes')
            results[name] = record
            record['scenes'] = []
            if args.sheets:
                capture(session, title, frames)
            if not i:
                for menu in page.locator('header summary:visible').all():
                    if touch:
                        menu.tap()
                    else:
                        menu.hover()
                        menu.click()
                    tray = page.locator('header .tray:visible').bounding_box()
                    if (not tray or tray['x'] < -1 or tray['x'] + tray['width'] > width + 1 or
                            tray['y'] + tray['height'] > height + 1):
                        errors.append('clipped menu ' + name)
                    menu.press('Escape')
            for index, pinned in enumerate(scenes):
                for progress in ((0, .5, 1) if pinned else (.5,)):
                    info = page.evaluate('args => inspectScene(...args)', [index, progress])
                    record['issues'] = info.pop('issues')
                    record['scenes'].append(info)
                    if args.sheets and progress == .5 and info['scene'] != 'stage':
                        capture(session, title + ' / ' + info['scene'], frames)
    ctx.close()
    prefix = 'home' if args.home else 'gallery' if args.gallery else 'layout'
    stem = offline.SHOTS / f'{prefix}-{width}x{height}'
    if frames:
        sheet(frames, stem.with_suffix('.jpg'))
    stem.with_suffix('.json').write_text(json.dumps(results, indent=2))
    failures = {name: data['issues'] for name, data in results.items() if data['issues']}
    print(stem.name, len(results), 'pages', failures, errors, flush=True)
    return bool(failures or errors)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--width', type=int, nargs='+', choices=[s[0] for s in SIZES])
    parser.add_argument('--sheets', action='store_true', help='Save JPEG sheets (requires Pillow)')
    scope = parser.add_mutually_exclusive_group()
    scope.add_argument('--home', action='store_true')
    scope.add_argument('--gallery', action='store_true')
    args = parser.parse_args()
    offline.SHOTS.mkdir(exist_ok=True)
    with sync_playwright() as pw:
        browser = offline.launch(pw)
        print('Chromium', browser.version, flush=True)
        failed = [run(browser, size, args) for size in SIZES if not args.width or size[0] in args.width]
        browser.close()
        return int(any(failed))


if __name__ == '__main__':
    raise SystemExit(main())
