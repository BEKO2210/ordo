#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Offline keyboard, pointer, static comparison and reduced motion checks."""
from playwright.sync_api import sync_playwright

from offline import BASE, SHOTS, launch, context


def check(browser, lang, width, script, reduced):
    touch = width <= 980
    ctx = context(browser, viewport={'width': width, 'height': 844 if width < 500 else 900},
                  has_touch=touch, java_script_enabled=script,
                  reduced_motion='reduce' if reduced else 'no-preference',
                  color_scheme='dark' if lang == 'en' else 'light')
    page = ctx.new_page()
    page.set_default_timeout(5000)
    errors = []
    page.on('pageerror', lambda e: errors.append(str(e)))
    page.goto(BASE + ('bilder.html' if lang == 'de' else 'en/photos.html'))
    page.evaluate('document.fonts.ready')
    root = page.locator('.portrait')
    root.locator('.lightbox').scroll_into_view_if_needed()
    button = root.locator('.playback')
    if not script:
        assert not button.is_visible()
        assert not root.locator('.ruler').is_visible()
        for photo in ('.before', '.after'):
            root.locator(photo).evaluate('img => img.decode()')
            assert root.locator(photo).evaluate("img => getComputedStyle(img).opacity === '1'")
    else:
        button.wait_for()
        play, pause = ('Abspielen', 'Anhalten') if lang == 'de' else ('Play', 'Pause')
        assert button.bounding_box()['height'] >= 48
        assert button.inner_text() == (play if reduced else pause)
        if reduced:
            assert root.locator('.after').evaluate("img => getComputedStyle(img).opacity === '1'")
            assert 'is-active' not in root.get_attribute('class')
        button.press('Space')
        assert button.inner_text() == (pause if reduced else play)
        button.press('Enter')
        assert button.inner_text() == (play if reduced else pause)
    tools = page.locator('.edit-tools fieldset')
    tools.scroll_into_view_if_needed()
    labels = tools.locator(':scope > label')
    heights = labels.evaluate_all('els => els.map(e => e.getBoundingClientRect().height)')
    assert len(heights) == 6 and len(set(heights)) == 1 and heights[0] >= 44, heights

    def choose(item):
        item.tap() if touch else item.click()

    def save(name):
        if script and not reduced:
            tools.screenshot(path=SHOTS / f'{lang}-{width}-{name}.png')

    choose(labels.nth(1))
    tap = tools.locator('[data-edit=cutout]')
    tap.scroll_into_view_if_needed()
    tap.locator('img').evaluate_all('imgs => Promise.all(imgs.map(img => img.decode()))')
    save('tap-original')
    for n in (1, 2):
        choose(tap.locator(f'[for=tap-{n}]'))
        assert tap.locator(f'#tap-{n}').is_checked()
        page.wait_for_timeout(40 if reduced else 950)
        save(f'tap-{n}')
    assert tap.locator('.edit-photos > img').nth(1).evaluate("e => getComputedStyle(e).opacity === '1'")
    tap.locator('#tap-2').press('ArrowLeft')
    assert tap.locator('#tap-1').is_checked()

    choose(labels.nth(4))
    auto = tools.locator('[data-edit=auto]')
    auto.scroll_into_view_if_needed()
    auto.locator('img').evaluate_all('imgs => Promise.all(imgs.map(img => img.decode()))')
    after = auto.locator('img').nth(1)
    opacity = lambda: float(after.evaluate("img => getComputedStyle(img).opacity"))
    assert opacity() == 0
    save('auto-before')
    choose(auto.locator('label'))
    page.wait_for_timeout(400)
    assert opacity() == 1 if reduced else 0 < opacity() < 1
    if not reduced:
        page.wait_for_timeout(1300)
    assert opacity() == 1
    save('auto-after')
    hold = auto.locator('.edit-hold')
    hold.hover()
    page.mouse.down()
    assert not after.is_visible()
    page.mouse.up()
    assert after.is_visible()
    if touch and script:
        cdp = ctx.new_cdp_session(page)
        box = hold.bounding_box()
        coords = [{'x':box['x'] + box['width']/2, 'y':box['y'] + box['height']/2}]
        cdp.send('Input.dispatchTouchEvent', {'type':'touchStart','touchPoints':coords})
        page.wait_for_timeout(600)
        assert not after.is_visible()
        cdp.send('Input.dispatchTouchEvent', {'type':'touchEnd','touchPoints':[]})
        page.wait_for_timeout(50)
        assert after.is_visible()
        cdp.detach()
    hold.focus()
    for key in ['Space','Enter'] if script else ['Space']:
        page.keyboard.down(key)
        assert not after.is_visible()
        page.keyboard.up(key)
        assert after.is_visible()
    page.goto(BASE + ('tests.html' if lang == 'de' else 'en/tests.html'))
    page.evaluate('document.fonts.ready')
    field = page.locator('.test-scene')
    controls = field.locator('input')
    groups = field.locator('svg g')
    if not script or reduced:
        assert not field.locator('canvas').count()
        total = sum(int(''.join(filter(str.isdigit, n))) for n in field.locator('label b').all_text_contents())
        assert total == int(''.join(filter(str.isdigit, field.locator('.dial strong').text_content())))
    if script:
        # A point halfway along each hit area must reach the right radio.
        field.locator('.dial').scroll_into_view_if_needed()
        for i in range(groups.count()):
            x, y = groups.nth(i).locator('.sector').evaluate('''path => {
              const pt = path.getPointAtLength(path.getTotalLength()/2).matrixTransform(path.getScreenCTM());
              return [pt.x, pt.y];
            }''')
            if touch:
                page.touchscreen.tap(x, y)
            else:
                page.mouse.move(x, y)
                assert field.locator(f'#guard-{i}').is_visible()
                page.mouse.click(x, y)
            assert controls.nth(i).is_checked()
            assert field.locator(f'#guard-{i}').is_visible()
    controls.first.focus()
    controls.first.press('Space')
    controls.first.press('ArrowRight')
    assert controls.nth(1).is_checked()
    assert field.locator('#guard-1').is_visible()
    assert not errors, errors
    print(lang, width, 'JS', script, 'reduce', reduced, 'OK', flush=True)
    ctx.close()


if __name__ == '__main__':
    SHOTS.mkdir(exist_ok=True)
    with sync_playwright() as pw:
        browser = launch(pw)
        for language in ('de', 'en'):
            for options in ((390,True,False), (1440,True,False), (390,True,True), (1440,False,False)):
                check(browser,language,*options)
        browser.close()
