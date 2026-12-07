/*
 * Sakuga Cel-Shaded Candy Metaballs + Manga Halftone Animated Background
 * Combines Paper Shaders (Apache-2.0) metaball shader with living Manga Halftone &
 * drifting cel-shaded comic sparkles inspired by atom63/halftone-animation (MIT).
 */
import { ShaderMount } from './third-party/paper-shaders/shader-mount.js';
import { celMetaballsFragmentShader } from './third-party/paper-shaders/shaders/metaballs-cel.js';

const scene = document.querySelector('.home-scene');
const field = scene.querySelector('.home-field');
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');

const hexRgba = (hex, a = 1) => [((hex >> 16) & 255) / 255, ((hex >> 8) & 255) / 255, (hex & 255) / 255, a];

// Soft candy pastel cel-shaded orbs harmonized with #1 266–271 Sakuga palette (high legibility behind white comic cards!)
const candyColors = [
  hexRgba(0xd0cbff, 0.92), // Lavender Cel-Shade
  hexRgba(0xffcce6, 0.90), // Sakura Milk
  hexRgba(0xc2f5d8, 0.88), // Mint Soda
  hexRgba(0xc2e6ff, 0.90), // Sky Pop
  hexRgba(0xfff0b0, 0.90), // Sunbeam Lemon
  hexRgba(0xdfd6ff, 0.92)  // Periwinkle Mist
];

const speed = 0.24;
let mount;
let attempted = false;

// Secondary lightweight Canvas 2D layer: Interactive pointer halftone ripple + drifting cel-shaded manga sparkles (✦ / ○ / △)
let motifCanvas = null;
let motifCtx = null;
let motifRaf = 0;
let motifMoving = false;
let pointer = { x: -999, y: -999, active: false };
const sparkles = Array.from({ length: 14 }, (_, i) => ({
  x: (i * 0.173 + 0.07) % 1,
  y: (i * 0.291 + 0.11) % 1,
  kind: i % 3, // 0: 4-point kira star, 1: comic circle, 2: cel triangle
  size: 7 + (i % 4) * 3.5,
  speed: 0.008 + (i % 5) * 0.004,
  phase: i * 1.15,
  col: ['#FF5FA8', '#5A4FD8', '#FFE77A', '#7FE8A2', '#74C9FF'][i % 5]
}));

function ensureMotifLayer() {
  if (motifCanvas?.isConnected) return;
  motifCanvas = document.createElement('canvas');
  motifCanvas.className = 'sakuga-bg-motifs';
  motifCanvas.setAttribute('aria-hidden', 'true');
  scene.appendChild(motifCanvas);
  motifCtx = motifCanvas.getContext('2d');
  resizeMotif();
  window.addEventListener('resize', resizeMotif, { passive: true });
  document.addEventListener('pointermove', e => {
    if (reducedMotion.matches) return;
    pointer = { x: e.clientX, y: e.clientY, active: true };
  }, { passive: true });
  document.documentElement.addEventListener('pointerleave', () => { pointer.active = false; });
}

function resizeMotif() {
  if (!motifCanvas || !motifCtx) return;
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  motifCanvas.width = Math.max(1, Math.floor(window.innerWidth * dpr));
  motifCanvas.height = Math.max(1, Math.floor(window.innerHeight * dpr));
  motifCtx.setTransform(dpr, 0, 0, dpr, 0, 0);
}

function drawMotifFrame(nowMs) {
  motifRaf = 0;
  if (!motifCtx || !motifCanvas) return;
  const w = window.innerWidth;
  const h = window.innerHeight;
  const t = nowMs / 1000;
  const dark = document.documentElement.dataset.workspaceTheme === 'dark';
  const ink = dark ? '#B8B3FF' : '#1D1A4A';

  motifCtx.clearRect(0, 0, w, h);

  // Interactive Manga Halftone pointer ripple wave (atom63/halftone-animation inspired)
  if (pointer.active && !reducedMotion.matches) {
    const step = 20;
    const rad = 140;
    const x0 = Math.max(0, Math.floor((pointer.x - rad) / step) * step);
    const x1 = Math.min(w, pointer.x + rad);
    const y0 = Math.max(0, Math.floor((pointer.y - rad) / step) * step);
    const y1 = Math.min(h, pointer.y + rad);
    for (let gx = x0; gx <= x1; gx += step) {
      for (let gy = y0; gy <= y1; gy += step) {
        const d = Math.hypot(gx - pointer.x, gy - pointer.y);
        if (d > rad) continue;
        const falloff = 1 - d / rad;
        const ripple = 0.5 + 0.5 * Math.sin(d * 0.065 - t * 4.5);
        const r = 1.6 + falloff * ripple * 4.2;
        motifCtx.beginPath();
        motifCtx.arc(gx, gy, r, 0, Math.PI * 2);
        motifCtx.fillStyle = dark ? 'rgba(255, 95, 168, 0.30)' : 'rgba(255, 95, 168, 0.24)';
        motifCtx.fill();
      }
    }
  }

  // Drifting cel-shaded pop-art manga motifs (✦ / ○ / △)
  for (const s of sparkles) {
    const px = ((s.x + Math.sin(t * 0.35 + s.phase) * 0.03 + 1) % 1) * w;
    const py = ((s.y - (motifMoving ? t * s.speed : 0) + 10) % 1) * h;
    const pulse = 0.82 + 0.22 * Math.sin(t * 1.8 + s.phase);
    const sz = s.size * pulse;

    motifCtx.save();
    motifCtx.translate(px, py);
    motifCtx.rotate(Math.sin(t * 0.7 + s.phase) * 0.35);
    motifCtx.globalAlpha = dark ? 0.42 : 0.62;
    motifCtx.fillStyle = s.col;
    motifCtx.strokeStyle = ink;
    motifCtx.lineWidth = 1.6;
    motifCtx.lineJoin = 'round';

    if (s.kind === 0) {
      // 4-point anime kira sparkle ✦
      motifCtx.beginPath();
      for (let i = 0; i < 8; i++) {
        const a = (i / 8) * Math.PI * 2;
        const r = i % 2 === 0 ? sz : sz * 0.28;
        if (i === 0) motifCtx.moveTo(Math.cos(a) * r, Math.sin(a) * r);
        else motifCtx.lineTo(Math.cos(a) * r, Math.sin(a) * r);
      }
      motifCtx.closePath();
      motifCtx.fill();
      motifCtx.stroke();
    } else if (s.kind === 1) {
      // Hollow cel-shaded pop ring ○
      motifCtx.beginPath();
      motifCtx.arc(0, 0, sz * 0.68, 0, Math.PI * 2);
      motifCtx.stroke();
      motifCtx.beginPath();
      motifCtx.arc(-sz * 0.18, -sz * 0.18, sz * 0.2, 0, Math.PI * 2);
      motifCtx.fill();
    } else {
      // Cel-shaded comic triangle △
      motifCtx.beginPath();
      motifCtx.moveTo(0, -sz * 0.8);
      motifCtx.lineTo(sz * 0.74, sz * 0.58);
      motifCtx.lineTo(-sz * 0.74, sz * 0.58);
      motifCtx.closePath();
      motifCtx.fill();
      motifCtx.stroke();
    }
    motifCtx.restore();
  }

  if (motifMoving && !reducedMotion.matches && !document.hidden) {
    motifRaf = requestAnimationFrame(drawMotifFrame);
  }
}

export function showHomeScene(page, moving) {
  if (page) scene.dataset.page = page;
  scene.classList.toggle('is-moving', moving);
  motifMoving = Boolean(moving && !reducedMotion.matches);

  if (mount) {
    mount.setSpeed(moving ? speed : 0);
    ensureMotifLayer();
    if (motifMoving && !motifRaf) {
      motifRaf = requestAnimationFrame(drawMotifFrame);
    } else if (!motifMoving) {
      cancelAnimationFrame(motifRaf);
      motifRaf = 0;
      drawMotifFrame(0);
    }
    return;
  }
  if (!page || attempted) return;
  attempted = true;
  try {
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    mount = new ShaderMount(field, celMetaballsFragmentShader, {
      u_dpr: dpr,
      u_colorBack: hexRgba(0xf7f6fc, 1),
      u_colorInk: hexRgba(0x5a4fd8, 0.55),
      u_colorDot: hexRgba(0x5a4fd8, 0.24),
      u_colors: candyColors,
      u_colorsCount: candyColors.length,
      u_size: 0.78,
      u_count: 10,
      u_originX: 0.5,
      u_originY: 0.5,
      u_worldWidth: 0,
      u_worldHeight: 0,
      u_fit: 0,
      u_scale: 1,
      u_rotation: 0,
      u_offsetX: 0,
      u_offsetY: 0
    }, { alpha: false, antialias: true, powerPreference: 'high-performance' }, moving ? speed : 0, 7400, dpr, 1920 * 1080 * 4);
    mount.canvasElement.addEventListener('webglcontextlost', () => {
      mount.dispose();
      mount = null;
    }, { once: true });
    ensureMotifLayer();
    if (motifMoving && !motifRaf) motifRaf = requestAnimationFrame(drawMotifFrame);
    else drawMotifFrame(0);
  } catch {
    field.replaceChildren();
    motifCanvas?.remove();
    motifCanvas = null;
  }
}
