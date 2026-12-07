/*
 * Motion Prompt #1 266–271 · Sakuga VFX Kit for Web (Canvas 2D)
 * Implements:
 *   #1-266 Impact Button (冲击按钮)
 *   #1-267 Smear Toggle (涂抹开关)
 *   #1-268 Drag-Trail Slider (拖影滑块)
 *   #1-269 Slash Checkbox (斩击复选框)
 *   #1-270 Storm Progress Bar (风暴进度条)
 *   #1-271 Dash Toast (疾冲 Toast)
 *
 * Ported from sakuga.js · MIT License (c) 2026 Justin Finkelman
 * https://github.com/finktheartist/sakuga-vfx
 * Catalog & Chinese localization: showheyohtaki/motion-prompt & sadjjk/motion-prompt-zh (MIT)
 */

const TAU = Math.PI * 2;
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');

const PALETTE = {
  fill: '#FFFFFF',
  shade: '#B8B3FF',
  line: '#5A4FD8',
  accent: '#FF5FA8',
  ink: '#1D1A4A',
  primary: '#8F8DF7',
  gold: '#FFE77A'
};

const clamp = (v, a = 0, b = 1) => Math.max(a, Math.min(b, v));
const mix = (a, b, t) => a + (b - a) * t;
const out3 = t => 1 - (1 - t) ** 3;
const inn3 = t => t ** 3;
const hash = i => {
  const s = Math.sin(i * 12.9898 + 78.233) * 43758.5453;
  return s - Math.floor(s);
};

class Rng {
  constructor(seed) {
    this.seed = seed;
    this.i = 0;
  }
  next(a, b) {
    const v = hash(this.seed * 131.7 + (this.i++) * 7.31 + 0.5);
    return b === undefined ? (v * 2 - 1) * a : a + (b - a) * v;
  }
}

function drawSakugaShape(ctx, buildPath, lw = 2.0, off = 2.6, fill = PALETTE.fill, shade = PALETTE.shade, line = PALETTE.line) {
  ctx.save();
  buildPath(ctx);
  ctx.lineWidth = lw * 2;
  ctx.lineJoin = 'round';
  ctx.lineCap = 'round';
  ctx.strokeStyle = line;
  ctx.stroke();

  ctx.fillStyle = shade;
  ctx.fill();

  ctx.clip();
  ctx.translate(-off, -off * 0.85);
  buildPath(ctx);
  ctx.fillStyle = fill;
  ctx.fill();
  ctx.restore();
}

function drawBlob(ctx, x, y, rx, ry, seed, lw = 2.0, off = 2.6) {
  const rng = new Rng(seed);
  const n = 7;
  const pts = Array.from({ length: n }, (_, i) => {
    const a = (i / n) * TAU;
    const m = rng.next(0.74, 1.18);
    return [x + Math.cos(a) * rx * m, y + Math.sin(a) * ry * m];
  });
  const build = c => {
    c.beginPath();
    for (let i = 0; i < n; i++) {
      const p0 = pts[(i - 1 + n) % n];
      const p1 = pts[i];
      const p2 = pts[(i + 1) % n];
      const mx0 = (p0[0] + p1[0]) / 2;
      const my0 = (p0[1] + p1[1]) / 2;
      const mx1 = (p1[0] + p2[0]) / 2;
      const my1 = (p1[1] + p2[1]) / 2;
      if (i === 0) c.moveTo(mx0, my0);
      c.quadraticCurveTo(p1[0], p1[1], mx1, my1);
    }
    c.closePath();
  };
  drawSakugaShape(ctx, build, lw, off);
}

function drawPuff(ctx, t, x, y, dx, dy, r0, seed, life = 0.55) {
  const q = t / life;
  if (q < 0 || q > 1) return;
  const k = out3(q);
  const r = r0 * (0.45 + k * 0.85) * (1 - inn3(clamp((q - 0.52) / 0.48)));
  if (r < 1.2) return;
  drawBlob(ctx, x + dx * k, y + dy * k, r, r * 0.84, seed, 1.8, r * 0.34);
}

function drawBurst(ctx, t, x, y, r, seed, life = 0.36, col = PALETTE.accent) {
  const q = t / life;
  if (q < 0 || q > 1) return;
  const rng = new Rng(seed);
  const k = out3(q);
  const fade = 1 - inn3(clamp((q - 0.45) / 0.55));
  const spikes = 12;
  const build = c => {
    c.beginPath();
    for (let i = 0; i < spikes * 2; i++) {
      const a = (i / (spikes * 2)) * TAU + rng.next(0.08);
      const rad = (i % 2 === 0 ? r * rng.next(0.82, 1.24) : r * 0.42) * (0.28 + 0.78 * k) * fade;
      const px = x + Math.cos(a) * rad;
      const py = y + Math.sin(a) * rad;
      if (i === 0) c.moveTo(px, py);
      else c.lineTo(px, py);
    }
    c.closePath();
  };
  drawSakugaShape(ctx, build, 1.8, 2.2, col, PALETTE.shade, PALETTE.ink);
}

function drawShards(ctx, t, x, y, n, v0, seed, life = 0.55, col = PALETTE.accent) {
  if (t < 0 || t > life) return;
  const rng = new Rng(seed);
  for (let i = 0; i < n; i++) {
    const a = rng.next(0, TAU);
    const v = v0 * rng.next(0.55, 1.22);
    const li = life * rng.next(0.65, 1.05);
    const q = t / li;
    if (q > 1) continue;
    const sz = rng.next(3.5, 8.0) * (1 - inn3(clamp((q - 0.5) / 0.5)));
    if (sz < 1) continue;
    const px = x + Math.cos(a) * v * out3(q) * 0.45;
    const py = y + Math.sin(a) * v * out3(q) * 0.45 + 140 * t * t;
    const rot = a + t * rng.next(-7, 7);
    ctx.save();
    ctx.translate(px, py);
    ctx.rotate(rot);
    ctx.beginPath();
    ctx.moveTo(sz * 1.4, 0);
    ctx.lineTo(-sz * 0.7, sz * 0.65);
    ctx.lineTo(-sz * 0.4, -sz * 0.75);
    ctx.closePath();
    ctx.fillStyle = i % 3 === 0 ? PALETTE.gold : i % 2 === 0 ? col : PALETTE.fill;
    ctx.fill();
    ctx.lineWidth = 1.6;
    ctx.strokeStyle = PALETTE.ink;
    ctx.stroke();
    ctx.restore();
  }
}

function drawTicks(ctx, t, x, y, life = 0.28) {
  const q = t / life;
  if (q < 0 || q > 1) return;
  const k = out3(q);
  const fade = 1 - inn3(clamp((q - 0.55) / 0.45));
  ctx.save();
  ctx.strokeStyle = PALETTE.ink;
  ctx.lineWidth = 2.4 * fade;
  ctx.lineCap = 'round';
  [-0.55, 0, 0.55].forEach(ang => {
    const r0 = 8 + k * 8;
    const r1 = 18 + k * 14;
    ctx.beginPath();
    ctx.moveTo(x + Math.sin(ang) * r0, y - Math.cos(ang) * r0);
    ctx.lineTo(x + Math.sin(ang) * r1, y - Math.cos(ang) * r1);
    ctx.stroke();
  });
  ctx.restore();
}

function drawKira(ctx, t, x, y, r, life = 0.45, col = PALETTE.gold) {
  const q = t / life;
  if (q < 0 || q > 1) return;
  const s = Math.sin(q * Math.PI) * r;
  if (s < 1) return;
  ctx.save();
  ctx.translate(x, y);
  ctx.rotate(q * 0.8);
  ctx.beginPath();
  for (let i = 0; i < 8; i++) {
    const a = (i / 8) * TAU;
    const rad = i % 2 === 0 ? s : s * 0.28;
    const px = Math.cos(a) * rad;
    const py = Math.sin(a) * rad;
    if (i === 0) ctx.moveTo(px, py);
    else ctx.lineTo(px, py);
  }
  ctx.closePath();
  ctx.fillStyle = col;
  ctx.fill();
  ctx.lineWidth = 1.6;
  ctx.strokeStyle = PALETTE.ink;
  ctx.stroke();
  ctx.restore();
}

function drawSlash(ctx, t, x, y, len = 84, ang = -0.58, life = 0.36, thick = 12, col = PALETTE.accent) {
  const q = t / life;
  if (q < 0 || q > 1) return;
  const rad = len * 0.9;
  const cx = x - Math.cos(ang - Math.PI / 2) * rad * 0.86;
  const cy = y - Math.sin(ang - Math.PI / 2) * rad * 0.86;
  const a0 = ang - Math.PI / 2 - 0.62;
  const sweep = 1.24;
  const head = out3(clamp(q / 0.42));
  const tail = inn3(clamp((q - 0.22) / 0.78));
  if (head - tail < 0.01) return;

  const buildCres = T => {
    ctx.beginPath();
    const steps = 18;
    for (let i = 0; i <= steps; i++) {
      const a = a0 + sweep * mix(tail, head, i / steps);
      const px = cx + Math.cos(a) * rad;
      const py = cy + Math.sin(a) * rad;
      if (i === 0) ctx.moveTo(px, py);
      else ctx.lineTo(px, py);
    }
    for (let i = steps; i >= 0; i--) {
      const a = a0 + sweep * mix(tail, head, i / steps);
      const rIn = rad - T * Math.pow(Math.max(0, Math.sin((i / steps) * Math.PI)), 0.7);
      ctx.lineTo(cx + Math.cos(a) * rIn, cy + Math.sin(a) * rIn);
    }
    ctx.closePath();
  };

  ctx.save();
  buildCres(thick);
  ctx.fillStyle = col;
  ctx.fill();
  ctx.lineWidth = 1.8;
  ctx.strokeStyle = PALETTE.ink;
  ctx.stroke();

  buildCres(thick * 0.42);
  ctx.fillStyle = PALETTE.fill;
  ctx.fill();
  ctx.restore();
}

function drawLines(ctx, t, x, y, len, dirX, count, seed, life = 0.34, col = PALETTE.line) {
  const q = t / life;
  if (q < 0 || q > 1) return;
  const rng = new Rng(seed);
  const fade = 1 - inn3(clamp((q - 0.45) / 0.55));
  ctx.save();
  ctx.lineCap = 'round';
  for (let i = 0; i < count; i++) {
    const oy = rng.next(-18, 18);
    const ox = rng.next(-12, 12);
    const l = len * rng.next(0.55, 1.15) * (0.4 + 0.6 * fade);
    const shift = dirX * out3(q) * 38;
    ctx.beginPath();
    ctx.moveTo(x + ox + shift, y + oy);
    ctx.lineTo(x + ox + shift - dirX * l, y + oy);
    ctx.strokeStyle = i % 2 === 0 ? col : PALETTE.accent;
    ctx.globalAlpha = fade * 0.9;
    ctx.lineWidth = rng.next(1.8, 3.2);
    ctx.stroke();
  }
  ctx.restore();
}

function drawSfx(ctx, t, x, y, text, life = 0.52, col = PALETTE.accent) {
  const q = t / life;
  if (q < 0 || q > 1 || !text) return;
  const k = out3(clamp(q / 0.25));
  const fade = 1 - inn3(clamp((q - 0.58) / 0.42));
  const scale = (0.55 + k * 0.55) * (0.94 + fade * 0.08);
  ctx.save();
  ctx.translate(x, y - out3(q) * 24);
  ctx.rotate(-0.14);
  ctx.scale(scale, scale);
  ctx.globalAlpha = fade;
  ctx.font = '900 18px "Microsoft YaHei", system-ui, sans-serif';
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  ctx.lineWidth = 4.5;
  ctx.lineJoin = 'round';
  ctx.strokeStyle = PALETTE.ink;
  ctx.strokeText(text, 0, 0);
  ctx.fillStyle = col;
  ctx.fillText(text, 0, 0);
  ctx.restore();
}

class SakugaStage {
  constructor() {
    this.items = [];
    this.canvas = null;
    this.ctx = null;
    this.raf = 0;
    this.seed = 1;
  }

  ensureCanvas() {
    if (this.canvas?.isConnected) return true;
    const canvas = document.createElement('canvas');
    canvas.id = 'sakuga-vfx-stage';
    canvas.setAttribute('aria-hidden', 'true');
    Object.assign(canvas.style, {
      position: 'fixed',
      inset: '0',
      width: '100vw',
      height: '100vh',
      pointerEvents: 'none',
      zIndex: '9999'
    });
    document.body.appendChild(canvas);
    this.canvas = canvas;
    this.ctx = canvas.getContext('2d');
    this.resize();
    window.addEventListener('resize', () => this.resize(), { passive: true });
    return true;
  }

  resize() {
    if (!this.canvas || !this.ctx) return;
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    this.canvas.width = Math.max(1, Math.floor(window.innerWidth * dpr));
    this.canvas.height = Math.max(1, Math.floor(window.innerHeight * dpr));
    this.ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  }

  push(duration, drawFn) {
    if (reducedMotion.matches || document.hidden) return;
    this.ensureCanvas();
    this.items.push({ start: performance.now(), duration, draw: drawFn });
    if (this.items.length > 42) this.items.splice(0, this.items.length - 42);
    if (!this.raf) this.raf = requestAnimationFrame(now => this.tick(now));
  }

  tick(now) {
    this.raf = 0;
    if (!this.ctx || !this.canvas) return;
    this.ctx.clearRect(0, 0, window.innerWidth, window.innerHeight);
    if (reducedMotion.matches) {
      this.items.length = 0;
      return;
    }
    const next = [];
    for (const item of this.items) {
      const t = (now - item.start) / 1000;
      if (t <= item.duration) {
        item.draw(this.ctx, t);
        next.push(item);
      }
    }
    this.items = next;
    if (this.items.length > 0) {
      this.raf = requestAnimationFrame(ts => this.tick(ts));
    }
  }

  // #1-266 Impact Button: Anticipation ticks + Release burst, shards, puffs & SFX
  emitButtonTicks(rect) {
    this.push(0.28, (ctx, t) => {
      drawTicks(ctx, t, rect.left + rect.width / 2, rect.top - 4);
    });
  }

  emitButtonImpact(rect, sfx = '砰！') {
    const cx = rect.left + rect.width / 2;
    const cy = rect.top + rect.height / 2;
    const seed = this.seed++;
    this.push(0.58, (ctx, t) => {
      drawBurst(ctx, t, cx, cy, Math.min(34, Math.max(22, rect.height * 0.72)), seed, 0.30, PALETTE.accent);
      drawShards(ctx, t, cx, cy, 8, 170, seed + 11, 0.48, PALETTE.accent);
      drawPuff(ctx, t, rect.left + 8, cy, -26, -12, 11, seed + 21, 0.42);
      drawPuff(ctx, t, rect.right - 8, cy, 26, -12, 11, seed + 31, 0.42);
      drawKira(ctx, t - 0.05, rect.right + 4, rect.top - 4, 11, 0.36, PALETTE.gold);
      drawSfx(ctx, t, cx + 12, rect.top - 12, sfx, 0.50, PALETTE.accent);
    });
  }

  // #1-267 Smear Toggle: Smear trail + impact smoke puff + burst + sparkle
  emitToggleSmear(rect, turnedOn) {
    const cx = rect.left + rect.width / 2;
    const cy = rect.top + rect.height / 2;
    const endX = turnedOn ? rect.right - 10 : rect.left + 10;
    const dir = turnedOn ? 1 : -1;
    const seed = this.seed++;
    this.push(0.52, (ctx, t) => {
      drawLines(ctx, t, cx, cy, 28, dir, 5, seed, 0.24, turnedOn ? PALETTE.accent : PALETTE.line);
      drawBurst(ctx, t - 0.04, endX, cy, 20, seed + 5, 0.26, turnedOn ? PALETTE.accent : PALETTE.primary);
      drawPuff(ctx, t - 0.03, endX, cy, dir * 20, -14, 10, seed + 13, 0.42);
      drawKira(ctx, t - 0.06, endX + dir * 10, cy - 14, 10, 0.36, PALETTE.gold);
    });
  }

  // #1-268 Drag-Trail Slider: Smoke puffs + shards + release crescent slash
  emitSliderTrail(x, y, dir, withSfx = false) {
    const seed = this.seed++;
    this.push(0.45, (ctx, t) => {
      drawPuff(ctx, t, x, y, -dir * 26, -10, 9, seed, 0.38);
      drawShards(ctx, t, x, y, 3, 120, seed + 7, 0.34, PALETTE.accent);
      if (withSfx) drawSfx(ctx, t, x, y - 18, '嗖！', 0.38, PALETTE.line);
    });
  }

  emitSliderRelease(x, y, dir) {
    this.push(0.36, (ctx, t) => {
      drawSlash(ctx, t, x, y, 56, dir >= 0 ? -0.4 : -2.6, 0.32, 9, PALETTE.accent);
    });
  }

  // #1-269 Slash Checkbox: Crescent slash + shards + sparkle
  emitCheckboxSlash(rect, checked) {
    const cx = rect.left + rect.width / 2;
    const cy = rect.top + rect.height / 2;
    const seed = this.seed++;
    this.push(0.54, (ctx, t) => {
      drawSlash(ctx, t, cx, cy, 66, checked ? -0.58 : -2.4, 0.34, 11, checked ? PALETTE.accent : PALETTE.line);
      drawShards(ctx, t, cx, cy, checked ? 7 : 4, 150, seed, 0.44, checked ? PALETTE.accent : PALETTE.primary);
      drawPuff(ctx, t - 0.02, cx, cy, 18, -16, 9, seed + 9, 0.38);
      if (checked) {
        drawKira(ctx, t - 0.06, cx + 16, cy - 14, 12, 0.38, PALETTE.gold);
        drawSfx(ctx, t, cx + 18, cy - 18, '斩！', 0.46, PALETTE.accent);
      }
    });
  }

  // #1-270 Storm Progress Bar: Wind streamlines along front + 100% full burst
  emitStormProgress(rect, ratio) {
    const frontX = rect.left + rect.width * clamp(ratio, 0.04, 1);
    const cy = rect.top + rect.height / 2;
    const seed = this.seed++;
    this.push(0.55, (ctx, t) => {
      drawLines(ctx, t, frontX, cy, 34, 1, 6, seed, 0.34, PALETTE.line);
      drawPuff(ctx, t, frontX, cy, -18, -10, 8, seed + 4, 0.36);
      if (ratio >= 0.999) {
        drawBurst(ctx, t, rect.right - 4, cy, 30, seed + 9, 0.38, PALETTE.gold);
        drawKira(ctx, t - 0.05, rect.right, cy - 12, 14, 0.45, PALETTE.accent);
        drawSfx(ctx, t, rect.right - 16, cy - 20, '满！', 0.52, PALETTE.accent);
      }
    });
  }

  // #1-271 Dash Toast: Horizontal speedlines + brake dust + comic SFX
  emitDashToast(rect, isError = false) {
    const cy = rect.top + rect.height / 2;
    const seed = this.seed++;
    this.push(0.56, (ctx, t) => {
      drawLines(ctx, t, rect.left + 12, cy, 48, 1, 7, seed, 0.32, isError ? '#D92D5A' : PALETTE.line);
      drawPuff(ctx, t, rect.left + 8, rect.bottom - 2, -24, -10, 11, seed + 5, 0.42);
      drawPuff(ctx, t - 0.04, rect.right - 10, rect.bottom - 2, 16, -12, 9, seed + 13, 0.38);
      drawKira(ctx, t - 0.05, rect.right + 6, rect.top - 4, 11, 0.38, PALETTE.gold);
      drawSfx(ctx, t, rect.left + 26, rect.top - 10, isError ? '警！' : '咻！', 0.46, isError ? '#D92D5A' : PALETTE.accent);
    });
  }
}

export const sakugaStage = new SakugaStage();

let installed = false;
export function installSakugaVfx() {
  if (installed) return;
  installed = true;

  let lastSliderVal = new WeakMap();
  let lastSliderSfxAt = 0;

  // #1-266 Anticipation ticks on pointerdown
  document.addEventListener('pointerdown', event => {
    if (reducedMotion.matches || event.button !== 0) return;
    const btn = event.target.closest('.button:not(:disabled), .icon-button:not(:disabled), .filter:not(:disabled), .view-switch button:not(:disabled), .home-dock-item:not(:disabled)');
    if (!btn || btn.classList.contains('priority-grip')) return;
    sakugaStage.emitButtonTicks(btn.getBoundingClientRect());
  }, { passive: true });

  // #1-266 Impact Button + #1-269 Slash Checkbox on click
  document.addEventListener('click', event => {
    if (reducedMotion.matches) return;
    const check = event.target.closest('.check-button:not(:disabled)');
    if (check) {
      const willBeChecked = !check.classList.contains('checked');
      sakugaStage.emitCheckboxSlash(check.getBoundingClientRect(), willBeChecked);
      return;
    }
    const btn = event.target.closest('.button:not(:disabled), .icon-button:not(:disabled), .filter:not(:disabled), .view-switch button:not(:disabled), .home-dock-item:not(:disabled)');
    if (!btn || btn.classList.contains('priority-grip')) return;
    let sfx = '砰！';
    if (btn.classList.contains('danger')) sfx = '破！';
    else if (btn.classList.contains('secondary')) sfx = '哒！';
    else if (btn.classList.contains('home-dock-item')) sfx = '唰！';
    else if (btn.classList.contains('icon-button') || btn.classList.contains('filter')) sfx = '咔！';
    sakugaStage.emitButtonImpact(btn.getBoundingClientRect(), sfx);
  }, { passive: true });

  // #1-267 Smear Toggle + #1-269 native Checkbox change
  document.addEventListener('change', event => {
    if (reducedMotion.matches) return;
    const target = event.target;
    if (!(target instanceof HTMLInputElement)) return;
    if (target.getAttribute('role') === 'switch') {
      sakugaStage.emitToggleSmear(target.getBoundingClientRect(), target.checked);
    } else if (target.type === 'checkbox') {
      sakugaStage.emitCheckboxSlash(target.getBoundingClientRect(), target.checked);
    } else if (target.type === 'range') {
      const rect = target.getBoundingClientRect();
      const min = Number(target.min || 0);
      const max = Number(target.max || 100);
      const frac = clamp((Number(target.value) - min) / Math.max(1, max - min));
      sakugaStage.emitSliderRelease(rect.left + rect.width * frac, rect.top + rect.height / 2, 1);
    }
  }, { passive: true });

  // #1-268 Drag-Trail Slider continuous smoke/shards on input
  document.addEventListener('input', event => {
    if (reducedMotion.matches) return;
    const target = event.target;
    if (!(target instanceof HTMLInputElement) || target.type !== 'range') return;
    const val = Number(target.value);
    const prev = lastSliderVal.has(target) ? lastSliderVal.get(target) : val;
    lastSliderVal.set(target, val);
    const dir = val >= prev ? 1 : -1;
    const rect = target.getBoundingClientRect();
    const min = Number(target.min || 0);
    const max = Number(target.max || 100);
    const frac = clamp((val - min) / Math.max(1, max - min));
    const now = performance.now();
    const withSfx = now - lastSliderSfxAt > 260;
    if (withSfx) lastSliderSfxAt = now;
    sakugaStage.emitSliderTrail(rect.left + rect.width * frac, rect.top + rect.height / 2, dir, withSfx);
  }, { passive: true });

  // #1-271 Dash Toast observer: triggers speedlines & dust puffs whenever a .notice or .error-banner appears
  let lastToastSig = '';
  const observer = new MutationObserver(() => {
    if (reducedMotion.matches) return;
    const toast = document.querySelector('#app .notice, #app .error-banner');
    if (!toast) {
      lastToastSig = '';
      return;
    }
    const sig = `${toast.className}:${toast.textContent?.trim()}`;
    if (sig === lastToastSig) return;
    lastToastSig = sig;
    requestAnimationFrame(() => {
      if (!toast.isConnected) return;
      const rect = toast.getBoundingClientRect();
      if (rect.width > 10 && rect.height > 10) {
        sakugaStage.emitDashToast(rect, toast.classList.contains('error-banner'));
      }
    });
  });
  const appEl = document.querySelector('#app');
  if (appEl) observer.observe(appEl, { childList: true, subtree: true });
}
