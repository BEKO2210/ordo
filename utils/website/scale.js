// SPDX-License-Identifier: GPL-3.0-or-later
// Sample the same animation at 60 Hz in every layout. This checks distances,
// not CPU throughput. Actual wall-clock samples are collected by motion.js.
async () => {
  await document.fonts.ready;
  const find = s => document.querySelector(s);
  function peak(parts, advance, duration) {
    let speed = 0, previous;
    for (let frame = 0; frame <= Math.ceil(duration * .06); frame++) {
      advance(frame * 1000 / 60);
      const bounds = parts.map(el => el.getBoundingClientRect());
      if (previous) bounds.forEach((rect, i) => {
        const last = previous[i];
        const dx = Math.max(Math.abs(last.left-rect.left), Math.abs(last.right-rect.right));
        const dy = Math.max(Math.abs(last.top-rect.top), Math.abs(last.bottom-rect.bottom));
        speed = Math.max(speed, Math.hypot(dx,dy) * 60);
      });
      previous = bounds;
    }
    return Math.round(speed * 10) / 10;
  }
  function animated(scene, selector, name) {
    const parts = [...scene.querySelectorAll(selector)];
    const animations = scene.getAnimations({subtree:true});
    animations.forEach(a => a.pause());
    return peak(parts, t => animations.forEach(a => a.currentTime = t), tempo(name));
  }

  const flight = find('.cmd-jpg .cmd-flight');
  flyFiles(flight, true);
  // The native summary click toggles details after the animation starts.
  flight.closest('.cmd-plan').querySelector('details').open = true;
  const files = animated(flight, '.cmd-files > span,.cmd-lip,.cmd-back', 'flight');
  const box = find('.lockbox');
  box.getBoundingClientRect();
  box.classList.replace('preview', 'sealing');
  const door = animated(box, '.door', 'vault');
  const frame = find('.portrait.live');
  let portrait = 0;
  if (frame) {
    // Let the page's ordinary visibility observers prepare the print.
    const raf = window.requestAnimationFrame.bind(window);
    let queue = [];
    window.requestAnimationFrame = fn => queue.push(fn);
    const top = frame.getBoundingClientRect().top + scrollY;
    scrollTo(0, top - .8 * innerHeight);
    for (let i=0; i<20 && !frame.classList.contains('is-active'); i++) await new Promise(raf);
    const pin = parseFloat(getComputedStyle(frame, '::after').height);
    scrollTo(0, top + pin);
    dispatchEvent(new Event('scroll'));
    const parts = [...frame.querySelectorAll('.frame,.touchpoint,.selection ellipse:first-child,.ruler i')];
    portrait = peak(parts, t => {
      const current = queue;
      queue = [];
      current.forEach(fn => fn(100 + t));
    }, 5000);
    window.requestAnimationFrame = raf;
  }
  return {files, door, portrait};
}
