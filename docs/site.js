// The same file prepares two light masks and a depth plane off the main thread.
let script, reduce;
if (typeof document === 'undefined') {
  self.onmessage = async ({data}) => {
    try {
      // Decoding an HTMLImageElement to a transferable bitmap can block
      // scrolling. Decode the same cached WebPs directly in the worker.
      const images = await Promise.all(data.sources.map(async url => {
        const response = await fetch(url, {mode: 'same-origin', cache: 'only-if-cached'});
        if (!response.ok) throw new Error('Photo not cached');
        return createImageBitmap(await response.blob());
      }));
      await lightLayers(images, data.width);
    } catch {
      // Two real photos still blend when the cache or the GPU is unavailable.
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
      const phone = document.querySelector('.phone-window');
      const next = document.querySelector('.onward .sample');
      if (event === 'pageswap' && next && phone?.getBoundingClientRect().bottom < 0 &&
          next.getBoundingClientRect().top < innerHeight && next.getBoundingClientRect().bottom > 0) {
        next.style.viewTransitionName = 'phone';
        viewTransition.finished.finally(() => next.style.removeProperty('view-transition-name'));
      }
      for (const element of document.querySelectorAll('header, .phone-window')) {
        const box = element.getBoundingClientRect();
        const visible = Math.min(innerHeight, box.bottom) - Math.max(box.top, 0);
        if (visible < .65 * box.height) {
          element.style.viewTransitionName = 'none';
          viewTransition.finished.finally(() => element.style.removeProperty('view-transition-name'));
        }
      }
    });
  }

  // Wake interactive scenes once, just before arrival. Each controls its own
  // finite animation, which may run only while visible in the foreground.
  if (!('IntersectionObserver' in window)) {
    document.querySelectorAll('.frame source, source[data-defer]').forEach(el => el.remove());
  } else {
    if (matchMedia('(prefers-reduced-motion: no-preference) and (min-height: 540px)').matches) {
      document.querySelector('[data-portrait]')?.classList.add('live');
    }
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
    function prepareScenes(entries, nearby) {
      for (const {target, isIntersecting} of entries) {
        // Release the many scroll timelines of the stacks and folder when
        // they are far away. CSS alone still drives both without scripting.
        if (target.matches('.map, .stage')) {
          target.classList.toggle('distant', !isIntersecting);
          continue;
        }
        if (!isIntersecting) continue;
        nearby.unobserve(target);
        target.querySelectorAll('source[data-defer]').forEach(el => el.remove());
        if (target.hasAttribute('data-vault')) initVault(target);
        if (target.hasAttribute('data-portrait')) initPortrait(target);
        if (target.hasAttribute('data-commands')) initCommands(target);
        if (target.hasAttribute('data-tools')) initTools(target);
        if (target.hasAttribute('data-cast')) initCast(target);
        if (target.hasAttribute('data-eq')) initEqualizer(target);
        observer.observe(target);
      }
    }
    const nearby = new IntersectionObserver(prepareScenes, {rootMargin: '320px 0px'});
    document.querySelectorAll('.map, .stage, .photos .pair, [data-vault], [data-commands], [data-tools], [data-cast], [data-eq]').forEach(scene => nearby.observe(scene));
    // Give the worker time to decode both photos before the print opens.
    const portrait = document.querySelector('[data-portrait]');
    if (portrait) new IntersectionObserver(prepareScenes, {rootMargin: '900px 0px'}).observe(portrait);
  }
}

// The opening gesture is just a timer. No camera, biometrics or device APIs.
function initVault(scene) {
  const field = scene.querySelector('.fingerprint');
  const names = scene.querySelector('.documents');
  field.disabled = false;
  let timer, press, closing;
  function cancel() {
    clearTimeout(timer);
    press = null;
    scene.classList.remove('holding');
  }
  function show(open) {
    cancel();
    scene.classList.toggle('unlocked', open);
    field.setAttribute('aria-expanded', open);
    names.setAttribute('aria-hidden', !open);
  }
  // Shut once on arrival. Scrolling back cannot unlock the vault.
  const first = new IntersectionObserver(([entry]) => {
    if (entry.intersectionRatio >= .95) finishPreview();
  }, {threshold: .95});
  function finishPreview() {
    first.disconnect();
    scene.classList.remove('preview');
  }
  if (!reduce.matches) {
    scene.classList.add('preview');
    first.observe(field);
    reduce.addEventListener('change', finishPreview, {once: true});
  }
  function start(id) {
    if (press != null) return;
    finishPreview();
    press = id;
    closing = scene.classList.contains('unlocked');
    if (closing) return;
    scene.classList.add('holding');
    timer = setTimeout(() => show(true), 700);
  }
  function end(id) {
    if (press !== id) return;
    if (closing) show(false);
    else cancel();
  }
  field.addEventListener('pointerdown', e => {
    if (!e.isPrimary || e.button !== 0) return;
    field.setPointerCapture(e.pointerId);
    start(e.pointerId);
  });
  field.addEventListener('pointermove', e => {
    if (press !== e.pointerId) return;
    const r = field.getBoundingClientRect();
    if (Math.hypot(e.clientX - r.left - r.width/2, e.clientY - r.top - r.height/2) > r.width/2) cancel();
  });
  field.addEventListener('pointerup', e => end(e.pointerId));
  field.addEventListener('contextmenu', e => e.preventDefault());
  for (const event of ['pointercancel', 'lostpointercapture', 'blur']) field.addEventListener(event, cancel);
  for (const event of ['keydown', 'keyup']) field.addEventListener(event, e => {
    if (e.key !== ' ' && e.key !== 'Enter') return;
    e.preventDefault();
    if (event === 'keyup') end(e.key);
    else if (!e.repeat) start(e.key);
  });
  // Assistive controls may only emit a synthetic click.
  field.addEventListener('click', e => {
    if (!e.detail) {
      start('click');
      if (closing) end('click');
    }
  });
  scene.addEventListener('scenechange', () => {
    if (!scene.classList.contains('is-active')) show(false);
  });
}

// Two intermediate exposures and a feathered depth plane. Only the time of
// arrival varies per pixel. The colour always lies between the two exports.
async function lightLayers(images, limit) {
  // Only the moving depth plane needs display resolution. The photographs
  // remain full resolution at either endpoint and throughout the reveal.
  const width = Math.min(images[0].width, limit);
  const height = Math.round(width * images[0].height / images[0].width);
  const canvas = new OffscreenCanvas(width, height);
  const gl = canvas.getContext('webgl2', {antialias: false, depth: false});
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
    uniform sampler2D source, result;
    uniform float t;
    in vec2 uv;
    out vec4 pixel;
    float hill(float x, float y, float w, float h) {
      return 1. - smoothstep(0., 1., length((uv-vec2(x,y))/vec2(w,h)));
    }
    void main() {
      vec3 a = texture(source, uv).rgb, b = texture(result, uv).rgb;
      float sun = length((uv-vec2(.19,.328))*vec2(.75,1.));
      float relief = hill(.458,.344,.14,.11) + hill(.57,.318,.074,.13)
                   + hill(.49,.19,.23,.10) + .65*hill(.668,.31,.11,.08);
      float eyes = hill(.445,.281,.11,.058) + hill(.644,.26,.11,.056);
      float luma = dot(b, vec3(.299,.587,.114));
      float depth = smoothstep(.015,.14, dot(abs(b-a),vec3(.333)));
      float order = clamp(.58 + .4*sun - .23*relief - .19*depth - .16*luma + .28*eyes, .30, .70);
      float gain = smoothstep(order-.30,order+.30,t);
      // Soft shoulders and hair recede with the sky. Reflection fragments
      // along the backlit strands and sea use existing pixels from the photo.
      float water = hill(.92,.48,.12,.08) * smoothstep(.47,.67,luma);
      float rim = hill(.18,.33,.13,.28) * smoothstep(.58,.85,luma);
      float face = hill(.545,.30,.37,.45) * (.66+.34*depth);
      if (t > 1.) {
        float alpha = max(face, max(water,rim));
        pixel = vec4(b*alpha, alpha);
      } else {
        // Source-over: the second exposure adds only the remaining light.
        float prior = smoothstep(order-.30,order+.30,t-1./3.);
        pixel = vec4(0.,0.,0., (gain-prior)/max(.001,1.-prior));
      }
    }`);
  gl.linkProgram(program);
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) return;
  gl.useProgram(program);
  gl.uniform1i(gl.getUniformLocation(program, 'result'), 1);
  images.forEach((img, i) => {
    gl.activeTexture(gl.TEXTURE0 + i);
    gl.bindTexture(gl.TEXTURE_2D, gl.createTexture());
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, img);
    img.close();
  });
  function draw(t) {
    gl.uniform1f(gl.getUniformLocation(program, 't'), t);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
  }
  draw(2);
  const depth = canvas.transferToImageBitmap();
  // Only the order map is soft. Let the browser sample the same sharp
  // photograph at every step, right down to the strands against the sky.
  canvas.width = Math.round(width / 3);
  canvas.height = Math.round(height / 3);
  gl.viewport(0, 0, canvas.width, canvas.height);
  const masks = [];
  for (const t of [1/3, 2/3]) {
    draw(t);
    masks.push(new FileReaderSync().readAsDataURL(await canvas.convertToBlob()));
  }
  self.postMessage({depth, masks}, [depth]);
}

// Exact solution of a critically damped unit spring. No frame-rate-dependent
// easing, and no integration of a long pause after switching tabs.
function spring(position, velocity, target, frequency, seconds) {
  const offset = position - target;
  const impulse = velocity + offset * frequency;
  const decay = Math.exp(-frequency * seconds);
  return [target + (offset + impulse * seconds) * decay,
          (velocity - frequency * impulse * seconds) * decay];
}

function initPortrait(scene) {
  scene.classList.add('near');
  const get = selector => scene.querySelector(selector);
  const frame = get('.frame'), after = get('.after'), ruler = get('.ruler');
  const circle = get('.selection'), touch = get('.touchpoint'), roll = get('.album-strip');
  const label = get('.ruler b'), ticks = get('.ruler i');
  const steps = [...scene.querySelectorAll('.recipe li')];
  const motion = matchMedia('(prefers-reduced-motion: no-preference) and (min-height: 540px)');
  const clamp = n => Math.max(0, Math.min(1, n));
  const ease = (n, a, b) => { const x = clamp((n-a)/(b-a)); return x*x*(3-2*x); };
  const decimal = document.documentElement.lang === 'de' ? ',' : '.';
  let layers = [], depth, pending, width, height, travel, start, active;
  let p, v = 0, target, last, raf, idle, settling, manual, drag, held = false;
  let value, amount = 0, step, breath = 0, previousY, press, lastOpen;
  let forward = true, reverseScale = 1, lastGesture;
  // The pin begins at .47/1.47. Reserve most of it for the light, with a
  // minimum time even between the first and last rounded values on the dial.
  const openEnd = .20, lightStart = .40, lightEnd = .94, seconds = 1.84;

  async function prepare() {
    if (!window.Worker || !window.OffscreenCanvas || !window.createImageBitmap || !CSS.supports('mask-size','cover') ||
        location.protocol === 'file:' || !document.createElement('canvas').getContext('bitmaprenderer')) return;
    const images = [get('.before'), after];
    await Promise.all(images.map(img => img.decode()));
    const worker = new Worker(script);
    worker.onmessage = ({data}) => {
      const maps = data.masks.map(url => { const img = new Image(); img.src = url; return img; });
      Promise.all(maps.map(img => img.decode())).then(() => {
        pending = data;
        request();
      }).catch(() => data.depth.close());
    };
    worker.postMessage({sources: images.map(img => img.currentSrc),
      width: Math.round(frame.offsetWidth * Math.min(window.devicePixelRatio || 1, 2))});
  }

  function installLayers() {
    depth = document.createElement('canvas');
    depth.width = pending.depth.width;
    depth.height = pending.depth.height;
    depth.getContext('bitmaprenderer').transferFromImageBitmap(pending.depth);
    depth.setAttribute('aria-hidden', 'true');
    layers = pending.masks.map(url => {
      const layer = document.createElement('span');
      layer.className = 'wash';
      layer.style.backgroundImage = 'url("' + after.currentSrc + '")';
      layer.style.maskImage = 'url("' + url + '")';
      return layer;
    });
    after.parentElement.before(...layers);
    circle.before(depth);
    pending = null;
  }

  function measure() {
    height = frame.offsetHeight;
    width = frame.offsetWidth;
    lastGesture = undefined;
    // The spacer and the sticky inset use the same small viewport units.
    travel = parseFloat(getComputedStyle(scene, '::after').height) || innerHeight * .84;
    const top = parseFloat(getComputedStyle(get('.exposure')).top) || 0;
    start = scene.getBoundingClientRect().top + scrollY + scene.clientTop +
      parseFloat(getComputedStyle(scene).paddingTop) - top - travel * .47;
    travel *= 1.47;
  }

  function request() {
    if (active && !raf) raf = requestAnimationFrame(render);
  }

  function scroll() {
    if (!active || previousY === scrollY) return;
    const raw = clamp((scrollY - start) / travel);
    const down = previousY == null ? forward : scrollY > previousY;
    if (down !== forward) {
      forward = down;
      // When the animation has run ahead during a pause, map the return
      // journey from the displayed frame, not the old scroll position.
      if (!down) reverseScale = (p ?? raw) / (clamp((previousY - start) / travel) || 1);
      settling = false;
      v = 0;
    }
    previousY = scrollY;
    if (manual != null && raw <= .01 && !drag && !held) {
      // Rejoin the return journey at the exposure the visitor actually sees.
      manual = undefined;
      p = lightStart + amount * (lightEnd - lightStart);
      v = 0;
    }
    if (manual != null) return;
    clearTimeout(idle);
    // At rest the print may be ahead of the scroll. Don't pay that distance
    // back when the next swipe continues in the same direction.
    if (p == null) p = raw >= lightEnd ? 1 : Math.min(raw, openEnd);
    if (raw === p && (p === 0 || p === 1)) {
      target = p;
      return;
    }
    if (forward) target = Math.max(p, raw, settling ? target : 0);
    else target = Math.min(p, raw * reverseScale);
    settling = settling && forward && target === 1;
    idle = setTimeout(() => {
      if (!active || manual != null) return;
      if (raw >= openEnd && (forward || p >= openEnd)) target = 1;
      else target = forward && raw > .01 ? openEnd : 0;
      if (!forward && raw) reverseScale = target / raw;
      if ((target-p)*v < 0) v = 0;
      settling = true;
      request();
    }, 140);
    request();
  }

  function render(now) {
    raf = 0;
    if (!active) return;
    const dt = Math.max(0, Math.min(.05, (now - (last || now - 16)) / 1000));
    last = now;
    const interactive = manual != null || held;
    if (!interactive) {
      const rate = settling ? 12 : Math.abs(target-p) > .18 ? 17 : 35;
      const [next, speed] = spring(p, v, target, rate, dt);
      const pace = p < lightStart ? Math.min(lightStart, p + dt) :
        p < lightEnd ? p + dt * (lightEnd-lightStart)/seconds : 1;
      p = p <= target ? Math.min(next, pace, target) : Math.max(next, target);
      v = p === next ? speed : (lightEnd-lightStart)/seconds;
      if ((p >= lightEnd && target === 1) || (Math.abs(p-target) < .00025 && Math.abs(v) < .01)) {
        p = target;
        v = 0;
      } else request();
    }
    const progress = interactive ? 1 : clamp(p);
    const open = ease(progress, .01, openEnd);
    const light = clamp((progress-lightStart)/(lightEnd-lightStart));
    const to = held ? 0 : (manual ?? light);
    const was = amount;
    amount = interactive && !drag ? to + (amount-to)*Math.exp(-dt*24) : to;
    if (Math.abs(to-amount) < .001) amount = to;
    else request();
    if (lastOpen !== open) {
      lastOpen = open;
      const approach = 'translateY(' + (-19*(1-open)) + '%) ';
      frame.style.transform = approach + 'scale(' + (.39 + .61*open) + ')';
      roll.style.transform = approach + 'scale(' + (.39 - .11*open) + ')';
      roll.style.opacity = 1 - ease(open, .12, .9);
    }
    const gesture = Math.max(.205, Math.min(.90, progress));
    if (lastGesture !== gesture) {
      lastGesture = gesture;
      const select = ease(gesture, .235, .315);
      circle.style.opacity = select * (1-ease(gesture,.41,.56));
      circle.style.transform = 'scale(' + (.075 + .925*select) + ')';
      const finger = ease(gesture,.205,.245) * (1-ease(gesture,.78,.90));
      touch.style.opacity = finger;
      const toScale = ease(gesture, .31, lightStart);
      const x = width*.545 + toScale*(-width*.045 + 74 - 160*light) - 48*Math.sin(Math.PI*toScale);
      const y = height*(.30+.7*toScale) + 68*toScale;
      touch.style.transform = `translate3d(${x}px,${y}px,0) scale(${.64 + .36*finger})`;
    }
    // A worker that finishes late joins at the next exact endpoint.
    const install = pending && (amount === 0 || amount === 1);
    if (install) installLayers();
    if (install || value == null || amount !== was) {
      const n = layers.length + 1;
      layers.forEach((layer,i) => { layer.style.opacity = amount === 1 ? 0 : clamp(amount*n-i); });
      after.style.opacity = clamp(amount*n-n+1);
      ticks.style.transform = 'translateX(' + (-160*amount) + 'px)';
    }
    if (was < 1 && amount === 1 && !interactive) breath = now;
    if (depth && breath) {
      const phase = clamp((now-breath)/1350);
      const pulse = interactive || amount < 1 || phase === 1 ? 0 : Math.sin(Math.PI*phase)**2;
      depth.style.opacity = pulse;
      depth.style.transform = !pulse ? 'none' : `translateX(${Math.sin(phase*Math.PI*4)*.35}px) scale(${1+.006*pulse})`;
      if (phase < 1 && !interactive && amount === 1) request();
      else breath = 0;
    }
    const display = (amount*1.6).toFixed(1);
    if (display !== value) {
      value = display;
      label.textContent = (Number(value) ? '+' : '') + value.replace('.', decimal);
      ruler.setAttribute('aria-valuenow', value);
    }
    const current = progress < .235 ? 0 : progress < lightStart ? 1 : 2;
    if (step !== current) {
      step = current;
      steps.forEach((el,i) => el.classList.toggle('lit', step === i));
    }
    // Time spent looking at a still frame does not advance the next gesture.
    if (!raf) last = 0;
  }

  function refresh() {
    active = motion.matches && scene.classList.contains('is-active');
    scene.classList.toggle('live', motion.matches);
    frame.tabIndex = motion.matches ? 0 : -1;
    if (motion.matches) {
      frame.setAttribute('role','button');
      frame.setAttribute('aria-label', frame.dataset.label);
    } else {
      frame.removeAttribute('role');
      frame.removeAttribute('aria-label');
    }
    if (!active) {
      if (depth) depth.style.opacity = 0;
      clearTimeout(press);
      cancelAnimationFrame(raf);
      clearTimeout(idle);
      raf = last = breath = 0;
      held = false;
      drag = undefined;
      if (!document.hidden) {
        p = undefined;
        forward = true;
        settling = false;
        reverseScale = 1;
      }
      v = 0;
      return;
    }
    measure();
    previousY = undefined;
    scroll();
    request();
  }

  function take(n) {
    clearTimeout(idle);
    manual = clamp(n);
    request();
  }
  ruler.addEventListener('pointerdown', e => {
    if (e.button || !e.isPrimary) return;
    ruler.setPointerCapture(e.pointerId);
    drag = {x:e.clientX, amount, moved:false};
  });
  ruler.addEventListener('pointermove', e => {
    if (drag && e.isPrimary && (drag.moved || Math.abs(e.clientX - drag.x) > 3)) {
      drag.moved = true;
      take(drag.amount + (drag.x - e.clientX)/160);
    }
  });
  ruler.addEventListener('pointerup', e => {
    if (drag && !drag.moved && Math.abs(e.clientX - drag.x) <= 3) {
      const rect = ruler.getBoundingClientRect();
      take(drag.amount + (e.clientX-rect.left-rect.width/2)/160);
    }
  });
  ruler.addEventListener('lostpointercapture', () => { drag = null; });
  ruler.addEventListener('keydown', e => {
    const keys = {ArrowLeft:-1, ArrowDown:-1, ArrowRight:1, ArrowUp:1, Home:-16, End:16, PageUp:4, PageDown:-4};
    if (Object.hasOwn(keys,e.key)) {
      e.preventDefault();
      take((manual ?? amount) + keys[e.key]/16);
    }
  });
  function hold() {
    if (!active || held) return;
    held = true;
    request();
  }
  function release() { clearTimeout(press); held = false; request(); }
  frame.addEventListener('pointerdown', e => {
    if (e.isPrimary && !e.button && active && lastOpen === 1) {
      frame.setPointerCapture(e.pointerId);
      // A vertical swipe belongs to the page, including on the pinned photo.
      if (e.pointerType === 'touch') press = setTimeout(hold, 125);
      else hold();
    }
  });
  frame.addEventListener('keydown', e => {
    if (e.key === ' ' || e.key === 'Enter') { e.preventDefault(); hold(); }
  });
  for (const event of ['keyup', 'pointercancel', 'lostpointercapture', 'blur']) frame.addEventListener(event, release);
  frame.addEventListener('contextmenu', e => { if (held) e.preventDefault(); });
  scene.addEventListener('scenechange', refresh);
  motion.addEventListener('change', refresh);
  window.addEventListener('scroll', scroll, {passive: true});
  window.addEventListener('resize', () => { if (active) { measure(); previousY = undefined; scroll(); } });
  scene.querySelectorAll('.frame source').forEach(el => el.remove());
  if (motion.matches) prepare().catch(() => {});
  refresh();
}

// The files and both sides of the folder share a clock. Undo can reverse even
// a half-finished flight. CSS holds the two endpoints without any animation.
function flyFiles(flight, forward) {
  const running = flight.getAnimations({subtree: true});
  if (running.length) {
    running.forEach(animation => animation.reverse());
    return;
  }
  const files = flight.querySelectorAll('.cmd-files > span');
  const info = flight.closest('.cmd-plan').querySelector('.cmd-info');
  const transfer = flight.querySelector('.cmd-transfer');
  const settled = getComputedStyle(transfer).getPropertyValue('--settled');
  info.setAttribute('aria-busy', 'true');
  // Give the leading photo time to clear its row. The next row can launch
  // sooner as it starts on the opposite side of the grid.
  const startTime = i => Math.floor(i / 3) * 880 + i % 3 * 360;
  const travel = 790, last = startTime(files.length - 1) + travel;
  const duration = last + 340;
  const timing = {duration, direction: forward ? 'normal' : 'reverse'};
  const back = [{offset: 0, transform: 'none'}];
  const lip = [{offset: 0, transform: 'none'}, {offset: 310 / duration, transform: 'none', easing: 'ease-in-out'},
    {offset: 670 / duration, transform: 'scale(1.05,.74)'}];
  files.forEach((file, i) => {
    const start = startTime(i);
    const coord = name => Number(file.style.getPropertyValue('--' + name));
    const x = coord('x'), y = coord('y'), apex = coord('apex');
    const dock = coord('dock'), depth = coord('depth');
    const bank = i % 3 - 1;
    // The local coordinates are those of a 40 × 30 print. Percentages
    // preserve its arc when the sheet resizes, without measuring layout.
    const pose = (t, across, height, angle, scale = 1.2) => ({
      offset: (start + t * travel) / duration,
      transform: `translate(${(x+(dock-x)*across)*100/40}%,${height*100/30}%) rotate(${angle}deg) scale(${scale})`
    });
    const up = y - apex, down = depth - apex;
    const takeoff = pose(0, 0, y, 0, 1);
    const landing = pose(1, 1, depth, bank * 12, 1);
    file.animate([
      {...takeoff, offset: 0}, takeoff,
      pose(.12, .005, y-up*.22, -5, 1.1),
      pose(.23, .01, y-up*.76, -8, 1.15),
      pose(.31, .095, apex+up*.04, -9),
      pose(.4, .26, apex, -5),
      pose(.63, .73, apex, 7),
      pose(.72, .87, apex+down*.05, 10),
      pose(.8, .96, apex+down*.24, 10, 1.15),
      pose(.9, .995, apex+down*.72, 6+bank*6, 1.07),
      landing, {...landing, offset: 1}
    ], timing);
    const hit = start + travel;
    back.push({offset: (hit - 100) / duration, transform: 'none', easing: 'ease-in'},
      {offset: hit / duration, transform: `rotate(${bank * 2}deg) scale(1.02,.94)`, easing: 'ease-out'});
    lip.push({offset: (hit - 100) / duration, transform: 'scale(1.05,.74)', easing: 'ease-in'},
      {offset: hit / duration, transform: `rotate(${bank * 2}deg) scale(1.07,.6)`, easing: 'ease-out'});
  });
  back.push({offset: 1, transform: 'none'});
  lip.push({offset: (last + 200) / duration, transform: 'none'}, {offset: 1, transform: 'none'});
  flight.querySelector('.cmd-back').animate(back, timing);
  const cover = flight.querySelector('.cmd-lip').animate(lip, timing);
  transfer.animate([
    {offset: 0, transform: 'none'},
    {offset: (last - 40) / duration, transform: 'none', easing: 'ease-in-out'},
    {offset: 1, transform: settled}
  ], timing);
  flight.querySelector('.cmd-check').animate([
    {offset: 0, opacity: 0}, {offset: (last + 150) / duration, opacity: 0}, {offset: 1, opacity: 1}
  ], timing);
  cover.oncancel = cover.onfinish = () => info.removeAttribute('aria-busy');
}

// Measure the wrapped lines once. Reveal the original text without reflowing
// the sheet or changing the accessible sentence for every keystroke.
function initCommands(scene) {
  if (!CSS.supports('selector(:has(*))')) return;
  const active = () => !reduce.matches && scene.classList.contains('is-active');
  const flights = scene.querySelectorAll('.cmd-flight');
  function cancelFlights() {
    for (const flight of flights) {
      flight.getAnimations?.({subtree: true}).forEach(animation => animation.cancel());
    }
  }
  if (Element.prototype.getAnimations && Element.prototype.animate) {
    for (const flight of flights) {
      const details = flight.closest('.cmd-plan').querySelector('details');
      details.querySelector('summary').addEventListener('click', () => {
        if (!active()) return;
        if (flight.getBoundingClientRect().top < 0) flight.scrollIntoView({block: 'nearest', behavior: 'smooth'});
        flyFiles(flight, !details.open);
      });
    }
  }
  let first = new IntersectionObserver(([entry]) => {
    if (entry.intersectionRatio >= .18) type();
  }, {threshold: .18});
  let stop = () => {};
  function type() {
    stop();
    first?.disconnect();
    first = null;
    if (!active()) return;
    const selected = scene.querySelector('input:checked').value;
    const panel = scene.querySelectorAll('.cmd-case')[selected];
    if (panel.querySelector('details').open) return;
    const text = panel.querySelector('.cmd-sentence span');
    const range = document.createRange();
    range.selectNodeContents(text);
    const lines = [...range.getClientRects()];
    const width = lines.reduce((sum, line) => sum + line.width, 0);
    if (!width) return;
    let delay = 0;
    const covers = lines.map((line, i) => {
      const count = Math.max(1, Math.round(text.textContent.length * line.width / width));
      const cover = document.createElement('span');
      cover.className = 'cmd-tail';
      cover.style.cssText = `top:${100 * i / lines.length}%;height:${100 / lines.length}%;width:${line.width + 1}px;
        --letters:${count};--duration:${count * 21}ms;--delay:${delay}ms`;
      delay += count * 21;
      return cover;
    });
    stop = () => {
      covers.forEach(cover => cover.remove());
      stop = () => {};
    };
    covers.at(-1).addEventListener('animationend', stop, {once: true});
    text.append(...covers);
  }
  function watch() {
    if (active()) {
      first?.observe(scene.querySelector('.cmd-body'));
    } else {
      first?.disconnect();
      stop();
      cancelFlights();
    }
  }
  scene.addEventListener('change', cancelFlights);
  scene.addEventListener('change', type);
  scene.addEventListener('focusin', event => {
    if (event.target.closest('.cmd-plan')) stop();
  });
  scene.addEventListener('scenechange', watch);
  reduce.addEventListener('change', watch);
  watch();
}

// A short queue of round strokes changes from the app's selection tint to
// pixels from the matching Ordo export. The CSS mask limits both to the edit.
function paintBrush(ctx, after, diameter, imageHeight, paint) {
  const {width, height} = ctx.canvas;
  const top = (imageHeight - height) / 2;
  ctx.drawImage(after, 0, -top, width, imageHeight);
  const sand = ctx.createPattern(ctx.canvas, 'no-repeat');
  ctx.clearRect(0, 0, width, height);
  ctx.lineCap = ctx.lineJoin = 'round';
  const duration = 260;
  let strokes = [], path, frame;

  function draw(now, finish = false) {
    if (path) {
      strokes.push({path, start: now});
      path = null;
    }
    for (const stroke of strokes) {
      const t = finish || !paint || reduce.matches ? 1 : Math.min(1, (now - stroke.start) / duration);
      // The tip draws every frame. Repaint older marks only as the sand spreads.
      const step = Math.floor(t * 6);
      if (step === stroke.step) continue;
      stroke.step = step;
      ctx.strokeStyle = t ? sand : '#d9379b8c';
      ctx.lineWidth = diameter * (t ? .35 + .65 * (1 - (1 - t) ** 2) : .86);
      ctx.globalAlpha = t ? t * t : 1;
      ctx.stroke(stroke.path);
    }
    strokes = strokes.filter(s => s.step < 6);
    frame = strokes.length ? requestAnimationFrame(draw) : 0;
  }
  return {
    add(x, y, a, b) {
      path ||= new Path2D();
      path.moveTo(x, y - top);
      // Some engines discard zero-length paths on taps and Space.
      path.lineTo(x === a && y === b ? a + .01 : a, b - top);
      if (!frame) frame = requestAnimationFrame(draw);
    },
    finish() {
      if (!frame) return;
      cancelAnimationFrame(frame);
      draw(0, true);
    },
    reset() {
      cancelAnimationFrame(frame);
      frame = path = null;
      strokes = [];
      ctx.clearRect(0, 0, width, height);
    }
  };
}

// A narrow bevel refracts the edges. At the centre the two halves always
// sample exactly the same coordinates at the same magnification.
function makeGlass(ring, before, after, d, w, h) {
  // Translate the same decoded images behind a fixed aperture. Redrawing
  // both halves and their bevel on a canvas every frame stalled slow CPUs.
  const films = [];
  for (const zoom of [3.7, 4]) {
    const pane = document.createElement('i');
    for (const photo of [before, after]) {
      const half = document.createElement('i'), film = document.createElement('i');
      film.style.width = zoom * 200 * w / d + '%';
      film.style.height = zoom * 100 * h / d + '%';
      film.style.backgroundImage = 'url("' + photo.currentSrc + '")';
      films.push(film);
      half.append(film);
      pane.append(half);
    }
    ring.append(pane);
  }
  return (x, y) => {
    const inset = d / 7.4;
    x = Math.max(inset, Math.min(w - inset, x));
    y = Math.max(inset, Math.min(h - inset, y));
    const offset = 'translate(' + (-100*x/w) + '%,' + (-100*y/h) + '%)';
    for (const film of films) film.style.transform = offset;
  };
}

// The native switch still compares whole photographs without canvas or JS.
function initTools(scene) {
  for (const button of scene.querySelectorAll('.edit-photos button')) {
    const pair = button.closest('[data-edit]');
    const lens = pair.dataset.edit === 'detail';
    const paint = pair.dataset.edit === 'object';
    const [before, after] = pair.querySelectorAll('img');
    const canvas = button.querySelector('canvas');
    if (paint && location.protocol === 'file:') canvas.style.mask = 'none';
    const ctx = canvas?.getContext('2d');
    if (!lens && !ctx) continue;
    const ring = button.querySelector('span');
    // Bound the backing stores to the display and the original export.
    const w = Math.min(Math.max(480, Math.round(Math.min(scene.clientWidth, 598) * devicePixelRatio)),
      after.dataset.width || after.getAttribute('width'));
    const h = Math.round(w * before.getAttribute('height') / before.getAttribute('width'));
    const d = lens ? 2 * Math.round(w * .2) : Math.round(w * .14);
    const startX = w * (lens ? .56 : paint ? .315 : .22);
    const startY = h * (lens ? .25 : paint ? .54 : .145);
    let x = startX, y = startY;
    let frame, brush, glass, reflection;

    function position() {
      frame = 0;
      const offset = (v, max) => (lens ? Math.max(.57, Math.min(max/d - .57, v/d)) : v/d) * 100 - 50;
      ring.style.transform = `translate(${offset(x,w)}%, ${offset(y,h)}%)`;
      if (lens) {
        // Rotate just the highlight. An inherited variable invalidated
        // every clipped image under the glass on each pointer sample.
        reflection.style.transform = `rotate(${reduce.matches ? -18 : 10 - 58 * x / w + 23 * y / h}deg)`;
        glass(x, y);
      }
    }
    function move(a, b, stroke = false, connect = false) {
      a = Math.max(0, Math.min(w, a));
      b = Math.max(0, Math.min(h, b));
      if (stroke) brush.add(connect ? x : a, connect ? y : b, a, b);
      x = a;
      y = b;
      if (!frame) frame = requestAnimationFrame(position);
    }
    function point(e, start) {
      if (!e.isPrimary || (start && e.button !== 0)) return;
      if (start) button.setPointerCapture(e.pointerId);
      const stroke = !lens && (start || (paint && button.hasPointerCapture(e.pointerId)));
      if (!stroke && !lens && !paint) return;
      const box = button.getBoundingClientRect();
      const points = stroke && !start && e.getCoalescedEvents?.();
      for (const p of points?.length ? points : [e]) {
        move(w * (p.clientX - box.left) / box.width, h * (p.clientY - box.top) / box.height, stroke, !start);
      }
    }
    button.addEventListener('pointerdown', e => point(e, true));
    button.addEventListener('pointermove', e => point(e, false));
    button.addEventListener('keydown', e => {
      if (!['ArrowDown', 'ArrowUp', 'ArrowLeft', 'ArrowRight'].includes(e.key)) return;
      e.preventDefault();
      move(x + w * .05 * ((e.key === 'ArrowRight') - (e.key === 'ArrowLeft')),
           y + h * .05 * ((e.key === 'ArrowDown') - (e.key === 'ArrowUp')));
    });
    button.addEventListener('click', e => {
      if (e.detail) return;
      if (lens) move(w / 2, h / 2);
      else move(x, y, true);
    });
    pair.querySelector('input').addEventListener('change', () => {
      brush?.reset();
      if (paint) move(startX, startY);
    });
    // Keep completed edits when the user leaves this tool or the tab.
    function finish() {
      if (frame) { cancelAnimationFrame(frame); position(); }
      brush?.finish();
    }
    scene.addEventListener('scenechange', () => {
      if (!scene.classList.contains('is-active')) finish();
    });
    scene.addEventListener('change', e => {
      if (e.target.name === 'edit-tool') finish();
    });
    function ready() {
      // The JPEG header alone can report a width before drawImage works.
      if (!button.hidden || ![before, after].every(img => img.complete && img.naturalWidth)) return;
      ring.style.setProperty('--diameter', d / w * 100 + '%');
      if (lens) {
        glass = makeGlass(ring, before, after, d, w, h);
        reflection = document.createElement('b');
        ring.append(reflection);
      } else {
        canvas.width = w;
        // Only the centre 40% of the beach contains painted pixels.
        canvas.height = paint ? Math.round(h * .4) : h;
        brush = paintBrush(ctx, after, d, h, paint);
      }
      button.hidden = pair.querySelector('small').hidden = false;
      position();
    }
    before.addEventListener('load', ready);
    after.addEventListener('load', ready);
    ready();
  }
}

// A silent, finite short. One clock for the parallax, dusk and reflected light.
// Only the transport position needs JS updates, at tenths of a second.
function initCast(scene) {
  const find = sel => scene.querySelector(sel);
  const play = find('.play'), osd = find('.osd'), remote = find('.remote');
  const [seek, volume] = scene.querySelectorAll('input');
  if (!play.animate) return;
  const film = [];
  function track(selector, frames) {
    const animation = find(selector).animate(frames, {duration: 12000, fill: 'both'});
    animation.pause();
    film.push(animation);
  }
  track('.feature .lake', {transform: ['scale(1.09) translateX(3%)', 'scale(1.09) translateX(-3%)']});
  track('.feature .pines', {transform: ['scale(1.25) translateX(-8%)', 'scale(1.25) translateX(8%)']});
  track('.feature .sail', {transform: ['translateX(0)', 'translateX(-174%)']});
  track('.feature i', {opacity: [0, .1, 1]});
  track('.spill i', {opacity: [0, .3, 1]});
  let playing = false, intro = [], timer, clock;
  function show(text) {
    clearTimeout(timer);
    osd.textContent = text;
    timer = setTimeout(() => osd.textContent = '', 1250);
  }
  function update() {
    clearInterval(clock);
    const active = scene.classList.contains('is-active');
    const run = playing && active;
    play.setAttribute('aria-pressed', String(playing));
    play.setAttribute('aria-label', playing ? play.dataset.pause : play.dataset.play);
    for (const layer of film) run ? layer.play() : layer.pause();
    if (run) clock = setInterval(() => seek.value = film[0].currentTime / 1000, 100);
  }
  film[0].onfinish = () => {
    seek.value = seek.max;
    playing = false;
    update();
  };
  function position() {
    for (const layer of film) layer.currentTime = seek.value * 1000;
  }
  function endIntro() {
    for (const layer of intro) {
      layer.onfinish = null;
      layer.cancel();
    }
    intro = [];
    remote.style.pointerEvents = '';
  }
  function cast(timeline) {
    endIntro();
    seek.value = 0;
    position();
    playing = false;
    update();
    if (reduce.matches) return;
    // Both screens hold the very same frame until the light fills the TV.
    // Replay uses the document clock so it works without another scroll.
    const timing = timeline
      ? {timeline, rangeStart: 'entry 68%', rangeEnd: 'cover 46%'}
      : {duration: 1680};
    function light(selector, frames) {
      intro.push(find(selector).animate(frames, {...timing, fill: 'both'}));
    }
    light('.mobile-film', {opacity: [1, 1, .9, 0, 0]});
    remote.style.pointerEvents = 'none';
    light('.remote', {opacity: [0, 0, 0, .25, 1]});
    light('.beam', {
      opacity: [0, .5, 1, .18, 0],
      transform: ['scale(.05)', 'scale(.36)', 'scale(1)', 'scale(1)', 'scale(1)']
    });
    light('.feature', {opacity: [0, 0, .54, .96, 1]});
    light('.glow', {
      opacity: [0, 0, 1, .32, 0],
      transform: ['scale(.1)', 'scale(.1)', 'scale(.86)', 'scale(1.7)', 'scale(2)']
    });
    light('.spill', {opacity: [0, 0, .13, .86, 1]});
    light('.handset', {rotate: ['-6deg', '-4deg', '0deg']});
    intro[0].onfinish = () => {
      endIntro();
      playing = true;
      update();
    };
  }
  scene.addEventListener('scenechange', () => {
    if (!scene.classList.contains('is-active')) {
      if (intro[0]?.timeline === document.timeline) endIntro();
      clearTimeout(timer);
      osd.textContent = '';
    }
    update();
  });
  reduce.addEventListener?.('change', () => { endIntro(); playing = false; update(); });
  remote.addEventListener('focusin', endIntro);
  find('.recast').onclick = () => { cast(); if (reduce.matches) show('0:00'); };
  play.onclick = () => {
    endIntro();
    if (+seek.value >= 12) { seek.value = 0; position(); }
    playing = !playing;
    update();
    show(play.dataset[playing ? 'play' : 'pause']);
  };
  seek.oninput = () => {
    endIntro();
    position();
    show('0:' + String(Math.floor(seek.value)).padStart(2, '0'));
  };
  volume.oninput = () => { endIntro(); show(volume.value + ' %'); };
  scene.classList.add('ready');
  if (!reduce.matches && 'ViewTimeline' in window && CSS.supports('animation-range: entry 68% cover 46%')) {
    cast(new ViewTimeline({subject: find('.room')}));
  }
}

// Ten bands. Keep the same phases while changing the amplitude of each
// component, so quiet details can be compared at exactly the same instant.
function initEqualizer(scene) {
  const hz = [31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000];
  const cycles = [2, 3, 4, 6, 8, 11, 16, 23, 31, 40];
  const surface = scene.querySelector('.adjust');
  const curves = scene.querySelectorAll('.curve');
  const paths = scene.querySelectorAll('.waves path');
  const button = scene.querySelector('button');
  const output = scene.querySelector('output');
  const context = window.AudioContext || window.webkitAudioContext;
  let index, gains, band = 0, filters = [], audio, timer, phases;
  function drawWave() {
    // The static presets already include their exact waves. Sample the ten
    // components once on the first edit and reuse them throughout each drag.
    phases ||= Array.from({length: 185}, (_,i) =>
      cycles.map((n,j) => Math.sin(n * i * Math.PI / 92 + j*j)));
    const amps = gains.map(g => 5 * Math.pow(10, g / 20));
    const samples = phases.map(row => {
      let y = 0;
      for (let j = 0; j < 10; j++) y += amps[j] * row[j];
      return y;
    });
    // Boosting several bands at once can otherwise draw over the controls.
    const scale = 47 / Math.max(47, ...samples.map(Math.abs));
    paths[index].setAttribute('d', 'M' + samples.map((y,i) => 3*i + ' ' + Math.round(50 - scale*y)).join(' '));
  }
  function draw() {
    const curve = curves[index];
    const points = curve.querySelector('polyline').points;
    let changed = false;
    curve.querySelectorAll('circle').forEach((dot, i) => {
      const y = 105 - gains[i] * 10;
      if (points[i].y !== y) {
        points[i].y = y;
        dot.setAttribute('cy', y);
        changed = true;
      }
      dot.classList.toggle('selected', band === i);
    });
    if (changed) drawWave();
    const db = gains[band];
    output.textContent = hz[band] + ' Hz · ' + (db > 0 ? '+' : '') + db + ' dB';
    surface.setAttribute('aria-valuenow', db);
    surface.setAttribute('aria-valuetext', output.textContent);
    filters.forEach((f,i) => f.gain.setTargetAtTime(gains[i], audio.currentTime, .02));
  }
  function preset() {
    index = +scene.querySelector(':checked').value;
    gains = curves[index].dataset.gains.split(',').map(Number);
    band = gains.indexOf(Math.max(...gains));
    draw();
  }
  // A second click on the checked preset resets hand-edited gains.
  scene.querySelectorAll('input').forEach(radio => radio.addEventListener('click', preset));
  surface.tabIndex = 0;
  surface.setAttribute('role', 'slider');
  surface.setAttribute('aria-label', surface.dataset.label);
  surface.setAttribute('aria-orientation', 'vertical');
  surface.setAttribute('aria-valuemin', -12);
  surface.setAttribute('aria-valuemax', 12);
  const clamp = value => Math.max(-12, Math.min(12, value));
  surface.onkeydown = e => {
    const move = {ArrowLeft:-1, ArrowRight:1};
    const gain = {ArrowUp:1, ArrowDown:-1, PageUp:3, PageDown:-3, Home:-24, End:24};
    if (e.key in move) band = Math.max(0, Math.min(9, band + move[e.key]));
    else if (e.key in gain) gains[band] = clamp(gains[band] + gain[e.key]);
    else return;
    e.preventDefault();
    draw();
  };
  let press;
  surface.onpointerdown = e => {
    if (e.button || !e.isPrimary) return;
    surface.setPointerCapture(e.pointerId);
    press = {id: e.pointerId, x: e.clientX, y: e.clientY, dragging: false};
  };
  function adjust(e, released) {
    if (!press || press.id !== e.pointerId) return;
    if (!press.dragging) {
      const dx = Math.abs(e.clientX - press.x), dy = Math.abs(e.clientY - press.y);
      if (Math.max(dx, dy) <= 5) {
        if (!released) return;
      } else {
        // A finger moving along the gain axis can still start a page scroll.
        if (e.pointerType === 'touch' || dx >= dy) {
          press = null;
          return;
        }
        press.dragging = true;
      }
    }
    const r = surface.getBoundingClientRect();
    const next = Math.max(0, Math.min(9, Math.round(((press.x-r.left)*552/r.width - 24)/56)));
    const db = clamp(Math.round(14 - 28 * (e.clientY - r.top) / r.height));
    if (released) press = null;
    if (band === next && gains[band] === db) return;
    band = next;
    gains[band] = db;
    draw();
  }
  surface.onpointermove = e => adjust(e, false);
  surface.onpointerup = e => adjust(e, true);
  surface.onpointercancel = surface.onlostpointercapture = e => {
    if (press?.id === e.pointerId) press = null;
  };
  preset();
  scene.classList.add('ready');

  // User-initiated only. A short original plucked figure, no media downloads.
  function stop() {
    clearTimeout(timer);
    filters = [];
    if (audio) audio.close();
    audio = null;
    button.textContent = button.dataset.play;
    button.setAttribute('aria-pressed', false);
  }
  if (!context) button.hidden = true;
  button.onclick = () => {
    if (audio) return stop();
    try {
      audio = new context();
    } catch {
      button.hidden = true;
      return;
    }
    const master = audio.createGain();
    master.gain.value = .055;
    master.connect(audio.destination);
    let next = master;
    filters = hz.map((frequency,i) => {
      const filter = audio.createBiquadFilter();
      filter.type = 'peaking';
      filter.frequency.value = frequency;
      filter.gain.value = gains[i];
      filter.Q.value = 1.4;
      filter.connect(next);
      next = filter;
      return filter;
    });
    [62, 248, 372, 465, 93, 310, 372, 248].forEach((frequency,i) => {
      const t = audio.currentTime + i * .38;
      const osc = audio.createOscillator(), envelope = audio.createGain();
      osc.type = 'sawtooth';
      osc.frequency.value = frequency;
      envelope.gain.setValueAtTime(0,t);
      envelope.gain.linearRampToValueAtTime(1,t+.012);
      envelope.gain.exponentialRampToValueAtTime(.0001,t+1.6);
      osc.connect(envelope).connect(next);
      osc.start(t);
      osc.stop(t+1.6);
    });
    button.textContent = button.dataset.stop;
    button.setAttribute('aria-pressed', true);
    timer = setTimeout(stop, 4300);
  };
  scene.addEventListener('scenechange', () => { if (audio && !scene.classList.contains('is-active')) stop(); });
}
