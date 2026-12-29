// SPDX-License-Identifier: GPL-3.0-or-later
// Browser instrumentation. Only the test driver moves the document.
async ({scene, touch}) => {
  const find = s => document.querySelector(s);
  const fields = {
    cover: ['.stage', '.folio,.note,.snap'],
    storage: ['.map', '.tower svg + svg'],
    plan: ['.commands', '.cmd-sheet,.cmd-jpg .cmd-plan,.cmd-jpg .cmd-tail'],
    flight: ['.cmd-jpg .cmd-flight', '.cmd-files > span,.cmd-lip,.cmd-back,.cmd-check'],
    gallery: ['.photos', '.pair'],
    portrait: ['.portrait', '.frame,.album-strip,.selection ellipse:first-child,.touchpoint,.ruler i,.after'],
    sound: ['.equalizer', '.curve,.waves path'],
    tv: ['.casting', '.feature,.beam,.handset,.glow,.spill,.feature .sail,.feature .pines,.feature .lake'],
    vault: ['.lockbox', '.door,.lockbox > div'],
    subject: ['[data-edit=subject]', '.edit-photos img'],
    cutout: ['[data-edit=cutout]', '.edit-photos > img,.tap-light'],
    auto: ['[data-edit=auto]', '.edit-photos > img'],
    object: ['[data-edit=object]', 'canvas'],
    spots: ['[data-edit=spots]', 'canvas'],
    detail: ['[data-edit=detail]', '.loupe,.loupe i i i'],
    journey: ['.journey', '.art'],
    article: ['.inset', '.inset'],
    next: ['.onward', '.sample']
  };
  const key = scene === 'pass' ? 'portrait' : scene;
  const [selector, moving] = fields[key];
  const edit = selector.startsWith('[data-edit');
  if (edit) find('[name=edit-tool][value=' + scene + ']').click();
  const root = find(selector);
  if (!root) return null;
  await document.fonts.ready;
  const photo = key === 'portrait';
  const action = edit || ['flight','sound'].includes(scene);
  const box = root.getBoundingClientRect();
  const arrival = box.top + scrollY + (photo ? -.88 * innerHeight : (box.height-innerHeight)/2);
  const distance = touch ? 1000 + 1000/140 * 120 : 17*120;
  const initial = Math.max(0, arrival - (photo || action || scene==='cover' ? 0 : distance));
  scrollTo({top: initial, behavior: 'instant'});
  await new Promise(resolve => setTimeout(resolve, scene === 'flight' ? 2100 : 350));
  const parts = root.matches(moving) ? [root] : [...root.querySelectorAll(moving)];
  const names = parts.map(e => e.classList[0] || e.parentNode.classList[0] || e.localName);
  const frames = [];
  let epoch;
  const start = scrollY;
  const time = {cover:1200, storage:4300, plan:3000, flight:4000, gallery:3200,
    portrait:6300, pass:6300, sound:550, tv:3500, vault:4300,
    subject:1500, cutout:2300, auto:2000, object:650, spots:550, detail:1700, journey:2000, article:3200, next:3000}[scene];
  const flick = t => t < 140 ? 1000*t/140 : 1000 + (1000/140)*120*(1-Math.exp(-(t-140)/120));
  let second = false;
  const lens = root.querySelector('.edit-photos button');
  const limits = lens?.getBoundingClientRect();
  function sample(now) {
    epoch ??= now;
    const t = now - epoch;
    if (touch && !action) {
      const n = scene === 'pass' ? Math.min(2, Math.floor(t/1300)) : 0;
      const offset = n*distance + flick(t-1300*n);
      scrollTo({top: start + offset, behavior: 'instant'});
    }
    if (scene === 'detail') {
      // A slow 12% drag across the eye. Include the 4x panes as well as the rim.
      const offset = .06 * (1 - Math.cos(Math.PI * Math.min(1,t/1500)));
      lens.dispatchEvent(new PointerEvent('pointermove', {isPrimary:true,
        clientX:limits.left + limits.width*(.56 + offset), clientY:limits.top + limits.height*.25}));
    }
    const coords = parts.map(el => {
      // Remove common page movement (including the sticky inset). Include
      // scaling and rotation by tracking all four corners of each bounding box.
      const base = photo ? el.closest('.lightbox,.neighbours,.meter') : root.matches(moving) ? root.parentNode : root;
      const origin = base.getBoundingClientRect(), r = el.getBoundingClientRect();
      let opacity = +getComputedStyle(el).opacity;
      if (el.closest('.selection')) opacity *= +getComputedStyle(el.closest('.selection')).opacity;
      return [r.left-origin.left, r.top-origin.top,r.right-origin.left,r.bottom-origin.top,opacity];
    });
    const r = root.getBoundingClientRect();
    let pose = null;
    if (photo) {
      const pin = root.querySelector('.frame').getBoundingClientRect();
      const face = root.querySelector('.selection ellipse').getBoundingClientRect();
      const ruler = root.querySelector('.ruler');
      // The label rounds to tenths. The tick strip travels 160px at full light,
      // regardless of whether the browser uses the two intermediate masks.
      const light = -new DOMMatrixReadOnly(getComputedStyle(ruler.querySelector('i')).transform).m41 / 160;
      pose = [pin.top, pin.bottom, ruler.ariaValueNow, (face.top + face.bottom)/2, light];
    }
    frames.push([t,scrollY,r.top,r.bottom,coords,pose]);
    if (scene === 'cutout' && t >= 1050 && !second) { second = true; find('#tap-2').click(); }
    if (t < time) requestAnimationFrame(sample);
    else window.trace = {scene, names, frames};
  }
  window.trace = null;
  requestAnimationFrame(t => {
    sample(t);
    if (scene === 'object' || scene === 'spots') lens.click();
    if (scene === 'flight') find('.cmd-jpg summary').click();
    if (scene === 'sound') root.querySelectorAll('input')[1].click();
    if (scene === 'cutout') find('#tap-1').click();
    if (scene === 'auto' || scene === 'subject') root.querySelector('input[type=checkbox]').click();
  });
  return action || touch ? 0 : scene === 'pass' ? 38 : scene === 'cover' ? 8 : 17;
}
