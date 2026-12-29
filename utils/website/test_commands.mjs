// SPDX-License-Identifier: GPL-3.0-or-later
// Run with node --test utils/website/test_commands.mjs.
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {test} from 'node:test';
import {runInNewContext} from 'node:vm';

const css = readFileSync(new URL('../../docs/site.css', import.meta.url), 'utf8');
const sandbox = {self: {}, getComputedStyle: () => ({
  getPropertyValue: name => css.split(name + ':')[1].split(';')[0].trim()
})};
runInNewContext(readFileSync(new URL('../../docs/site.js', import.meta.url), 'utf8'), sandbox);
sandbox.document = {documentElement: {}};

function scene(count) {
  const animations = new Map(), attributes = new Map();
  const element = name => ({
    animate(frames, timing) {
      const animation = {
        frames, timing, reversed: false,
        reverse() { this.reversed = !this.reversed; },
        cancel() { this.oncancel?.(); animations.delete(name); }
      };
      animations.set(name, animation);
      return animation;
    }
  });
  const files = Array.from({length: count}, (_, i) => {
    const row = Math.floor(i / 3), col = i % 3;
    const coords = {'--x': 22 + 48*col, '--y': 67 + 37*row, '--apex': 25 + 3*row,
      '--dock': 223 + (col-1)*(21-3*row), '--depth': 83 + 3*row};
    return {...element(i), style: {getPropertyValue: name => String(coords[name])}};
  });
  const summary = {addEventListener(event, fn) { this[event] = fn; }};
  const details = {open: false, querySelector: () => summary};
  const flight = {
    closest: () => ({querySelector: name => name === 'details' ? details : ({
      setAttribute: (name, value) => attributes.set(name, value),
      removeAttribute: name => attributes.delete(name)
    })}),
    querySelectorAll: () => files, querySelector: element,
    getAnimations: () => [...animations.values()]
  };
  return {flight, animations, attributes, summary};
}

test('all nine photos follow distinct arcs together while the folder settles once', () => {
  const {flight, animations, attributes} = scene(9);
  sandbox.flyFiles(flight, true);
  const lip = animations.get('.cmd-lip');
  assert.equal(lip.timing.duration, 2500);
  assert.deepEqual(Array.from(lip.frames, f => f.transform), ['none', 'translateY(3px)', 'none']);
  const crests = [];
  for (let i = 0; i < 9; i++) {
    const {frames, timing} = animations.get(i);
    assert.equal(timing.duration, lip.timing.duration);
    assert.equal(timing.easing, sandbox.easing('film'));
    const positions = frames.map(({transform}) => {
      const [,x,y] = transform.match(/^translate\(([\d.]+)%,([\d.]+)%\) rotate/);
      return [+x * .4, +y * .3];
    });
    const row = Math.floor(i / 3), col = i % 3;
    assert.deepEqual(positions[0].map(Math.round), [22 + 48*col, 67 + 37*row]);
    assert.deepEqual(positions.at(-1).map(Math.round), [223 + (col-1)*(21-3*row), 83 + 3*row]);
    assert.equal(frames[0].offset, 0);
    assert.equal(frames.at(-1).offset, 1);
    assert.ok(positions.every(([x,y], k) => y >= 20 && x > (positions[k-1]?.[0] ?? 0)));
    const [x,y] = positions[frames.findIndex(f => f.offset === .5)];
    assert.ok(y <= positions[0][1] - 40);
    if (row) assert.ok(y - crests[i - 3][1] >= 26);
    if (col) assert.ok(x - crests[i - 1][0] >= 37);
    crests.push([x,y]);
  }
  const transfer = animations.get('.cmd-transfer');
  assert.equal(transfer.frames.at(-1).transform, 'translate(-30.8%,-7.55%)');
  assert.ok(transfer.frames.at(-2).offset < animations.get('.cmd-check').frames.at(-2).offset);
  assert.equal(attributes.get('aria-busy'), 'true');
  lip.onfinish();
  assert.equal(attributes.has('aria-busy'), false);
});

test('Undo reverses the files and folder in place and cancellation releases the status', () => {
  for (const count of [3, 9]) {
    const {flight, animations, attributes} = scene(count);
    sandbox.flyFiles(flight, false);
    const running = flight.getAnimations();
    assert.ok(running.every(animation => animation.timing.direction === 'reverse'));
    sandbox.flyFiles(flight, true);
    assert.ok(running.every(animation => animation.reversed));
    animations.get('.cmd-lip').oncancel();
    assert.equal(attributes.has('aria-busy'), false);
  }
});

test('choice changes, leaving the scene and reduced motion settle transfers immediately', () => {
  const {flight, animations, attributes, summary} = scene(9);
  const listeners = {};
  let active = true;
  Object.assign(sandbox, {
    CSS: {supports: () => true}, Element: class { animate() {} getAnimations() {} },
    motion: {matches: false, addEventListener(event, fn) { this[event] = fn; }}
  });
  runInNewContext('reduce = motion', sandbox);
  sandbox.initCommands({
    classList: {contains: () => active}, querySelectorAll: () => [flight],
    addEventListener(event, fn) { listeners[event] = fn; }
  });
  summary.click();
  assert.ok(animations.size > 0);
  listeners.change();
  assert.equal(animations.size, 0);
  assert.equal(attributes.has('aria-busy'), false);
  summary.click();
  active = false;
  listeners.scenechange();
  assert.equal(animations.size, 0);
  active = true;
  listeners.scenechange();
  assert.equal(animations.size, 0);
  summary.click();
  sandbox.motion.matches = true;
  sandbox.motion.change();
  summary.click();
  assert.equal(animations.size, 0);
  assert.equal(attributes.has('aria-busy'), false);
});
