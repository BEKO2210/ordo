// SPDX-License-Identifier: GPL-3.0-or-later
// Run with node --test utils/website/test_motion.mjs. No DOM package or browser needed.
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {test} from 'node:test';
import {runInNewContext} from 'node:vm';

const code = readFileSync(new URL('../../docs/site.js', import.meta.url), 'utf8');
const sandbox = {self: {}};
runInNewContext(code, sandbox);

const css = readFileSync(new URL('../../docs/site.css', import.meta.url), 'utf8');
const timing = Object.fromEntries([...css.matchAll(/(--tempo-[\w-]+): (\d+ms)/g)].map(([,k,v]) => [k,v]));

// Feed the real animation clock deterministic frame times and visibility changes.
function portrait(setup, reduced = false) {
  const elements = new Map(), frames = new Map();
  let time = 0, id = 0, observe;
  function element(name) {
    if (!elements.has(name)) {
      const flags = new Set();
      elements.set(name, {
        style: {}, dataset: {}, complete: true, offsetWidth: 362, events: {}, attrs: {},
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
    const end = time + ms;
    do {
      assert.ok(frames.size <= 1);
      const list = [...frames.values()];
      frames.clear();
      list.forEach(f => f(time));
      if (time === end) break;
      time = Math.min(end, time + 16);
    } while (true);
  }
  const doc = element('document'), motion = element('motion'), button = element('.playback');
  button.dataset = {play:'Abspielen', pause:'Anhalten'};
  doc.documentElement = {lang:'de'};
  motion.matches = reduced;
  Object.assign(sandbox, {
    window: element('window'), document: doc, motion,
    IntersectionObserver: class {
      constructor(fn, options) {
        assert.ok(options.threshold.includes(.5));
        observe = ratio => fn([{intersectionRatio:ratio, isIntersecting:ratio > 0}]);
      }
      observe(target) { assert.equal(target, element('.lightbox')); }
    },
    getComputedStyle: () => ({getPropertyValue: name => timing[name]}),
    requestAnimationFrame: f => { frames.set(++id, f); return id; },
    cancelAnimationFrame: key => frames.delete(key),
    clearTimeout
  });
  runInNewContext('reduce = motion', sandbox);
  setup?.(element);
  sandbox.initPortrait(element('scene'));
  return {element, advance, frames, observe, button, motion, doc};
}

test('half the photo starts a continuous 13 second loop with a 2.5 second result', () => {
  const {element, advance, observe, frames} = portrait();
  const light = () => element('.after').style.opacity;
  const step = () => ['a','b','c'].filter(name => element(name).classList.contains('lit'));
  observe(.49);
  advance(3000);
  assert.equal(frames.size,0);
  observe(.5);
  for (let loop = 0; loop < 2; loop++) {
    assert.equal(light(), 0);
    assert.deepEqual(step(), ['a']);
    advance(2800);
    assert.equal(element('.frame').style.transform, 'scale(1)');
    assert.deepEqual(step(), ['b']);
    advance(3600);
    assert.equal(element('.selection').style.opacity, 1);
    assert.deepEqual(step(), ['c']);
    advance(1200);
    assert.equal(light(), .5);
    advance(1200);
    assert.equal(light(), 1);
    assert.equal(element('.ruler b').textContent, '+1,6');
    advance(2500);
    assert.equal(light(), 1);
    advance(850);
    assert.equal(light(), .5);
    advance(850);
  }
});

test('exiting, hiding the tab, pausing and comparing preserve the exact frame', () => {
  const {element, advance, observe, frames, button, doc} = portrait();
  const frame = element('.frame'), after = element('.after');
  observe(1);
  advance(7100);
  for (const [stop, resume] of [
    [() => observe(0), () => observe(.2)],
    [() => { doc.hidden = true; doc.events.visibilitychange(); },
     () => { doc.hidden = false; doc.events.visibilitychange(); }],
    [button.events.click, button.events.click],
    [() => frame.events.keydown({key:' ',preventDefault(){}}), frame.events.keyup]
  ]) {
    const light = after.style.opacity;
    stop();
    assert.equal(frames.size, 0);
    advance(30000);
    resume();
    advance(0);
    assert.equal(after.style.opacity, light);
    advance(100);
    assert.ok(after.style.opacity > light);
  }
  button.events.click();
  observe(0);
  observe(1);
  assert.equal(button.textContent,'Abspielen');
  assert.equal(frames.size,0);
});

test('slow images do not consume playback time and pausing at full light keeps the result', () => {
  const {element, observe, advance, button, frames} = portrait();
  const after = element('.after');
  after.complete = false;
  observe(1);
  advance(7000);
  assert.equal(frames.size,0);
  after.complete = true;
  after.events.load();
  advance(8800);
  button.events.click();
  advance(5000);
  button.events.click();
  advance(2000);
  assert.equal(after.style.opacity, 1);
});

test('reduced motion waits on the finished image for explicit playback', () => {
  const {element, observe, advance, button, motion, frames} = portrait(null, true);
  observe(1);
  advance(20000);
  assert.equal(button.textContent,'Abspielen');
  assert.equal(element('.after').style.opacity,1);
  assert.equal(frames.size,0);
  button.events.click();
  assert.equal(button.textContent,'Anhalten');
  assert.equal(element('.after').style.opacity,0);
  advance(7600);
  assert.equal(element('.after').style.opacity,.5);
  motion.events.change();
  assert.equal(frames.size,0);
  assert.equal(element('.after').style.opacity,1);
});

test('hold restores the chosen exposure and manual adjustment pauses playback', () => {
  const {element, observe, advance, frames} = portrait();
  observe(1);
  advance(9000);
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
  assert.equal(frames.size,0);
});

test('dragging the ruler back to the starting point does not trigger a tap', () => {
  const {observe, element, advance} = portrait();
  observe(1);
  advance(9000);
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

test('a late pair of light masks can never cover either original at rest', async () => {
  let layers, depth, worker, width;
  const {element, observe, advance} = portrait(el => {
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
  observe(1);
  advance(7000);
  assert.equal(width, 2 * element('.frame').offsetWidth);
  worker.onmessage({data: {masks: ['first', 'second'], depth: {width, height:965}}});
  await new Promise(setImmediate);
  advance(3500); // Full exposure followed by the separate depth animation.
  assert.equal(depth.width, 724);
  assert.equal(layers.length, 2);
  for (const layer of layers) {
    assert.equal(layer.style.backgroundImage, 'url("after.webp")');
    assert.equal(layer.style.opacity, 0);
  }
  assert.equal(depth.style.opacity, 0);
  assert.equal(element('.after').style.opacity, 1);
  advance(2500);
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

test('the shared tempo table owns all CSS motion and the native page owns scrolling', () => {
  assert.doesNotMatch(css, /(?:transition|animation)[^;{}]*?\d+(?:m?s)\b/);
  assert.doesNotMatch(code.slice(code.indexOf('function initPortrait'),code.indexOf('function flyFiles')), /scroll/i);
  assert.doesNotMatch(css.slice(css.indexOf('/* Backlight'),css.indexOf('/* Read the size')), /sticky|--pin/);
  assert.doesNotMatch(css, /animation-timeline|scroll-snap-type/);
  const graph = readFileSync(new URL('../../docs/graph/graph.js', import.meta.url), 'utf8');
  assert.doesNotMatch(code + graph, /scrollIntoView|scrollTo\(|scrollBy\(|addEventListener\(['"](?:wheel|touchmove)/);
  assert.equal(timing['--tempo-enter'], '850ms');
  assert.equal(timing['--tempo-touch'], '75ms');
});
