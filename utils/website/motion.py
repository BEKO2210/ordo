#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Record rAF frames and resample the scene in CSS pixels every 50 ms."""
import argparse
import json
from math import hypot
from statistics import median
from offline import BASE, HERE, SHOTS, context, launch

DRIVER = (HERE / 'motion.js').read_text()
SCENES = ('cover','storage','plan','flight','gallery','portrait','pass','sound',
          'tv','vault','subject','cutout','auto','article','next','object','spots','detail','journey')


def samples(frames):
    j = 1
    for t in range(0, int(frames[-1][0])+1, 50):
        while frames[j][0] < t:
            j += 1
        a, b = frames[j-1:j+1]
        k = (t-a[0])/(b[0]-a[0])
        def blend(x, y):
            return [round(u + k*(v-u), 4) for u, v in zip(x,y)]
        yield [t, *blend(a[1:4],b[1:4]), [blend(x,y) for x,y in zip(a[4],b[4])]]


def summary(trace):
    frames = trace['frames']
    grid = list(samples(frames))
    def changes(rows):
        for a,b in zip(rows, rows[1:]):
            for i,(p,q) in enumerate(zip(a[4], b[4])):
                if min(p[4], q[4]) < .001:
                    continue
                dx = max(abs(p[k]-q[k]) for k in (0,2))
                dy = max(abs(p[k]-q[k]) for k in (1,3))
                distance = hypot(dx, dy)
                yield distance, distance * 1000 / (b[0]-a[0]), trace['names'][i]
    per_frame = list(changes(frames))
    per_sample = list(changes(grid))
    speed, fastest = max((v,n) for _,v,n in per_sample)
    beats = []
    for i, name in enumerate(trace['names']):
        # Ignore floating-point chatter when a stationary box scrolls past.
        moving = [b[0] for a,b in zip(grid,grid[1:]) if
                  max(abs(x-y) for x,y in zip(a[4][i][:4],b[4][i][:4])) > .008
                  or abs(a[4][i][4]-b[4][i][4]) > .0003]
        if moving:
            beats.append((name,moving[0]-50,moving[-1]))
    report = dict(
        frameSpeed=round(max(v for _, v, _ in per_frame), 1),
        speed=round(speed, 1), part=fastest,
        delta50=round(max(per_sample)[0], 2),
        deltaFrame=round(max(per_frame)[0], 2),
        fps=round((len(frames)-1)*1000/frames[-1][0], 1),
        median=round(median(b[0]-a[0] for a, b in zip(frames, frames[1:])), 1),
        beats=beats,
    )
    trace.update(samples=grid, summary=report)
    return report


def run(browser, width, before, names):
    touch = width == 390
    ctx = context(browser,before,viewport={'width': width, 'height':844 if touch else 900},
                  has_touch=touch)
    page = ctx.new_page()
    errors = []
    page.on('pageerror',lambda e: errors.append(str(e)))
    traces = {}
    for scene in names:
        url = 'bilder.html' if scene in ('auto','cutout','subject','article','next','object','spots','detail','journey') else 'index.html'
        page.goto(BASE + url)
        count = page.evaluate(DRIVER, dict(scene=scene, touch=touch))
        if count is None:
            if before and scene in ('auto', 'cutout'):
                continue
            raise AssertionError(f'No scene for {scene}')
        for _ in range(count):
            page.mouse.wheel(0,120)
            page.wait_for_timeout(85)
        page.wait_for_function('!!window.trace',timeout=15000)
        trace = page.evaluate('trace')
        data = summary(trace)
        print(width,scene,data,flush=True)
        traces[scene] = trace
    ctx.close()
    assert not errors, errors
    return traces


def check_trace(width, name, trace):
    report = trace['summary']
    if max(report['speed'], report['frameSpeed']) > 900:
        raise AssertionError(f"{name} exceeds 900 CSS px/s: {report}")
    if name not in ('portrait', 'pass'):
        return
    frames = trace['frames']
    assert float(frames[-1][-1][2]) == 1.6 and frames[-1][-1][4] == 1, "Light failed to finish"
    if width == 390:
        frame = trace['names'].index('frame')
        initial = frames[0][4][frame]
        opening = next((row[0] for row in frames
                        if row[4][frame][2] - row[4][frame][0] > initial[2] - initial[0] + .0005), None)
        assert opening is not None and opening <= 80, f"Late first movement at {opening} ms"
        if name == 'pass':
            def pose(t):
                return min(frames, key=lambda row: abs(row[0]-t))[-1]
            assert 0 <= pose(1250)[0] < pose(1250)[1] <= 844, "First flick passed the print"
            # Inspect the last visible frame, not the label after the face
            # has passed or the final exposure reached off screen.
            exit_index = next((i for i, row in enumerate(frames) if row[-1][3] <= 0), None)
            assert exit_index, "Face never left the viewport"
            t, *_, visible = frames[exit_index-1]
            assert visible[4] >= .60, f"Face still dark at {t} ms ({visible[4]:.1%})"
            assert pose(2550)[4] >= .60, "Insufficient light after two flicks"
            assert pose(3850)[1] <= 0, "Third flick still caught in portrait"
            return f"After two flicks {pose(2550)[4]:.1%}, last visible face centre at {t:.0f} ms, light {visible[4]:.1%}"


def check_sizes(browser):
    from layout import SIZES

    driver = (HERE / 'scale.js').read_text()
    results = {}
    for w, h, dpr, touch in SIZES:
        ctx = context(browser, viewport={'width': w, 'height': h},
                      device_scale_factor=dpr, has_touch=touch)
        page = ctx.new_page()
        page.goto(BASE + 'index.html')
        speeds = page.evaluate(driver)
        ctx.close()
        print(w, h, speeds, flush=True)
        assert speeds['files'] and speeds['door'] and (speeds['portrait'] or h < 540)
        assert max(speeds.values()) <= min(900, h)
        results[f'{w}x{h}'] = speeds
    (SHOTS / 'speeds.json').write_text(json.dumps(results, indent=2))


def main():
    from playwright.sync_api import sync_playwright

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--sizes', action='store_true', help='Check motion against viewport height in all layouts')
    parser.add_argument('--before',action='store_true',help='Use local HTML, CSS and JS snapshot in .shots/before/')
    parser.add_argument('--scenes',nargs='+',choices=SCENES)
    parser.add_argument('--width',type=int,nargs='+',choices=(390,1440),default=[390,1440])
    args = parser.parse_args()
    SHOTS.mkdir(exist_ok=True)
    with sync_playwright() as pw:
        browser = launch(pw)
        print('Chromium', browser.version, flush=True)
        if args.sizes:
            check_sizes(browser)
            browser.close()
            return
        for width in args.width:
            path = SHOTS / ("motion-%s-%d.json" % ('before' if args.before else 'after',width))
            data = json.loads(path.read_text()) if args.scenes and path.exists() else {}
            measured = run(browser, width, args.before, args.scenes or SCENES)
            data.update(measured)
            path.write_text(json.dumps(data))
            if not args.before:
                for name, trace in measured.items():
                    result = check_trace(width, name, trace)
                    if result:
                        print(result, flush=True)
        browser.close()


if __name__ == '__main__':
    main()
