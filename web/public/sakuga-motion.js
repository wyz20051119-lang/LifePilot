/*
 * Motion Prompt Full Interactive Component Suite for Web · Sakuga Cel-Shaded Edition
 * Synchronized 100% with Android LifePilot v0.5.0 (all 18 Motion Prompt IDs)
 *
 * Preserved MIT Copyright Notices:
 * - #1-238 Dynamic Island (灵动岛展开)          — MIT License (c) Lorenzo Cabra (uxmotion.js)
 * - #1-239 Stacked To-Do Tower (堆叠待办清单)    — MIT License (c) Lorenzo Cabra (uxmotion.js)
 * - #1-241 Time Ruler Picker (惯性刻度尺)        — MIT License (c) Lorenzo Cabra (uxmotion.js)
 * - #1-248 Liquid Create Menu (悬浮变形新增菜单)  — MIT License (c) Lorenzo Cabra (uxmotion.js)
 * - #1-249 Action Node Card (自动化步骤卡)       — MIT License (c) Lorenzo Cabra (uxmotion.js)
 * - #1-147 Gooey Trail (液态拖尾指示块)          — MIT License (c) Jakub Antalik (aiux.js)
 * - #1-171 Thinking Orb: Working (思考球·运转)   — MIT License (c) Jakub Antalik (aiux.js)
 * - #1-172 Thinking Orb: Searching (思考球·搜索) — MIT License (c) Jakub Antalik (aiux.js)
 * - #1-173 Thinking Orb: Listening (思考球·聆听) — MIT License (c) Jakub Antalik (aiux.js)
 * - #1-225 Scrub Number Input (拖拽数值输入框)   — MIT License (c) sadjjk (webfx.js)
 * - #2-130 Decision Tree Path (决策树高亮路径)   — MIT License (c) ai-martin-lau (vibefx.js)
 * - #1-088 Seamless Marquee (无缝活力跑马灯)     — MIT License (c) Shohei Ohtaki (lp.js)
 *
 * Catalog & Chinese localization: showheyohtaki/motion-prompt & sadjjk/motion-prompt-zh (MIT)
 */

import { sakugaStage } from './sakuga-vfx.js';

const TAU = Math.PI * 2;
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');

const SK = {
  ink: '#1D1A4A',
  darkInk: '#F7F6FC',
  line: '#5A4FD8',
  accent: '#FF5FA8',
  shade: '#B8B3FF',
  gold: '#FFD166',
  mint: '#7FE8A2',
  sky: '#74C9FF',
  white: '#FFFFFF',
  darkCard: '#1B1842'
};

const isDark = () => document.documentElement.dataset.workspaceTheme === 'dark';
const clamp = (v, a = 0, b = 1) => Math.max(a, Math.min(b, v));

// Precomputed 240 Fibonacci sphere points (#1-171 / #1-172)
const FIB_POINTS = (() => {
  const n = 240;
  const ga = Math.PI * (3 - Math.sqrt(5));
  return Array.from({ length: n }, (_, i) => {
    const y = 1 - (i / (n - 1)) * 2;
    const r = Math.sqrt(Math.max(0, 1 - y * y));
    const theta = ga * i;
    return [Math.cos(theta) * r, y, Math.sin(theta) * r];
  });
})();

const _canvasSizeCache = new WeakMap();

function prepCanvas(canvas) {
  const now = performance.now();
  let cached = _canvasSizeCache.get(canvas);
  if (!cached || now - cached.ts > 800) {
    const cw = canvas.clientWidth;
    const ch = canvas.clientHeight;
    if (cw >= 4 && ch >= 4) {
      cached = { w: cw, h: ch, ts: now };
    } else {
      const rect = canvas.getBoundingClientRect();
      cached = { w: rect.width, h: rect.height, ts: now };
    }
    _canvasSizeCache.set(canvas, cached);
  }
  if (cached.w < 4 || cached.h < 4) return null;
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  const w = Math.round(cached.w * dpr);
  const h = Math.round(cached.h * dpr);
  if (canvas.width !== w || canvas.height !== h) {
    canvas.width = w;
    canvas.height = h;
  }
  const ctx = canvas.getContext('2d');
  if (!ctx) return null;
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  return { ctx, w: cached.w, h: cached.h };
}

// =============================================================================
// #1-171 / #1-172 / #1-173: 3D Dot-Matrix Thinking Orbs (Working/Searching/Listening)
// =============================================================================

function drawThinkingOrb(canvas, nowSec) {
  const prep = prepCanvas(canvas);
  if (!prep) return;
  const { ctx, w, h } = prep;
  const mode = canvas.dataset.sakugaOrb || 'working';
  const dark = isDark();
  const cx = w / 2;
  const cy = h / 2;
  const radius = Math.min(w, h) * 0.39;
  const pitch = 0.32;
  const cosP = Math.cos(pitch);
  const sinP = Math.sin(pitch);
  const phase = reducedMotion.matches ? 0.6 : (nowSec * TAU) / (mode === 'listening' ? 3.6 : 5.6);

  ctx.clearRect(0, 0, w, h);

  // Cel-shaded backdrop circle
  ctx.beginPath();
  ctx.arc(cx, cy, radius * 1.18, 0, TAU);
  ctx.fillStyle = dark ? SK.darkCard : SK.white;
  ctx.fill();
  ctx.lineWidth = 2.2;
  ctx.strokeStyle = dark ? SK.shade : SK.ink;
  ctx.stroke();

  if (mode === 'listening') {
    // #1-173: 11 latitude acoustic rings (36 pts/ring) reactive to amplitude
    const amp = Number(canvas.dataset.amp || 0.25);
    const active = canvas.dataset.active === 'true';
    const waveAmp = active ? (0.14 + amp * 0.26) : 0.06;
    const rings = 11;
    const ptsPerRing = 36;
    for (let rIdx = 0; rIdx < rings; rIdx++) {
      const lat = -1.15 + (rIdx / (rings - 1)) * 2.30;
      const cosLat = Math.cos(lat);
      const sinLat = Math.sin(lat);
      const col = rIdx % 2 === 0 ? SK.line : SK.accent;
      for (let j = 0; j < ptsPerRing; j++) {
        const theta = (j / ptsPerRing) * TAU + phase * 0.6;
        const wave = Math.sin(theta * 3 + phase * 2) * 0.22 + Math.sin(theta * 5 - phase * 2.8) * 0.12;
        const radial = radius * (1 + wave * waveAmp * (1 - Math.abs(sinLat) * 0.55));
        const x0 = Math.cos(theta) * cosLat * radial;
        const y0 = sinLat * radial;
        const z0 = Math.sin(theta) * cosLat * radial;
        const y1 = y0 * cosP - z0 * sinP;
        const z1 = y0 * sinP + z0 * cosP;
        const depth = clamp((z1 / radius) * 0.5 + 0.5);
        const dotR = (1.0 + depth * 2.0) * clamp(Math.min(w, h) / 120, 0.55, 1.45);
        ctx.beginPath();
        ctx.arc(cx + x0, cy + y1, dotR, 0, TAU);
        ctx.fillStyle = col;
        ctx.globalAlpha = 0.22 + depth * 0.78;
        ctx.fill();
      }
    }
    ctx.globalAlpha = 1;
    return;
  }

  const cosY = Math.cos(phase);
  const sinY = Math.sin(phase);
  const scanLon = (phase * 2) % TAU;
  const dotScale = clamp(Math.min(w, h) / 120, 0.5, 1.35);

  for (const [px, py, pz] of FIB_POINTS) {
    const x1 = px * cosY - pz * sinY;
    const z1 = px * sinY + pz * cosY;
    const y2 = py * cosP - z1 * sinP;
    const z2 = py * sinP + z1 * cosP;
    const depth = clamp(z2 * 0.5 + 0.5);

    let boost = 0;
    if (mode === 'searching') {
      const ptLon = (Math.atan2(z1, x1) + TAU) % TAU;
      let delta = Math.abs(ptLon - scanLon);
      if (delta > Math.PI) delta = TAU - delta;
      boost = Math.exp(-(delta * delta) / 0.05) * 0.75;
    }

    const dotR = (1.0 + depth * 1.8 + boost * 1.3) * dotScale;
    ctx.beginPath();
    ctx.arc(cx + x1 * radius, cy + y2 * radius, dotR, 0, TAU);
    ctx.fillStyle = boost > 0.22 ? SK.accent : depth > 0.65 ? SK.line : (dark ? SK.shade : SK.ink);
    ctx.globalAlpha = clamp(0.18 + depth * 0.72 + boost * 0.4);
    ctx.fill();
  }
  ctx.globalAlpha = 1;

  if (mode === 'searching') {
    // #1-172: Scanning meridian sweeping at 2x speed
    ctx.beginPath();
    for (let step = 0; step <= 24; step++) {
      const lat = -Math.PI / 2 + (step / 24) * Math.PI;
      const sx = Math.cos(lat) * Math.cos(scanLon) * radius;
      const sy0 = Math.sin(lat) * radius;
      const sz0 = Math.cos(lat) * Math.sin(scanLon) * radius;
      const sy = sy0 * cosP - sz0 * sinP;
      if (step === 0) ctx.moveTo(cx + sx, cy + sy);
      else ctx.lineTo(cx + sx, cy + sy);
    }
    ctx.strokeStyle = SK.accent;
    ctx.globalAlpha = 0.55;
    ctx.lineWidth = 1.8;
    ctx.stroke();
    ctx.globalAlpha = 1;
  } else {
    // #1-171: 3 tilted particle orbits (0.35, 1.05, -0.6 rad; 1.14x R; 8 pts x 5 trails)
    const orbits = [
      [0.35, 1, SK.accent],
      [1.05, 2, SK.line],
      [-0.6, -1, '#FFB703']
    ];
    const orbitR = radius * 1.14;
    for (const [tilt, speedMul, col] of orbits) {
      const cosT = Math.cos(tilt);
      const sinT = Math.sin(tilt);
      for (let p = 0; p < 8; p++) {
        const baseAng = (p / 8) * TAU + phase * speedMul;
        for (let trail = 0; trail < 5; trail++) {
          const ang = baseAng - trail * 0.11 * Math.sign(speedMul);
          const ox = Math.cos(ang) * orbitR;
          const oz = Math.sin(ang) * orbitR;
          const rx = ox * cosT;
          const ry = ox * sinT;
          ctx.beginPath();
          ctx.arc(cx + rx, cy + ry * cosP - oz * sinP * 0.35, (2.4 - trail * 0.34) * dotScale, 0, TAU);
          ctx.fillStyle = col;
          ctx.globalAlpha = Math.pow(1 - trail / 5, 1.6) * (oz >= 0 ? 0.95 : 0.35);
          ctx.fill();
        }
      }
    }
    ctx.globalAlpha = 1;
  }
}

// =============================================================================
// #1-088: Seamless Youth Marquee (无缝活力跑马灯)
// =============================================================================

function drawYouthMarquee(canvas, nowSec) {
  const prep = prepCanvas(canvas);
  if (!prep) return;
  const { ctx, w, h } = prep;
  const items = (canvas.dataset.items || '脑子说记住了，其实是骗你的|群消息 99+？直接糊进来让 AI 帮你翻|取件码截图丢过来，告别驿站原地翻相册|快递、还书、打印一趟顺路打包带走').split('|');
  const gap = 36;
  const dotR = 4;
  const dotColors = [SK.accent, '#FFE77A', SK.mint, SK.sky];

  ctx.clearRect(0, 0, w, h);
  ctx.fillStyle = SK.ink;
  ctx.fillRect(0, 0, w, h);

  ctx.font = '800 13px "Microsoft YaHei", system-ui, sans-serif';
  ctx.textBaseline = 'middle';
  const widths = items.map(text => ctx.measureText(text).width);
  const groupW = widths.reduce((a, b) => a + b, 0) + gap * items.length;
  if (groupW < 1) return;

  const speedPxPerSec = 58;
  let startX = reducedMotion.matches ? 0 : -((nowSec * speedPxPerSec) % groupW);
  while (startX < w + groupW) {
    let cursor = startX;
    items.forEach((word, idx) => {
      ctx.fillStyle = '#FFFFFF';
      ctx.fillText(word, cursor, h / 2 + 0.5);
      cursor += widths[idx] + gap / 2;
      ctx.beginPath();
      ctx.arc(cursor, h / 2, dotR, 0, TAU);
      ctx.fillStyle = dotColors[idx % dotColors.length];
      ctx.fill();
      cursor += gap / 2;
    });
    startX += groupW;
  }
}

// =============================================================================
// #2-130: Decision Tree Path (决策树高亮路径)
// =============================================================================

const treeState = new WeakMap();

function drawDecisionTree(canvas, nowMs) {
  const prep = prepCanvas(canvas);
  if (!prep) return;
  const { ctx, w, h } = prep;
  const selected = canvas.dataset.sakugaTree || 'stable';
  const isRebuild = selected === 'rebuild';
  const dark = isDark();
  const ink = dark ? SK.darkInk : SK.ink;

  let st = treeState.get(canvas);
  if (!st || st.selected !== selected) {
    st = { selected, startMs: nowMs };
    treeState.set(canvas, st);
  }
  const elapsed = reducedMotion.matches ? 2.0 : (nowMs - st.startMs) / 1000;
  const hp = clamp(elapsed / 0.42);
  const rp = clamp((elapsed - 0.36) / 0.36);

  ctx.clearRect(0, 0, w, h);
  const rowY = [h * 0.19, h * 0.51, h * 0.82];
  const boxH = 28;
  const rootX = w * 0.50;
  const midXs = [w * 0.28, w * 0.72];
  const leafXs = [w * 0.14, w * 0.38, w * 0.62, w * 0.86];
  const activeMid = isRebuild ? 1 : 0;
  const activeLeaf = isRebuild ? 3 : 0;

  const drawCurve = (x0, y0, x1, y1, active) => {
    ctx.beginPath();
    ctx.moveTo(x0, y0);
    const cy = (y0 + y1) / 2;
    ctx.bezierCurveTo(x0, cy, x1, cy, x1, y1);
    ctx.lineCap = 'round';
    ctx.lineWidth = active ? 1.6 + 1.8 * hp : 1.5;
    ctx.strokeStyle = active ? SK.accent : ink;
    ctx.globalAlpha = active ? (0.35 + 0.65 * hp) : 0.24;
    ctx.stroke();
    ctx.globalAlpha = 1;
  };

  midXs.forEach((mx, idx) => drawCurve(rootX, rowY[0] + boxH / 2, mx, rowY[1] - boxH / 2, idx === activeMid));
  drawCurve(midXs[0], rowY[1] + boxH / 2, leafXs[0], rowY[2] - boxH / 2, activeLeaf === 0);
  drawCurve(midXs[0], rowY[1] + boxH / 2, leafXs[1], rowY[2] - boxH / 2, false);
  drawCurve(midXs[1], rowY[1] + boxH / 2, leafXs[2], rowY[2] - boxH / 2, false);
  drawCurve(midXs[1], rowY[1] + boxH / 2, leafXs[3], rowY[2] - boxH / 2, activeLeaf === 3);

  const roundRect = (x, y, rw, rh, r) => {
    ctx.beginPath();
    ctx.roundRect(x, y, rw, rh, r);
  };

  const drawNode = (cx, cy, bw, label, active, fontSize) => {
    const left = cx - bw / 2;
    const top = cy - boxH / 2;
    const alpha = active ? 1 : (1 - hp * 0.45);
    ctx.save();
    ctx.globalAlpha = alpha;
    if (active) {
      roundRect(left + 2.5, top + 2.5, bw, boxH, 10);
      ctx.fillStyle = SK.shade;
      ctx.fill();
    }
    roundRect(left, top, bw, boxH, 10);
    ctx.fillStyle = active ? SK.gold : (dark ? '#28235C' : '#F3F1FC');
    ctx.fill();
    ctx.lineWidth = active ? 2 : 1.3;
    ctx.strokeStyle = active ? SK.ink : ink;
    ctx.stroke();

    ctx.font = `700 ${fontSize}px "Microsoft YaHei", system-ui, sans-serif`;
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillStyle = active ? SK.ink : ink;
    ctx.fillText(label, cx, cy + 0.5);
    ctx.restore();
  };

  const rootW = Math.min(156, w * 0.36);
  const midW = Math.min(116, w * 0.28);
  const leafW = Math.min(92, w * 0.21);

  drawNode(rootX, rowY[0], rootW, '突发变动 · 如何排程？', true, 12);
  drawNode(midXs[0], rowY[1], midW, '原序稳妥', activeMid === 0, 11.5);
  drawNode(midXs[1], rowY[1], midW, '全局重排', activeMid === 1, 11.5);
  drawNode(leafXs[0], rowY[2], leafW, '少改动稳推进', activeLeaf === 0, 10.5);
  drawNode(leafXs[1], rowY[2], leafW, '部分顺延', false, 10.5);
  drawNode(leafXs[2], rowY[2], leafW, '节奏重置', false, 10.5);
  drawNode(leafXs[3], rowY[2], leafW, '高覆盖全排满', activeLeaf === 3, 10.5);

  if (rp > 0.02) {
    const tx = leafXs[activeLeaf];
    const ty = rowY[2];
    ctx.save();
    ctx.beginPath();
    ctx.ellipse(tx, ty, (leafW + 16) / 2, (boxH + 12) / 2, 0, -Math.PI / 2, -Math.PI / 2 + TAU * rp);
    ctx.strokeStyle = SK.accent;
    ctx.lineWidth = 2.6;
    ctx.lineCap = 'round';
    ctx.stroke();
    ctx.restore();
  }
}

// =============================================================================
// #1-147: Gooey Trail Droplet behind .home-dock-selection on tab transitions
// =============================================================================

export function emitDockGooeyTrail(fromRect, toRect) {
  if (reducedMotion.matches || !fromRect || !toRect) return;
  const cx = fromRect.left + fromRect.width / 2;
  const startY = fromRect.top + fromRect.height / 2;
  const endY = toRect.top + toRect.height / 2;
  const distTotal = Math.abs(endY - startY);
  if (distTotal < 8) return;

  sakugaStage.push(0.46, (ctx, t) => {
    // Lead reaches target in ~0.34s; trailing blob lags 0.09s behind (#1-147)
    const ease = x => (x < 0.5 ? 4 * x * x * x : 1 - Math.pow(-2 * x + 2, 3) / 2);
    const leadP = ease(clamp(t / 0.34));
    const trailP = ease(clamp((t - 0.09) / 0.34));
    const leadY = startY + (endY - startY) * leadP;
    const trailY = startY + (endY - startY) * trailP;
    const gap = Math.abs(leadY - trailY);
    if (gap < 2) return;
    const r = clamp(6 + gap * 0.22, 5, 15);

    ctx.save();
    // Gooey concave neck bridge
    ctx.beginPath();
    ctx.moveTo(cx, leadY);
    ctx.lineTo(cx, trailY);
    ctx.strokeStyle = SK.accent;
    ctx.globalAlpha = 0.82;
    ctx.lineWidth = r * 1.15;
    ctx.lineCap = 'round';
    ctx.stroke();

    // Trailing sakura droplet with crisp ink outline
    ctx.globalAlpha = 1;
    ctx.beginPath();
    ctx.arc(cx, trailY, r, 0, TAU);
    ctx.fillStyle = SK.accent;
    ctx.fill();
    ctx.lineWidth = 1.8;
    ctx.strokeStyle = SK.ink;
    ctx.stroke();
    ctx.restore();
  });
}

// =============================================================================
// #1-239: Stacked To-Do Tower Exit + Gravity Drop Bounce Animation
// =============================================================================

export function animatePriorityBrickExit(row, onDone) {
  if (!row || reducedMotion.matches) {
    onDone();
    return;
  }
  const list = row.parentElement;
  const allRows = list ? [...list.querySelectorAll('.priority-task')] : [];
  const idx = allRows.indexOf(row);
  const above = idx > 0 ? allRows.slice(0, idx) : [];
  const brickH = row.getBoundingClientRect().height + 10;

  row.classList.add('sakuga-brick-exiting');
  const slideAnim = row.animate([
    { transform: 'translateX(0) rotate(0deg)', opacity: 1 },
    { transform: 'translateX(170px) rotate(5deg)', opacity: 0 }
  ], { duration: 340, easing: 'cubic-bezier(.42, 0, .58, 1)', fill: 'forwards' });

  slideAnim.finished.catch(() => {}).then(() => {
    if (!above.length) {
      onDone();
      return;
    }
    // #1-239 Gravity drop g = 1800 px/s² with 0.32 bounce restitution
    let y = 0;
    let vy = 0;
    let bounces = 0;
    let last = performance.now();
    function step(now) {
      const dt = clamp((now - last) / 1000, 0.001, 0.032);
      last = now;
      vy += 1800 * dt;
      y += vy * dt;
      if (y >= brickH) {
        y = brickH;
        vy = -vy * 0.32;
        bounces += 1;
      }
      above.forEach(el => { el.style.transform = `translateY(${y}px)`; });
      if (bounces < 2) {
        requestAnimationFrame(step);
      } else {
        above.forEach(el => { el.style.transform = ''; });
        onDone();
      }
    }
    requestAnimationFrame(step);
  });
}

// =============================================================================
// #1-241: Time Ruler Picker (惯性刻度时间尺)
// =============================================================================

function parseInputHM(input) {
  const m = String(input?.value || '').match(/T(\d{2}):(\d{2})/);
  if (m) return [Number(m[1]), Number(m[2])];
  return [17, 0];
}

function writeInputHM(input, h, m) {
  if (!input) return;
  const pad = n => String(n).padStart(2, '0');
  const cur = String(input.value || '');
  const datePart = cur.includes('T') ? cur.split('T')[0] : new Date().toISOString().slice(0, 10);
  const next = `${datePart}T${pad(h)}:${pad(m)}`;
  if (input.value !== next) {
    input.value = next;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    input.dispatchEvent(new Event('change', { bubbles: true }));
  }
}

function hydrateTimeRuler(host) {
  if (host.dataset.hydrated === '1') return;
  host.dataset.hydrated = '1';
  const targetId = host.dataset.sakugaRulerFor;
  const input = targetId ? document.getElementById(targetId) : host.previousElementSibling?.querySelector?.('input[type="datetime-local"]');
  if (!input) return;

  const [initH, initM] = parseInputHM(input);
  let stepVal = clamp(Math.round((initH * 60 + initM) / 15), 0, 95);

  host.innerHTML = `<div class="sakuga-ruler-head"><span>左右滑尺快选时刻</span><strong class="sakuga-ruler-readout"></strong></div><canvas class="sakuga-ruler-canvas" aria-hidden="true"></canvas>`;
  const readout = host.querySelector('.sakuga-ruler-readout');
  const canvas = host.querySelector('.sakuga-ruler-canvas');
  const pxPerStep = 22;

  const paint = () => {
    const snapped = clamp(Math.round(stepVal), 0, 95);
    const hh = String(Math.floor((snapped * 15) / 60)).padStart(2, '0');
    const mm = String((snapped * 15) % 60).padStart(2, '0');
    readout.textContent = `${hh}:${mm}`;
    const prep = prepCanvas(canvas);
    if (!prep) return;
    const { ctx, w, h } = prep;
    const cx = w / 2;
    const dark = isDark();
    const ink = dark ? SK.darkInk : SK.ink;

    ctx.clearRect(0, 0, w, h);
    ctx.font = '700 10px "Microsoft YaHei", system-ui, sans-serif';
    ctx.textAlign = 'center';

    const half = Math.ceil(cx / pxPerStep) + 2;
    const start = Math.max(0, Math.floor(stepVal) - half);
    const end = Math.min(95, Math.ceil(stepVal) + half);
    for (let s = start; s <= end; s++) {
      const x = cx + (s - stepVal) * pxPerStep;
      const dist = clamp(Math.abs(x - cx) / (w * 0.48));
      const alpha = clamp(1 - dist * dist, 0.12, 1);
      const isHour = s % 4 === 0;
      const isHalf = s % 2 === 0;
      const tickH = isHour ? 20 : isHalf ? 14 : 8;
      ctx.beginPath();
      ctx.moveTo(x, h - 2);
      ctx.lineTo(x, h - 2 - tickH);
      ctx.strokeStyle = isHour ? SK.line : ink;
      ctx.globalAlpha = alpha;
      ctx.lineWidth = isHour ? 2.2 : 1.4;
      ctx.lineCap = 'round';
      ctx.stroke();
      if (isHour) {
        ctx.fillStyle = ink;
        ctx.fillText(String(s / 4).padStart(2, '0'), x, 11);
      }
    }
    ctx.globalAlpha = 1;
    // Fixed sakura center needle
    ctx.beginPath();
    ctx.moveTo(cx, 15);
    ctx.lineTo(cx, h);
    ctx.strokeStyle = SK.accent;
    ctx.lineWidth = 3;
    ctx.stroke();
    ctx.beginPath();
    ctx.arc(cx, 15, 3.8, 0, TAU);
    ctx.fillStyle = SK.accent;
    ctx.fill();
  };

  let dragging = false;
  let lastX = 0;
  let velocity = 0;
  let lastT = 0;
  let animRaf = 0;

  canvas.addEventListener('pointerdown', e => {
    if (input.disabled) return;
    cancelAnimationFrame(animRaf);
    dragging = true;
    lastX = e.clientX;
    lastT = performance.now();
    velocity = 0;
    canvas.setPointerCapture(e.pointerId);
  });

  canvas.addEventListener('pointermove', e => {
    if (!dragging) return;
    const now = performance.now();
    const dx = e.clientX - lastX;
    const dt = Math.max(8, now - lastT);
    velocity = dx / dt;
    lastX = e.clientX;
    lastT = now;
    stepVal = clamp(stepVal - dx / pxPerStep, 0, 95);
    paint();
  });

  const endDrag = () => {
    if (!dragging) return;
    dragging = false;
    // #1-241 Inertia coast + snap to nearest 15-min mark
    const projected = clamp(Math.round(stepVal - velocity * 8), 0, 95);
    const startVal = stepVal;
    const startMs = performance.now();
    const dur = reducedMotion.matches ? 1 : 280;
    function snap(now) {
      const p = clamp((now - startMs) / dur);
      const ease = 1 - Math.pow(1 - p, 3);
      stepVal = startVal + (projected - startVal) * ease;
      paint();
      if (p < 1) {
        animRaf = requestAnimationFrame(snap);
      } else {
        const h = Math.floor((projected * 15) / 60);
        const m = (projected * 15) % 60;
        writeInputHM(input, h, m);
      }
    }
    animRaf = requestAnimationFrame(snap);
  };

  canvas.addEventListener('pointerup', endDrag);
  canvas.addEventListener('pointercancel', endDrag);
  input.addEventListener('change', () => {
    const [h, m] = parseInputHM(input);
    stepVal = clamp(Math.round((h * 60 + m) / 15), 0, 95);
    paint();
  });

  requestAnimationFrame(paint);
}

// =============================================================================
// #1-225: Scrub Number Field (橡皮筋拖拽数值框)
// =============================================================================

function hydrateScrubField(host) {
  if (host.dataset.hydrated === '1') return;
  host.dataset.hydrated = '1';
  const targetId = host.dataset.sakugaScrubFor;
  const input = targetId ? document.getElementById(targetId) : null;
  if (!input) return;

  const min = Number(host.dataset.min || 5);
  const max = Number(host.dataset.max || 240);
  const step = Number(host.dataset.step || 5);
  const getVal = () => clamp(Number(input.value || 30) || 30, min, max);

  host.innerHTML = `<div class="sakuga-scrub-fill"></div><span class="sakuga-scrub-label">⇄ 拖拽快调耗时</span><div class="sakuga-scrub-ctrl"><button type="button" class="sakuga-scrub-btn" data-delta="-${step}" aria-label="减少耗时">−</button><strong class="sakuga-scrub-val"></strong><button type="button" class="sakuga-scrub-btn" data-delta="${step}" aria-label="增加耗时">+</button></div>`;
  const fill = host.querySelector('.sakuga-scrub-fill');
  const valEl = host.querySelector('.sakuga-scrub-val');

  const sync = v => {
    const frac = clamp((v - min) / Math.max(1, max - min));
    fill.style.transform = `scaleX(${frac})`;
    valEl.textContent = `${v} 分钟`;
  };

  const commit = v => {
    const clamped = clamp(Math.round(v / step) * step, min, max);
    if (String(input.value) !== String(clamped)) {
      input.value = String(clamped);
      input.dispatchEvent(new Event('input', { bubbles: true }));
    }
    sync(clamped);
  };

  host.querySelectorAll('.sakuga-scrub-btn').forEach(btn => {
    btn.addEventListener('click', e => {
      e.stopPropagation();
      if (input.disabled) return;
      commit(getVal() + Number(btn.dataset.delta));
    });
  });

  // #1-225 Rubber-band formula r(d) = 40*(1 - 1/(1+|d|/80)) + e^(-9t)*cos(18t) rebound
  const rubber = d => 40 * (1 - 1 / (1 + Math.abs(d) / 80)) * Math.sign(d);
  let dragging = false;
  let startX = 0;
  let startVal = 30;
  let over = 0;

  host.addEventListener('pointerdown', e => {
    if (input.disabled || e.target.closest('button')) return;
    dragging = true;
    startX = e.clientX;
    startVal = getVal();
    over = 0;
    host.setPointerCapture(e.pointerId);
  });

  host.addEventListener('pointermove', e => {
    if (!dragging) return;
    const dx = e.clientX - startX;
    const raw = startVal + Math.round(dx / 12) * step;
    if (raw < min) {
      commit(min);
      over = rubber((raw - min) * 4);
    } else if (raw > max) {
      commit(max);
      over = rubber((raw - max) * 4);
    } else {
      over = 0;
      commit(raw);
    }
    host.style.transform = over ? `translateX(${over}px)` : '';
  });

  const end = () => {
    if (!dragging) return;
    dragging = false;
    if (Math.abs(over) > 0.5 && !reducedMotion.matches) {
      const startOver = over;
      const t0 = performance.now();
      function bounce(now) {
        const t = (now - t0) / 1000;
        if (t >= 0.45) {
          host.style.transform = '';
          return;
        }
        host.style.transform = `translateX(${startOver * Math.exp(-9 * t) * Math.cos(18 * t)}px)`;
        requestAnimationFrame(bounce);
      }
      requestAnimationFrame(bounce);
    } else {
      host.style.transform = '';
    }
  };

  host.addEventListener('pointerup', end);
  host.addEventListener('pointercancel', end);
  input.addEventListener('input', () => sync(getVal()));
  sync(getVal());
}

// =============================================================================
// Global RAF Loop for Orbs (#1-171..173), Marquees (#1-088), Decision Trees (#2-130)
// =============================================================================

let loopRaf = 0;
let lastFrameMs = 0;

function tickMotionCanvases(nowMs) {
  loopRaf = 0;
  // Throttle ambient decorative canvases to smooth ~32fps to cut idle CPU/GPU usage by >60%
  if (nowMs - lastFrameMs < 30) {
    if (!reducedMotion.matches && !document.hidden) {
      loopRaf = requestAnimationFrame(tickMotionCanvases);
    }
    return;
  }
  lastFrameMs = nowMs;
  const nowSec = nowMs / 1000;
  const orbs = document.querySelectorAll('canvas[data-sakuga-orb]');
  const marquees = document.querySelectorAll('canvas[data-sakuga-marquee]');
  const trees = document.querySelectorAll('canvas[data-sakuga-tree]');

  orbs.forEach(c => drawThinkingOrb(c, nowSec));
  marquees.forEach(c => drawYouthMarquee(c, nowSec));
  trees.forEach(c => drawDecisionTree(c, nowMs));

  if (!reducedMotion.matches && !document.hidden && (orbs.length || marquees.length || trees.length)) {
    loopRaf = requestAnimationFrame(tickMotionCanvases);
  }
}

export function refreshSakugaMotionDom() {
  document.querySelectorAll('[data-sakuga-ruler-for]').forEach(hydrateTimeRuler);
  document.querySelectorAll('[data-sakuga-scrub-for]').forEach(hydrateScrubField);

  if (!loopRaf) {
    const hasCanvases = document.querySelector('canvas[data-sakuga-orb], canvas[data-sakuga-marquee], canvas[data-sakuga-tree]');
    if (hasCanvases) loopRaf = requestAnimationFrame(tickMotionCanvases);
  }
}

let motionInstalled = false;
export function installSakugaMotionSuite() {
  if (motionInstalled) return;
  motionInstalled = true;

  // #1-248 Liquid Create Menu toggle & outside-click dismiss
  document.addEventListener('click', event => {
    const trigger = event.target.closest('[data-liquid-create-trigger]');
    if (trigger) {
      const wrap = trigger.closest('.sakuga-liquid-create');
      if (!wrap) return;
      const open = !wrap.classList.contains('is-open');
      wrap.classList.toggle('is-open', open);
      trigger.setAttribute('aria-expanded', String(open));
      if (open) sakugaStage.emitButtonImpact(trigger.getBoundingClientRect(), '唰！');
      return;
    }
    const menuAction = event.target.closest('.sakuga-liquid-menu [data-action]');
    if (menuAction) {
      document.querySelectorAll('.sakuga-liquid-create.is-open').forEach(w => {
        w.classList.remove('is-open');
        w.querySelector('[data-liquid-create-trigger]')?.setAttribute('aria-expanded', 'false');
      });
      return;
    }
    if (!event.target.closest('.sakuga-liquid-create')) {
      document.querySelectorAll('.sakuga-liquid-create.is-open').forEach(w => {
        w.classList.remove('is-open');
        w.querySelector('[data-liquid-create-trigger]')?.setAttribute('aria-expanded', 'false');
      });
    }

    // #1-249 Action Node Card fan-out toggle
    const nodeCard = event.target.closest('.sakuga-node-card');
    if (nodeCard && !event.target.closest('.sakuga-node-act')) {
      nodeCard.classList.toggle('is-fanned');
    }
  });

  document.addEventListener('keydown', event => {
    if (event.key === 'Escape') {
      document.querySelectorAll('.sakuga-liquid-create.is-open').forEach(w => {
        w.classList.remove('is-open');
        w.querySelector('[data-liquid-create-trigger]')?.setAttribute('aria-expanded', 'false');
      });
    }
  });

  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) refreshSakugaMotionDom();
  });
  reducedMotion.addEventListener('change', () => refreshSakugaMotionDom());
}
