import { ShaderMount } from './third-party/paper-shaders/shader-mount.js';
import { meshGradientFragmentShader } from './third-party/paper-shaders/shaders/mesh-gradient.js';

const scene = document.querySelector('.home-scene');
const field = scene.querySelector('.home-field');
const palette = [0xf2f4f6, 0x8c9db1, 0x496481, 0xd8e0e8, 0xa9b9c9, 0xf2f4f6];
const colors = palette.map(color => [(color >> 16) / 255, ((color >> 8) & 255) / 255, (color & 255) / 255, 1]);
const speed = 0.22;
let mount;
let attempted = false;

export function showHomeScene(page, moving) {
  if (page) scene.dataset.page = page;
  scene.classList.toggle('is-moving', moving);
  if (mount) {
    mount.setSpeed(moving ? speed : 0);
    return;
  }
  if (!page || attempted) return;
  attempted = true;
  try {
    mount = new ShaderMount(field, meshGradientFragmentShader, {
      u_colors: colors,
      u_colorsCount: colors.length,
      u_distortion: 0.48,
      u_swirl: 0.64,
      u_grainMixer: 0,
      u_grainOverlay: 0,
      u_originX: 0.5,
      u_originY: 0.5,
      u_worldWidth: 0,
      u_worldHeight: 0,
      u_fit: 0,
      u_scale: 1,
      u_rotation: 0,
      u_offsetX: 0,
      u_offsetY: 0
    }, { alpha: false, powerPreference: 'low-power' }, moving ? speed : 0, 7400, 1, 640000);
    mount.canvasElement.addEventListener('webglcontextlost', () => {
      mount.dispose();
      mount = null;
    }, { once: true });
  } catch {
    field.replaceChildren();
  }
}
