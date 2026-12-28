// The same script runs the optional one-shot WebGL pass in a worker.
let script, reduce;
if (typeof document === 'undefined') {
  self.onmessage = async ({data}) => {
    try {
      const images = await Promise.all(data.urls.map(async url => {
        const response = await fetch(url, {mode: 'same-origin', cache: 'only-if-cached'});
        if (!response.ok) throw new Error('No cached photo');
        return createImageBitmap(await response.blob(), {
          resizeWidth: data.width, resizeHeight: Math.round(data.width * 4 / 3)
        });
      }));
      lightMask(images);
    } catch {
      // A cold or disabled cache still gets the two original HTML images.
    } finally { self.close(); }
  };
} else {
  script = document.currentScript.src;
  reduce = matchMedia('(prefers-reduced-motion: reduce)');
  setup();
}

function setup() {
  // Native details handle menus and FAQs, including when scripting is disabled.
  for (const menu of document.querySelectorAll('header details')) {
    const closeOutside = event => {
      if (menu.open && !menu.contains(event.target)) menu.open = false;
    };
    document.addEventListener('click', closeOutside);
    document.addEventListener('focusin', closeOutside);
    menu.addEventListener('keydown', event => {
      if (event.key === 'Escape' && menu.open) {
        menu.open = false;
        menu.querySelector('summary').focus();
      }
    });
    menu.addEventListener('click', event => {
      if (event.target.closest('a')) menu.open = false;
    });
  }

  // Highlight the current section without changing the address or scroll position.
  const contents = document.querySelector('.reading nav');
  if (contents && 'IntersectionObserver' in window) {
    const links = Array.from(contents.querySelectorAll('a'));
    const sections = links.map(a => document.getElementById(a.hash.slice(1)));
    const observer = new IntersectionObserver(() => {
      let current = sections.length - 1;
      while (current >= 0 && sections[current].getBoundingClientRect().top > innerHeight * .35 + 1) current--;
      links.forEach((link, index) => {
        if (current === index) link.setAttribute('aria-current', 'location');
        else link.removeAttribute('aria-current');
      });
    }, {rootMargin: '0px 0px -65% 0px'});
    sections.forEach(section => observer.observe(section));
  }

  // An offscreen phone must never fly over the article during a page change.
  for (const event of ['pageswap', 'pagereveal']) {
    window.addEventListener(event, ({viewTransition}) => {
      if (!viewTransition) return;
      for (const element of document.querySelectorAll('header, .phone-window')) {
        const box = element.getBoundingClientRect();
        if (box.bottom <= 0 || box.top >= innerHeight) {
          element.style.viewTransitionName = 'none';
          viewTransition.finished.finally(() => element.style.removeProperty('view-transition-name'));
        }
      }
    });
  }

  // Wake interactive scenes once, just before arrival. Each controls its own
  // finite animation, which may run only while visible in the foreground.
  if (!('IntersectionObserver' in window)) {
    document.querySelectorAll('.frame source').forEach(el => el.remove());
  } else {
    const visible = new Set();
    function activate(scene) {
      scene.classList.toggle('is-active', visible.has(scene) && !document.hidden);
      scene.dispatchEvent(new Event('scenechange'));
    }
    document.addEventListener('visibilitychange', () => visible.forEach(activate));
    const observer = new IntersectionObserver(entries => {
      for (const {target, isIntersecting} of entries) {
        if (isIntersecting) visible.add(target);
        else visible.delete(target);
        activate(target);
      }
    });
    const nearby = new IntersectionObserver(entries => {
      for (const {target, isIntersecting} of entries) {
        if (!isIntersecting) continue;
        nearby.unobserve(target);
        if (target.hasAttribute('data-portrait')) initPortrait(target);
        if (target.hasAttribute('data-commands')) initCommands(target);
        if (target.hasAttribute('data-tools')) initTools(target);
        observer.observe(target);
      }
    }, {rootMargin: '480px 0px'});
    document.querySelectorAll('[data-portrait], [data-commands], [data-tools]').forEach(scene => nearby.observe(scene));
  }
}

// Only the selected pixels of the real Ordo export cover the original. The
// ellipse uses MATERIAL.md coordinates and a 60% feather, in portrait space.
function lightMask([photo, original]) {
  const canvas = new OffscreenCanvas(photo.width, photo.height);
  const gl = canvas.getContext('webgl2', {antialias: false, depth: false, premultipliedAlpha: false});
  if (!gl) return;
  const program = gl.createProgram();
  function shader(type, source) {
    const part = gl.createShader(type);
    gl.shaderSource(part, '#version 300 es\n' + source);
    gl.compileShader(part);
    gl.attachShader(program, part);
    gl.deleteShader(part);
  }
  shader(gl.VERTEX_SHADER, `
    out vec2 uv;
    void main() {
      vec2 p = vec2(gl_VertexID == 1 ? 2. : 0., gl_VertexID == 2 ? 2. : 0.);
      gl_Position = vec4(p * 2. - 1., 0., 1.);
      uv = vec2(p.x, 1. - p.y);
    }`);
  shader(gl.FRAGMENT_SHADER, `
    precision highp float;
    uniform sampler2D result;
    uniform sampler2D source;
    in vec2 uv;
    out vec4 pixel;
    void main() {
      vec2 pos = (uv - vec2(.545, .30)) * vec2(.75, 1.);
      vec2 local = mat2(.99756, .06976, -.06976, .99756) * pos;
      float radius = length(local / vec2(.235 * .75, .285));
      vec3 color = texture(result, uv).rgb;
      vec3 change = abs(color - texture(source, uv).rgb);
      float detail = smoothstep(.015, .09, dot(change, vec3(.299, .587, .114)));
      float alpha = (1. - smoothstep(.40, 1., radius)) * detail;
      pixel = vec4(color, alpha);
    }`);
  gl.linkProgram(program);
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) return;
  gl.useProgram(program);
  for (const [i, image] of [photo, original].entries()) {
    gl.activeTexture(gl.TEXTURE0 + i);
    gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, image);
  }
  gl.uniform1i(gl.getUniformLocation(program, 'source'), 1);
  gl.drawArrays(gl.TRIANGLES, 0, 3);
  const mask = canvas.transferToImageBitmap();
  self.postMessage(mask, [mask]);
}

// Compute the face layer only once. The browser composites its opacity on
// the view timeline. No GPU readback, scroll listener or JS animation loop.
async function prepareMask(frame) {
  if (!window.OffscreenCanvas || !window.Worker || reduce.matches ||
      !CSS.supports('animation-timeline: view()') || location.protocol === 'file:') return;
  const images = [frame.querySelector('.after'), frame.querySelector('.before')];
  await Promise.all(images.map(img => img.decode()));
  const width = Math.min(540, Math.round(frame.clientWidth * devicePixelRatio));
  if (frame.classList.contains('manual') || reduce.matches) return;
  const worker = new Worker(script);
  worker.onmessage = ({data}) => {
    const canvas = document.createElement('canvas');
    canvas.width = data.width;
    canvas.height = data.height;
    const context = canvas.getContext('bitmaprenderer');
    if (context) {
      context.transferFromImageBitmap(data);
      frame.append(canvas);
    } else data.close();
  };
  worker.postMessage({width, urls: images.map(img => img.currentSrc)});
}

function initPortrait(scene) {
  const frame = scene.querySelector('.frame');
  frame.querySelectorAll('source').forEach(placeholder => placeholder.remove());
  const hold = scene.querySelector('.hold');
  const split = scene.querySelector('.split');
  let start;
  let amount = 84;
  frame.tabIndex = 0;
  frame.setAttribute('role', 'slider');
  frame.setAttribute('aria-label', frame.dataset.label);
  split.hidden = false;
  frame.addEventListener('focus', () => { if (frame.matches(':focus-visible')) takeOver(amount); });
  function compare(value) {
    amount = Math.min(100, Math.max(0, Math.round(value)));
    frame.setAttribute('aria-valuenow', amount);
    frame.setAttribute('aria-valuetext', amount + '%');
    frame.style.setProperty('--edited', amount + '%');
  }
  compare(amount);

  // The unmasked two-image transition remains available without GPU support.
  requestAnimationFrame(() => prepareMask(frame).catch(() => {}));

  function takeOver(value) {
    frame.classList.add('manual');
    compare(value);
  }
  function move(x) {
    const bounds = frame.getBoundingClientRect();
    takeOver((x - bounds.left) * 100 / bounds.width);
  }
  frame.addEventListener('pointerdown', e => {
    if (!e.isPrimary || e.button !== 0) return;
    frame.setPointerCapture(e.pointerId);
    start = {x: e.clientX, y: e.clientY};
    if (e.pointerType === 'mouse') move(start.x);
  });
  frame.addEventListener('pointermove', e => {
    if (!e.isPrimary || !start) return;
    if (!start.drag) {
      const dx = Math.abs(start.x - e.clientX);
      if (dx <= 4 || dx < Math.abs(start.y - e.clientY)) return;
      start.drag = true;
    }
    move(e.clientX);
  });
  frame.addEventListener('pointerup', e => {
    if (e.isPrimary && start != null) move(e.clientX);
  });
  frame.addEventListener('lostpointercapture', () => { start = null; });
  frame.addEventListener('keydown', e => {
    const keys = {ArrowLeft: -2, ArrowDown: -2, ArrowRight: 2, ArrowUp: 2, PageUp: 10, PageDown: -10, Home: -100, End: 100};
    if (Object.hasOwn(keys, e.key)) {
      e.preventDefault();
      takeOver(amount + keys[e.key]);
    }
  });
  split.addEventListener('click', () => takeOver(amount === 50 ? 100 : 50));
  hold.addEventListener('pointerdown', e => {
    hold.setPointerCapture(e.pointerId);
    scene.classList.add('original');
  });
  const restore = () => scene.classList.remove('original');
  for (const event of ['lostpointercapture', 'keyup', 'blur']) hold.addEventListener(event, restore);
  hold.addEventListener('keydown', e => {
    if (e.key === ' ' || e.key === 'Enter') {
      e.preventDefault();
      scene.classList.add('original');
    }
  });
}

// Start once the sentence is in view. Untyped letters keep their space to avoid reflow.
function initCommands(scene) {
  if (!CSS.supports('selector(:has(*))')) return;
  let first = new IntersectionObserver(([entry]) => {
    if (entry.intersectionRatio >= .18) type();
  }, {threshold: .18});
  let stop = () => {};
  function type() {
    stop();
    first?.disconnect();
    first = null;
    if (reduce.matches || !scene.classList.contains('is-active')) return;
    const selected = scene.querySelector('input:checked').value;
    const panel = scene.querySelectorAll('.cmd-case')[selected];
    if (panel.querySelector('details').open) return;
    const line = panel.querySelector('.cmd-sentence span');
    const text = line.textContent;
    const tail = document.createElement('span');
    tail.className = 'cmd-tail';
    line.append(tail);
    let cursor = 0, timer;
    stop = () => {
      clearTimeout(timer);
      line.textContent = text;
      stop = () => {};
    };
    function tick() {
      if (++cursor >= text.length) return stop();
      line.firstChild.data = text.slice(0, cursor);
      tail.textContent = text.slice(cursor);
      timer = setTimeout(tick, text[cursor] === ' ' ? 60 : 26);
    }
    tick();
  }
  function watch() {
    if (!reduce.matches && scene.classList.contains('is-active')) {
      first?.observe(scene.querySelector('.cmd-body'));
    } else {
      first?.disconnect();
      stop();
    }
  }
  scene.addEventListener('change', type);
  scene.addEventListener('focusin', event => {
    if (event.target.closest('.cmd-plan')) stop();
  });
  scene.addEventListener('scenechange', watch);
  reduce.addEventListener('change', watch);
  watch();
}

// Brush and loupe reveal pixels from the phone's export. The native switch
// still compares the complete photographs without canvas or JavaScript.
function initTools(scene) {
  for (const button of scene.querySelectorAll('.edit-photos button')) {
    const pair = button.closest('[data-edit]');
    const lens = pair.dataset.edit === 'detail';
    const [before, after] = pair.querySelectorAll('img');
    const canvas = button.querySelector('canvas');
    if (location.protocol === 'file:') canvas.style.mask = 'none';
    const ctx = canvas.getContext('2d');
    if (!ctx) continue;
    const ring = button.querySelector('span');
    const w = canvas.width = Math.min(1448, after.dataset.width || after.getAttribute('width'));
    const h = canvas.height = Math.round(w * before.getAttribute('height') / before.getAttribute('width'));
    let x = w * (lens ? .59 : .5), y = h * (lens ? .265 : .5);
    const radius = w * (lens ? .18 : .07);

    function draw() {
      if (lens) ctx.clearRect(0, 0, w, h);
      ctx.save();
      ctx.beginPath();
      ctx.arc(x, y, radius, 0, 2 * Math.PI);
      ctx.clip();
      if (lens) {
        ctx.imageSmoothingEnabled = true;
        ctx.imageSmoothingQuality = 'high';
        ctx.translate(-3 * x, -3 * y);
        ctx.scale(4, 4);
        ctx.drawImage(before, 0, 0, w, h);
        ctx.beginPath();
        ctx.rect(x, 0, w, h);
        ctx.clip();
      }
      ctx.drawImage(after, 0, 0, w, h);
      ctx.restore();
      if (lens) {
        ctx.beginPath();
        ctx.arc(x, y, radius, 0, 2 * Math.PI);
        ctx.moveTo(x, y - radius);
        ctx.lineTo(x, y + radius);
        ctx.strokeStyle = 'white';
        ctx.lineWidth = w / 250;
        ctx.stroke();
      }
    }

    function move(a, b) {
      x = Math.max(0, Math.min(w, a));
      y = Math.max(0, Math.min(h, b));
      ring.style.left = x / w * 100 + '%';
      ring.style.top = y / h * 100 + '%';
      if (lens) draw();
    }
    function point(e) {
      const box = button.getBoundingClientRect();
      const a = w * (e.clientX - box.left) / box.width;
      const b = h * (e.clientY - box.top) / box.height;
      if (!lens && e.type === 'pointermove') {
        const steps = Math.ceil(Math.hypot(a-x, b-y) / radius);
        const dx = (a-x)/steps, dy = (b-y)/steps;
        for (let i = 1; i < steps; i++) { x += dx; y += dy; draw(); }
      }
      move(a, b);
      if (!lens) draw();
    }
    button.addEventListener('pointerdown', e => {
      if (!e.isPrimary || e.button !== 0) return;
      button.setPointerCapture(e.pointerId);
      point(e);
    });
    button.addEventListener('pointermove', e => {
      if (e.isPrimary && (lens || (pair.dataset.edit === 'object' && button.hasPointerCapture(e.pointerId)))) point(e);
    });
    button.addEventListener('keydown', e => {
      if (!['ArrowDown', 'ArrowUp', 'ArrowLeft', 'ArrowRight'].includes(e.key)) return;
      e.preventDefault();
      move(x + w * .05 * ((e.key === 'ArrowRight') - (e.key === 'ArrowLeft')),
           y + h * .05 * ((e.key === 'ArrowDown') - (e.key === 'ArrowUp')));
    });
    button.addEventListener('click', e => {
      if (e.detail) return;
      if (lens) { x = w / 2; y = h / 2; }
      draw();
    });
    pair.querySelector('input').addEventListener('change', () => { if (!lens) ctx.clearRect(0, 0, w, h); });
    function ready() {
      if (after.naturalWidth && before.naturalWidth) {
        button.hidden = pair.querySelector('small').hidden = false;
        if (lens) draw();
      }
    }
    before.addEventListener('load', ready);
    after.addEventListener('load', ready);
    ready();
  }
}
