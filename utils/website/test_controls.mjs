// SPDX-License-Identifier: GPL-3.0-or-later
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {test} from 'node:test';
import {runInNewContext} from 'node:vm';

const code = readFileSync(new URL('../../docs/site.js', import.meta.url), 'utf8');

test('leaving the brush settles both visible and queued marks without another frame', () => {
  const frames = new Map(), marks = [];
  let id = 0;
  const sandbox = {
    self: {},
    Path2D: class { moveTo() {} lineTo() {} },
    requestAnimationFrame(fn) { frames.set(++id, fn); return id; },
    cancelAnimationFrame(key) { frames.delete(key); }
  };
  runInNewContext(code + '\nreduce = {matches: false}; tempo = () => 250;', sandbox);
  const ctx = {
    canvas: {width: 480, height: 144},
    drawImage() {}, clearRect() {}, createPattern: () => 'photo',
    stroke() { marks.push([this.strokeStyle, this.globalAlpha, this.lineWidth]); }
  };
  const brush = sandbox.paintBrush(ctx, {}, 64, 360, true);
  brush.add(155, 180, 155, 180);
  const first = frames.get(id);
  frames.clear();
  first(100);
  brush.add(155, 180, 170, 175);
  brush.finish();
  assert.equal(frames.size, 0);
  assert.equal(marks.length, 3);
  assert.deepEqual(marks.slice(1), [['photo', 1, 64], ['photo', 1, 64]]);
  brush.add(170, 175, 180, 180);
  brush.reset();
  brush.finish();
  assert.equal(frames.size, 0);
  assert.equal(marks.length, 3);
});

test('Auto shows the original only during a hold, including interrupted key presses', () => {
  const sandbox = {self: {}};
  runInNewContext(code, sandbox);
  const held = new Set();
  const scene = new EventTarget(), button = new EventTarget();
  button.dataset = {};
  button.classList = {add: name => held.add(name), remove: name => held.delete(name)};
  sandbox.initAutoHold(button, scene);
  assert.ok('tracked' in button.dataset);
  const down = key => button.dispatchEvent(Object.assign(new Event('keydown', {cancelable: true}), {key}));
  assert.equal(down('ArrowRight'), true);
  assert.equal(held.size, 0);
  for (const key of [' ', 'Enter']) {
    for (const end of ['keyup', 'blur', 'scenechange']) {
      assert.equal(down(key), false);
      button.dispatchEvent(Object.assign(new Event('keyup'), {key: 'Shift'}));
      assert.ok(held.has('holding'));
      (end === 'scenechange' ? scene : button).dispatchEvent(Object.assign(new Event(end), {key}));
      assert.equal(held.size, 0);
    }
  }
  let captured;
  button.setPointerCapture = id => { captured = id; };
  const press = isPrimary => button.dispatchEvent(Object.assign(new Event('pointerdown'), {isPrimary, pointerId: 7}));
  press(false);
  assert.equal(held.size, 0);
  for (const end of ['pointerup', 'pointercancel', 'lostpointercapture']) {
    press(true);
    assert.equal(captured, 7);
    assert.ok(held.has('holding'));
    button.dispatchEvent(new Event(end));
    assert.equal(held.size, 0);
  }
});

function equalizer() {
  const sandbox = {self: {}, window: {}};
  runInNewContext(code, sandbox);
  const waves = [], dots = [];
  const points = Array.from({length: 10}, () => ({y: 105}));
  const circles = points.map((_, i) => ({
    classList: {toggle() {}}, setAttribute(k,v) { dots.push([i,k,v]); }
  }));
  const curve = {
    dataset: {gains: '0,0,0,0,0,0,0,0,0,0'},
    querySelector: () => ({points}), querySelectorAll: () => circles
  };
  const surface = {
    dataset: {}, setAttribute() {}, setPointerCapture() {}, hasPointerCapture: () => true,
    getBoundingClientRect: () => ({top: 0, left: 0, width: 552, height: 280})
  };
  const radio = {value: '0', addEventListener(k,f) { this[k] = f; }};
  const output = {};
  const scene = {
    classList: {add() {}}, addEventListener() {},
    querySelector: s => ({'.adjust': surface, button: {}, output, ':checked': radio})[s],
    querySelectorAll: s => ({
      '.curve': [curve], '.waves path': [{setAttribute(k,v) { waves.push(v); }}], input: [radio]
    })[s]
  };
  sandbox.initEqualizer(scene);
  return {surface, output, waves, dots, points, radio};
}

test('the equalizer leaves touch swipes to the page and waits for a tap or vertical mouse drag', () => {
  const {surface, output, waves} = equalizer();
  const touch = {isPrimary: true, pointerId: 1, pointerType: 'touch', clientX: 528, clientY: 40};
  surface.onpointerdown(touch);
  assert.equal(output.textContent, '31 Hz · 0 dB');
  surface.onpointermove({...touch, clientY: 52});
  surface.onpointercancel(touch);
  surface.onpointerdown(touch);
  surface.onpointermove({...touch, clientY: 110});
  surface.onpointerup(touch);
  assert.equal(output.textContent, '31 Hz · 0 dB');
  assert.equal(waves.length, 0);
  const css = readFileSync(new URL('../../docs/site.css', import.meta.url), 'utf8');
  assert.match(css, /\.adjust\[role\]\s*\{[^}]*touch-action:\s*pan-y\b/);

  surface.onpointerdown(touch);
  surface.onpointerup(touch);
  assert.equal(output.textContent, '16000 Hz · +10 dB');
  const mouse = {...touch, pointerType: 'mouse', clientX: 24};
  surface.onpointerdown(mouse);
  surface.onpointermove({...mouse, clientY: 42});
  assert.equal(waves.length, 1);
  surface.onpointermove({...mouse, clientX: 100});
  surface.onpointerup({...mouse, clientX: 100});
  assert.equal(waves.length, 1);
  surface.onpointerdown(mouse);
  surface.onpointermove({...mouse, clientY: 70});
  assert.equal(output.textContent, '31 Hz · +7 dB');
  surface.onpointerup({...mouse, clientY: 70});
  surface.onkeydown({key: 'ArrowUp', preventDefault() {}});
  assert.equal(output.textContent, '31 Hz · +8 dB');
});

test('the equalizer reuses its preset until a gain changes and ignores repeat pointer samples', () => {
  const {surface, output, waves, dots, points, radio} = equalizer();
  const mouse = clientY => ({isPrimary: true, pointerId: 1, pointerType: 'mouse', clientX: 528, clientY});
  surface.onpointerdown(mouse(140));
  surface.onpointerup(mouse(140));
  assert.equal(output.textContent, '16000 Hz · 0 dB');
  assert.equal(waves.length, 0);
  surface.onpointerdown(mouse(140));
  for (const clientY of [20, 19, 21, 20]) surface.onpointermove(mouse(clientY));
  surface.onpointerup(mouse(20));
  assert.deepEqual(dots, [[9, 'cy', -15]]);
  assert.equal(waves.length, 1);
  assert.equal(output.textContent, '16000 Hz · +12 dB');
  radio.click();
  assert.equal(points[9].y, 105);
  assert.notEqual(waves[0], waves[1]);
  surface.onpointerdown(mouse(20));
  surface.onpointerup(mouse(20));
  assert.equal(waves[2], waves[0]);
});
