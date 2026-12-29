// SPDX-License-Identifier: GPL-3.0-or-later
// Run with node --test utils/website/test_commands.mjs.
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {test} from 'node:test';
import {runInNewContext} from 'node:vm';

const sandbox = {self: {}, getComputedStyle: () => ({getPropertyValue: () => 'scale(1.15)'})};
runInNewContext(readFileSync(new URL('../../docs/site.js', import.meta.url), 'utf8'), sandbox);

function scene(count) {
  const animations = new Map(), attributes = new Map();
  const element = name => ({
    animate(frames, timing) {
      const animation = {frames, timing, reversed: false, reverse() { this.reversed = !this.reversed; }};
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
  const flight = {
    closest: () => ({querySelector: () => ({
      setAttribute: (name, value) => attributes.set(name, value),
      removeAttribute: name => attributes.delete(name)
    })}),
    querySelectorAll: () => files, querySelector: element,
    getAnimations: () => [...animations.values()]
  };
  return {flight, animations, attributes};
}

test('all nine photos take off separately and land before the folder closes', () => {
  const {flight, animations, attributes} = scene(9);
  sandbox.flyFiles(flight, true);
  const lip = animations.get('.cmd-lip');
  let start = -1, landing = -1;
  for (let i = 0; i < 9; i++) {
    const {frames, timing} = animations.get(i);
    assert.deepEqual(timing, lip.timing);
    const lift = frames.findLast(frame => frame.transform === frames[0].transform);
    const drop = frames.find(frame => frame.transform === frames.at(-1).transform);
    const positions = frames.map(({transform}) => {
      const [,x,y] = transform.match(/^translate\(([\d.]+)%,([\d.]+)%\)/);
      return [+x * .4, +y * .3];
    });
    const row = Math.floor(i / 3), col = i % 3;
    assert.deepEqual(positions[0].map(Math.round), [22 + 48*col, 67 + 37*row]);
    assert.deepEqual(positions.at(-1).map(Math.round), [223 + (col-1)*(21-3*row), 83 + 3*row]);
    assert.ok(positions.every(([x,y], k) => y >= 20 && x >= (positions[k-1]?.[0] ?? 0)));
    assert.ok(Math.min(...positions.map(([,y]) => y)) <= 31);
    assert.ok(frames.some(frame => frame.transform.endsWith('scale(1.2)')));
    assert.ok(lift.offset > start && drop.offset > landing);
    assert.ok(lip.frames.some(frame => frame.offset === drop.offset));
    start = lift.offset;
    landing = drop.offset;
  }
  assert.ok(landing < animations.get('.cmd-check').frames.at(-2).offset);
  assert.equal(animations.get('.cmd-transfer').frames.at(-1).transform, 'scale(1.15)');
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

test('typing keeps the sentence intact and removes every line cover after the last line', () => {
  const covers = new Set(), listeners = {};
  const sentence = Object.freeze({textContent: 'Move nine photos', append: (...rows) => rows.forEach(row => covers.add(row))});
  const panel = {querySelector: name => name === 'details' ? {open: false} : sentence};
  Object.assign(sandbox, {
    CSS: {supports: () => true}, Element: class {},
    IntersectionObserver: class {
      constructor(show) { this.show = show; }
      observe() { this.show([{intersectionRatio: 1}]); }
      disconnect() {}
    },
    document: {
      createRange: () => ({selectNodeContents: text => assert.equal(text, sentence),
        getClientRects: () => [{width: 90}, {width: 70}]}),
      createElement: () => ({
        style: {}, remove() { covers.delete(this); },
        addEventListener(event, fn) { this[event] = fn; }
      })
    }
  });
  runInNewContext('reduce = {matches: false, addEventListener() {}}', sandbox);
  sandbox.initCommands({
    classList: {contains: () => true}, querySelector: () => ({value: 0}),
    querySelectorAll: name => name === '.cmd-case' ? [panel] : [],
    addEventListener(event, fn) { listeners[event] = fn; }
  });
  assert.equal(covers.size, 2);
  const [first, last] = covers;
  assert.match(first.style.cssText, /--letters:9;/);
  assert.match(last.style.cssText, /--letters:7;/);
  last.animationend();
  assert.equal(covers.size, 0);
  listeners.change();
  listeners.focusin({target: {closest: () => panel}});
  assert.equal(covers.size, 0);
});
