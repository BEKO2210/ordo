// The code graph: dots and lines from graph/data.json, which utils/graph/build.py redraws every day.
export default async function codeGraph(root) {
  const q = s => root.querySelector(s);
  const stage = q('.graph-stage'), canvas = q('canvas'), info = q('.graph-info'), input = q('input');
  const chips = [...root.querySelectorAll('[data-area]')], text = info.dataset;
  const ctx = canvas.getContext('2d'), night = matchMedia('(prefers-color-scheme: dark)');
  let data;
  try {
    const answer = await fetch(root.dataset.graph);
    if (!answer.ok) throw Error(answer.status);
    data = await answer.json();
  } catch {
    info.textContent = text.error;
    return;
  }
  const {files, edges} = data, near = files.map(() => []);
  for (const [a, b] of edges) { near[a].push(b); near[b].push(a); }
  const radius = near.map(n => 1.6 + Math.sqrt(n.length) * .7);
  const label = i => files[i][0].split('/').pop().replace(/\.(kt|java)$/, '');
  const names = new Map();
  files.forEach((_, i) => names.set(label(i), (names.get(label(i)) || 0) + 1));
  // Files with the same name also show their folder.
  const title = i => names.get(label(i)) > 1 ? label(i) + ' (' + files[i][0].split('/').slice(-4, -1).join('/') + ')' : label(i);
  const count = n => n.toLocaleString(document.documentElement.lang);
  const day = new Date(data.changed + 'T12:00').toLocaleDateString(document.documentElement.lang, {dateStyle: 'long'});
  q('.graph-count').textContent = q('.graph-count').dataset.count.replace('{files}', count(files.length))
    .replace('{edges}', count(edges.length)).replace('{date}', day);
  let w, h, fit, zoom = 1, x = 0, y = 0, chosen = -1, area = -1, found = null, colors, ink, line, back, frame = 0;

  const at = i => [w / 2 + (files[i][2] * fit - x) * zoom, h / 2 + (files[i][3] * fit - y) * zoom];
  const size = i => radius[i] * Math.min(3, Math.sqrt(zoom)) * Math.max(.75, Math.min(1.3, Math.min(w, h) / 620));
  function lit(i) {
    if (chosen >= 0) return i === chosen || near[chosen].includes(i);
    return found ? found.has(i) : area < 0 || files[i][1] === area;
  }
  function draw() {
    frame = 0;
    const points = files.map((_, i) => at(i)), on = files.map((_, i) => lit(i));
    const all = chosen < 0 && !found && area < 0;
    ctx.clearRect(0, 0, w, h);
    for (const strong of all ? [false] : [false, true]) {
      ctx.beginPath();
      for (const [a, b] of edges) {
        if ((!all && (chosen >= 0 ? a === chosen || b === chosen : on[a] && on[b])) !== strong) continue;
        ctx.moveTo(...points[a]);
        ctx.lineTo(...points[b]);
      }
      ctx.strokeStyle = strong ? ink : line;
      ctx.globalAlpha = strong ? .45 : all ? .5 : .22;
      ctx.lineWidth = strong ? 1 : .6;
      ctx.stroke();
    }
    for (const strong of [false, true]) files.forEach((file, i) => {
      if (on[i] !== strong) return;
      ctx.globalAlpha = strong ? 1 : .16;
      ctx.fillStyle = colors[file[1]];
      ctx.beginPath();
      ctx.arc(...points[i], size(i) + (i === chosen ? 3 : 0), 0, 7);
      ctx.fill();
    });
    // Names: the chosen file, and the largest dots in view as far as they fit.
    ctx.globalAlpha = 1;
    ctx.font = '500 13px Geologica, sans-serif';
    ctx.textAlign = 'center';
    ctx.lineJoin = 'round';
    const taken = [], order = files.map((_, i) => i).filter(i => on[i])
      .sort((a, b) => (b === chosen) - (a === chosen) || near[b].length - near[a].length);
    for (const i of order.slice(0, 250)) {
      if (taken.length >= Math.min(60, w / 70 * zoom)) break;
      const [px, py] = points[i], top = py - size(i) - 8, half = ctx.measureText(label(i)).width / 2 + 4;
      if (px - half < 0 || px + half > w || top < 14 || py > h) continue;
      if (taken.some(([l, r, t]) => px - half < r && px + half > l && Math.abs(t - top) < 17)) continue;
      taken.push([px - half, px + half, top]);
      ctx.strokeStyle = back;
      ctx.lineWidth = 4;
      ctx.strokeText(label(i), px, top);
      ctx.fillStyle = ink;
      ctx.fillText(label(i), px, top);
    }
  }
  const request = () => { frame ||= requestAnimationFrame(draw); };
  function measure() {
    const style = getComputedStyle(root), dpr = Math.min(3, devicePixelRatio || 1);
    colors = chips.map((_, i) => style.getPropertyValue('--g' + i).trim());
    [ink, line, back] = ['--ink', '--quiet', '--tint'].map(name => style.getPropertyValue(name).trim());
    w = canvas.clientWidth;
    h = canvas.clientHeight;
    canvas.width = w * dpr;
    canvas.height = h * dpr;
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    fit = (Math.min(w, h) / 2 - 18) / 1000;
    request();
  }
  function scale(factor, px = w / 2, py = h / 2) {
    const next = factor ? Math.min(12, Math.max(1, zoom * factor)) : 1;
    x += (px - w / 2) * (1 / zoom - 1 / next);
    y += (py - h / 2) * (1 / zoom - 1 / next);
    zoom = next;
    if (zoom === 1) x = y = 0;
    stage.classList.toggle('near', zoom > 1);
    request();
  }
  const element = (tag, content) => Object.assign(document.createElement(tag), {textContent: content});
  function list(items) {
    const ul = document.createElement('ul');
    for (const i of items) {
      const li = document.createElement('li'), button = element('button', title(i));
      button.type = 'button';
      button.onclick = () => { choose(i, true); info.querySelector('h2').focus({preventScroll: true}); };
      li.append(button);
      ul.append(li);
    }
    return ul;
  }
  const bySize = items => [...items].sort((a, b) => near[b].length - near[a].length);
  function choose(i, move) {
    chosen = i;
    if (i < 0) {
      info.replaceChildren(element('p', text.hint));
    } else {
      const heading = element('h2', title(i)), link = element('a', text.open);
      heading.tabIndex = -1;
      link.href = root.dataset.source + files[i][0];
      info.replaceChildren(heading, element('p', chips[files[i][1]].textContent + ' · ' +
        text.links.replace('{n}', count(near[i].length))), link, list(bySize(near[i])));
      if (move && zoom > 1) [x, y] = [files[i][2] * fit, files[i][3] * fit];
    }
    request();
  }
  function search() {
    const term = input.value.trim().toLowerCase();
    chosen = -1;
    found = term ? new Set(files.map((_, i) => i).filter(i => label(i).toLowerCase().includes(term))) : null;
    if (!found) return choose(-1);
    info.replaceChildren(element('p', found.size ? text.found.replace('{n}', count(found.size)) : text.none),
      list(bySize(found).slice(0, 40)));
    request();
  }
  input.addEventListener('input', search);
  q('form').addEventListener('submit', event => {
    event.preventDefault();
    if (found?.size) choose(bySize(found)[0], true);
  });
  for (const chip of chips) chip.addEventListener('click', () => {
    const i = +chip.dataset.area;
    area = area === i ? -1 : i;
    chips.forEach((other, j) => other.setAttribute('aria-pressed', j === area));
    input.value = '';
    found = null;
    choose(-1);
  });
  for (const button of root.querySelectorAll('[data-zoom]')) button.addEventListener('click', () => scale(+button.dataset.zoom));

  // A finger scrolls the page until the graph is enlarged; then it moves the graph. Two fingers zoom.
  const fingers = new Map();
  let moved = 0;
  canvas.addEventListener('pointerdown', event => {
    if (!fingers.size) moved = 0;
    fingers.set(event.pointerId, [event.offsetX, event.offsetY]);
    canvas.setPointerCapture(event.pointerId);
  });
  canvas.addEventListener('pointermove', event => {
    const old = fingers.get(event.pointerId);
    if (!old) return;
    const other = [...fingers].find(([id]) => id !== event.pointerId)?.[1], spot = [event.offsetX, event.offsetY];
    fingers.set(event.pointerId, spot);
    moved += Math.hypot(spot[0] - old[0], spot[1] - old[1]);
    if (other) {
      const gap = p => Math.max(20, Math.hypot(p[0] - other[0], p[1] - other[1]));
      scale(gap(spot) / gap(old), (spot[0] + other[0]) / 2, (spot[1] + other[1]) / 2);
    } else if (zoom > 1 && moved > 6) {
      x -= (spot[0] - old[0]) / zoom;
      y -= (spot[1] - old[1]) / zoom;
      request();
    }
  });
  for (const type of ['pointerup', 'pointercancel']) canvas.addEventListener(type, event => {
    fingers.delete(event.pointerId);
    if (type === 'pointercancel' || moved > 6 || fingers.size) return;
    let best = -1, limit = 24;
    files.forEach((_, i) => {
      const [px, py] = at(i), gap = Math.hypot(px - event.offsetX, py - event.offsetY) - size(i);
      if (gap < limit && (chosen < 0 || lit(i) || gap < 4)) [best, limit] = [i, gap];
    });
    choose(best);
  });
  new ResizeObserver(measure).observe(canvas);
  night.addEventListener('change', measure);
  measure();
  document.fonts?.ready.then(request);
  choose(-1);
}
