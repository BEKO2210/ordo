// SPDX-License-Identifier: GPL-3.0-or-later
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {test} from 'node:test';
import {runInNewContext} from 'node:vm';

const read = file => readFileSync(new URL('../../docs/' + file, import.meta.url), 'utf8');
const code = read('site.js');

function element(extra = {}) {
  const events = {};
  const classes = new Set();
  return {
    addEventListener(name, fn) { (events[name] ??= []).push(fn); },
    emit(name) { for (const fn of events[name] ?? []) fn({}); },
    removeEventListener() {},
    classList: {
      contains: key => classes.has(key),
      toggle(key, on) { if (on) classes.add(key); else classes.delete(key); }
    },
    setAttribute() {}, ...extra
  };
}

function browser(reduced = false) {
  const motion = element({matches: reduced});
  const env = {self: {}, motion};
  runInNewContext(code + '\nreduce = motion;', env);
  return env;
}

test('the published wave crosses every point exactly once and stops as it leaves', () => {
  const html = read('tests.html');
  const field = html.split('<div class="dial">')[1].split('</svg>')[0];
  const groups = [...field.matchAll(/<g transform="rotate\((.*?)\)".*?data-rows="(.*?)"><path stroke-dasharray="(.*?)" d="(.*?)"/g)]
    .map(([,angle,rows,dash,d]) => element({
      transform: {baseVal: {getItem: () => ({angle: Number(angle)})}}, dataset: {rows},
      firstElementChild: {getAttribute: key => key === 'd' ? d : dash}
    }));
  const total = html.split('</svg>\n<div><strong>')[1].split('</strong>')[0];
  const env = browser();
  const turns = env.dotAngles(groups);
  assert.equal(turns.length, Number(total.replaceAll('.', '')));
  assert.ok(turns[0] > 0 && turns.at(-1) < 1);
  assert.ok(turns.every((t,i) => !i || turns[i-1] <= t));

  let notify, frame, duration;
  const shade = element({
    getContext: () => ({createConicGradient: () => ({addColorStop() {}}), clearRect() {}, fillRect() {}}),
    remove() { this.removed = true; }
  });
  const svg = element({children:groups, style:{}, after() {}});
  const number = {textContent:total, before() {}, setAttribute() {}};
  const scene = {
    querySelector: key => key.endsWith('svg') ? svg : number,
    querySelectorAll: () => groups.map((_,i) => element({parentElement:element(), checked: !i}))
  };
  Object.assign(env, {
    document: element({documentElement:{lang:'de'}, createElement: tag => tag === 'canvas' ? shade : {}}),
    getComputedStyle: () => ({getPropertyValue: key => read('site.css').split(key + ':')[1].split(';')[0]}),
    performance:{now: () => 0},
    IntersectionObserver: class {
      constructor(fn) { notify = isIntersecting => fn([{isIntersecting,intersectionRatio:1}]); }
      observe() {} disconnect() {}
    },
    requestAnimationFrame(fn) { frame = fn; return 1; },
    cancelAnimationFrame() { frame = null; },
    setTimeout(fn,ms) { duration = ms; }, clearTimeout() {}
  });
  env.initTestField(scene);
  assert.equal(frame, undefined);
  notify(true);
  frame(duration / 2);
  assert.equal(Number(number.textContent.replaceAll('.', '')), turns.filter(x => x <= .5).length);
  notify(false);
  assert.ok(shade.removed);
  assert.equal(number.textContent, total);
  notify(true);
  assert.equal(frame, null);
  const still = browser(true);
  still.initTestField(scene);
  assert.equal(number.textContent, total);
});

function recording(reduced) {
  const env = browser(reduced);
  const button = {hidden:true, dataset:{play:'Play', pause:'Pause'}};
  const steps = [0,1.5,4].map(start => element({dataset:{start}}));
  const video = element({
    closest: () => ({querySelector: () => button, querySelectorAll: () => steps}),
    paused: true, controls: true,
    async play() { this.paused = false; this.emit('play'); },
    pause() { this.paused = true; this.emit('pause'); }
  });
  env.initTestFilm(video);
  return {
    button, video, motion: env.motion,
    visible(on) { video.classList.toggle('is-active', on); video.emit('scenechange'); },
    time(seconds, event = 'timeupdate') {
      video.currentTime = seconds;
      video.emit(event);
      return steps.filter(step => step.classList.contains('done')).length;
    }
  };
}

test('each recording follows its own visibility, user pause and media clock', () => {
  const {video, button, visible, time} = recording(false);
  assert.ok(video.paused && !button.hidden);
  visible(true);
  assert.equal(button.textContent,'Pause');
  assert.equal(time(1.49), 1);
  assert.equal(time(1.5), 2);
  assert.equal(time(5), 3);
  assert.equal(time(.5,'seeked'), 1);
  visible(false);
  assert.ok(video.paused);
  visible(true);
  assert.ok(!video.paused);
  button.onclick();
  visible(false);
  visible(true);
  assert.ok(video.paused);
  assert.equal(button.textContent,'Play');
  button.onclick();
  video.pause();
  video.emit('ended');
  visible(false);
  visible(true);
  assert.ok(video.paused);
});

test('reduced motion waits for a deliberate play and a change of preference pauses', () => {
  const {video, button, visible, motion} = recording(true);
  visible(true);
  assert.ok(video.paused);
  button.onclick();
  assert.ok(!video.paused);
  visible(false);
  visible(true);
  assert.ok(video.paused);
  button.onclick();
  motion.emit('change');
  assert.ok(video.paused);
});
