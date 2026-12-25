/*
 * 工作台全局动态背景：主层通过 `Paper Shaders`（`Apache-2.0`）渲染赛璐璐融球，
 * 叠加层用 `Canvas 2D` 绘制鼠标网点波纹与漂浮几何星芒（参考 `atom63/halftone-animation`，`MIT` 协议）。
 */
import { ShaderMount } from './third-party/paper-shaders/shader-mount.js';
import { celMetaballsFragmentShader } from './third-party/paper-shaders/shaders/metaballs-cel.js';

const scene = document.querySelector('.home-scene');
const field = scene.querySelector('.home-field');
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');

const hexRgba = (hex, a = 1) => [((hex >> 16) & 255) / 255, ((hex >> 8) & 255) / 255, (hex & 255) / 255, a];

// 低饱和度粉彩融球配色，保证浅色卡片前景文字对比度
const candyColors = [
  hexRgba(0xd0cbff, 0.92), // 浅紫
  hexRgba(0xffcce6, 0.90), // 樱粉
  hexRgba(0xc2f5d8, 0.88), // 薄荷绿
  hexRgba(0xc2e6ff, 0.90), // 天蓝
  hexRgba(0xfff0b0, 0.90), // 柠檬黄
  hexRgba(0xdfd6ff, 0.92)  // 雾紫
];

const speed = 0.24;
let mount;
let attempted = false;

// 轻量 `Canvas 2D` 装饰层状态：负责指针周围网点涟漪与 14 枚漂浮漫画几何符号
let motifCanvas = null;
let motifCtx = null;
let motifRaf = 0;
let motifMoving = false;
let pointer = { x: -999, y: -999, active: false };
const sparkles = Array.from({ length: 14 }, (_, i) => ({
  x: (i * 0.173 + 0.07) % 1,
  y: (i * 0.291 + 0.11) % 1,
  kind: i % 3, // `0` 四角星芒，`1` 空心圆环，`2` 描边三角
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

  // 仅在指针半径 `140px` 的包围盒网格内计算波纹半径，避免遍历全屏格点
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

  // 按归一化坐标与相位绘制缓慢上浮的几何装饰符号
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
      // 四角星芒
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
      // 带偏心高光点的圆环
      motifCtx.beginPath();
      motifCtx.arc(0, 0, sz * 0.68, 0, Math.PI * 2);
      motifCtx.stroke();
      motifCtx.beginPath();
      motifCtx.arc(-sz * 0.18, -sz * 0.18, sz * 0.2, 0, Math.PI * 2);
      motifCtx.fill();
    } else {
      // 描边三角形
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

// 切换当前工作台页面标识并同步背景动效开关；系统开启减弱动态效果或页面隐藏时冻结在静态帧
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
