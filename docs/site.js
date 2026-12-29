// The same file prepares two light masks and a depth plane off the main thread.
let script, reduce, currentArrival;
const waiting = new Set();

function tempo(name) {
  return parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--tempo-' + name));
}

function easing(name) {
  return getComputedStyle(document.documentElement).getPropertyValue('--ease-' + name).trim();
}

// A second illustration stays still until the first has left or settled.
// Check visibility again on handover. Never replay a scene that went past.
function onArrival(scene, duration, start, finish) {
  let timer, done = false;
  function skip() {
    if (done) return;
    done = true;
    waiting.delete(resume);
    first.disconnect();
    clearTimeout(timer);
    reduce.removeEventListener('change', skip);
    document.removeEventListener('visibilitychange', skip);
    finish();
    if (currentArrival === skip) {
      currentArrival = null;
      waiting.forEach(wake => wake());
      waiting.clear();
    }
  }
  function resume() {
    if (done) return;
    first.disconnect();
    first.observe(scene);
  }
  const first = new IntersectionObserver(entries => {
    const entry = entries.at(-1);
    if (done) return;
    if (!entry.isIntersecting) {
      if (currentArrival === skip || entry.boundingClientRect.bottom <= 0) skip();
      return;
    }
    if (currentArrival === skip || entry.intersectionRatio < .15) return;
    if (document.hidden) return skip();
    if (currentArrival) {
      waiting.add(resume);
      return;
    }
    currentArrival = skip;
    document.addEventListener('visibilitychange', skip);
    timer = setTimeout(skip, duration);
    start();
  }, {threshold: [0, .15]});
  if (reduce.matches) skip();
  else {
    reduce.addEventListener('change', skip);
    first.observe(scene);
  }
  return skip;
}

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

  initHeader(document.querySelector('header'));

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
        if (!isIntersecting) continue;
        nearby.unobserve(target);
        target.querySelectorAll('source[data-defer]').forEach(el => el.remove());
        if (target.hasAttribute('data-portrait')) initPortrait(target);
        if (target.hasAttribute('data-commands')) initCommands(target);
        if (target.hasAttribute('data-tools')) initTools(target);
        if (target.hasAttribute('data-eq')) initEqualizer(target);
        observer.observe(target);
      }
    }
    const nearby = new IntersectionObserver(prepareScenes, {rootMargin: '320px 0px'});
    // Set the resting poses before a flick can bring them into view.
    document.querySelectorAll('.map').forEach(initStorage);
    document.querySelectorAll('.test-scene').forEach(initTestField);
    for (const film of document.querySelectorAll('.test-films video')) {
      initTestFilm(film);
      observer.observe(film);
    }
    for (const tv of document.querySelectorAll('[data-cast]')) {
      initCast(tv);
      observer.observe(tv);
    }
    for (const vault of document.querySelectorAll('[data-vault]')) {
      initVault(vault);
      observer.observe(vault);
    }
    for (const art of document.querySelectorAll('.pair, .inset, .onward .sample, .cmd-sheet')) {
      art.classList.add('awaiting');
      const finish = onArrival(art, tempo('enter'), () => art.classList.replace('awaiting', 'arriving'),
        () => art.classList.remove('awaiting', 'arriving'));
      art.addEventListener('focusin', finish, {once: true});
      art.addEventListener('pointerdown', finish, {once: true});
    }
    document.querySelectorAll('.photos .pair, [data-commands], [data-tools], [data-eq]').forEach(scene => nearby.observe(scene));
    // Give the worker time to decode both photos before the print opens.
    const portrait = document.querySelector('[data-portrait]');
    if (portrait) new IntersectionObserver(prepareScenes, {rootMargin: '900px 0px'}).observe(portrait);
  }
}

function initStorage(scene) {
  const stacks = scene.querySelectorAll('.tower');
  scene.classList.add('raised');
  onArrival(scene, tempo('enter') * stacks.length,
    () => scene.classList.replace('raised', 'settling'),
    () => scene.classList.remove('raised', 'settling'));
}

// The opening gesture is just a timer. No camera, biometrics or device APIs.
function initVault(scene) {
  const field = scene.querySelector('.fingerprint');
  const names = scene.querySelector('.documents');
  const hold = tempo('hold');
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
  scene.classList.add('preview');
  const finishPreview = onArrival(scene, tempo('vault'),
    () => scene.classList.replace('preview', 'sealing'),
    () => scene.classList.remove('preview', 'sealing'));
  function start(id) {
    if (press != null) return;
    finishPreview();
    scene.classList.add('manual');
    press = id;
    closing = scene.classList.contains('unlocked');
    if (closing) return;
    scene.classList.add('holding');
    timer = setTimeout(() => show(true), hold);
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
  const gl = canvas.getContext('webgl2', {antialias: false, depth: false, failIfMajorPerformanceCaveat: true});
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

// Position is film time in ms. A millisecond of wall time can buy at most
// one millisecond of film. Brake early enough to arrive at rest, including
// when the scroll target changes direction. The beats ease separately.
function follow(position, velocity, target, elapsed, ramp) {
  // A new target can be inside the current braking distance, for example
  // on a reversal. Decelerate first, without an instantaneous velocity reset.
  if (Math.sign(target-position) === Math.sign(velocity) || position === target) {
    const stop = position + velocity * Math.abs(velocity) * ramp / 2;
    if ((stop - target) * velocity > 1e-8) {
      const dt = Math.min(elapsed, Math.abs(velocity)*ramp);
      const next = velocity - Math.sign(velocity) * dt/ramp;
      return [position + (velocity + next)*dt/2, next];
    }
  }
  const direction = Math.sign(target - position) || Math.sign(velocity);
  const distance = Math.abs(target - position);
  const speed = velocity * direction;
  const acceleration = 1 / ramp;
  const dv = acceleration * elapsed;
  // Trapezoidal travel this frame + braking distance after this frame.
  const safe = Math.sqrt(Math.max(0, dv*dv/4 + 2*acceleration*distance - dv*speed)) - dv/2;
  const next = Math.max(speed - dv, Math.min(1, speed + dv, safe));
  if (speed >= 0 && speed <= dv && distance <= dv*elapsed/2) return [target, 0];
  const travel = (speed + next) * elapsed / 2;
  if (travel >= distance && speed >= 0) return [target, 0];
  return [position + direction * travel, direction * next];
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
  let layers = [], shade, depth, pending, width, height, travel, start, active;
  let p, v = 0, target, last, raf, idle, manual, drag, held = false;
  let opening, openSpeed = 0, openTarget, reverseOpen = 1;
  let value, amount = 0, step, breath = 0, previousY, press, lastOpen;
  let forward = true, reverseScale = 1, lastGesture, finishing = false;
  const openEnd = tempo('open'), pause = tempo('breath');
  const selectStart = tempo('select-start'), selectEnd = selectStart + tempo('select');
  const fadeEnd = selectEnd + tempo('circle-fade');
  const lightStart = tempo('light-start'), end = lightStart + tempo('light');
  const ramp = tempo('touch'), reflection = tempo('reflection');

  async function prepare() {
    // A soft patch of the original delays the eyes even without WebGL,
    // a worker or a cached response. Do not fetch a third photograph.
    const before = get('.before');
    if (before.cloneNode && CSS.supports('mask-image', 'radial-gradient(black,transparent)')) {
      shade = before.cloneNode();
      shade.className = 'shade';
      shade.alt = '';
      circle.before(shade);
    }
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
    shade?.remove();
    shade = undefined;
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
    const pin = parseFloat(getComputedStyle(scene, '::after').height);
    const top = parseFloat(getComputedStyle(get('.exposure')).top);
    // Begin opening as the print enters.
    const approach = Math.min(innerHeight * .82, pin * .5);
    start = scene.getBoundingClientRect().top + scrollY + scene.clientTop +
      parseFloat(getComputedStyle(scene).paddingTop) - top - approach;
    travel = pin + approach;
  }

  function request() {
    if ((active || finishing) && !document.hidden && !raf) raf = requestAnimationFrame(render);
  }

  function scroll() {
    // Fractional momentum tails must not defer settling for seconds.
    if (!active || Math.abs(previousY - scrollY) < .1) return;
    const raw = clamp((scrollY - start) / travel);
    const down = previousY == null ? forward : scrollY > previousY;
    if (p == null) opening = p = raw === 1 ? end : 0;
    if (down !== forward) {
      forward = down;
      if (!down) {
        const from = clamp((previousY - start) / travel) || 1;
        reverseScale = p / from;
        reverseOpen = opening / from;
      }
    }
    previousY = scrollY;
    if (manual != null && !raw && !drag && !held) {
      // Invert the light easing before handing the dial back to the film.
      p = lightStart + (end-lightStart) * (.5 - Math.sin(Math.asin(1-2*amount)/3));
      if (opening >= openEnd) {
        opening = Math.max(openEnd, p);
        openSpeed = 0;
      }
      manual = undefined;
      v = 0;
    }
    if (manual != null) return;
    clearTimeout(idle);
    target = forward ? Math.max(p, raw*end) : Math.min(p, raw*reverseScale);
    openTarget = forward ? Math.max(opening, raw*end) : Math.min(opening, raw*reverseOpen);
    if (raw > 0 && raw < 1) {
      idle = setTimeout(() => {
        if (!active || manual != null) return;
        // An early stop finishes the opening alone.
        if (forward) target = raw < .2 && p <= selectStart ? selectStart : end;
        else target = raw < .2 ? 0 : (p < lightStart ? selectStart : end);
        openTarget = target === selectStart ? openEnd : target;
        if (!forward) {
          reverseScale = target / raw;
          reverseOpen = openTarget / raw;
        }
        request();
      }, pause);
    }
    request();
  }

  function render(now) {
    raf = 0;
    if ((!active && !finishing) || document.hidden) return;
    const dt = Math.max(0, Math.min(34, last ? now-last : 1000/60));
    last = now;
    const interactive = manual != null || held;
    if (!interactive && (p !== target || v)) {
      [p,v] = follow(p, v, target, dt, ramp);
      if (p !== target || v) request();
    }
    if ((!interactive || opening < openEnd) && (opening !== openTarget || openSpeed)) {
      [opening,openSpeed] = follow(opening, openSpeed, openTarget, dt, ramp);
      if (opening !== openTarget || openSpeed) request();
    }
    if (!raf) finishing = false;
    const progress = manual != null && opening >= openEnd ? end : p;
    const open = ease(opening, 0, openEnd);
    const light = ease(progress, lightStart, end);
    const to = held ? 0 : (manual ?? light);
    const was = amount;
    amount = to;
    if (lastOpen !== open) {
      lastOpen = open;
      frame.style.transform = 'scale(' + (.70 + .30*open) + ')';
      roll.style.transform = 'translateY(' + (-12*open) + 'px) scale(.78)';
      roll.style.opacity = 1 - ease(open, 0, .58);
    }
    const gesture = Math.max(selectStart, Math.min(end, progress));
    if (lastGesture !== gesture || interactive) {
      lastGesture = gesture;
      const select = ease(gesture, selectStart, selectEnd);
      circle.style.opacity = interactive ? 0 : select * (1-ease(gesture,selectEnd,fadeEnd));
      // Keep the fingertip near the cheek.
      circle.style.transform = 'scale(' + (.64 + .36*select) + ')';
      const finger = ease(select,0,.17) * (1-ease(select,.68,1));
      touch.style.opacity = interactive ? 0 : finger;
      const x = width * (.545 + .158 * select);
      const y = height * (.30 + .19 * select);
      touch.style.transform = `translate3d(${x}px,${y}px,0)`;
    }
    // A worker that finishes late joins at the next exact endpoint.
    const install = pending && (amount === 0 || amount === 1);
    if (install) installLayers();
    if (install || value == null || amount !== was) {
      if (shade) shade.style.opacity = .76 * ease(amount,0,.4) * (1-ease(amount,.48,1));
      const n = layers.length + 1;
      layers.forEach((layer,i) => { layer.style.opacity = amount === 1 ? 0 : clamp(amount*n-i); });
      after.style.opacity = clamp(amount*n-n+1);
      ticks.style.transform = 'translateX(' + (-160*amount) + 'px)';
    }
    if (active && was < 1 && amount === 1 && !interactive) breath = now;
    if (depth && breath) {
      const phase = clamp((now-breath)/reflection);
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
    const current = progress <= selectStart ? 0 : progress < lightStart ? 1 : 2;
    if (step !== current) {
      step = current;
      steps.forEach((el,i) => el.classList.toggle('lit', step === i));
    }
    // Ignore time spent at rest.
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
      clearTimeout(idle);
      cancelAnimationFrame(raf);
      raf = last = breath = 0;
      held = false;
      drag = undefined;
      // Keep lighting the print as it leaves.
      finishing = motion.matches && !document.hidden && manual == null &&
        p != null && p !== end && scrollY >= start + travel;
      if (finishing) { openTarget = target = end; request(); }
      return;
    }
    finishing = false;
    measure();
    // Scrolling while out of view decides the direction as well.
    if (Math.abs(previousY - scrollY) < .1) previousY = undefined;
    scroll();
    request();
  }

  function take(n) {
    clearTimeout(idle);
    // The dial overrides only the light.
    if (opening < openEnd) openTarget = openEnd;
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
  function release() { clearTimeout(press); held = false; lastGesture = undefined; request(); }
  frame.addEventListener('pointerdown', e => {
    if (e.isPrimary && !e.button && active && lastOpen === 1) {
      frame.setPointerCapture(e.pointerId);
      // A vertical swipe belongs to the page, including on the pinned photo.
      if (e.pointerType === 'touch') press = setTimeout(hold, ramp * .75);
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
  const duration = tempo('flight');
  const timing = {duration, direction: forward ? 'normal' : 'reverse'};
  const ease = easing('film');
  files.forEach((file, i) => {
    const coord = name => Number(file.style.getPropertyValue('--' + name));
    const x = coord('x'), y = coord('y'), apex = coord('apex');
    const dock = coord('dock'), depth = coord('depth');
    const bank = i % 3 - 1, row = Math.floor(i / 3);
    // Keep the grid legible at the crest. Each row has its own arc and
    // the outer columns fan out a little before folding behind the lip.
    // Sample in the print's 40 × 30 coordinates, so resizing needs no JS.
    const height = (y + depth) / 2 - apex - row * 24;
    const curve = Array.from({length: 21}, (_, k) => {
      const t = k / 20, arc = 4 * t * (1 - t);
      const left = x + (dock - x) * t + bank * 6 * arc;
      const top = y + (depth - y) * t - height * arc;
      return {offset: t, transform: `translate(${left*100/40}%,${top*100/30}%) rotate(${bank*12*t}deg)`};
    });
    file.animate(curve, {...timing, easing: ease});
  });
  const cover = flight.querySelector('.cmd-lip').animate([
    {transform: 'none', easing: ease},
    {transform: 'translateY(3px)', offset: .62, easing: ease},
    {transform: 'none'}
  ], timing);
  transfer.animate([
    {offset: 0, transform: 'none'},
    {offset: 1 - tempo('enter') / duration, transform: 'none', easing: ease},
    {offset: 1, transform: settled}
  ], timing);
  flight.querySelector('.cmd-check').animate([
    {offset: 0, opacity: 0}, {offset: .84, opacity: 0, easing: ease}, {offset: 1, opacity: 1}
  ], timing);
  cover.oncancel = cover.onfinish = () => info.removeAttribute('aria-busy');
}

function initCommands(scene) {
  if (!CSS.supports('selector(:has(*))') || !Element.prototype.getAnimations || !Element.prototype.animate) return;
  const active = () => !reduce.matches && scene.classList.contains('is-active');
  const flights = scene.querySelectorAll('.cmd-flight');
  function cancelFlights() {
    for (const flight of flights) {
      flight.getAnimations({subtree: true}).forEach(animation => animation.cancel());
    }
  }
  for (const flight of flights) {
    const details = flight.closest('.cmd-plan').querySelector('details');
    details.querySelector('summary').addEventListener('click', () => {
      if (active()) flyFiles(flight, !details.open);
    });
  }
  scene.addEventListener('change', cancelFlights);
  scene.addEventListener('scenechange', () => { if (!active()) cancelFlights(); });
  reduce.addEventListener('change', cancelFlights);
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
  const duration = tempo('breath');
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

// Touch browsers can drop :active during a long press. Track the physical
// hold too, and release it if the gesture turns into a vertical scroll.
function initAutoHold(button, scene) {
  // Some touch browsers keep :active for a while after touchend.
  button.dataset.tracked = '';
  let heldKey;
  const release = () => {
    heldKey = undefined;
    button.classList.remove('holding');
  };
  button.addEventListener('pointerdown', event => {
    if (!event.isPrimary || event.button) return;
    button.setPointerCapture(event.pointerId);
    button.classList.add('holding');
  });
  button.addEventListener('contextmenu', event => event.preventDefault());
  button.addEventListener('keydown', event => {
    if (event.key !== 'Enter' && event.key !== ' ') return;
    event.preventDefault();
    heldKey = event.key;
    button.classList.add('holding');
  });
  button.addEventListener('keyup', event => { if (event.key === heldKey) release(); });
  for (const end of ['pointerup', 'pointercancel', 'lostpointercapture', 'blur']) {
    button.addEventListener(end, release);
  }
  scene.addEventListener('scenechange', release);
}

// The native switches still compare whole photographs without canvas or JS.
function initTools(scene) {
  const hold = scene.querySelector('.edit-hold');
  if (hold) initAutoHold(hold, scene);
  for (const button of scene.querySelectorAll('.edit-photos button[hidden]')) {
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
  const duration = tempo('film'), lightTime = tempo('tv'), displayTime = tempo('osd');
  const ease = easing('film');
  seek.max = duration / 1000;
  function track(selector, frames) {
    const animation = find(selector).animate(frames, {duration, easing: ease, fill: 'both'});
    animation.pause();
    film.push(animation);
  }
  // Keep the landscape flat until Play or seek. The opening fade only
  // needs the still frame, not five composited, paused movie tracks.
  function prepareFilm() {
    if (film.length) return;
    track('.feature .lake', {transform: ['scale(1.09) translateX(3%)', 'scale(1.09) translateX(-3%)']});
    track('.feature .pines', {transform: ['scale(1.25) translateX(-8%)', 'scale(1.25) translateX(8%)']});
    track('.feature .sail', {transform: ['translateX(0)', 'translateX(-174%)']});
    track('.feature i', {opacity: [0, .1, 1]});
    track('.spill i', {opacity: [0, .3, 1]});
    film[0].onfinish = () => {
      seek.value = seek.max;
      playing = false;
      update();
    };
  }
  let playing = false, intro = [], timer, clock;
  function show(text) {
    clearTimeout(timer);
    osd.textContent = text;
    timer = setTimeout(() => osd.textContent = '', displayTime);
  }
  function update() {
    clearInterval(clock);
    const active = scene.classList.contains('is-active');
    const run = playing && active;
    if (run) prepareFilm();
    play.setAttribute('aria-pressed', String(playing));
    play.setAttribute('aria-label', playing ? play.dataset.pause : play.dataset.play);
    for (const layer of film) run ? layer.play() : layer.pause();
    if (run) clock = setInterval(() => seek.value = film[0].currentTime / 1000, seek.step * 1000);
  }
  function position() {
    if (+seek.value) prepareFilm();
    for (const layer of film) layer.currentTime = seek.value * 1000;
  }
  function endIntro() {
    for (const layer of intro) {
      layer.onfinish = null;
      layer.cancel();
    }
    intro = [];
  }
  function cast(replay) {
    endIntro();
    seek.value = 0;
    position();
    playing = false;
    update();
    if (reduce.matches) return;
    // Both screens hold one frame while its light spreads into the room.
    // Keep the phone still so a touch can reach the controls at any time.
    function light(selector, opacity) {
      intro.push(find(selector).animate({opacity}, {duration: lightTime, easing: ease, fill: 'both'}));
    }
    light('.mobile-film', [1, .75, .3, 0, 0]);
    light('.remote', [0, 0, .36, .86, 1]);
    light('.beam', [0, .18, .28, .09, 0]);
    light('.feature', [0, 1]);
    light('.glow', [0, .08, .22, .18, 0]);
    light('.spill', [0, .1, .32, .78, 1]);
    if (replay) intro[0].onfinish = () => {
      endIntro();
      playing = true;
      update();
    };
  }
  scene.classList.add('ready', 'standby');
  const finishPreview = onArrival(scene, lightTime, () => cast(false), () => {
    scene.classList.remove('standby');
    endIntro();
  });
  function interact() {
    finishPreview();
    endIntro();
  }
  scene.addEventListener('scenechange', () => {
    if (!scene.classList.contains('is-active')) {
      playing = false;
      endIntro();
      clearTimeout(timer);
      osd.textContent = '';
    }
    update();
  });
  reduce.addEventListener?.('change', () => { endIntro(); playing = false; update(); });
  remote.addEventListener('focusin', interact);
  find('.recast').onclick = () => { finishPreview(); cast(true); if (reduce.matches) show('0:00'); };
  play.onclick = () => {
    interact();
    if (+seek.value >= +seek.max) { seek.value = 0; position(); }
    playing = !playing;
    update();
    show(play.dataset[playing ? 'play' : 'pause']);
  };
  seek.oninput = () => {
    interact();
    position();
    show('0:' + String(Math.floor(seek.value)).padStart(2, '0'));
  };
  volume.oninput = () => { interact(); show(volume.value + ' %'); };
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

// The angle of every dash centre, in turns clockwise from twelve o'clock.
// Compute once on arrival. The count follows the middle of the soft edge.
function dotAngles(groups) {
  const turns = [];
  for (const group of groups) {
    const start = group.transform.baseVal.getItem(0).angle / 360;
    const dots = group.firstElementChild;
    const pitch = dots.getAttribute('stroke-dasharray').split(' ').reduce((a,b) => a + Number(b), 0);
    const radii = dots.getAttribute('d').matchAll(/M0-(\d+)/g);
    for (const count of group.dataset.rows.split(' ').map(Number)) {
      if (!count) continue;
      const radius = Number(radii.next().value[1]);
      for (let i = 0; i < count; i++) turns.push(start + (i*pitch + .005)/(2*Math.PI*radius));
    }
  }
  return turns.sort((a,b) => a-b);
}

function initTestField(scene) {
  const svg = scene.querySelector('.dial svg');
  const groups = [...svg.children], inputs = [...scene.querySelectorAll('input')];
  const number = scene.querySelector('.dial strong');
  const total = number.textContent;
  function select(index) {
    groups.forEach((g,i) => g.classList.toggle('chosen', i === index));
    inputs.forEach((input,i) => input.parentElement.classList.toggle('peek', i === index));
  }
  const restore = () => select(inputs.findIndex(input => input.checked));
  inputs.forEach((input,i) => {
    input.addEventListener('change', restore);
    input.addEventListener('focus', restore);
    groups[i].addEventListener('click', () => input.click());
    for (const target of [groups[i], input.parentElement]) {
      target.addEventListener('pointerenter', e => { if (e.pointerType !== 'touch') select(i); });
      target.addEventListener('pointerleave', restore);
    }
  });
  restore();
  if (reduce.matches) return;
  const format = new Intl.NumberFormat(document.documentElement.lang);
  const duration = tempo('tests');
  let frame;
  // Shade the stationary SVG through a small, soft layer. Masking the
  // paths themselves rasterised thousands of dashes again on every frame.
  const shade = document.createElement('canvas');
  shade.width = shade.height = 128;
  const ctx = shade.getContext('2d');
  if (!ctx?.createConicGradient) return;
  shade.setAttribute('aria-hidden', 'true');
  number.setAttribute('aria-hidden', 'true');
  const fixed = document.createElement('span');
  fixed.className = 'total';
  fixed.textContent = total + ' ';
  number.before(fixed);
  function light(front) {
    const gradient = ctx.createConicGradient(-Math.PI/2, 64, 64);
    const stop = x => Math.max(0, Math.min(1, x));
    for (const x of [stop(front-.06), stop(front+.06)]) {
      const alpha = .75 * stop(.5 + (x-front)/.12);
      gradient.addColorStop(x, 'rgba(16,25,51,' + alpha + ')');
    }
    ctx.clearRect(0, 0, 128, 128);
    ctx.fillStyle = gradient;
    ctx.fillRect(0, 0, 128, 128);
  }
  svg.style.opacity = '.25';
  number.textContent = '0';
  onArrival(svg, duration, () => {
    svg.after(shade);
    svg.style.opacity = '';
    const turns = dotAngles(groups);
    let count = 0;
    const start = performance.now();
    function draw(now) {
      const t = Math.max(0, Math.min(1, (now-start)/duration));
      const front = 1.12*t*t*(3-2*t) - .06;
      while (count < turns.length && turns[count] <= front) count++;
      number.textContent = format.format(count);
      light(front);
      if (t < 1) frame = requestAnimationFrame(draw);
    }
    draw(start);
  }, () => {
    cancelAnimationFrame(frame);
    svg.style.opacity = '';
    shade.remove();
    number.textContent = total;
  });
}

// Observe the film itself. Scrolling past one phone cannot start the next
// recording early or undo a deliberate pause.
function initTestFilm(video) {
  const clip = video.closest('article');
  const button = clip.querySelector('button');
  const steps = clip.querySelectorAll('li');
  let wanted = !reduce.matches;
  function label() {
    button.textContent = button.dataset[video.paused ? 'play' : 'pause'];
  }
  function update() {
    const visible = video.classList.contains('is-active');
    if (!visible && reduce.matches) wanted = false;
    if (wanted && visible) video.play().catch(label);
    else video.pause();
    label();
  }
  function tick() {
    steps.forEach(line => line.classList.toggle('done', video.currentTime >= Number(line.dataset.start)));
  }
  video.controls = button.hidden = false;
  button.onclick = () => { wanted = video.paused; update(); };
  video.addEventListener('scenechange', update);
  video.addEventListener('ended', () => { wanted = false; label(); });
  for (const event of ['play','pause']) video.addEventListener(event, label);
  for (const event of ['timeupdate','seeked']) video.addEventListener(event, tick);
  reduce.addEventListener('change', () => { wanted = false; update(); });
  label();
}

// The header stays and says where you are: "Ordo › Photos", the way Ordo shows a folder's path.
function initHeader(header) {
  const bar = header.querySelector('.bar'), brand = bar.querySelector('.brand');
  const word = document.createElement('span');
  word.className = 'word';
  word.textContent = brand.lastChild.textContent;
  brand.lastChild.replaceWith(word);
  const here = document.createElement('div');
  here.className = 'here';
  here.setAttribute('aria-hidden', 'true');
  here.innerHTML = '<svg viewBox="0 0 8 14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M1.5 1.5 7 7l-5.5 5.5"/></svg><span></span>';
  const line = document.createElement('div');
  line.className = 'read';
  bar.append(here);
  header.append(line);
  const names = JSON.parse(header.dataset.here);
  const parts = Object.keys(names).filter(Boolean).map(id => [document.getElementById(id), names[id]]).filter(part => part[0]);
  const roll = here.lastElementChild;
  let shown = '', frame = 0, last = 0;
  function place() {
    const phone = matchMedia('(max-width: 999px)').matches;
    const left = brand.offsetLeft + (phone ? brand.querySelector('img').offsetWidth * .88 : brand.offsetWidth);
    const next = bar.querySelector(phone ? '.top-btn' : '.desktop');
    here.style.left = left + (phone ? 10 : 14) + 'px';
    // Beside a full menu there may be no room for a path.
    here.hidden = !phone && next.offsetLeft - left < 150;
    roll.style.maxWidth = Math.max(0, next.offsetLeft - left - 36) + 'px';
    roll.style.minWidth = '0';
    roll.style.width = '11em';
  }
  function say(name, down) {
    if (name === shown) return;
    shown = name;
    for (const old of roll.querySelectorAll('i:not(.gone)')) {
      old.classList.add('gone', down ? 'above' : 'below');
      if (reduce.matches) old.remove();
      else setTimeout(() => old.remove(), tempo('breath') + 50);
    }
    here.firstElementChild.style.visibility = name ? '' : 'hidden';
    if (!name) return;
    const text = document.createElement('i');
    text.textContent = name;
    if (!reduce.matches) text.className = down ? 'below' : 'above';
    roll.append(text);
    text.offsetWidth;
    text.className = '';
  }
  function draw() {
    frame = 0;
    const y = Math.max(0, scrollY), style = header.style;
    const slack = bar.offsetHeight - parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--slim'));
    const name = Math.min(1, Math.max(0, (y - slack) / 90));
    style.setProperty('--slide', Math.min(1, y / slack));
    style.setProperty('--name', reduce.matches ? Math.round(name) : name);
    style.setProperty('--read', Math.min(1, y / Math.max(1, document.documentElement.scrollHeight - innerHeight)));
    header.classList.toggle('slim', name === 1);
    let current = names[''] || '';
    for (const [part, label] of parts) if (part.getBoundingClientRect().top < innerHeight * .45) current = label;
    say(current, y >= last);
    last = y;
  }
  const request = () => { frame ||= requestAnimationFrame(draw); };
  addEventListener('scroll', request, {passive: true});
  addEventListener('resize', () => { place(); request(); });
  document.fonts?.ready.then(() => { place(); request(); });
  place();
  draw();
}
