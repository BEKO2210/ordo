// SPDX-License-Identifier: GPL-3.0-or-later
// Run with node --test utils/website/test_motion.mjs. No DOM package or browser needed.
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {test} from 'node:test';
import {runInNewContext} from 'node:vm';

const code = readFileSync(new URL('../../docs/site.js', import.meta.url), 'utf8');
const sandbox = {self: {}};
runInNewContext(code, sandbox);

test('the spring has the same trajectory at different refresh rates', () => {
  const spring = sandbox.spring;
  for (const [from, to] of [[0, 1], [1, 0], [.35, .875]]) {
    const expected = spring(from, 0, to, 35, .1);
    for (const hz of [30, 60, 90, 120]) {
      let x = from, speed = 0;
      for (let i = 0; i < hz / 10; i++) {
        [x, speed] = spring(x, speed, to, 35, 1/hz);
        assert.ok(x >= Math.min(from, to) && x <= Math.max(from, to));
      }
      assert.ok(Math.abs(x - expected[0]) < 1e-12);
      assert.ok(Math.abs(speed - expected[1]) < 1e-12);
    }
  }
});

// Exercise the production scroll, timeout, hold and slider handlers. Use
// virtual time so every stop includes the same settling interval.
function portrait(setup, frameMs = 16) {
  const elements = new Map(), frames = new Map(), timers = new Map();
  let time = 0, id = 0;
  function element(name) {
    if (!elements.has(name)) {
      const flags = new Set(['is-active']);
      elements.set(name, {
        style: {}, dataset: {}, offsetWidth: 362, offsetHeight: 483,
        events: {}, attrs: {}, clientTop: 0,
        getBoundingClientRect: () => ({top: 2000 - sandbox.scrollY}),
        querySelector: element,
        querySelectorAll: s => s === '.recipe li' ? ['a','b','c'].map(element) : [],
        setAttribute(k,v) { this.attrs[k] = v; },
        addEventListener(k,f) { this.events[k] = f; },
        classList: {
          add: x => flags.add(x), contains: x => flags.has(x),
          toggle: (k,v) => v ? flags.add(k) : flags.delete(k)
        }
      });
    }
    return elements.get(name);
  }
  function advance(ms) {
    for (const end = time + ms; time < end;) {
      time += frameMs;
      for (const [key, timer] of timers) {
        if (time >= timer.end) { timers.delete(key); timer.fn(); }
      }
      const list = [...frames.values()];
      frames.clear();
      list.forEach(f => f(time));
    }
  }
  Object.assign(sandbox, {
    scrollY: 0, window: element('window'), document: {documentElement: {lang:'de'}},
    matchMedia: () => ({matches:true, addEventListener() {}}),
    getComputedStyle: () => ({height:'840px', top:'120px', paddingTop:'220px'}),
    requestAnimationFrame: f => { frames.set(++id, f); return id; },
    cancelAnimationFrame: key => frames.delete(key),
    performance: {now: () => time},
    setTimeout: (fn, delay) => { timers.set(++id, {fn, end:time+delay}); return id; },
    clearTimeout: key => timers.delete(key)
  });
  const scene = element('scene');
  setup?.(element);
  sandbox.initPortrait(scene);
  function scroll(y, duration) {
    sandbox.scrollY = y;
    sandbox.window.events.scroll();
    advance(duration);
  }
  function moveTo(part, duration) {
    scroll(2100 - 840 * .47 + 840 * 1.47 * part, duration);
  }
  return {element, scroll, advance, scene, frames, moveTo};
}

test('a pause never returns a growing print to the album, even across several swipes', () => {
  const {moveTo, element, advance} = portrait();
  const scale = () => +element('.frame').style.transform.match(/scale\(([^)]+)/)[1];
  moveTo(0, 300);
  assert.equal(scale(), .39);
  // Stop before pinning, continue from the same spot, then deliberately turn back.
  for (const [direction, stops] of [[1, [.05,.07,.14,.18]], [-1,[.16,.11,.08,0]], [1,[.12,.28,.31]]]) {
    for (const part of stops) {
      let prev = scale();
      moveTo(part, 0);
      for (let frame=0; frame<96; frame++) {
        advance(16);
        assert.ok((scale()-prev)*direction >= -1e-8, `reversed at ${part}`);
        prev = scale();
      }
      assert.equal(scale(), direction === 1 ? 1 : .39);
    }
  }
});

test('light uses at least 45% of the pin and 1.6 s on the clock, even after a flick', () => {
  for (const dt of [8, 16, 33]) {
    for (const ms of [300, 2400, 6000]) {
      const {element, moveTo} = portrait(undefined, dt);
      moveTo(0, 180);
      const values = new Map();
      for (let t=0; t<=ms+3000; t+=dt) {
        moveTo(Math.min(1, t/ms), dt);
        const n = Number(element('.ruler').attrs['aria-valuenow']);
        if (!values.has(n)) values.set(n, t);
        assert.equal(n, Math.max(...values.keys()));
      }
      assert.deepEqual([...values.keys()], Array.from({length:17}, (_,i) => i/10));
      const duration = values.get(1.6) - values.get(.1);
      assert.ok(duration >= 1600, `only ${duration} ms at ${dt} ms/frame`);
      if (ms === 6000) {
        const pinned = ms / 1.47;
        const inPin = Math.min(ms, values.get(1.6)) - Math.max(ms-pinned, values.get(.1));
        assert.ok(inPin >= pinned * .45);
      }
    }
  }
});

test('no stop leaves a half-lit photo, pointer or selection, even on reversal', () => {
  const {element, moveTo, frames} = portrait();
  for (const direction of [1,-1]) {
    for (let i=0; i<=20; i++) {
      const part = direction === 1 ? i/20 : 1-i/20;
      moveTo(part, 2500);
      assert.ok([0,1].includes(element('.after').style.opacity));
      if (part >= .3) assert.equal(element('.after').style.opacity, 1);
      if (part <= .1) assert.equal(element('.after').style.opacity, 0);
      assert.equal(element('.selection').style.opacity, 0);
      assert.equal(element('.touchpoint').style.opacity, 0);
      assert.equal(frames.size, 0);
    }
  }
});

test('hold restores the chosen exposure and visibility suspends rendering', () => {
  const {element, scroll, advance, scene, frames} = portrait();
  scroll(2350, 2500);
  const key = value => ({key:value, preventDefault() {}});
  const ruler = element('.ruler');
  ruler.events.keydown(key('ArrowLeft'));
  advance(600);
  assert.equal(ruler.attrs['aria-valuenow'], '1.5');
  const frame = element('.frame');
  frame.events.keydown(key(' '));
  advance(600);
  assert.equal(element('.after').style.opacity, 0);
  frame.events.keyup(key(' '));
  advance(600);
  assert.equal(ruler.attrs['aria-valuenow'], '1.5');
  for (const [name, expected] of [['Home',0], ['End',1]]) {
    ruler.events.keydown(key(name));
    advance(600);
    assert.equal(element('.after').style.opacity, expected);
  }
  scene.classList.toggle('is-active',false);
  scene.events.scenechange();
  scroll(0,200);
  assert.equal(frames.size,0);
});

test('releasing the portrait resumes automatic exposure before reaching the gallery', () => {
  const {moveTo, element, advance} = portrait();
  const frame = element('.frame');
  frame.setPointerCapture = () => {};
  moveTo(.85, 2700);
  frame.events.pointerdown({isPrimary: true, pointerType: 'mouse', pointerId: 1});
  advance(600);
  assert.equal(element('.after').style.opacity, 0);
  frame.events.lostpointercapture();
  advance(600);
  assert.equal(element('.after').style.opacity, 1);
  moveTo(.1, 2000);
  assert.equal(element('.after').style.opacity, 0);
});

test('dragging the ruler back to the starting point does not trigger a tap', () => {
  const {moveTo, element, advance} = portrait();
  moveTo(.85, 2700);
  const ruler = element('.ruler');
  ruler.setPointerCapture = () => {};
  ruler.getBoundingClientRect = () => ({left: 0, width: 320});
  const pointer = clientX => ({isPrimary: true, pointerId: 1, clientX});
  ruler.events.pointerdown(pointer(80));
  ruler.events.pointermove(pointer(120));
  advance(16);
  assert.equal(ruler.attrs['aria-valuenow'], '1.2');
  ruler.events.pointermove(pointer(81));
  ruler.events.pointerup(pointer(81));
  ruler.events.lostpointercapture();
  advance(600);
  assert.equal(ruler.attrs['aria-valuenow'], '1.6');
  ruler.events.pointerdown(pointer(80));
  ruler.events.pointerup(pointer(80));
  ruler.events.lostpointercapture();
  advance(600);
  assert.equal(ruler.attrs['aria-valuenow'], '0.8');
});

test('returning to the gallery after using the dial fades from the chosen light', () => {
  const {moveTo, element, advance} = portrait();
  moveTo(.85, 2700);
  const dial = element('.ruler');
  dial.events.keydown({key: 'PageDown', preventDefault() {}});
  advance(600);
  assert.equal(dial.attrs['aria-valuenow'], '1.2');
  moveTo(0, 16);
  assert.ok(+dial.attrs['aria-valuenow'] >= 1);
  advance(1200);
  assert.equal(dial.attrs['aria-valuenow'], '0.0');
  assert.match(element('.frame').style.transform, /scale\(0\.39\)/);
});

test('a late pair of light masks can never cover either original at rest', async () => {
  let layers, depth, worker, width;
  const {element, scroll, advance} = portrait(el => {
    class Worker {
      postMessage(data) { worker = this; width = data.width; }
    }
    Object.assign(sandbox.window, {Worker, OffscreenCanvas: true, createImageBitmap: true, devicePixelRatio: 3});
    Object.assign(sandbox, {
      Worker, CSS: {supports: () => true}, location: {protocol: 'https:'},
      Image: class { async decode() {} }
    });
    sandbox.document.createElement = () => ({
      style: {}, setAttribute() {},
      getContext: () => ({transferFromImageBitmap() {}})
    });
    for (const name of ['.before', '.after']) el(name).decode = async () => {};
    el('.after').currentSrc = 'after.webp';
    el('.after').parentElement = {before(...nodes) { layers = nodes; }};
    el('.selection').before = node => { depth = node; };
  });
  await new Promise(setImmediate);
  scroll(2400, 100);
  assert.equal(width, 2 * element('.frame').offsetWidth);
  worker.onmessage({data: {masks: ['first', 'second'], depth: {width, height:965}}});
  await new Promise(setImmediate);
  advance(3800); // Full exposure followed by the separate depth animation.
  assert.equal(depth.width, 724);
  assert.equal(layers.length, 2);
  for (const layer of layers) {
    assert.equal(layer.style.backgroundImage, 'url("after.webp")');
    assert.equal(layer.style.opacity, 0);
  }
  assert.equal(depth.style.opacity, 0);
  assert.equal(element('.after').style.opacity, 1);
  scroll(0, 3000);
  assert.ok(layers.every(layer => layer.style.opacity === 0));
  assert.equal(element('.after').style.opacity, 0);
});

test('glass keeps both photos aligned, including at the bevel and image boundaries', () => {
  function box() {
    return {style: {}, children: [], append(child) { this.children.push(child); }};
  }
  sandbox.document = {createElement: box};
  const ring = box();
  const move = sandbox.makeGlass(ring, {currentSrc: 'before'}, {currentSrc: 'after'}, 160, 400, 300);
  assert.equal(ring.children.length, 2);
  for (const [pane, zoom] of ring.children.map((v, i) => [v, [3.7,4][i]])) {
    assert.equal(pane.children.length, 2);
    for (const [i,half] of pane.children.entries()) {
      const film = half.children[0].style;
      assert.equal(film.backgroundImage, i ? 'url("after")' : 'url("before")');
      assert.equal(parseFloat(film.width), zoom * 500);
      move(200, 150);
      assert.equal(film.transform, 'translate(-50%,-50%)');
      move(-200, 305);
      const [x,y] = film.transform.match(/-?[\d.]+/g).map(Number);
      assert.ok(x < 0 && y > -100 && y < -90);
    }
  }
});
