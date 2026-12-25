/*
 * 工作台偏好存储与界面交互动效控制器。
 * 负责登录进出场视图过渡、卡片鼠标聚光灯、侧栏导航胶囊弹性变形、主题圆形裁剪切换及优先任务拖拽/键盘重排。
 */
import { emitDockGooeyTrail } from './sakuga-motion.js';
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
const settingsKey = 'lifepilot.workspace-settings';
let themeTransition;

export function readWorkspaceSettings() {
  try {
    const settings = JSON.parse(localStorage.getItem(settingsKey)) || {};
    return {
      dark: settings.dark === true,
      showTasks: settings.showTasks !== false,
      showCompleted: settings.showCompleted !== false,
      priorityOrder: Array.isArray(settings.priorityOrder) ? settings.priorityOrder : []
    };
  } catch {
    return { dark: false, showTasks: true, showCompleted: true, priorityOrder: [] };
  }
}

export function saveWorkspaceSettings(settings) {
  try { localStorage.setItem(settingsKey, JSON.stringify(settings)); } catch { /* 隐私模式存储受限时仅保留内存中的会话配置 */ }
}

export function playMotion(element, frames, options = {}) {
  if (!element?.animate || reducedMotion.matches) return;
  return element.animate(frames, { duration: 220, easing: 'cubic-bezier(.22, 1, .36, 1)', ...options });
}

// 登录或退出工作台时优先调用浏览器 `ViewTransition` 接口平滑切换；不支持时退回入场位移渐显动画
export async function transitionAccess(entering, update) {
  if (reducedMotion.matches || document.hidden) { update(); return; }
  if (!entering || !document.startViewTransition) {
    update();
    const incoming = document.querySelector(entering ? '.home-shell .daily-layout' : '.auth-panel');
    playMotion(incoming, { opacity: [0, 1], transform: ['translateY(10px) scale(.99)', 'none'] }, { duration: 300 });
    return;
  }
  const html = document.documentElement;
  html.classList.add('access-handoff');
  const transition = document.startViewTransition(update);
  transition.ready.catch(() => {});
  const cleanup = () => html.classList.remove('access-handoff');
  transition.finished.then(cleanup, cleanup);
  await transition.updateCallbackDone;
}

// 在仅限鼠标指针移动时按 `requestAnimationFrame` 节流更新卡片内聚光灯相对百分比坐标
export function installCardSpotlight() {
  const surfaces = '.glass-shell :is(.sakuga-unified-sidebar, .panel, .topbar, .page-head, .calendar-scroll, .original-panel, .board-column, .board-task, .right-rail, .recent-source), .brand-signature, .access-shell .auth-panel, .editor-dialog[open]';
  let card, pointer, frame = 0;

  function setCard(next) {
    if (next === card) return;
    card?.classList.remove('spotlight-lit');
    card = next;
    if (card) card.classList.add('spotlight-card', 'spotlight-lit');
  }

  function paint() {
    frame = 0;
    const { x, y } = pointer;
    const next = document.elementFromPoint(x, y)?.closest(surfaces);
    const bounds = next?.getBoundingClientRect();
    if (!bounds || x < bounds.left || x >= bounds.right || y < bounds.top || y >= bounds.bottom) {
      setCard(null);
      return;
    }
    next.style.setProperty('--spotlight-x', `${(x - bounds.left) / bounds.width * 100}%`);
    next.style.setProperty('--spotlight-y', `${(y - bounds.top) / bounds.height * 100}%`);
    setCard(next);
  }

  function schedule() {
    if (pointer && !frame) frame = requestAnimationFrame(paint);
  }

  function clear() {
    cancelAnimationFrame(frame);
    frame = 0;
    pointer = null;
    setCard(null);
  }

  document.addEventListener('pointermove', event => {
    if (reducedMotion.matches || event.pointerType !== 'mouse') { clear(); return; }
    pointer = { x: event.clientX, y: event.clientY };
    schedule();
  }, { passive: true });
  document.addEventListener('scroll', schedule, { capture: true, passive: true });
  document.documentElement.addEventListener('pointerleave', clear);
  window.addEventListener('blur', clear);
  reducedMotion.addEventListener('change', clear);
}

export function updateDock(dock, page, busy, content) {
  const items = [...dock.querySelectorAll('.home-dock-item')];
  const previous = items.findIndex(item => item.hasAttribute('aria-current'));
  const current = items.findIndex(item => item.dataset.page === page);
  items.forEach(item => { item.disabled = busy; });
  if (previous === current || (busy && previous >= 0)) return;

  const pill = dock.querySelector('.home-dock-selection');
  const start = new DOMMatrixReadOnly(getComputedStyle(pill).transform);
  pill.getAnimations().forEach(animation => animation.cancel());
  items[previous]?.removeAttribute('aria-current');
  pill.hidden = current < 0;
  if (current < 0) return;

  const item = items[current];
  item.setAttribute('aria-current', 'page');
  if (getComputedStyle(pill).display === 'none') {
    if (previous >= 0 && !reducedMotion.matches) {
      playMotion(content, { opacity: [.72, 1], transform: ['translateY(6px)', 'none'] }, { duration: 220 });
    }
    return;
  }
  const height = pill.offsetHeight;
  const endTop = item.offsetTop + (item.offsetHeight - height) / 2;
  const pose = (top, length, width = 1) => `translateY(${top}px) scale(${width}, ${length / height})`;
  pill.style.transform = pose(endTop, height);
  if (previous < 0 || reducedMotion.matches) return;

  const down = current > previous;
  const top = start.m42, bottom = top + start.m22 * height, endBottom = endTop + height;
  const blend = (from, to, fraction) => from + (to - from) * fraction;
  // 朝目标方向移动的前沿先推进、后沿延迟追赶，形成导航胶囊拉伸回弹轨迹
  const frames = [[0, 0, 0, start.m11], [.24, .62, .22, .91], [.53, 1.025, .73, .90],
    [.74, 1.018, 1.035, 1.02], [.89, .994, .989, 1], [1, 1, 1, 1]]
    .map(([offset, front, back, width]) => {
      const y = blend(top, endTop, down ? back : front);
      const end = blend(bottom, endBottom, down ? front : back);
      return { offset, transform: pose(y, Math.max(height * .75, end - y), width) };
    });
  const timing = { duration: 400 };
  // 在旧导航项与新导航项之间发射编号 `#1-147` 的樱色液态拖尾水滴
  emitDockGooeyTrail(items[previous]?.getBoundingClientRect(), item.getBoundingClientRect());
  playMotion(pill, frames, { ...timing, easing: 'linear' });
  playMotion(item.querySelector('.home-dock-glyph'), [
    { transform: 'scale(1)', easing: 'ease-out' },
    { offset: .24, transform: 'scale(.78)', easing: 'cubic-bezier(.22, 1, .36, 1)' },
    { offset: .63, transform: 'scale(1.12)', easing: 'ease-out' },
    { offset: .85, transform: 'scale(.98)', easing: 'ease-out' },
    { transform: 'none' }
  ], { ...timing, easing: 'linear' });
  playMotion(content, { opacity: [.62, 1], transform: [`translateY(${down ? 12 : -12}px)`, 'none'] }, timing);
}

// 以主题按钮中心到视口最远角的欧氏距离为半径，在新视图伪元素上做圆形 `clip-path` 扩散揭示
export function revealTheme(button, update) {
  if (reducedMotion.matches || !document.startViewTransition) { update(); return; }
  themeTransition?.skipTransition();
  const rect = button.getBoundingClientRect();
  const x = rect.x + rect.width / 2, y = rect.y + rect.height / 2;
  const radius = Math.hypot(Math.max(x, innerWidth - x), Math.max(y, innerHeight - y));
  const html = document.documentElement;
  html.classList.add('theme-reveal');
  const transition = document.startViewTransition(update);
  themeTransition = transition;
  transition.ready.then(() => {
    playMotion(html, { clipPath: [`circle(0px at ${x}px ${y}px)`, `circle(${radius}px at ${x}px ${y}px)`] },
      { duration: 460, pseudoElement: '::view-transition-new(root)' });
  }).catch(() => {});
  transition.finished.finally(() => {
    if (themeTransition !== transition) return;
    html.classList.remove('theme-reveal');
    themeTransition = null;
  }).catch(() => {});
}

// 支持指针拖拽与方向键调整优先任务顺序；拖拽位移超过 `6px` 才进入重排态，松手后屏蔽随后的合成点击事件
export function installPrioritySorting(save) {
  let drag;
  let suppressDragClick = false;
  const rows = list => [...list.querySelectorAll('[data-priority-id]')];
  const persist = list => save(rows(list).map(row => row.dataset.priorityId));
  function move(row, before) {
    const list = row.parentElement;
    if (row === before || row.nextElementSibling === before) return;
    const items = rows(list).filter(item => item !== row);
    const positions = items.map(item => item.offsetTop);
    list.insertBefore(row, before);
    items.forEach((item, index) => {
      const distance = positions[index] - item.offsetTop;
      if (distance) playMotion(item, [{ transform: `translateY(${distance}px)` }, { transform: 'none' }]);
    });
  }
  document.addEventListener('pointerdown', event => {
    suppressDragClick = false;
    if (drag?.moving || event.button !== 0 || !event.isPrimary) return;
    drag = null;
    const row = event.target.closest('[data-priority-id]');
    const grip = row?.querySelector('[data-priority-grip]:not(:disabled)');
    if (!grip || event.target.closest('.check-button')) return;
    if (event.pointerType === 'touch' && !event.target.closest('[data-priority-grip]')) return;
    const handle = event.target.closest('button') || row;
    drag = { row, handle, pointer: event.pointerId, start: event.clientY,
      gripOffset: event.clientY - row.getBoundingClientRect().top, originalNext: row.nextElementSibling };
  });
  document.addEventListener('click', event => {
    if (!suppressDragClick || event.detail === 0) return;
    suppressDragClick = false;
    event.preventDefault();
    event.stopImmediatePropagation();
  }, true);
  document.addEventListener('pointermove', event => {
    if (!drag || drag.pointer !== event.pointerId || !drag.row.isConnected) return;
    const { row, handle, start, gripOffset } = drag;
    if (!drag.moving && Math.abs(event.clientY - start) < 6) return;
    drag.moving = true;
    row.classList.add('is-reordering');
    const list = row.parentElement;
    const pointerY = event.clientY - list.getBoundingClientRect().top + list.scrollTop;
    const before = rows(list).find(item => item !== row && pointerY < item.offsetTop + item.offsetHeight / 2) || null;
    move(row, before);
    row.style.transform = `translateY(${pointerY - row.offsetTop - gripOffset}px)`;
    if (!handle.hasPointerCapture(event.pointerId)) handle.setPointerCapture(event.pointerId);
  });
  function finish(event) {
    if (!drag || drag.pointer !== event.pointerId) return;
    const { row, moving, originalNext } = drag;
    drag = null;
    if (!moving || !row.isConnected) return;
    const transform = row.style.transform;
    row.style.transform = '';
    row.classList.remove('is-reordering');
    if (event.type === 'pointercancel') move(row, originalNext);
    else {
      suppressDragClick = true;
      persist(row.parentElement);
      playMotion(row, { transform: [transform || 'none', 'none'] });
    }
  }
  document.addEventListener('pointerup', finish);
  document.addEventListener('pointercancel', finish);
  document.addEventListener('keydown', event => {
    const handle = event.target.closest('[data-priority-grip]');
    if (!handle || !['ArrowUp', 'ArrowDown'].includes(event.key)) return;
    event.preventDefault();
    const row = handle.closest('[data-priority-id]');
    const neighbor = event.key === 'ArrowUp' ? row.previousElementSibling : row.nextElementSibling;
    if (!neighbor) return;
    move(row, event.key === 'ArrowUp' ? neighbor : neighbor.nextElementSibling);
    handle.focus({ preventScroll: true });
    persist(row.parentElement);
  });
}
