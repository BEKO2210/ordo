// SPDX-License-Identifier: GPL-3.0-or-later
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {test} from 'node:test';
import {runInNewContext} from 'node:vm';

const code = readFileSync(new URL('../../docs/site.js', import.meta.url), 'utf8');
const css = readFileSync(new URL('../../docs/site.css', import.meta.url), 'utf8');

test('a fast scroll hands the next scene its full time after a fresh visibility check', () => {
  const queue = [], log = [];
  const listeners = {addEventListener() {}, removeEventListener() {}};
  const browser = {
    self: {}, motion: {...listeners, matches: false}, setTimeout: fn => fn, clearTimeout() {},
    IntersectionObserver: class {
      constructor(notify) { this.notify = notify; }
      observe(name) { queue.push([name, this.notify]); }
      disconnect() {}
    }
  };
  runInNewContext(code + '\nreduce = motion;', browser);
  browser.document = listeners;
  const watch = name => browser.onArrival(name, 1000,
    () => log.push('start ' + name), () => log.push('end ' + name));
  const enter = name => {
    const [watched, notify] = queue.shift();
    assert.equal(watched, name);
    notify([{isIntersecting:true, intersectionRatio:.3}]);
    return notify;
  };
  const finishTV = watch('tv'), finishVault = watch('vault');
  enter('tv');
  enter('vault');
  assert.deepEqual(log, ['start tv']);
  finishTV();
  assert.deepEqual(log, ['start tv','end tv']);
  const again = enter('vault');
  finishVault();
  again([{isIntersecting:true, intersectionRatio:1}]);
  assert.deepEqual(log, ['start tv','end tv','start vault','end vault']);
});

function example(init, reduced = false) {
  const elements = new Map(), classes = new Set(['is-active']), timers = new Map();
  const events = {addEventListener(key, fn) { this[key] = fn; }};
  const get = selector => {
    if (!elements.has(selector)) elements.set(selector, {
      ...events, dataset: {play: 'Play', pause: 'Pause'},
      setAttribute(key, value) { this[key] = String(value); },
      animate(frames, timing) {
        this.layer = {
          frames, timing, running: true,
          play() { this.running = true; }, pause() { this.running = false; },
          cancel() { this.running = false; this.cancelled = true; }
        };
        return this.layer;
      }
    });
    return elements.get(selector);
  };
  const scene = {
    ...events, querySelector: get,
    querySelectorAll: s => s === '.tower' ? Array(4) : [get('seek'), get('volume')],
    classList: {
      add(...names) { names.forEach(name => classes.add(name)); },
      remove(...names) { names.forEach(name => classes.delete(name)); },
      replace(a,b) { if (classes.delete(a)) classes.add(b); },
      contains: name => classes.has(name),
      toggle(name, on) { if (on) classes.add(name); else classes.delete(name); }
    }
  };
  let enter;
  const sandbox = {
    self: {}, motion: {...events, matches: reduced, removeEventListener() {}},
    getComputedStyle: () => ({getPropertyValue: name => css.split(name + ':')[1].split(';')[0]}),
    IntersectionObserver: class {
      constructor(fn) { enter = () => fn([{isIntersecting: true, intersectionRatio: 1}]); }
      observe() {} disconnect() { enter = () => {}; }
    },
    setTimeout(fn, ms) { timers.set(ms, fn); return ms; },
    clearTimeout(id) { timers.delete(id); },
    setInterval() {}, clearInterval() {}
  };
  runInNewContext(code + '\nreduce = motion;', sandbox);
  sandbox.document = {...events, documentElement: {}, removeEventListener() {}};
  sandbox[init](scene);
  return {scene, classes, get, timers, enter: () => enter()};
}

test('storage reserves one interval per stack and never repeats on re-entry', () => {
  const {classes, enter, timers} = example('initStorage');
  assert.ok(classes.has('raised'));
  enter();
  assert.ok(classes.has('settling'));
  timers.get(4 * 850)();
  enter();
  assert.deepEqual([...classes], ['is-active']);
});

test('holding the fingerprint takes priority over the automatic closing gesture', () => {
  const {classes, get, timers, enter, scene} = example('initVault');
  const field = get('.fingerprint'), space = {key: ' ', preventDefault() {}};
  assert.ok(classes.has('preview'));
  enter();
  assert.ok(classes.has('sealing'));
  field.keydown(space);
  assert.ok(classes.has('holding'));
  assert.ok(!classes.has('sealing'));
  field.keyup(space);
  assert.equal(timers.size, 0);
  field.keydown(space);
  timers.get(700)();
  field.keyup(space);
  assert.equal(field['aria-expanded'], 'true');
  assert.equal(get('.documents')['aria-hidden'], 'false');
  classes.delete('is-active');
  scene.scenechange();
  enter();
  assert.equal(field['aria-expanded'], 'false');
  assert.equal(get('.documents')['aria-hidden'], 'true');
  assert.ok(!classes.has('preview'));
});

test('the TV fades in once and only an explicit replay starts the movie after casting', () => {
  const {classes, get, enter, timers, scene} = example('initCast');
  assert.ok(classes.has('standby'));
  enter();
  const light = get('.feature').layer;
  assert.deepEqual(Array.from(light.frames.opacity), [0,1]);
  assert.equal(light.timing.duration, 1500);
  timers.get(1500)();
  assert.ok(!classes.has('standby') && light.cancelled);
  assert.equal(get('.feature .sail').layer, undefined);
  get('.recast').onclick();
  get('.mobile-film').layer.onfinish();
  const film = get('.feature .sail').layer;
  assert.ok(film.running);
  classes.delete('is-active');
  scene.scenechange();
  classes.add('is-active');
  scene.scenechange();
  assert.ok(!film.running);
  assert.equal(get('.play')['aria-pressed'], 'false');
});

test('TV controls take effect even while the screen lights up', () => {
  const {get, enter, timers} = example('initCast');
  enter();
  get('seek').value = 7;
  get('seek').oninput();
  assert.equal(get('.feature .lake').layer.currentTime, 7000);
  assert.ok(get('.feature').layer.cancelled);
  assert.equal(timers.has(1500), false);
  assert.equal(get('.osd').textContent, '0:07');
});

test('reduced motion leaves controls usable with each scene in its final state', () => {
  assert.ok(!example('initStorage', true).classes.has('raised'));
  assert.ok(!example('initVault', true).classes.has('preview'));
  const {classes, get} = example('initCast', true);
  assert.ok(!classes.has('standby'));
  get('.recast').onclick();
  assert.equal(get('.feature').layer, undefined);
  assert.equal(get('.osd').textContent, '0:00');
});
