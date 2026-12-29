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

test('the follower brakes before a stop and bounds its speed and acceleration in either direction', () => {
  for (const dt of [8, 16, 33]) {
    let p = 0, speed = 0;
    for (const target of [3200, 0, 970, 100, 3200]) {
      const start = p;
      let time = 0;
      while (p !== target && time < 6000) {
        const [next, v] = sandbox.follow(p, speed, target, dt, 75);
        assert.ok(Math.abs(v) <= 1 && Math.abs(next-p) <= dt+.0001);
        assert.ok(Math.abs(v-speed) <= dt/75 + 1e-8);
        assert.ok(next >= Math.min(p, target) && next <= Math.max(p, target));
        speed = v;
        p = next;
        time += dt;
      }
      assert.equal(p,target);
      assert.equal(speed,0);
      assert.ok(Math.abs(time - Math.abs(target-start) - 75) < dt*2);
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
    innerHeight: 844,
    getComputedStyle: () => ({height:'2950px', top:'120px', paddingTop:'220px',
      getPropertyValue: name => timing[name]}),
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
    scroll(2100 - 844*.82 + (2950 + 844*.82)*part, duration);
  }
  return {element, scroll, advance, scene, frames, moveTo};
}

test('a pause never returns a growing print to the album, even across several swipes', () => {
  const {moveTo, element, advance} = portrait();
  const scale = () => +element('.frame').style.transform.match(/scale\(([^)]+)/)[1];
  moveTo(0, 300);
  assert.equal(scale(), .70);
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
      assert.equal(scale(), direction === 1 ? 1 : .70);
    }
  }
});

test('a 1000px flick with momentum cannot skip a beat at 30, 60 or 120 Hz', () => {
  for (const dt of [8, 16, 33]) {
    const {element, moveTo, scroll, advance} = portrait(undefined, dt);
    moveTo(0, 180);
    const scale = () => +element('.frame').style.transform.match(/scale\(([^)]+)/)[1];
    const stamps = {}, values = new Set();
    for (let t=0; t<5400; t+=dt) {
      const distance = t<140 ? 1000*t/140 : 1000+1000/140*120*(1-Math.exp(-(t-140)/120));
      scroll(2100 - 844*.82 + distance, dt);
      const n = +element('.ruler').attrs['aria-valuenow'];
      assert.ok(!values.size || n >= Math.max(...values));
      values.add(n);
      const circle = +element('.selection').style.opacity;
      if (scale() > .70) stamps.start ??= t;
      if (scale() === 1) stamps.open ??= t;
      if (circle > 0) stamps.circle ??= t;
      if (+element('.touchpoint').style.opacity > 0) stamps.finger ??= t;
      if (element('.selection').style.transform === 'scale(1)') stamps.full ??= t;
      if (circle > .999) stamps.opaque ??= t;
      if (+element('.after').style.opacity > 0) stamps.light ??= t;
      if (+element('.after').style.opacity === 1) stamps.end ??= t;
      if (t > 3600) assert.equal(circle,0);
    }
    const detail = JSON.stringify(stamps);
    assert.ok(stamps.start <= 80 && stamps.open >= 1100 && stamps.open <= 1400, detail);
    assert.equal(stamps.finger, stamps.circle);
    assert.ok(Math.abs(stamps.circle-stamps.start-660) <= 50, detail);
    assert.ok(Math.abs(stamps.light-stamps.start-1000) <= 50, detail);
    assert.ok(stamps.light < stamps.open && stamps.open < stamps.full, detail);
    assert.ok(Math.abs(stamps.full-stamps.circle-900) <= dt+1, detail);
    assert.ok(Math.abs(stamps.full-stamps.opaque) < 70, detail);
    assert.ok(Math.abs(stamps.end-stamps.light-2200) < 100, detail);
    assert.ok(stamps.end-stamps.start >= 3200 && stamps.end-stamps.start <= 3400, detail);
    assert.deepEqual([...values], Array.from({length:17}, (_,i) => i/10));
    moveTo(0, 0);
    advance(5000);
    assert.equal(scale(), .7);
  }
});

test('a pause before selection finishes only the opening and resumes without a jump', () => {
  const {moveTo, element, advance} = portrait();
  moveTo(.15, 0);
  for (let i=0; i<120; i++) {
    advance(16);
    for (const selector of ['.selection', '.touchpoint', '.after']) {
      assert.equal(+element(selector).style.opacity, 0);
    }
  }
  assert.equal(element('.frame').style.transform, 'scale(1)');
  moveTo(.8, 16);
  assert.ok(+element('.selection').style.opacity < .001);
  advance(500);
  assert.ok(+element('.selection').style.opacity > .5);
  assert.ok(+element('.after').style.opacity > 0);
  advance(2500);
  assert.equal(element('.after').style.opacity, 1);
});

test('passing the portrait keeps the same slow take running to completion', () => {
  const {moveTo, element, scene, advance, frames} = portrait();
  moveTo(0, 160);
  moveTo(1, 1350);
  scene.classList.toggle('is-active',false);
  scene.events.scenechange();
  const light = () => +element('.after').style.opacity;
  let previous = light();
  assert.ok(previous > 0 && previous < .1);
  for (let i=0; i<80; i++) {
    advance(16);
    assert.ok(light() >= previous && light() - previous <= 1.5 * 16 / 2200);
    previous = light();
  }
  assert.ok(previous > .75 && previous < .9);
  advance(800);
  assert.equal(element('.after').style.opacity,1);
  assert.equal(frames.size,0);
  scene.classList.toggle('is-active',true);
  scene.events.scenechange();
  advance(32);
  assert.equal(element('.after').style.opacity,1);
});

test('coming back from above lights the portrait without another scroll', () => {
  const {moveTo, element, scene, advance} = portrait();
  moveTo(0, 160);
  moveTo(1, 6000);
  moveTo(.05, 6000);
  assert.equal(element('.after').style.opacity, 0);
  moveTo(0, 16);
  scene.classList.toggle('is-active',false);
  scene.events.scenechange();
  moveTo(.5, 16);
  scene.classList.toggle('is-active',true);
  scene.events.scenechange();
  advance(6000);
  assert.equal(element('.after').style.opacity, 1);
});

test('slow continuous scrolling guides the light in both directions', () => {
  const {element, moveTo} = portrait();
  moveTo(0,160);
  const amount = () => +element('.after').style.opacity;
  for (const direction of [1,-1]) {
    for (let i=0; i<=600; i++) {
      const part = direction > 0 ? i/600 : 1-i/600;
      const prev = amount();
      moveTo(part, 16);
      const x = Math.min(1,Math.max(0,(part*3200-1000)/2200));
      assert.ok(Math.abs(amount()-x*x*(3-2*x)) < .04);
      assert.ok((amount()-prev)*direction >= -1e-6);
    }
    moveTo(direction>0?1:0,100);
  }
});

test('no stop leaves a half-lit photo, pointer or selection, even on reversal', () => {
  const {element, moveTo, frames} = portrait();
  for (const direction of [1,-1]) {
    for (let i=0; i<=20; i++) {
      const part = direction === 1 ? i/20 : 1-i/20;
      moveTo(part, 5500);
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
  scroll(2350, 5500);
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
  moveTo(.85, 5500);
  frame.events.pointerdown({isPrimary: true, pointerType: 'mouse', pointerId: 1});
  advance(600);
  assert.equal(element('.after').style.opacity, 0);
  frame.events.lostpointercapture();
  advance(600);
  assert.equal(element('.after').style.opacity, 1);
  moveTo(.1, 5500);
  assert.equal(element('.after').style.opacity, 0);
});

test('dragging the ruler back to the starting point does not trigger a tap', () => {
  const {moveTo, element, advance} = portrait();
  moveTo(.85, 5500);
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
  moveTo(.85, 5500);
  const dial = element('.ruler');
  dial.events.keydown({key: 'PageDown', preventDefault() {}});
  advance(600);
  assert.equal(dial.attrs['aria-valuenow'], '1.2');
  moveTo(0, 16);
  assert.ok(+dial.attrs['aria-valuenow'] >= 1);
  advance(5000);
  assert.equal(dial.attrs['aria-valuenow'], '0.0');
  assert.match(element('.frame').style.transform, /scale\(0\.7\)/);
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
  advance(6900); // Full exposure followed by the separate depth animation.
  assert.equal(depth.width, 724);
  assert.equal(layers.length, 2);
  for (const layer of layers) {
    assert.equal(layer.style.backgroundImage, 'url("after.webp")');
    assert.equal(layer.style.opacity, 0);
  }
  assert.equal(depth.style.opacity, 0);
  assert.equal(element('.after').style.opacity, 1);
  scroll(0, 5500);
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

test('abrupt target reversals brake without a velocity discontinuity', () => {
  for (const ms of [8, 16, 33]) {
    let p = 0, v = 0;
    for (let i=0; i<500; i++) {
      const goal = i < 50 ? 3200 : i < 52 ? p : i < 100 ? 0 : 3200;
      const [next, speed] = sandbox.follow(p, v, goal, ms, 75);
      assert.ok(Math.abs(speed-v) <= ms/75 + 1e-7);
      assert.ok(next >= 0 && next <= 3200);
      p = next;
      v = speed;
    }
  }
});

test('the dial answers immediately without snapping the growing print to full size', () => {
  const {moveTo, element, advance} = portrait();
  moveTo(.85, 300);
  const scale = () => +element('.frame').style.transform.match(/scale\(([^)]+)/)[1];
  const previous = scale();
  element('.ruler').events.keydown({key:'End',preventDefault(){}});
  advance(16);
  assert.equal(element('.ruler').attrs['aria-valuenow'], '1.6');
  assert.ok(scale() >= previous && scale()-previous < .01);
  advance(1300);
  assert.equal(scale(), 1);
});

test('the shared tempo table owns all CSS motion and the native page owns scrolling', () => {
  assert.doesNotMatch(css, /(?:transition|animation)[^;{}]*?\d+(?:m?s)\b/);
  assert.doesNotMatch(css, /animation-timeline|scroll-snap-type/);
  assert.doesNotMatch(code, /scrollIntoView|scrollTo\(|scrollBy\(|addEventListener\(['"](?:wheel|touchmove)/);
  assert.equal(timing['--tempo-enter'], '850ms');
  assert.equal(timing['--tempo-touch'], '75ms');
});
