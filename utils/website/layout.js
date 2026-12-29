// SPDX-License-Identifier: GPL-3.0-or-later
// Runs in the offline test browser, never shipped to visitors.
async () => {
  await document.fonts.ready;
  const all = selector => [...document.querySelectorAll(selector)];
  const visible = el => el.checkVisibility({visibilityProperty: true});
  const rect = el => el.getBoundingClientRect();
  const issues = new Set();
  const paint = () => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)));
  async function images() {
    // Let IntersectionObserver swap deferred sources and sizes="auto"
    // finish selecting a candidate before inspecting the photograph.
    const pictures = all('img').filter(img => visible(img) &&
      rect(img).top < innerHeight && rect(img).bottom > 0);
    if (!pictures.length) return;
    const ready = performance.now() + 4000;
    for (const img of pictures) {
      while ((!img.complete || img.currentSrc.startsWith('data:')) && performance.now() < ready) await paint();
      try {
        await img.decode();
      } catch {
        // A responsive source can change while decoding.
        await paint();
        await img.decode().catch(() => issues.add('image decode failed ' + img.src));
      }
      if (!img.naturalWidth || img.currentSrc.startsWith('data:')) issues.add('missing image ' + img.src);
    }
    await paint();
  }
  const targets = 'header a, footer a, nav a, .about a, .btn, .fresh, .more, summary, button, label, .ruler';
  function check(root = document) {
    if (document.documentElement.scrollWidth > innerWidth) issues.add('horizontal overflow');
    for (const el of root.querySelectorAll(targets)) {
      if (!visible(el) || !el.offsetHeight) continue;
      const name = el.className || el.textContent.trim().slice(0, 25);
      const min = el.closest('.test-scene, .test-films, .limits, .trust, .about, header, footer') ? 48 : 44;
      if (el.offsetWidth < min || el.offsetHeight < min) {
        issues.add(`small target ${name} ${el.offsetWidth}x${el.offsetHeight}`);
      }
      const box = rect(el);
      if (box.left < -1 || box.right > innerWidth + 1) issues.add('cut off ' + name);
    }
    const nav = document.querySelector('.reading nav');
    if (nav && getComputedStyle(nav).position === 'sticky' && rect(nav).bottom > innerHeight + 1 &&
        rect(nav).height + parseFloat(getComputedStyle(nav).top) > innerHeight) {
      issues.add('sticky contents too tall');
    }
  }

  // Count each scanline of the viewport once. A blank row intersects no
  // illustration, reading block or control, even in a neighbouring chapter.
  // Never count section boxes, sticky spacers, gradients or outer wrappers.
  function empty() {
    const rows = new Uint8Array(innerHeight);
    for (const el of all('h1,h2,h3,p,li:not(.tl > li),figcaption,legend,small,output,strong,' +
          'table,.screen,.folio,.frame,.near .album-strip,.meter,.cmd-sheet,.room,.equalizer,.location,.lockbox > div,' +
          '.edit-photos,.capacity,.chip,.episode,.dial,.caught .art,' + targets)) {
      if (!visible(el)) continue;
      if (el.matches('.album-strip') && Number(getComputedStyle(el).opacity) <= .1) continue;
      let {top,bottom,left,right} = rect(el);
      if (bottom <= 0 || top >= innerHeight || right <= 0 || left >= innerWidth) continue;
      const clip = el.closest('.article-top,.hero,.onward');
      if (clip) {
        top = Math.max(top, rect(clip).top);
        bottom = Math.min(bottom, rect(clip).bottom);
      }
      if (bottom > top) rows.fill(1, Math.max(0, Math.floor(top)), Math.ceil(bottom));
    }
    return Math.round(rows.filter(row => !row).length * 1000 / innerHeight) / 10;
  }

  // Estimate the capacity of an uninterrupted article column from the actual
  // localized copy rendered in its own font. Narrow screens wrap sooner.
  const prose = document.querySelector('.prose, .tl > li');
  let line;
  if (prose) {
    // The release history uses content-visibility:auto beyond the fold.
    prose.style.contentVisibility = 'visible';
    const sample = prose.matches('li') ? prose.querySelector('ul li') : prose.querySelector('p:not(.lead)');
    if (sample) {
      const probe = document.createElement('span');
      probe.style.cssText = 'position:fixed;white-space:nowrap;visibility:hidden';
      probe.textContent = prose.innerText.slice(0, 1600).replace(/\s+/g,' ');
      sample.append(probe);
      line = Math.round(rect(sample).width * probe.textContent.length / rect(probe).width);
      probe.remove();
      if (!Number.isFinite(line) || line > 75 || (line < 45 && innerWidth >= 360)) issues.add('article measure ' + line);
    }
    prose.style.removeProperty('content-visibility');
  }
  await images();
  check();
  if ([1366,1440].includes(innerWidth)) {
    for (const el of all('.hero h1,.actions .btn,.stage .device,.article-top h1,.article-top .btn')) {
      if (rect(el).top < -1 || rect(el).bottom > innerHeight + 1) issues.add('below fold ' + el.className);
    }
  }
  const scenes = all('.stage,.map,.commands,.photos .pair,.portrait,.equalizer,.casting,.lockbox,' +
    '.dial,.test-path,.caught,.location,.capacity,.edit-tools input[name="edit-tool"]');
  window.inspectScene = async (index, progress) => {
    let el = scenes[index];
    const scene = el.matches('input') ? el.value : el.matches('.test-path') ? 'test-path' : el.classList[0];
    if (el.matches('input')) {
      el.click();
      el = all('.edit-panel').find(visible);
    }
    let ratio, arrival;
    if (el.matches('.portrait.live')) {
      const stage = el.querySelector('.exposure');
      const pin = rect(el).top + scrollY + el.clientTop + parseFloat(getComputedStyle(el).paddingTop)
        - parseFloat(getComputedStyle(stage).top);
      const distance = parseFloat(getComputedStyle(el, '::after').height);
      scrollTo(0, pin + distance * progress);
      await paint();
      const photo = el.querySelector('.frame');
      const ready = performance.now() + 3200;
      while (!photo.style.transform && performance.now() < ready) await paint();
      if (!progress) {
        arrival = empty();
        if (arrival > 35) issues.add('empty ground on arrival ' + scene);
      }
      while (rect(photo).width < photo.offsetWidth - 1 && performance.now() < ready) await paint();
      const bounds = rect(stage);
      ratio = Math.round(bounds.height / bounds.width * 1000) / 1000;
      if (bounds.height > bounds.width * 1.25 + 1) issues.add('pin taller than 1.25 × width');
      if (Math.abs(rect(photo).left + rect(photo).right - bounds.left - bounds.right) > 2)
        issues.add('off-centre portrait');
      if (bounds.top < -1 || bounds.bottom > innerHeight + 1) issues.add('pin outside viewport');
    } else {
      el.scrollIntoView({block:'center'});
      await paint();
    }
    await images();
    check(el);
    const ground = empty();
    if (ground > 35) issues.add('empty ground ' + scene);
    return {scene, ground, arrival, ratio, issues: [...issues]};
  };
  return {issues:[...issues], line, scenes:scenes.map(el => el.matches('.portrait.live'))};
}
