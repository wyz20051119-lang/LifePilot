/*
 * 登录页流体背景渲染器，改编自 `ThreeUI`（`MIT` 协议，`Meng To`，版本 `68802d5`）。
 * 上游来源：`src/shaders/neuform-isolated/sources/aura-ui-fluid.html`，许可证见 `/third-party/threeui-LICENSE.txt`。
 * 优先使用 `WebGL` 片元着色器绘制赛璐璐色带与网点背景；上下文不可用或丢失时切回 `Canvas 2D` 绘制波纹。
 */
const fragment = `
  precision highp float;
  uniform vec2 resolution;
  uniform vec2 pointer;
  uniform float time;

  vec3 mod289(vec3 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
  vec2 mod289(vec2 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
  vec3 permute(vec3 x) { return mod289(((x*34.0)+1.0)*x); }
  float snoise(vec2 v) {
    const vec4 C = vec4(0.211324865405187, 0.366025403784439, -0.577350269189626, 0.024390243902439);
    vec2 i = floor(v + dot(v, C.yy));
    vec2 x0 = v - i + dot(i, C.xx);
    vec2 i1 = x0.x > x0.y ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
    vec4 x12 = x0.xyxy + C.xxzz;
    x12.xy -= i1;
    i = mod289(i);
    vec3 p = permute(permute(i.y + vec3(0.0, i1.y, 1.0)) + i.x + vec3(0.0, i1.x, 1.0));
    vec3 m = max(0.5 - vec3(dot(x0,x0), dot(x12.xy,x12.xy), dot(x12.zw,x12.zw)), 0.0);
    m *= m;
    m *= m;
    vec3 x = 2.0 * fract(p * C.www) - 1.0;
    vec3 h = abs(x) - 0.5;
    vec3 a0 = x - floor(x + 0.5);
    m *= 1.79284291400159 - 0.85373472095314 * (a0*a0 + h*h);
    vec3 g;
    g.x = a0.x * x0.x + h.x * x0.y;
    g.yz = a0.yz * x12.xz + h.yz * x12.yw;
    return 130.0 * dot(m, g);
  }

  void main() {
    vec2 scale = vec2(resolution.x / resolution.y, 1.0);
    vec2 uv = gl_FragCoord.xy / resolution;
    vec2 p = (uv - vec2(.35, .48)) * scale;
    vec2 cursor = (uv - pointer) * scale;
    float influence = exp(-dot(cursor, cursor) * 7.0);
    p += vec2(-cursor.y, cursor.x) * influence * .97;
    p -= (pointer - vec2(.32, .53)) * vec2(.38, .29);
    vec2 flow = p * 1.42;
    flow += vec2(snoise(flow + time * .13), snoise(flow - time * .11)) * .31;
    float folds = sin((flow.y + .42 * flow.x + .42 * snoise(flow * 1.5 + vec2(0., time * .15))) * 11.0 + time * .24);
    float ridge = pow(.5 + .5 * folds, 3.6);
    float envelope = exp(-dot(p * vec2(.98, 1.18), p * vec2(.98, 1.18)) * 2.3);
    float edge = smoothstep(.80, .98, folds) * smoothstep(.18, .86, flow.x + flow.y + .56);
    vec3 paper = vec3(247., 246., 252.) / 255.;
    vec3 sakugaLav = vec3(206., 201., 255.) / 255.;
    vec3 sakugaPink = vec3(255., 200., 228.) / 255.;
    vec3 sakugaInk = vec3(90., 79., 216.) / 255.;
    // Ultra-crisp quantized cel-shaded metaball bands + sharp Retina manga halftone dot overlay
    float band = smoothstep(.24, .252, ridge * envelope);
    float band2 = smoothstep(.52, .534, edge * envelope + influence * .22);
    float rim = smoothstep(.225, .237, ridge * envelope) - band;
    vec3 color = mix(paper, sakugaLav, band * .88);
    color = mix(color, sakugaPink, band2 * .88);
    color = mix(color, sakugaInk, clamp(rim, 0., 1.) * .52);
    float grid = max(20.0, resolution.y / 44.0);
    vec2 cell = fract(gl_FragCoord.xy / grid) - 0.5;
    float dotR = mix(0.06, 0.21, clamp(ridge * envelope + influence * 0.3, 0., 1.));
    float dotMask = 1.0 - smoothstep(dotR - 0.02, dotR + 0.015, length(cell));
    color = mix(color, sakugaInk, dotMask * 0.20);
    gl_FragColor = vec4(color, 1.0);
  }
`;

// 画布显隐、动效暂停与帧时间状态；指针目标坐标采用左下角为原点的归一化纹理坐标
let canvas = document.querySelector('.auth-fluid');
let visible = false, paused = false, frame = 0, elapsed = 0, previous = 0;
let renderer;
const target = [0.32, 0.53];
const pointer = [...target];

// 使用单个大三角形覆盖全屏裁剪空间，省去四边形拼接缝与额外顶点开销
function createWebGLRenderer() {
  const gl = canvas.getContext('webgl', { alpha: false, antialias: false, powerPreference: 'low-power' });
  if (!gl) return null;
  const program = gl.createProgram();
  function attach(type, source) {
    const shader = gl.createShader(type);
    gl.shaderSource(shader, source);
    gl.compileShader(shader);
    gl.attachShader(program, shader);
    gl.deleteShader(shader);
  }
  attach(gl.VERTEX_SHADER, 'attribute vec2 position; void main() { gl_Position = vec4(position, 0.0, 1.0); }');
  attach(gl.FRAGMENT_SHADER, fragment);
  gl.linkProgram(program);
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) return null;
  gl.useProgram(program);
  const buffer = gl.createBuffer();
  gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
  const position = gl.getAttribLocation(program, 'position');
  gl.enableVertexAttribArray(position);
  gl.vertexAttribPointer(position, 2, gl.FLOAT, false, 0, 0);
  const resolution = gl.getUniformLocation(program, 'resolution');
  const cursor = gl.getUniformLocation(program, 'pointer');
  const clock = gl.getUniformLocation(program, 'time');
  return (width, height) => {
    gl.viewport(0, 0, width, height);
    gl.uniform2f(resolution, width, height);
    gl.uniform2fv(cursor, pointer);
    gl.uniform1f(clock, elapsed);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
  };
}

// `WebGL` 不可用时的 `Canvas 2D` 备选绘制器，用径向渐变与正弦色带模拟背景流动
function create2DRenderer() {
  const context = canvas.getContext('2d', { alpha: false });
  if (!context) return null;
  return (width, height) => {
    const light = context.createRadialGradient(width * pointer[0], height * (1 - pointer[1]), 0,
      width * pointer[0], height * (1 - pointer[1]), width * .8);
    light.addColorStop(0, '#a4b2c4');
    light.addColorStop(1, '#f2f4f6');
    context.fillStyle = light;
    context.fillRect(0, 0, width, height);
    for (let band = 0; band < 6; band++) {
      context.beginPath();
      for (let i = 0; i <= 72; i++) {
        const x = i / 72;
        const bend = Math.exp(-((x - pointer[0]) ** 2) * 22) * (0.5 - pointer[1]) * .41;
        const y = .1 + band * .147 + .12 * Math.sin(x * 7 - elapsed * .8 + band * .73)
          + .073 * Math.sin(x * 13 + elapsed * .52 + band * .9) + bend;
        if (i === 0) context.moveTo(x * width, y * height);
        else context.lineTo(x * width, y * height);
      }
      const color = band % 3 === 1 ? '#496481' : '#f2f4f6';
      context.strokeStyle = color;
      context.globalAlpha = .075;
      context.lineWidth = Math.max(10, height * .056);
      context.stroke();
      context.globalAlpha = .14;
      context.lineWidth = Math.max(2, height * .009);
      context.stroke();
      context.globalAlpha = 1;
    }
  };
}

// 克隆节点替换原画布，释放已绑定或已失效的 `WebGL` 上下文后再获取 `2d` 上下文
function use2D() {
  canvas.replaceWith(canvas.cloneNode(false));
  canvas = document.querySelector('.auth-fluid');
  renderer = create2DRenderer();
  if (renderer) canvas.dataset.renderer = '2d';
}

function draw(now) {
  frame = 0;
  if (!visible || document.hidden) return;
  if (renderer === undefined) {
    renderer = createWebGLRenderer();
    if (renderer) {
      canvas.dataset.renderer = 'webgl';
      canvas.addEventListener('webglcontextlost', () => { use2D(); refresh(); }, { once: true });
    } else use2D();
  }
  if (!renderer) return;
  // 单帧时间步长上限限制为 `50ms`，避免切回后台标签页后时间跳变导致波纹突跳；指针按指数衰减平滑跟随
  const moving = !paused;
  if (moving && previous) {
    const dt = Math.min((now - previous) / 1000, .05);
    elapsed += dt;
    const follow = 1 - Math.exp(-8 * dt);
    pointer[0] += (target[0] - pointer[0]) * follow;
    pointer[1] += (target[1] - pointer[1]) * follow;
  }
  // 设备像素比上限限制为 `2`，兼顾高分屏清晰度与核显填充率开销
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  const width = Math.max(1, Math.round(innerWidth * dpr));
  const height = Math.max(1, Math.round(innerHeight * dpr));
  if (canvas.width !== width || canvas.height !== height) {
    canvas.width = width;
    canvas.height = height;
  }
  renderer(width, height);
  previous = moving ? now : 0;
  if (moving) frame = requestAnimationFrame(draw);
}

function refresh() {
  cancelAnimationFrame(frame);
  previous = 0;
  frame = visible && !document.hidden ? requestAnimationFrame(draw) : 0;
}

export function showAuthFluid(nextVisible, nextPaused) {
  if (visible === nextVisible && paused === nextPaused) return;
  visible = nextVisible;
  paused = nextPaused;
  refresh();
}

// 触屏滑动不更新指针流体偏移；窗口垂直方向屏幕坐标翻转为 `WebGL` 左下原点纹理坐标
window.addEventListener('pointermove', event => {
  if (!visible || paused || event.pointerType === 'touch') return;
  target[0] = event.clientX / innerWidth;
  target[1] = 1 - event.clientY / innerHeight;
}, { passive: true });
window.addEventListener('resize', refresh);
document.addEventListener('visibilitychange', refresh);
