/*
 * 网页端主应用控制器与单页路由协调中心。
 * 统一管理会话鉴权、工作台全局状态、`URL` 历史同步、带超时控制的接口请求、收集箱截图前端压缩、
 * 候选任务核对与冲突检测、生活计划双策略对比，以及助手、地图规划和 `Ctrl+K` 指令面板的装配。
 */
import { todayPage, calendarPage, dayKey, shiftDay, weekStartFor, taskMatchesStatus, installTimelineDatePicker } from './workspace.js';
import { showAuthFluid } from './auth-fluid.js';
import { showHomeScene } from './home-scene.js';
import { installCardSpotlight, installPrioritySorting, playMotion, readWorkspaceSettings, revealTheme, saveWorkspaceSettings, transitionAccess, updateDock } from './workspace-motion.js';
import { installSakugaVfx, sakugaStage } from './sakuga-vfx.js';
import { installSakugaMotionSuite, refreshSakugaMotionDom, animatePriorityBrickExit } from './sakuga-motion.js';
import { createWebCopilot } from './sakuga-copilot.js';
import { createWebAssistant } from './sakuga-assistant.js';
import { createMapPlanner } from './map-planning.js';
import { createCommandPalette } from './command-palette.js';
import { createRhythmGuardrails } from './rhythm-guardrails.js';
const root = document.querySelector('#app');
const dialog = document.querySelector('#delete-dialog');
const unsavedDialog = document.querySelector('#unsaved-dialog');
const quickDialog = document.querySelector('#quick-dialog');
const eventDialog = document.querySelector('#event-dialog');
const timelineDateDialog = document.querySelector('#timeline-date-dialog');
const themeColorMeta = document.querySelector('meta[name="theme-color"]');
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
// 跨标签页广播登出事件；全局 `state` 汇总连接态、当前视图、待办/来源/日程/计划数据及未保存表单草稿与初始快照
const accountEvents = typeof BroadcastChannel === 'function' ? new BroadcastChannel('lifepilot-account') : null;
const state = {
  settings: readWorkspaceSettings(),
  connected: false, busy: false, initialized: null, settingUp: false, authUsername: '', profile: null, profileDraft: null, health: null,
  page: 'today', todayDay: dayKey(new Date()), mapDay: dayKey(new Date()), weekStart: weekStartFor(), taskView: 'list', tagFilter: '', quickDraft: null, quickKey: null, modalEvent: null,
  tasks: [], sources: [], events: [], plans: {}, planWindow: null, eventDraft: {}, eventBaseline: null, editEventId: null, filter: 'all', search: '', source: null, taskId: null,
  draft: sessionStorage.getItem('lifepilot.draft') || '', draftImage: null, pendingSource: null, pendingNavigation: null,
  candidateDrafts: new Map(), taskDraft: null, taskBaseline: null, taskUpdates: [], planChoices: new Map(), error: '', notice: '', retry: null, deletion: null
};
installPrioritySorting(order => {
  state.settings.priorityOrder = order;
  saveWorkspaceSettings(state.settings);
});
installCardSpotlight();
installSakugaVfx();
installSakugaMotionSuite();
let copilot;
let assistant;
let mapPlanner;
let commandPalette;
let rhythmGuardrails;

const paths = {
  today: '<path d="m3 10 9-7 9 7v10H3Z"/><path d="M9 20v-7h6v7"/>',
  download: '<path d="M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5"/>',
  close: '<path d="m6 6 12 12M6 18 18 6"/>',
  tasks: '<rect x="4" y="4" width="16" height="16" rx="4"/><path d="m8 12 3 3 5-6"/>',
  inbox: '<path d="M4 10 7 4h10l3 6v9a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1Z"/><path d="M4 12h5l1 3h4l1-3h5"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  arrow: '<path d="m9 6 6 6-6 6"/>',
  back: '<path d="m12 5-7 7 7 7M5 12h14"/>',
  refresh: '<path d="M20 7v5h-5M4 17v-5h5"/><path d="M6 7a7 7 0 0 1 12-1l2 3M4 15l2 3a7 7 0 0 0 12-1"/>',
  check: '<path d="m5 12 4 4L19 6"/>',
  grip: '<path stroke-width="2.5" d="M9 5h.01M15 5h.01M9 12h.01M15 12h.01M9 19h.01M15 19h.01"/>',
  calendar: '<rect x="4" y="5" width="16" height="16" rx="3"/><path d="M8 3v4m8-4v4M4 10h16m-11 4h2m3 0h2"/>',
  location: '<path d="M19 10c0 5-7 11-7 11S5 15 5 10a7 7 0 1 1 14 0Z"/><circle cx="12" cy="10" r="2.5"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  search: '<circle cx="10.5" cy="10.5" r="6.5"/><path d="m16 16 4 4"/>',
  shield: '<path d="m12 3 8 3v6c0 4-8 9-8 9s-8-5-8-9V6Z"/><path d="m8 12 3 3 5-6"/>',
  file: '<path d="M14 3H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V9Z"/><path d="M14 3v6h6M8 13h8m-8 4h5"/>',
  logout: '<path d="M10 4H5v16h5m5-12 4 4-4 4m-7-4h11"/>',
  alert: '<circle cx="12" cy="12" r="9"/><path d="M12 7v6m0 3h.01"/>',
  link: '<path d="m10 13 4-4m-5 7-1 1a4 4 0 0 1-6-6l4-4a4 4 0 0 1 6 0m0 10a4 4 0 0 0 6 0l4-4a4 4 0 0 0-6-6l-1 1"/>',
  image: '<rect x="3" y="4" width="18" height="16" rx="2"/><circle cx="9" cy="10" r="1.5"/><path d="m21 15-5-5-6 6-2-2-5 5"/>',
  insights: '<path d="M4.5 18.8h15M6.2 14.5l4-4.1 3.4 3 4.9-6.2M15.2 7.2h3.3v3.3"/>',
  bolt: '<path d="M13.2 3.8 6.2 13h5.6l-1 7.2 7-9.2h-5.6Z"/>',
  mic: '<rect x="9" y="4.2" width="6" height="10.2" rx="3"/><path d="M6.5 11.2a5.5 5.5 0 0 0 11 0M12 17v3.2M9.2 20.2h5.6"/>',
  focus: '<circle cx="12" cy="12" r="8"/><circle cx="12" cy="12" r="3.6"/>',
  scan: '<path d="M4.5 8.5V6.5a2 2 0 0 1 2-2h2M15.5 4.5h2a2 2 0 0 1 2 2v2M19.5 15.5v2a2 2 0 0 1-2 2h-2M8.5 19.5h-2a2 2 0 0 1-2-2v-2M7.5 12h9"/>',
  tag: '<path d="M12 3H5a2 2 0 0 0-2 2v7l9 9 9-9-9-9Z"/><circle cx="7.5" cy="7.5" r="1.3"/>',
  chevron: '<path d="m6 9 6 6 6-6"/>'
};
const icon = (name, size = 18) => `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${paths[name] || paths.file}</svg>`;
const openTimelineDate = installTimelineDatePicker(timelineDateDialog, icon, day => {
  state.todayDay = day;
  syncUrl('replace');
  render();
});
timelineDateDialog.addEventListener('close', () => document.querySelector('#today-date')?.focus({ preventScroll: true }));
const esc = value => String(value ?? '').replace(/[&<>"']/g, char => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[char]));
const disabled = () => state.busy ? 'disabled' : '';
const statusLabel = status => ({ todo: '待办', done: '已完成', postponed: '已延期' }[status] || '待办');
const date = value => value ? new Intl.DateTimeFormat('zh-CN', { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(value)) : '截止时间待确认';
const timezone = Intl.DateTimeFormat().resolvedOptions().timeZone;
const localInput = value => {
  if (!value) return '';
  const time = new Date(value);
  const pad = n => String(n).padStart(2, '0');
  return `${time.getFullYear()}-${pad(time.getMonth() + 1)}-${pad(time.getDate())}T${pad(time.getHours())}:${pad(time.getMinutes())}`;
};

// 统一封装后端 `JSON`/二进制请求：借助 `AbortController` 控制超时（识图与对话 `65s`、常规接口 `30s`），并在 `401` 时自动清理登录态
async function api(path, method = 'GET', body, idempotencyKey, asFile = false) {
  let response;
  const controller = typeof AbortController === 'function' ? new AbortController() : null;
  const timeoutMs = /^\/(sources|calendar\/import-image|assistant\/chat)/.test(path) ? 65000 : 30000;
  const timer = controller ? setTimeout(() => controller.abort(), timeoutMs) : null;
  try {
    response = await fetch(path, {
      method, cache: 'no-store',
      signal: controller?.signal,
      headers: { ...(body ? { 'Content-Type': 'application/json' } : {}), ...(idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {}) },
      ...(body ? { body: JSON.stringify(body) } : {})
    });
  } catch (err) {
    if (err?.name === 'AbortError') {
      throw new Error('请求超时了，稍后再试。');
    }
    throw new Error('连不上本地服务，先确认服务已启动再试。');
  } finally {
    if (timer) clearTimeout(timer);
  }
  if (response.status === 401 && state.connected) clearWorkspace();
  if (!response.ok && ([401, 409].includes(response.status) || /^\/(account|plans|calendar)\//.test(path) || path.endsWith('/update-task'))) {
    const detail = (await response.json().catch(() => ({}))).detail;
    if (typeof detail === 'string') throw Object.assign(new Error(detail), { status: response.status });
  }
  if (!response.ok) throw new Error({
    404: '这条记录已经没了，刷新一下页面吧。',
    409: '内容刚被改过，刷新后再试。',
    422: '填的格式不对，检查下名称、时间和耗时。',
    503: '数据库暂时连不上，稍后再试。'
  }[response.status] || `没保存成功（${response.status}），重试一下。`);
  return response.status === 204 ? null : asFile ? response.blob() : response.json();
}

// 重绘前记录当前焦点元素的选择器与序号，供整页更新或关闭弹窗后恢复键盘焦点
const editorOpeners = new Map();
function focusTarget(element = document.activeElement) {
  let selector = element?.id ? `#${CSS.escape(element.id)}` : '';
  if (!selector && element?.matches('[data-action]')) selector = 'button' + [...element.attributes].filter(attr => attr.name.startsWith('data-')).map(attr => `[${attr.name}="${CSS.escape(attr.value)}"]`).join('');
  if (!selector && element?.matches('button') && element.form?.id) selector = `#${CSS.escape(element.form.id)} button`;
  return selector ? { selector, index: [...document.querySelectorAll(selector)].indexOf(element) } : null;
}
function restoreFocus(target, fallback = false) {
  const element = target && document.querySelectorAll(target.selector)[target.index];
  if (element && !element.disabled && element.checkVisibility()) element.focus({ preventScroll: true });
  else if (fallback) (document.querySelector('dialog[open] input:not(:disabled)') || document.querySelector('#main'))?.focus({ preventScroll: true });
}
const workspaceSection = () => ({ review: 'inbox', detail: 'tasks' }[state.page] || state.page);
function syncHomeMotion() {
  const moving = state.connected && !reducedMotion.matches && !document.hidden;
  showHomeScene(state.connected ? workspaceSection() : null, moving);
}
reducedMotion.addEventListener('change', syncHomeMotion);
document.addEventListener('visibilitychange', syncHomeMotion);

function syncAuthMotion() {
  showAuthFluid(!state.connected, reducedMotion.matches);
}
reducedMotion.addEventListener('change', syncAuthMotion);

let noticeTimer;
const noticeLifetime = 1600;
const noticeExitDuration = 360;
function setNotice(message, { persistent = false } = {}) {
  clearTimeout(noticeTimer);
  state.notice = message;
  if (!message) {
    // 仅移除提示横幅节点，不触发全页重绘，保留当前正在输入的表单焦点与草稿内容
    root.querySelector('.notice')?.remove();
  } else if (!persistent) {
    const wait = noticeLifetime - (reducedMotion.matches ? 0 : noticeExitDuration);
    noticeTimer = setTimeout(dismissNotice, wait);
  }
}

function dismissNotice() {
  state.notice = '';
  const notice = root.querySelector('.notice');
  if (!notice) return;
  const style = getComputedStyle(notice);
  const open = { height: `${notice.offsetHeight}px`, paddingBlock: style.paddingBlock, marginTop: style.marginTop };
  const exit = playMotion(notice, [
    { ...open, opacity: 1, scale: '1' },
    { ...open, opacity: .55, scale: '1.008', offset: .38 },
    { height: '0px', paddingBlock: '0px', marginTop: '0px', opacity: 0, scale: '.985' }
  ], { duration: noticeExitDuration, easing: 'cubic-bezier(.42, 0, .32, 1)', fill: 'forwards' });
  if (!exit) { notice.remove(); return; }
  notice.style.overflow = 'hidden';
  const remove = () => notice.remove();
  exit.finished.then(remove, remove);
}

// 串行执行异步交互动作：锁定 `state.busy`、捕获异常并保存重试闭包，登录态切换时衔接视图过渡动画
async function run(action, retry = true, { accessHandoff = false } = {}) {
  if (state.busy) return;
  const focus = focusTarget(), page = state.page, connected = state.connected;
  const editor = document.querySelector('.editor-dialog[open]');
  state.busy = true;
  state.error = '';
  setNotice('');
  state.retry = null;
  render();
  try { await action(); }
  catch (error) { state.error = error.message; state.retry = retry ? action : null; }
  finally {
    const finish = () => {
      state.busy = false; render();
      if (state.error) (document.querySelector('dialog[open] .error-banner') || document.querySelector('main .error-banner'))?.focus({ preventScroll: true });
      else restoreFocus(editor && !editor.open ? editorOpeners.get(editor) : state.page === page ? focus : { selector: '#main', index: 0 }, true);
    };
    if (accessHandoff && !state.error && connected !== state.connected) await transitionAccess(state.connected, finish);
    else finish();
  }
}

async function load() {
  const [tasks, sources, health] = await Promise.all([api('/tasks'), api('/sources'), api('/health').catch(() => null)]);
  state.tasks = tasks;
  state.sources = sources;
  if (health) state.health = health;
  await loadPlans();
  rhythmGuardrails?.refresh(true);
}

function buildRouteUrl() {
  const params = new URLSearchParams();
  if (state.page && state.page !== 'today') params.set('page', state.page);
  if (state.page === 'today' && state.todayDay && state.todayDay !== dayKey(new Date())) params.set('day', state.todayDay);
  if (state.page === 'map' && state.mapDay && state.mapDay !== dayKey(new Date())) params.set('day', state.mapDay);
  if (state.page === 'tasks' && state.filter && state.filter !== 'all') params.set('filter', state.filter);
  if (state.page === 'calendar' && state.weekStart) params.set('week', state.weekStart);
  if (state.page === 'detail' && state.taskId) params.set('task', state.taskId);
  if (state.page === 'review' && state.source?.id) params.set('source', state.source.id);
  const query = params.toString();
  return query ? `/?${query}` : '/';
}

function syncUrl(mode = 'push') {
  if (!state.connected || mode === 'none') return;
  const target = buildRouteUrl();
  const current = `${location.pathname}${location.search}`;
  if (target === current) return;
  if (mode === 'replace') history.replaceState({ page: state.page }, '', target);
  else history.pushState({ page: state.page }, '', target);
}

// 比对任务详情草稿或个人资料草稿与初始快照的差异，离开页面或后退前如有未保存改动则弹出确认框拦截
function hasUnsavedChanges() {
  if (!state.connected) return false;
  if (state.page === 'detail' && state.taskDraft && state.taskBaseline) {
    try {
      return Object.keys(changesFrom(payload(state.taskDraft, false), state.taskBaseline)).length > 0;
    } catch {
      return true;
    }
  }
  if (state.page === 'profile' && state.profileDraft && state.profile) {
    return ['display_name', 'email', 'bio'].some(key =>
      String(state.profileDraft[key] ?? '').trim() !== String(state.profile[key] ?? '').trim()
    );
  }
  return false;
}

function guardNavigation(proceed) {
  if (!hasUnsavedChanges()) {
    proceed();
    return;
  }
  state.pendingNavigation = proceed;
  unsavedDialog.returnValue = '';
  unsavedDialog.showModal();
}

async function restoreRouteFromLocation(historyMode = 'replace') {
  const params = new URLSearchParams(location.search);
  const requested = params.get('page') || 'today';
  const validPages = new Set(['today', 'inbox', 'tasks', 'calendar', 'plans', 'map', 'profile', 'detail', 'review']);
  const page = validPages.has(requested) ? requested : 'today';
  const datePattern = /^\d{4}-\d{2}-\d{2}$/;

  if (page === 'today') {
    const day = params.get('day');
    state.todayDay = day && datePattern.test(day) ? day : dayKey(new Date());
    show('today', null, historyMode);
  } else if (page === 'tasks') {
    const filter = params.get('filter');
    const validFilters = new Set(['all', 'pending', 'todo', 'postponed', 'overdue', 'done']);
    state.filter = validFilters.has(filter) ? filter : 'all';
    state.search = '';
    state.tagFilter = '';
    show('tasks', null, historyMode);
  } else if (page === 'calendar') {
    const week = params.get('week');
    state.weekStart = week && datePattern.test(week) ? weekStartFor(week) : weekStartFor();
    show('calendar', null, historyMode);
  } else if (page === 'map') {
    const day = params.get('day');
    const focusTid = params.get('task');
    state.mapDay = day && datePattern.test(day) ? day : dayKey(new Date());
    await mapPlanner.loadDay(state.mapDay, { focusTaskId: focusTid || null });
    show('map', null, historyMode);
  } else if (page === 'detail') {
    const tid = params.get('task');
    if (tid && state.tasks.some(task => task.id === tid)) {
      await openTask(tid, historyMode);
    } else {
      show('tasks', null, 'replace');
    }
  } else if (page === 'review') {
    const sid = params.get('source');
    if (sid && state.sources.some(src => src.id === sid)) {
      await openSource(sid, historyMode);
    } else {
      show('inbox', null, 'replace');
    }
  } else {
    show(page, null, historyMode);
  }
}

async function connectWorkspace(profile) {
  state.profile = profile;
  state.connected = true;
  state.settingUp = false;
  await load();
  await restoreRouteFromLocation('replace');
}

function clearWorkspace(forgetDraft = false) {
  if (forgetDraft) sessionStorage.removeItem('lifepilot.draft');
  setNotice('');
  Object.assign(state, { page: 'today', todayDay: dayKey(new Date()), connected: false, profile: null, profileDraft: null, health: null,
    sources: [], tasks: [], events: [], plans: {}, planWindow: null, eventDraft: {}, eventBaseline: null, editEventId: null,
    source: null, taskId: null, taskDraft: null, taskBaseline: null, pendingNavigation: null, error: '', retry: null,
    taskUpdates: [], quickDraft: null, quickKey: null, modalEvent: null, deletion: null });
  if (forgetDraft) { state.draft = ''; state.draftImage = null; state.pendingSource = null; }
  state.candidateDrafts.clear();
  state.planChoices.clear();
  for (const editor of [quickDialog, eventDialog, timelineDateDialog, dialog, unsavedDialog]) if (editor.open) editor.close('cancel');
  if (`${location.pathname}${location.search}` !== '/') history.replaceState(null, '', '/');
}

accountEvents?.addEventListener('message', ({ data }) => {
  if (data !== 'logout' || !state.connected) return;
  clearWorkspace(true);
  render();
});

async function loadPlans() {
  const [events, plans, planChanges] = await Promise.all([
    api('/calendar/events'),
    api('/plans/state'),
    api('/plans/changes?limit=15').catch(() => [])
  ]);
  state.events = events;
  state.plans = plans;
  state.planChanges = Array.isArray(planChanges) ? planChanges : [];
}

function show(page, taskId = null, historyMode = 'push') {
  state.page = page;
  state.taskId = taskId;
  state.taskDraft = null;
  if (page !== 'profile') state.profileDraft = null;
  state.taskBaseline = page === 'detail' ? state.tasks.find(task => task.id === taskId) : null;
  state.error = '';
  setNotice('');
  state.retry = null;
  syncUrl(historyMode);
  render();
  window.scrollTo({ top: 0 });
}

function beginInput() {
  show('inbox');
  document.querySelector('#source-text')?.focus();
}

function openTaskSearch() {
  state.filter = 'all';
  state.tagFilter = '';
  show('tasks');
  document.querySelector('#task-search').focus();
}

async function openSource(id, historyMode = 'push') {
  const [result, tasks] = await Promise.all([api(`/sources/${id}/extract`, 'POST'), api('/tasks')]);
  state.tasks = tasks;
  state.source = result;
  state.page = 'review';
  state.taskDraft = null;
  state.profileDraft = null;
  syncUrl(historyMode);
  window.scrollTo({ top: 0 });
}

async function openTask(id, historyMode = 'push') {
  state.taskUpdates = await api(`/tasks/${id}/updates`);
  show('detail', id, historyMode);
}

function updateTask(task) {
  const index = state.tasks.findIndex(item => item.id === task.id);
  const changed = index < 0 || state.tasks[index].revision !== task.revision;
  if (index < 0) state.tasks.unshift(task);
  else state.tasks[index] = task;
  if (state.page === 'detail' && state.taskId === task.id) state.taskBaseline = task;
  if (changed) for (const key of ['confirmed', 'proposal']) if (state.plans[key]) state.plans[key] = { ...state.plans[key], is_stale: true };
}

function navigation() {
  const items = [['today', '今日总览', 'today'], ['inbox', '信息收集箱', 'inbox'], ['tasks', '我的任务', 'tasks'], ['calendar', '周日历', 'calendar'], ['plans', '生活计划', 'clock'], ['map', '地图规划', 'location']];
  const tools = [
    ['open-disruption', '突发重排', 'bolt'],
    ['open-focus', '沉浸专注', 'focus'],
    ['open-timetable', '拍课表', 'scan'],
    ['open-rhythm', '节奏边界', 'shield']
  ];
  return `<div class="sakuga-unified-sidebar"><nav class="home-dock" aria-label="主要导航与快捷工具"><span class="home-dock-selection" aria-hidden="true" hidden></span>${items.map(([page, label, name]) =>
    `<button type="button" class="home-dock-item" data-action="nav" data-page="${page}" aria-label="${label}"><span class="home-dock-glyph">${icon(name, 21)}</span><span class="home-dock-label" aria-hidden="true">${label}</span></button>`
  ).join('')}${tools.map(([act, label, name]) =>
    `<button type="button" class="home-dock-item sakuga-dock-tool" data-action="${act}" aria-label="${label}"><span class="home-dock-glyph">${icon(name, 21)}</span><span class="home-dock-label" aria-hidden="true">${label}</span></button>`
  ).join('')}</nav></div>`;
}

function workspaceFooter() {
  return `<footer class="home-footer" aria-label="工作空间控制">
    <button type="button" class="icon-button" data-action="disconnect" aria-label="断开连接" title="断开连接" ${disabled()}>${icon('logout')}</button>
  </footer>`;
}

function heading(title, subtitle, action = '') {
  const today = new Date();
  return `<div class="page-head"><div><h1>${esc(title)}</h1>${subtitle ? `<p>${esc(subtitle)}</p>` : ''}</div>${action || `<div class="head-meta"><strong>${new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric' }).format(today)}</strong>${new Intl.DateTimeFormat('zh-CN', { weekday: 'long' }).format(today)}</div>`}</div>`;
}

function guide() {
  // `#1-172` 搜索思考球与 `#1-249` 四步使用引导卡（悬停或点击展开快捷操作按钮）
  return `<div class="rail-section">
    <div class="sakuga-rail-head">
      <div><h2>从碎片，到事务</h2><p class="rail-description">悬停卡片可快捷操作</p></div>
      <canvas class="sakuga-orb-canvas" data-sakuga-orb="searching" aria-hidden="true"></canvas>
    </div>
    <div class="sakuga-node-list">
      <article class="sakuga-node-card"><span class="sakuga-node-num c1">01</span><div class="sakuga-node-copy"><strong>先收进来</strong><p>贴段聊天、通知或传张截图</p></div><div class="sakuga-node-acts"><button type="button" class="sakuga-node-act pink" data-action="example">示例</button></div></article>
      <article class="sakuga-node-card"><span class="sakuga-node-num c2">02</span><div class="sakuga-node-copy"><strong>自动拎重点</strong><p>提炼出具体事项，原文留作依据</p></div><div class="sakuga-node-acts"><button type="button" class="sakuga-node-act" data-action="pick-image">截图</button></div></article>
      <article class="sakuga-node-card"><span class="sakuga-node-num c3">03</span><div class="sakuga-node-copy"><strong>由你定夺</strong><p>改改细节，决定留哪几条</p></div><div class="sakuga-node-acts"><button type="button" class="sakuga-node-act mint" data-action="nav" data-page="tasks">任务</button></div></article>
      <article class="sakuga-node-card"><span class="sakuga-node-num c4">04</span><div class="sakuga-node-copy"><strong>排进日程</strong><p>顺路连办、避开作息，确认就生效</p></div><div class="sakuga-node-acts"><button type="button" class="sakuga-node-act sky" data-action="nav" data-page="plans">排程</button><button type="button" class="sakuga-node-act pink" data-action="open-disruption">突发</button></div></article>
    </div>
  </div>`;
}

function rail() {
  return `<aside class="right-rail" aria-label="使用提示与最近来源">${guide()}<div><div class="recent-heading"><h2>最近收集</h2><button class="text-button" type="button" data-action="nav" data-page="inbox" aria-label="查看全部来源" ${disabled()}>${icon('arrow', 16)}</button></div>
    ${state.sources.length ? `<div class="recent-stack" aria-label="最近收集的来源">${state.sources.slice(0, 3).map(source => `<button type="button" class="recent-source" data-action="source" data-id="${source.id}" aria-label="查看来源：${esc(source.text.slice(0, 30))}" ${disabled()}><span>${esc(source.text)}</span><small>${esc(date(source.created_at))}</small></button>`).join('')}</div>` : '<p class="rail-description">你发进来的消息和截图，都会留在这里。</p>'}</div></aside>`;
}

function empty(title, message, action = '') {
  return `<div class="empty-state"><div class="empty-symbol">${icon('inbox', 26)}</div><h2>${esc(title)}</h2><p>${esc(message)}</p>${action}</div>`;
}

function tasksList(now = new Date()) {
  const query = state.search.trim().toLowerCase();
  const tasks = state.tasks.filter(task => taskMatchesStatus(task, state.filter, now) && (!state.tagFilter || (task.tags || []).includes(state.tagFilter)) && `${task.title} ${task.location || ''} ${(task.tags || []).join(' ')} ${task.notes || ''}`.toLowerCase().includes(query))
    .sort((a, b) => (a.status === 'done') - (b.status === 'done') || (a.deadline ? new Date(a.deadline).getTime() : Infinity) - (b.deadline ? new Date(b.deadline).getTime() : Infinity));
  if (state.taskView === 'board') return `<div class="task-board">${[['todo', '待办'], ['postponed', '延期'], ['done', '已完成']].map(([status, label]) => `<section class="board-column" data-board-status="${status}"><h2><span class="board-status-dot ${status}"></span>${label}<small>${tasks.filter(t => t.status === status).length}</small></h2>${tasks.filter(t => t.status === status).map(task => `<article class="board-task"><button class="task-open" data-action="task" data-id="${task.id}" aria-label="查看任务：${esc(task.title)}" ${disabled()}><strong>${esc(task.title)}</strong><small>${esc(date(task.deadline))}</small><span class="task-labels">${(task.tags || []).map(tag => `<span>${esc(tag)}</span>`).join('')}</span>${task.notes ? `<p>${esc(task.notes.slice(0, 90))}</p>` : ''}</button><div class="board-task-actions"><button class="text-button" data-action="toggle" data-id="${task.id}" ${disabled()}>${icon('check', 14)}${status === 'done' ? '恢复待办' : '完成任务'}</button>${task.location ? `<button type="button" class="map-inline-locate" data-action="locate-map" data-id="${task.id}" ${disabled()}>${icon('location', 13)}定位</button>` : ''}</div></article>`).join('') || '<p class="board-empty">这里暂时没有任务</p>'}</section>`).join('')}</div>`;
  return tasks.length ? `<div class="panel"><div class="task-group-label">${icon('tasks', 14)}${state.filter === 'done' ? '已完成' : state.filter === 'all' ? '全部任务' : '待办清单'}<span>· ${tasks.length} 项</span></div>${tasks.map(task => `<article class="task-row ${task.status === 'done' ? 'done' : ''}">
    <button type="button" class="check-button ${task.status === 'done' ? 'checked' : ''}" data-action="toggle" data-id="${task.id}" aria-label="${task.status === 'done' ? '恢复待办' : '标记完成'}：${esc(task.title)}" aria-pressed="${task.status === 'done'}" ${disabled()}>${task.status === 'done' ? icon('check', 15) : ''}</button>
    <button type="button" class="task-open" data-action="task" data-id="${task.id}" aria-label="查看任务：${esc(task.title)}" ${disabled()}><div class="task-title-line"><span class="task-title">${esc(task.title)}</span>${task.priority === 'high' ? '<span class="tag warning">高优先级</span>' : task.status === 'postponed' ? '<span class="tag warning">已延期</span>' : ''}</div>
      <span class="task-meta"><span class="${taskMatchesStatus(task, 'overdue', now) ? 'overdue' : ''}">${icon('calendar', 14)}${esc(date(task.deadline))}</span><span>${icon('location', 14)}${esc(task.location || '未填地点')}</span><span>${icon('clock', 14)}${task.duration_minutes ? `${task.duration_minutes} 分钟` : '未填耗时'}</span></span><span class="task-labels">${(task.tags || []).map(tag => `<span>${esc(tag)}</span>`).join('')}</span>
    </button>${rhythmGuardrails ? rhythmGuardrails.renderServiceActionBar(task, { taskId: task.id }) : ''}${task.location ? `<button type="button" class="map-inline-locate" data-action="locate-map" data-id="${task.id}" aria-label="在地图中定位：${esc(task.title)}" title="在地图中定位" ${disabled()}>${icon('location', 13)}定位</button>` : ''}<span class="task-chevron">${icon('arrow', 16)}</span></article>`).join('')}</div>` : `<div class="panel">${empty(state.search || state.filter !== 'all' ? '没找到相关任务' : '还没有待办', state.search || state.filter !== 'all' ? '换个词或筛选条件试试。' : '把消息丢进收集箱，确认后就会出现在这里。', state.search || state.filter !== 'all' ? '' : `<button type="button" class="button secondary" data-action="new">${icon('plus', 16)}添加第一条信息</button>`)}</div>`;
}

function tagFilterDropdown() {
  const tagCounts = new Map();
  for (const task of state.tasks) {
    for (const tag of task.tags || []) {
      tagCounts.set(tag, (tagCounts.get(tag) || 0) + 1);
    }
  }
  const tags = [...tagCounts.keys()];
  const dotColors = ['lavender', 'sky', 'pink', 'mint', 'yellow', 'peach'];
  const hasActive = Boolean(state.tagFilter);
  const activeLabel = state.tagFilter || '全部标签';
  const optionsHtml = [
    `<button type="button" class="sakuga-tag-option ${!hasActive ? 'is-selected' : ''}" role="option" aria-selected="${!hasActive}" data-action="select-tag" data-tag=""><span class="sakuga-tag-opt-left"><span class="sakuga-tag-dot all"></span><span class="sakuga-tag-opt-name">全部标签</span></span><span class="sakuga-tag-opt-right"><span class="sakuga-tag-count">${state.tasks.length}</span>${!hasActive ? `<span class="sakuga-tag-check">${icon('check', 13)}</span>` : ''}</span></button>`,
    ...tags.map((tag, idx) => {
      const selected = state.tagFilter === tag;
      return `<button type="button" class="sakuga-tag-option ${selected ? 'is-selected' : ''}" role="option" aria-selected="${selected}" data-action="select-tag" data-tag="${esc(tag)}"><span class="sakuga-tag-opt-left"><span class="sakuga-tag-dot ${dotColors[idx % dotColors.length]}"></span><span class="sakuga-tag-opt-name">${esc(tag)}</span></span><span class="sakuga-tag-opt-right"><span class="sakuga-tag-count">${tagCounts.get(tag)}</span>${selected ? `<span class="sakuga-tag-check">${icon('check', 13)}</span>` : ''}</span></button>`;
    })
  ].join('');
  return `<div class="sakuga-tag-dropdown" id="tag-filter-dropdown"><button type="button" class="sakuga-tag-trigger ${hasActive ? 'is-active' : ''}" id="tag-filter" data-action="toggle-tag-menu" aria-haspopup="listbox" aria-expanded="false" aria-label="筛选标签" ${disabled()}><span class="sakuga-tag-trigger-ico">${icon('tag', 14)}</span><span class="sakuga-tag-trigger-label">${esc(activeLabel)}</span><span class="sakuga-tag-trigger-caret">${icon('chevron', 14)}</span></button><div class="sakuga-tag-menu" role="listbox" aria-label="标签列表" hidden><div class="sakuga-tag-menu-list">${optionsHtml}</div>${tags.length ? '' : '<div class="sakuga-tag-empty">给任务添加标签后会显示在这里</div>'}</div></div>`;
}

function taskPage() {
  const now = new Date();
  const doneCount = state.tasks.filter(t => t.status === 'done').length;
  const totalCount = state.tasks.length;
  const doneRatio = totalCount ? doneCount / totalCount : 0;
  return `${heading('我的任务', '', `<button type="button" class="button" data-action="new" ${disabled()}>${icon('plus')}新增事务</button>`)}
    <div class="content-grid"><div class="content-main"><div class="task-toolbar"><div class="filters" aria-label="任务状态筛选">${[['all', '全部'], ['pending', '未完成'], ['todo', '待办'], ['postponed', '延期'], ['overdue', '逾期'], ['done', '已完成']].map(([value, label]) => `<button type="button" class="filter ${state.filter === value ? 'active' : ''}" data-action="filter" data-filter="${value}" aria-pressed="${state.filter === value}" ${disabled()}>${label}<span>${state.tasks.filter(t => taskMatchesStatus(t, value, now)).length}</span></button>`).join('')}</div><label class="search-box">${icon('search', 16)}<input type="search" name="search" autocomplete="off" aria-label="搜索任务" placeholder="名称、地点、标签或备注…" id="task-search" value="${esc(state.search)}" ${disabled()}></label></div>
    <div class="task-view-toolbar"><div class="view-switch"><button data-action="task-view" data-view="list" aria-label="列表视图" aria-pressed="${state.taskView === 'list'}" ${disabled()}>列表</button><button data-action="task-view" data-view="board" aria-label="看板视图" aria-pressed="${state.taskView === 'board'}" ${disabled()}>看板</button></div>${tagFilterDropdown()}<button class="text-button" data-action="quick-add" ${disabled()}>${icon('plus', 16)}直接建任务</button></div>
    <div class="panel panel-padding sakuga-storm-wrap tasks-storm-panel" data-storm-ratio="${doneRatio}"><div class="sakuga-storm-head"><span>总任务进度</span><strong>${totalCount ? `${Math.round(doneRatio * 100)}%（${doneCount} / ${totalCount}）` : '待创建'}</strong></div><div class="sakuga-storm-track" role="progressbar" aria-label="总任务进度" aria-valuemin="0" aria-valuemax="${totalCount}" aria-valuenow="${doneCount}"><span></span></div></div>
    <div id="task-results">${tasksList(now)}</div></div>${rail()}</div>`;
}

function sourceRow(source) {
  const saved = state.tasks.filter(task => task.source_id === source.id).length;
  return `<article class="source-row" data-source-row="${source.id}"><div class="source-row-head"><span class="source-date">${icon(source.has_image ? 'image' : 'file', 15)}${esc(date(source.created_at))}${source.has_image ? '<span class="tag">截图</span>' : ''}</span><span class="tag ${saved ? 'success' : ''}">${saved ? `已确认 ${saved} 项` : source.candidates ? `${source.candidates.length} 项候选` : '待整理'}</span></div><p class="source-text">${esc(source.text)}</p><div class="source-actions"><button type="button" class="text-button" data-action="source" data-id="${source.id}" ${disabled()}>${source.candidates ? '查看候选任务' : '整理这条信息'}${icon('arrow', 15)}</button><button type="button" class="text-button danger-text" data-action="delete-source" data-id="${source.id}" ${disabled()}>删除来源</button></div></article>`;
}

function inboxPage() {
  const imgHint = state.health?.vision_enabled
    ? '提交后会自动识别截图内容'
    : state.health?.ocr_available
      ? (state.health?.llm_configured ? '提交后会自动识图并提取任务' : '提交后会自动识图并整理任务')
      : state.health?.llm_configured
        ? '当前模型暂不支持识图，提交后可对着截图核对'
        : '当前为离线模式，提交后可对着截图核对';
  return `${heading('信息收集箱', '')}<canvas class="sakuga-marquee-canvas" data-sakuga-marquee data-items="脑子说记住了，其实是骗你的|群消息 99+？直接糊进来让 AI 帮你翻|取件码截图丢过来，告别驿站原地翻相册|快递、还书、打印一趟顺路打包带走|突发加课别慌，一键救场保住睡眠|先丢收集箱，待办落不落单全凭你发落" aria-hidden="true"></canvas><div class="content-grid"><div class="content-main"><form id="source-form" autocomplete="off" class="panel panel-padding composer"><div class="composer-heading">${icon('inbox', 20)}<h2><label for="source-text">生活信息</label></h2></div>${rhythmGuardrails ? rhythmGuardrails.renderInboxDiscoveryStrip() : ''}<textarea class="field-input" id="source-text" name="text" maxlength="10000" placeholder="输入或粘贴生活信息" ${disabled()}>${esc(state.draft)}</textarea>${state.draftImage ? `<div class="image-attachment"><img src="${state.draftImage.previewUrl}" alt="待识别截图预览"><div class="image-attachment-meta"><strong>${esc(state.draftImage.name)}</strong><small>${imgHint}</small></div><button type="button" class="text-button danger-text" data-action="clear-image" ${disabled()}>移除截图</button></div>` : ''}<div class="composer-bottom"><div class="composer-help"><span id="draft-counter">${state.draft.length} / 10000</span><input type="file" id="source-image-input" accept="image/png,image/jpeg,image/webp" hidden><button class="text-button" type="button" data-action="pick-image" ${disabled()}>${icon('image', 15)}上传截图</button><button class="text-button" type="button" data-action="example" ${disabled()}>试填一条示例</button></div><button type="submit" class="button" ${disabled()}>提取候选任务${icon('arrow', 16)}</button></div></form>
    <div class="section-heading"><h2>已收集的信息</h2><small>${state.sources.length} 条来源</small></div><div class="panel">${state.sources.length ? state.sources.map(sourceRow).join('') : empty('收集箱还是空的', '贴段文字或传张截图进来，这里不会读取你的其他应用。')}</div></div>${rail()}</div>`;
}

function fields(task, prefix, locked = false) {
  const off = key => state.busy || locked || (task.updateTaskId && !(task.updateFields || []).includes(key)) ? 'disabled' : '';
  return `<div class="form-grid"><div class="field full"><label for="${prefix}-title">任务名称</label><input class="field-input" id="${prefix}-title" name="title" value="${esc(task.title)}" required maxlength="200" ${off('title')}></div>
    <div class="field"><label for="${prefix}-location">地点</label><input class="field-input" id="${prefix}-location" name="location" value="${esc(task.location || '')}" maxlength="200" placeholder="待补充" ${off('location')}></div>
    <div class="field"><label for="${prefix}-deadline">截止时间</label><input class="field-input" type="datetime-local" step="any" id="${prefix}-deadline" name="deadline" value="${esc(task.deadlineLocal ?? localInput(task.deadline))}" data-original="${esc(task.originalDeadline ?? task.deadline ?? '')}" ${off('deadline')}><div class="sakuga-ruler-box" data-sakuga-ruler-for="${prefix}-deadline"></div></div>
    <div class="field"><label for="${prefix}-duration">预计耗时（分钟）</label><input class="field-input" type="number" id="${prefix}-duration" name="duration_minutes" min="1" max="1440" step="1" value="${esc(task.duration_minutes ?? '')}" placeholder="1–1440" ${off('duration_minutes')}><div class="sakuga-scrub-box" data-sakuga-scrub-for="${prefix}-duration" data-min="5" data-max="240" data-step="5"></div></div>
    <div class="field"><label for="${prefix}-priority">优先级</label><select class="field-input" id="${prefix}-priority" name="priority" ${off('priority')}>${[['normal', '普通'], ['high', '高'], ['low', '低']].map(([value, name]) => `<option value="${value}" ${task.priority === value ? 'selected' : ''}>${name}</option>`).join('')}</select></div><div class="field full"><label for="${prefix}-tags">标签</label><input class="field-input" id="${prefix}-tags" name="tags" value="${esc(task.tagsLocal ?? (task.tags || []).join(', '))}" placeholder="输入标签" ${off('tags')}></div><div class="field full"><label for="${prefix}-notes">备注</label><textarea class="field-input" id="${prefix}-notes" name="notes" rows="3" maxlength="4000" placeholder="添加备注" ${off('notes')}>${esc(task.notes || '')}</textarea></div></div>`;
}

function originalPanel(source, evidence) {
  const engineMap = {
    'llm-multimodal-v1': 'AI 大模型解析',
    'llm-ocr-v1': 'AI + 本地 OCR',
    'rules-ocr-v1': '本地 OCR + 规则',
    'rules-v1': '规则解析'
  };
  const engineLabel = engineMap[source?.extractor] || '规则解析';
  const preview = source?.image_data && source?.image_mime
    ? `<img class="source-preview-image" src="data:${esc(source.image_mime)};base64,${esc(source.image_data)}" alt="来源截图预览">`
    : '';
  const ocrBlock = source?.ocr_text
    ? `<div class="ocr-text-box"><small>截图 OCR 识别原文（${esc(source.ocr_engine || 'local-ocr')}）</small><p class="source-text">${esc(source.ocr_text)}</p></div>`
    : '';
  return `<div class="original-panel"><h2>${icon(source?.has_image ? 'image' : 'file', 18)} 原始信息</h2>${preview}${ocrBlock}<p class="source-text">${esc(source?.text || evidence || '来源已发生变化，请刷新后查看。')}</p>${source ? `<div class="original-meta"><span>收集于 ${esc(date(source.created_at))}</span></div>` : ''}</div>`;
}

function reviewFields(task, prefix, locked = false, extra = '') {
  const off = key => state.busy || locked || (task.updateTaskId && !(task.updateFields || []).includes(key)) ? 'disabled' : '';
  const hasMore = Boolean(task.updateTaskId || task.notes || (task.tags && task.tags.length) || task.tagsLocal || (task.review?.related_tasks?.length));
  return `<div class="form-grid review-grid-compact">
    <div class="field full"><label for="${prefix}-title">任务名称</label><input class="field-input" id="${prefix}-title" name="title" value="${esc(task.title)}" required maxlength="200" ${off('title')}></div>
    <div class="field"><label for="${prefix}-deadline">截止时间</label><input class="field-input" type="datetime-local" step="any" id="${prefix}-deadline" name="deadline" value="${esc(task.deadlineLocal ?? localInput(task.deadline))}" data-original="${esc(task.originalDeadline ?? task.deadline ?? '')}" ${off('deadline')}></div>
    <div class="field"><label for="${prefix}-location">地点</label><input class="field-input" id="${prefix}-location" name="location" value="${esc(task.location || '')}" maxlength="200" placeholder="输入地点" ${off('location')}></div>
    <div class="field"><label for="${prefix}-duration">预计耗时（分钟）</label><input class="field-input" type="number" id="${prefix}-duration" name="duration_minutes" min="1" max="1440" step="1" value="${esc(task.duration_minutes ?? '')}" placeholder="1–1440" ${off('duration_minutes')}></div>
    <div class="field"><label for="${prefix}-priority">优先级</label><select class="field-input" id="${prefix}-priority" name="priority" ${off('priority')}>${[['normal', '普通'], ['high', '高'], ['low', '低']].map(([value, name]) => `<option value="${value}" ${task.priority === value ? 'selected' : ''}>${name}</option>`).join('')}</select></div>
  </div>
  <details class="review-more" ${hasMore ? 'open' : ''}>
    <summary>更多选项（标签、备注、关联已有任务）</summary>
    <div class="review-more-body">
      ${extra}
      <div class="form-grid review-grid-compact">
        <div class="field"><label for="${prefix}-tags">标签</label><input class="field-input" id="${prefix}-tags" name="tags" value="${esc(task.tagsLocal ?? (task.tags || []).join(', '))}" placeholder="输入标签" ${off('tags')}></div>
        <div class="field"><label for="${prefix}-notes">备注</label><input class="field-input" id="${prefix}-notes" name="notes" maxlength="4000" value="${esc(task.notes || '')}" placeholder="添加备注" ${off('notes')}></div>
      </div>
    </div>
  </details>`;
}

const dismissedCandidates = new Set();

function reviewPage() {
  const source = state.source;
  const confirmed = new Set(source.confirmed_indices);
  const activeIndices = source.candidates.map((_, i) => i).filter(i => !dismissedCandidates.has(`${source.id}:${i}`));
  const remaining = activeIndices.filter(i => !confirmed.has(i)).length;
  return `<button type="button" class="text-button back-button" data-action="nav" data-page="inbox" ${disabled()}>${icon('back', 16)}返回收集箱</button>${heading('确认候选任务', '')}
  <div class="content-grid"><div class="content-main">${activeIndices.length ? `<div class="panel review-progress" data-source="${source.id}" data-progress="${confirmed.size}" data-total="${activeIndices.length}">
    <div class="review-progress-head"><strong>确认进度 · ${confirmed.size} / ${activeIndices.length}</strong>${remaining > 1 ? `<button type="button" class="button review-confirm-all" data-action="confirm-all-candidates" ${disabled()}>${icon('check', 15)}全部确认保存</button>` : ''}</div>
    <div class="review-track" role="progressbar" aria-label="候选确认进度" aria-valuemin="0" aria-valuemax="${activeIndices.length}" aria-valuenow="${confirmed.size}"><span></span></div>
  </div>` : ''}${activeIndices.length ? activeIndices.map(index => {
    const candidate = source.candidates[index];
    const locked = confirmed.has(index);
    const draft = locked ? candidate : state.candidateDrafts.get(`${source.id}:${index}`) || candidate;
    if (locked) {
      return `<div class="panel review-confirmed-bar" data-candidate="${index}"><div class="review-confirmed-copy"><span class="tag success">${icon('check', 12)}已确认</span><strong>${esc(draft.title)}</strong></div><button class="text-button" type="button" data-action="nav" data-page="tasks" ${disabled()}>前往我的任务${icon('arrow', 14)}</button></div>`;
    }
    const ungroundedTag = candidate.evidence_grounded === false ? '<span class="tag warning">需核对</span>' : '';
    const qHtml = keyQuestions(candidate, draft);
    return `<form class="panel panel-padding candidate candidate-compact" data-candidate="${index}">
      <div class="candidate-heading"><h2>候选 ${index + 1}</h2><div class="candidate-badges">${ungroundedTag}<span class="tag warning">待确认</span></div></div>
      ${candidate.evidence ? `<p class="review-evidence-line"><span>依据</span>${esc(candidate.evidence)}</p>` : ''}
      ${rhythmGuardrails ? rhythmGuardrails.renderServiceActionBar(candidate) : ''}
      ${qHtml ? `<div class="key-questions key-questions-compact" data-questions>${qHtml}</div>` : '<div data-questions hidden></div>'}
      ${reviewFields(draft, `candidate-${index}`, false, updateControls(candidate, draft, index))}
      <div data-update-preview>${updatePreview(draft)}</div>
      <div class="form-footer review-footer-compact"><button type="button" class="text-button" data-action="dismiss-candidate" data-index="${index}" ${disabled()}>忽略此条</button><button class="button" type="submit" ${disabled()}>${icon('check', 16)}${draft.updateTaskId ? '更新所选任务' : '确认并保存'}</button></div>
    </form>`;
  }).join('') : `<div class="panel">${empty('没有待确认的任务了', '可以返回收集箱继续记录，或前往我的任务查看。')}</div>`}</div><aside class="right-rail">${originalPanel(source)}</aside></div>`;
}

const fieldLabels = { title: '任务名称', deadline: '截止时间', location: '地点', duration_minutes: '预计耗时', priority: '优先级', tags: '标签', notes: '备注', status: '状态' };
const fieldValue = (key, value) => value === null || value === undefined || value === '' ? '未设置' : key === 'deadline' ? planDate(value) : key === 'duration_minutes' ? `${value} 分钟` : key === 'priority' ? ({ low: '低', normal: '普通', high: '高' }[value] || value) : key === 'status' ? statusLabel(value) : value;

function keyQuestions(candidate, draft) {
  const target = state.tasks.find(t => t.id === draft.updateTaskId);
  const questions = (candidate.review?.questions || []).filter(q => {
    if (q.field === 'resolution') return !draft.updateTaskId;
    if (target && !(draft.updateFields || []).includes(q.field) && target[q.field]) return false;
    return q.field === 'deadline' ? !(draft.deadlineLocal || draft.deadline) : !draft[q.field];
  });
  return questions.length ? questions.map(q => `<span class="review-q-pill"><strong>${esc(q.title)}</strong>${q.reason ? ` · ${esc(q.reason)}` : ''}</span>`).join('') : '';
}

function updateControls(candidate, draft, index) {
  const related = candidate.review?.related_tasks || [];
  const ids = new Set(related.map(t => t.id));
  const tasks = state.tasks.filter(t => t.source_id !== state.source.id).sort((a, b) => Number(ids.has(b.id)) - Number(ids.has(a.id)));
  return `<div class="field resolution-field"><label for="resolution-${index}">处理方式</label><select class="field-input" name="update_task_id" id="resolution-${index}" ${disabled()}><option value="">创建新任务</option>${draft.updateTaskId && !tasks.some(t => t.id === draft.updateTaskId) ? `<option value="${esc(draft.updateTaskId)}" selected disabled>原目标任务已删除，请重新选择</option>` : ''}${tasks.map(t => `<option value="${t.id}" ${draft.updateTaskId === t.id ? 'selected' : ''}>更新：${esc(t.title)}${ids.has(t.id) ? '（可能关联）' : ''}</option>`).join('')}</select></div>
    ${draft.updateTaskId ? `<fieldset class="update-fields"><legend>需要更新的字段</legend><div class="update-field-actions"><button type="button" class="text-button" data-action="toggle-fields" ${disabled()}>${draft.updateFields?.length === Object.keys(fieldLabels).length - 1 ? '取消全选' : '全选字段'}</button></div>${Object.keys(fieldLabels).filter(key => key !== 'status').map(key => `<label><input type="checkbox" name="update_field" value="${key}" ${(draft.updateFields || []).includes(key) ? 'checked' : ''} ${disabled()}>更新${fieldLabels[key]}</label>`).join('')}</fieldset>` : ''}`;
}

function updatePreview(draft) {
  if (!draft.updateTaskId) return '';
  const task = state.tasks.find(t => t.id === draft.updateTaskId);
  if (!task) return '<p class="plan-warning">这条任务已经删了，重新选一个吧。</p>';
  const deadline = draft.deadlineLocal !== undefined ? draft.deadlineLocal || null : draft.deadline;
  const values = { ...draft, deadline };
  return `<section class="update-preview"><h3>更新前后核对：${esc(task.title)}</h3>${draft.updateRevision !== task.revision ? '<p class="plan-warning">这条任务刚被改过，重新核对一下。</p>' : ''}
    ${(draft.updateFields || []).length ? `<dl>${draft.updateFields.map(key => `<div><dt>${fieldLabels[key]}</dt><dd>${esc(fieldValue(key, task[key]))} → ${esc(fieldValue(key, values[key]))}</dd></div>`).join('')}</dl>` : '<p>至少勾一个要改的字段。</p>'}${draft.updateRevision !== task.revision ? `<button class="button secondary" type="button" data-action="review-latest-task" data-id="${task.id}" ${disabled()}>载入最新内容核对</button>` : ''}<small>原文会保留，这条消息会记作修改依据。</small></section>`;
}

function updateHistory() {
  return `<section class="panel panel-padding planning-section" data-update-history><h2>消息变更记录</h2>${state.taskUpdates.length ? state.taskUpdates.map(entry => `<article class="history-entry"><time>${esc(planDate(entry.created_at))}</time><p class="source-text">${esc(entry.source_text)}</p><dl>${Object.keys(entry.changes).map(key => `<div><dt>${fieldLabels[key] || esc(key)}</dt><dd>${esc(fieldValue(key, entry.before_data[key]))} → ${esc(fieldValue(key, entry.after_data[key]))}</dd></div>`).join('')}</dl><button class="text-button" data-action="source" data-id="${entry.source_id}" ${disabled()}>查看变更来源</button></article>`).join('') : '<p class="plan-hint">还没用新消息改过这项任务。</p>'}</section>`;
}

function detailPage() {
  const task = state.tasks.find(task => task.id === state.taskId);
  if (!task) { state.page = 'tasks'; return taskPage(); }
  const source = state.sources.find(source => source.id === task.source_id);
  const subtasks = task.subtasks || [];
  const subDone = subtasks.filter(s => s.done).length;
  const subRatio = subtasks.length ? subDone / subtasks.length : 0;
  return `<button type="button" class="text-button back-button" data-action="nav" data-page="tasks" ${disabled()}>${icon('back', 16)}返回我的任务</button>${heading(task.title, '')}<div class="content-grid"><div class="content-main"><div class="panel panel-padding"><h2>任务详情</h2><div class="detail-status"><span class="tag ${task.status === 'done' ? 'success' : task.status === 'postponed' ? 'warning' : ''}">${statusLabel(task.status)}</span></div>${rhythmGuardrails ? rhythmGuardrails.renderServiceActionBar(task, { taskId: task.id }) : ''}<form id="task-form" autocomplete="off">${fields(state.taskDraft || task, 'task')}<div class="form-footer"><button class="button" type="submit" ${disabled()}>保存修改</button></div></form>
    <div class="detail-actions"><button class="button secondary" type="button" data-action="toggle" data-id="${task.id}" ${disabled()}>${icon('check', 16)}${task.status === 'done' ? '恢复待办' : '标记完成'}</button><button class="button secondary" type="button" data-action="postpone" data-id="${task.id}" ${disabled()}>标记延期</button><button class="button secondary" type="button" data-action="start-focus-task" data-id="${task.id}" ${disabled()}>${icon('focus', 15)}开始专注</button>${task.location ? `<button class="button secondary" type="button" data-action="locate-map" data-id="${task.id}" ${disabled()}>${icon('location', 15)}地图定位</button>` : ''}<button class="text-button" type="button" data-action="source" data-id="${task.source_id}" ${disabled()}>查看原始来源${icon('arrow', 15)}</button></div><div class="detail-delete"><button type="button" class="text-button danger-text" data-action="delete-task" data-id="${task.id}" ${disabled()}>删除这项任务</button></div></div>
    <section class="panel panel-padding planning-section">
      <div class="section-heading"><div><h2>微步骤清单</h2><small>${subtasks.length ? `已完成 ${subDone} / ${subtasks.length} 步` : '把大任务拆成 3–5 步，专注时能顺手勾掉'}</small></div><button type="button" class="button secondary" data-action="breakdown-task" data-id="${task.id}" ${disabled()}>${subtasks.length ? '重新拆解' : '✦ AI 拆解步骤'}</button></div>
      ${subtasks.length ? `<div class="sakuga-storm-wrap" data-storm-ratio="${subRatio}"><div class="sakuga-storm-track"><span></span></div></div><div class="sakuga-subtask-list">${subtasks.map(st => `<label class="sakuga-subtask-row"><input type="checkbox" data-subtask-task="${esc(task.id)}" data-subtask-id="${esc(st.id)}" ${st.done ? 'checked' : ''} ${disabled()}><span class="${st.done ? 'done' : ''}">${esc(st.title)}</span><small>${st.minutes || 15} 分钟</small></label>`).join('')}</div>` : ''}
    </section>
    ${updateHistory()}</div><aside class="right-rail">${originalPanel(source, task.evidence)}${task.evidence && task.evidence.trim() !== (source?.text || '').trim() ? `<div class="quiet-note"><h3>依据</h3><p>${esc(task.evidence)}</p></div>` : ''}</aside></div>`;
}

function avatar() {
  return `<span class="profile-avatar" aria-hidden="true">${esc(Array.from(state.profile.display_name)[0].toUpperCase())}</span>`;
}

function profileEntry() {
  return `<button type="button" class="icon-button profile-entry" data-action="nav" data-page="profile" aria-label="个人中心" title="个人中心" ${state.page === 'profile' ? 'aria-current="page"' : ''} ${disabled()}>${avatar()}</button>`;
}

function brandSignature() {
  return `<div class="brand-signature">${state.connected ? profileEntry() : ''}<div class="brand-wordmark" role="img" aria-label="拾序 LifePilot">
    <img src="/brand-mark.png" alt="" width="44" height="44">
    <span class="brand-signature-text"><strong>拾序</strong><small lang="en">LifePilot</small></span>
  </div></div>`;
}

function accessPage(feedback) {
  const setup = state.settingUp;
  return `<div class="auth-layout"><section class="auth-panel" aria-labelledby="access-title">
    <h1 id="access-title">${setup ? '设置本机账号' : '登录你的工作空间'}</h1>
    <p>${setup ? '先输入旧密钥验证身份，再设一个新的登录账号和密码。' : '登录账号，继续看今天的日程和待办。'}</p>
    ${feedback}
    <form id="connection-form">
      ${setup ? `<div class="field"><label for="setup-key">旧访问密钥</label><input class="field-input" id="setup-key" name="setup_key" type="password" required maxlength="512" autocomplete="off" ${disabled()}></div>` : ''}
      <div class="field"><label for="account-username">账号</label><input class="field-input" id="account-username" name="username" value="${esc(state.authUsername)}" required minlength="3" maxlength="32" autocomplete="username" autocapitalize="none" spellcheck="false" ${disabled()}>${setup ? '<small>3–32 个字符，可使用英文字母、数字、点、连字符和下划线。</small>' : ''}</div>
      <div class="field"><label for="account-password">密码</label><input class="field-input" id="account-password" name="password" type="password" required ${setup ? 'minlength="12"' : ''} maxlength="128" autocomplete="${setup ? 'new-password' : 'current-password'}" ${disabled()}>${setup ? '<small>至少 12 个字符。</small>' : ''}</div>
      ${setup ? `<div class="field"><label for="setup-confirm-password">确认密码</label><input class="field-input" id="setup-confirm-password" name="confirm_password" type="password" required minlength="12" maxlength="128" autocomplete="new-password" ${disabled()}></div>` : ''}
      <button type="submit" class="button" ${disabled()}>${state.busy ? (setup ? '正在设置…' : '正在登录…') : (setup ? '设置账号并登录' : '登录工作空间')}
        <span class="auth-button-mark" aria-hidden="true">${state.busy ? `<span class="auth-wait-dots">${'<i></i>'.repeat(5)}</span>` : icon('arrow', 16)}</span>
      </button>
    </form>
    ${state.initialized === false ? `<div class="auth-note"><button type="button" class="text-button" data-action="switch-setup" ${disabled()}>${setup ? '返回登录' : '首次设置账号'}</button></div>` : ''}
    <canvas class="sakuga-marquee-canvas" data-sakuga-marquee data-items="LIFE PILOT · 拾序|专治“等会儿就做”和“我刚才要干嘛来着”|随口吐槽一句，待办自动排队站好|拍张课表照片，一学期日程原地起飞|计划赶不上变化？一键重排稳住局面" aria-hidden="true"></canvas>
  </section></div>`;
}

function profilePage() {
  const values = state.profileDraft || state.profile;
  return `${heading('个人中心', '')}
    <div class="profile-layout">
      <section class="panel panel-padding profile-summary" aria-label="账号概览">
        ${avatar()}<h2>${esc(state.profile.display_name)}</h2><p class="muted">@${esc(state.profile.username)}</p>
        <button type="button" class="text-button" data-action="disconnect" ${disabled()}>${icon('logout', 16)}退出登录</button>
      </section>
      <div class="profile-settings">
        <section class="panel panel-padding" aria-labelledby="profile-details"><h2 id="profile-details">个人资料</h2>
          <form id="profile-form"><div class="form-grid">
            <div class="field"><label for="profile-name">昵称</label><input class="field-input" id="profile-name" name="display_name" value="${esc(values.display_name)}" maxlength="40" required autocomplete="nickname" ${disabled()}></div>
            <div class="field"><label for="profile-email">邮箱（选填）</label><input class="field-input" id="profile-email" name="email" type="email" value="${esc(values.email)}" maxlength="254" autocomplete="email" ${disabled()}></div>
            <div class="field full"><label for="profile-bio">简介（选填）</label><textarea class="field-input" id="profile-bio" name="bio" maxlength="160" rows="3" ${disabled()}>${esc(values.bio)}</textarea></div>
          </div><div class="form-footer"><button class="button" type="submit" ${disabled()}>保存个人资料</button></div></form>
        </section>
        <section class="panel panel-padding" aria-labelledby="workspace-look"><h2 id="workspace-look">工作台外观</h2>
          <div class="workspace-preferences">
            <div class="preference-row"><span>主题</span><button type="button" class="button secondary" data-action="switch-theme" aria-pressed="${state.settings.dark}" ${disabled()}>${state.settings.dark ? '切换为浅色' : '切换为深色'}</button></div>
            <label class="preference-row">在周日历显示安排的任务<input type="checkbox" role="switch" name="showTasks" ${state.settings.showTasks ? 'checked' : ''} ${disabled()}></label>
            <label class="preference-row">在周日历显示已完成的安排<input type="checkbox" role="switch" name="showCompleted" ${state.settings.showCompleted ? 'checked' : ''} ${!state.settings.showTasks ? 'disabled' : disabled()}></label>
          </div>
        </section>
        ${rhythmGuardrails ? rhythmGuardrails.renderProfileGuardrailsCard() : ''}
        <section class="panel panel-padding" aria-labelledby="profile-security"><h2 id="profile-security">账号安全</h2>
          <form id="password-form"><div class="form-grid">
            <div class="field full"><label for="current-password">当前密码</label><input class="field-input" id="current-password" name="current_password" type="password" required maxlength="128" autocomplete="current-password" ${disabled()}></div>
            <div class="field"><label for="new-password">新密码</label><input class="field-input" id="new-password" name="new_password" type="password" required minlength="12" maxlength="128" autocomplete="new-password" ${disabled()}><small>至少 12 个字符。</small></div>
            <div class="field"><label for="confirm-password">确认新密码</label><input class="field-input" id="confirm-password" name="confirm_password" type="password" required minlength="12" maxlength="128" autocomplete="new-password" ${disabled()}></div>
          </div><div class="form-footer"><small class="muted">修改密码后，其他已登录会话需要重新登录。</small><button class="button" type="submit" ${disabled()}>修改密码</button></div></form>
        </section>
      </div>
    </div>`;
}

const quickTemplates = [
  { id: 'parcel', label: '拿快递', tone: 'gold', title: '去菜鸟驿站拿快递', location: '菜鸟驿站', duration: 15, priority: 'normal', tags: ['跑腿', '生活'], notes: '提前截好取件码，顺路带回宿舍。' },
  { id: 'library', label: '图书馆还书', tone: 'sky', title: '去图书馆还书', location: '图书馆', duration: 20, priority: 'normal', tags: ['学习', '跑腿'], notes: '顺便查看有没有快到期的借阅。' },
  { id: 'study', label: '实验/作业', tone: 'pink', title: '完成实验报告与作业', location: '图书馆自习区', duration: 60, priority: 'high', tags: ['学习', '项目'], notes: '先列提纲再补数据图表与结论。' },
  { id: 'print', label: '打印资料', tone: 'mint', title: '打印讲义与报名材料', location: '打印店', duration: 15, priority: 'normal', tags: ['跑腿', '学习'], notes: '先导出 PDF，防止格式错位。' },
  { id: 'review', label: '整理复盘', tone: 'lavender', title: '整理本周日程与手帐', location: '宿舍', duration: 30, priority: 'low', tags: ['生活', '整理'], notes: '清点未完成事项并标出下周重点。' }
];

function quickDeadlinePresetValue(kind) {
  const d = new Date();
  d.setSeconds(0, 0);
  if (kind === 'today18') d.setHours(18, 0, 0, 0);
  else if (kind === 'today21') d.setHours(21, 0, 0, 0);
  else if (kind === 'tomorrow10') { d.setDate(d.getDate() + 1); d.setHours(10, 0, 0, 0); }
  else if (kind === 'tomorrow18') { d.setDate(d.getDate() + 1); d.setHours(18, 0, 0, 0); }
  else if (kind === 'weekend') {
    const add = (6 - d.getDay() + 7) % 7 || 7;
    d.setDate(d.getDate() + add);
    d.setHours(18, 0, 0, 0);
  } else return '';
  return localInput(d.toISOString());
}

function quickFormMarkup(draft) {
  const tagsList = (draft.tagsLocal ?? (draft.tags || []).join(', ')).split(/[,，]/).map(s => s.trim()).filter(Boolean);
  const tagSet = new Set(tagsList);
  const locPresets = [...new Set([...state.tasks.map(t => t.location).filter(Boolean), '图书馆', '菜鸟驿站', '教学楼', '宿舍', '打印店'])].slice(0, 6);
  const tagPresets = [...new Set([...state.tasks.flatMap(t => t.tags || []), '学习', '生活', '跑腿', '项目', '健康', '整理'])].slice(0, 8);
  const curDur = Number(draft.duration_minutes) || 0;
  const curPri = draft.priority || 'normal';
  const curLoc = (draft.location || '').trim();
  const dlVal = draft.deadlineLocal ?? localInput(draft.deadline);
  const priCards = [
    { value: 'low', title: '低 · 缓缓来', sub: '有空顺手做', tone: 'mint' },
    { value: 'normal', title: '普通 · 正常排', sub: '按节奏推进', tone: 'lavender' },
    { value: 'high', title: '高 · 立刻冲', sub: '置顶优先队列', tone: 'pink' }
  ];
  return `<form id="quick-form" autocomplete="off">
    <div class="quick-hero">
      <div class="quick-hero-copy">
        <div class="quick-hero-eyebrow"><span class="quick-badge">快速新建</span></div>
        <h2 id="quick-dialog-title">快速新增任务</h2>
      </div>
      <div class="quick-hero-actions">
        <button type="button" class="icon-button" data-action="close-quick" aria-label="关闭快速新增" ${disabled()}>${icon('close')}</button>
      </div>
    </div>
    <div class="quick-body">
      ${state.error ? `<p class="error-banner" role="alert" tabindex="-1">${esc(state.error)}</p>` : ''}
      <section class="quick-strip-card" aria-label="快捷场景模板">
        <div class="quick-chip-row">${quickTemplates.map(tpl => `<button type="button" class="quick-tpl-chip ${tpl.tone}" data-action="quick-template" data-template="${tpl.id}" ${disabled()}>${esc(tpl.label)}</button>`).join('')}<button type="button" class="text-button quick-clear-btn" data-action="quick-clear" ${disabled()}>清空重填</button></div>
      </section>
      <section class="quick-card">
        <div class="field full"><label for="quick-title">任务名称</label><input class="field-input quick-title-input" id="quick-title" name="title" value="${esc(draft.title || '')}" required maxlength="200" placeholder="想干什么直接写" ${disabled()}></div>
        <div class="quick-priority-block">
          <div class="quick-pri-head">
            <span class="quick-pri-label">优先级</span>
            <input type="hidden" id="quick-priority" name="priority" value="${esc(curPri)}">
          </div>
          <div class="quick-pri-grid">${priCards.map(card => `<button type="button" class="quick-pri-card ${card.tone} ${curPri === card.value ? 'is-active' : ''}" data-action="quick-priority" data-priority="${card.value}" aria-pressed="${curPri === card.value}" ${disabled()}><strong>${card.title}</strong><small>${card.sub}</small></button>`).join('')}</div>
        </div>
      </section>
      <div class="quick-duo">
        <section class="quick-card">
          <div class="field"><label for="quick-deadline">截止时间</label>
            <input class="field-input" type="datetime-local" step="any" id="quick-deadline" name="deadline" value="${esc(dlVal)}" data-original="${esc(draft.originalDeadline ?? draft.deadline ?? '')}" ${disabled()}>
            <div class="sakuga-ruler-box" data-sakuga-ruler-for="quick-deadline"></div>
          </div>
        </section>
        <section class="quick-card">
          <div class="field"><label for="quick-duration">预计耗时（分钟）</label>
            <input class="field-input" type="number" id="quick-duration" name="duration_minutes" min="1" max="1440" step="1" value="${esc(draft.duration_minutes ?? '')}" placeholder="1–1440" ${disabled()}>
            <div class="sakuga-scrub-box" data-sakuga-scrub-for="quick-duration" data-min="5" data-max="240" data-step="5"></div>
          </div>
        </section>
      </div>
      <section class="quick-card quick-meta-grid">
        <div class="field"><label for="quick-location">地点</label>
          <input class="field-input" id="quick-location" name="location" value="${esc(draft.location || '')}" maxlength="200" placeholder="输入地点" ${disabled()}>
          <div class="quick-mini-chips">${locPresets.map(loc => `<button type="button" class="quick-mini-chip ${curLoc === loc ? 'is-active' : ''}" data-action="quick-location-preset" data-location="${esc(loc)}" ${disabled()}>${esc(loc)}</button>`).join('')}</div>
        </div>
        <div class="field"><label for="quick-tags">标签</label>
          <input class="field-input" id="quick-tags" name="tags" value="${esc(draft.tagsLocal ?? (draft.tags || []).join(', '))}" placeholder="输入标签" ${disabled()}>
          <div class="quick-mini-chips">${tagPresets.map(tag => `<button type="button" class="quick-mini-chip tag-chip ${tagSet.has(tag) ? 'is-active' : ''}" data-action="quick-tag-toggle" data-tag="${esc(tag)}" aria-pressed="${tagSet.has(tag)}" ${disabled()}>${tagSet.has(tag) ? '✓ ' : '+ '}${esc(tag)}</button>`).join('')}</div>
        </div>
        <div class="field full"><label for="quick-notes">备注</label><textarea class="field-input" id="quick-notes" name="notes" rows="2" maxlength="4000" placeholder="添加备注" ${disabled()}>${esc(draft.notes || '')}</textarea></div>
      </section>
    </div>
    <div class="editor-footer quick-footer">
      <label class="quick-focus-opt"><input type="checkbox" name="start_focus_after" ${draft.startFocusAfter ? 'checked' : ''} ${disabled()}><span>保存后立即开启专注</span></label>
      <div class="quick-footer-btns">
        <button type="button" class="button secondary" data-action="close-quick" ${disabled()}>取消</button>
        <button class="button" ${disabled()}>${state.busy ? '正在保存…' : '保存任务'}</button>
      </div>
    </div>
  </form>`;
}

function syncQuickChipStates(form) {
  if (!form || form.id !== 'quick-form') return;
  const pri = form.elements.priority?.value || 'normal';
  form.querySelectorAll('[data-action="quick-priority"]').forEach(btn => {
    const active = btn.dataset.priority === pri;
    btn.classList.toggle('is-active', active);
    btn.setAttribute('aria-pressed', String(active));
  });
  const dur = Number(form.elements.duration_minutes?.value) || 0;
  form.querySelectorAll('[data-action="quick-duration-preset"]').forEach(btn => {
    btn.classList.toggle('is-active', Number(btn.dataset.minutes) === dur);
  });
  const loc = (form.elements.location?.value || '').trim();
  form.querySelectorAll('[data-action="quick-location-preset"]').forEach(btn => {
    btn.classList.toggle('is-active', btn.dataset.location === loc);
  });
  const tags = new Set((form.elements.tags?.value || '').split(/[,，]/).map(s => s.trim()).filter(Boolean));
  form.querySelectorAll('[data-action="quick-tag-toggle"]').forEach(btn => {
    const active = tags.has(btn.dataset.tag);
    btn.classList.toggle('is-active', active);
    btn.setAttribute('aria-pressed', String(active));
    btn.textContent = `${active ? '✓ ' : '+ '}${btn.dataset.tag}`;
  });
}

function renderEditors() {
  if (quickDialog.open) quickDialog.innerHTML = quickFormMarkup(state.quickDraft || {});
  if (eventDialog.open && state.modalEvent) {
    const { id, draft } = state.modalEvent;
    eventDialog.innerHTML = `<form id="event-modal-form" autocomplete="off"><div class="editor-heading"><div><h2 id="event-modal-title">${id ? '编辑固定日程' : '添加固定日程'}</h2></div><button type="button" class="icon-button" data-action="close-event-modal" aria-label="关闭日程编辑" ${disabled()}>${icon('close')}</button></div>${state.error ? `<p class="error-banner" role="alert" tabindex="-1">${esc(state.error)}</p>` : ''}<div class="form-grid"><div class="field full"><label for="modal-event-name">日程名称</label><input id="modal-event-name" class="field-input" name="title" maxlength="200" value="${esc(draft.title || '')}" required ${disabled()}></div>${[['start_at', '日程开始'], ['end_at', '日程结束']].map(([key, label]) => `<div class="field"><label for="modal-${key}">${label}</label><input class="field-input" id="modal-${key}" name="${key}" type="datetime-local" step="any" value="${esc(draft[key])}" required ${disabled()}><div class="sakuga-ruler-box" data-sakuga-ruler-for="modal-${key}"></div></div>`).join('')}</div><div class="editor-footer"><button type="button" class="button secondary" data-action="close-event-modal" ${disabled()}>取消</button><button class="button" ${disabled()}>保存日程</button></div></form>`;
  }
  refreshSakugaMotionDom();
}

function openQuick() {
  state.error = ''; setNotice(''); state.retry = null;
  state.quickDraft ||= { title: '', location: '', deadline: null, duration_minutes: null, priority: 'normal', tags: [], notes: '' };
  state.quickKey ||= crypto.randomUUID();
  editorOpeners.set(quickDialog, focusTarget());
  quickDialog.showModal(); renderEditors(); quickDialog.querySelector('[name="title"]').focus();
}

function openEvent(id, day = dayKey(new Date())) {
  const event = id ? state.events.find(item => item.id === id) : null;
  if (id && !event) return;
  state.error = ''; setNotice(''); state.retry = null;
  state.modalEvent = { id, baseline: event, key: crypto.randomUUID(), draft: event ? { title: event.title, start_at: localInput(event.start_at), end_at: localInput(event.end_at) } : { title: '', start_at: `${day}T09:00`, end_at: `${day}T10:00` } };
  editorOpeners.set(eventDialog, focusTarget());
  eventDialog.showModal(); renderEditors(); eventDialog.querySelector('[name="title"]').focus();
}

const workspaceContext = () => ({
  state, esc, icon, disabled, heading, date,
  assistantMarkup: assistant ? assistant.renderPanelMarkup() : '',
  rhythmHubMarkup: rhythmGuardrails ? rhythmGuardrails.renderTodayHub() : ''
});

const planDate = value => new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(value));
const slot = item => item ? `${planDate(item.start_at)} — ${planDate(item.end_at)}` : '无安排';
// 渲染生活计划卡片：支持在“保留原序”与“全局重排”两种方案间切换对比，展示顺路连办节省的缓冲分钟与未排入原因
function planCard(plan, kind) {
  if (!plan) return '';
  const proposal = kind === 'proposal';
  const alternatives = plan.alternatives || [];
  const selected = state.planChoices.get(plan.id) || plan.selected_option || 'stable';
  if (proposal) plan = { ...plan, ...(alternatives.find(item => item.key === selected) || {}) };
  const labels = { added: '新增安排', moved: '时间调整', removed: '移出安排', unchanged: '保留原安排' };
  return `<section class="panel panel-padding planning-section" data-plan-kind="${kind}">
    <h2>${proposal ? '待确认方案' : '已确认计划'}</h2><p class="plan-hint">${slot(plan)} · 缓冲 ${plan.buffer_minutes} 分钟</p>
    ${proposal && alternatives.length ? `<div class="plan-options"><h3>选一种排法</h3><p>对比两种排法，点确认后才生效。</p><canvas class="sakuga-tree-canvas" data-sakuga-tree="${esc(selected)}" aria-hidden="true"></canvas>${alternatives.map(item => `<button type="button" class="button secondary" data-action="choose-plan" data-id="${plan.id}" data-option="${item.key}" aria-pressed="${selected === item.key}" ${disabled()}>${esc(item.label)}</button>`).join('')}<dl>${alternatives.map(item => `<div><dt>${esc(item.label)}</dt><dd>${metricsText(item.metrics)}</dd></div>`).join('')}</dl></div>` : proposal && plan.base_plan_id ? '<p class="plan-hint">两种排法的结果是一样的。</p>' : ''}
    ${plan.metrics ? `<p class="plan-metrics" data-plan-metrics>${proposal ? '当前选择' : '确认结果'}：${metricsText(plan.metrics)}${!proposal && plan.selected_option ? ` · ${plan.selected_option === 'rebuild' ? '重新安排' : '保留原安排'}` : ''}</p>` : ''}
    ${plan.is_stale ? '<p class="plan-warning">任务或日程刚改过，重新生成一份再确认吧。</p>' : ''}
    ${!plan.items.length ? '<p class="plan-hint">暂无可安排的任务。</p>' : `<ol class="plan-list">${plan.items.map(item => `<li><div class="plan-item-head"><strong>${esc(item.title)}${item.chained_with_previous ? ` <span class="tag success">顺路连办 · 省 ${item.buffer_saved_minutes || 0} 分钟</span>` : ''}</strong>${item.location ? `<button type="button" class="map-inline-locate" data-action="locate-map" data-id="${esc(item.task_id)}" data-day="${esc(dayKey(item.start_at))}" ${disabled()}>${icon('location', 13)}地图定位</button>` : ''}</div><time>${esc(slot(item))}</time><small>${esc(item.location || '地点待补充')}${item.venue_hours ? ` · 开放 ${esc(item.venue_hours)}` : ''}</small></li>`).join('')}</ol>`}
    ${plan.fixed_events.length ? `<p class="plan-hint">已避开固定日程：${plan.fixed_events.map(e => esc(e.title)).join('、')}</p>` : ''}
    ${plan.unscheduled.length ? `<details class="plan-changes" ${!plan.items.length ? 'open' : ''}><summary>未安排事项 · ${plan.unscheduled.length} 项（${!plan.items.length ? '点击查看原因' : '展开查看原因'}）</summary><ul class="plan-list">${plan.unscheduled.map(item => `<li><strong>${esc(item.title)}</strong><small>${esc(item.reason)}</small></li>`).join('')}</ul></details>` : ''}
    ${proposal && plan.base_plan_id ? `<details class="plan-changes" open><summary>调整依据与前后对比</summary>${plan.changes.map(change => `<div><strong>${esc(change.title)}</strong><span class="tag">${labels[change.kind]}</span><p>${esc(slot(change.before))} → ${esc(slot(change.after))}</p><small>${esc(change.reason)}</small></div>`).join('')}</details>` : ''}
    <p class="plan-hint">${plan.warnings.map(esc).join(' ')}</p>
    <div class="detail-actions">${proposal ? `<button class="button" data-action="confirm-plan" data-id="${plan.id}" ${state.busy || plan.is_stale ? 'disabled' : ''}>确认方案</button><button class="button secondary" data-action="reject-plan" data-id="${plan.id}" ${disabled()}>取消方案</button>` : `<button class="button secondary" data-action="replan" data-id="${plan.id}" ${disabled()}>局部调整</button>${plan.items.length ? `<button class="button secondary" type="button" data-action="nav" data-page="map" data-day="${esc(dayKey(plan.items[0].start_at))}" ${disabled()}>${icon('location', 15)}查看地图路线</button>` : ''}`}</div>
  </section>`;
}

const metricsText = metrics => `已安排 ${metrics.scheduled_count} 项 · 未安排 ${metrics.unscheduled_count} 项 · 移动 ${metrics.moved_count} 项 · 累计移动 ${metrics.shift_minutes} 分钟${metrics.saved_buffer_minutes ? ` · 顺路省 ${metrics.saved_buffer_minutes} 分钟` : ''}`;

function plansPage() {
  if (!state.planWindow) {
    const start = new Date(); start.setDate(start.getDate() + 1); start.setHours(9, 0, 0, 0);
    const end = new Date(start); end.setHours(21);
    state.planWindow = { start_at: localInput(start), end_at: localInput(end), buffer_minutes: 10, respect_rest_hours: true };
  }
  const timeField = (name, label, draft, type = 'datetime-local') => `<div class="field"><label for="${label}">${label}</label><input class="field-input" id="${label}" name="${name}" type="${type}" value="${esc(draft[name] ?? '')}" ${type === 'number' ? 'min="0" max="120"' : 'step="any"'} required ${disabled()}>${type === 'datetime-local' ? `<div class="sakuga-ruler-box" data-sakuga-ruler-for="${label}"></div>` : ''}</div>`;
  const triggerLabels = {
    initial_confirm: '首次确认计划',
    replan_confirm: '局部重排确认',
    map_route_sync: '高德顺路同步'
  };
  const fmtHm = iso => iso ? new Date(iso).toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false }) : '';
  const changesHtml = (state.planChanges || []).length
    ? `<section class="panel panel-padding planning-section">
        <h2>调整记录</h2>
        <p class="plan-hint">每次生成计划、重排和同步路线的变动都会记在这里。</p>
        <ul class="plan-change-list">${state.planChanges.map(ch => `<li>
          <div class="plan-change-head">
            <span class="tag">${esc(triggerLabels[ch.trigger] || ch.trigger)}</span>
            <span class="plan-change-metrics">保留 ${ch.preserved_count} 项 · 调整 ${ch.moved_count} 项 · 新增 ${ch.added_count} 项</span>
            <time>${esc(new Date(ch.created_at).toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false }))}</time>
          </div>
          <p class="plan-change-reason">${esc(ch.reason)}</p>
          ${(ch.affected_tasks || []).length ? `<div class="plan-change-diffs">${ch.affected_tasks.slice(0, 6).map(d => `<span class="plan-change-chip ${esc(d.change)}">${esc(d.title)}${d.change === 'moved' ? `：${fmtHm(d.before_start)} → ${fmtHm(d.after_start)}` : d.change === 'added' ? `（+${fmtHm(d.after_start)}）` : '（移出）'}</span>`).join('')}</div>` : ''}
        </li>`).join('')}</ul>
      </section>`
    : '';
  return `${heading('生活计划', '')}<div class="plans-main">
    ${planCard(state.plans.proposal, 'proposal')}${planCard(state.plans.confirmed, 'confirmed')}
    ${changesHtml}
    <section class="panel panel-padding planning-section"><h2>安排时间范围</h2><form id="plan-form"><div class="form-grid">${timeField('start_at', '安排开始', state.planWindow)}${timeField('end_at', '安排结束', state.planWindow)}
    <div class="field"><label for="buffer-slider">任务间缓冲（每 5 分钟）</label><input type="range" id="buffer-slider" min="0" max="120" step="5" value="${esc(state.planWindow.buffer_minutes || 0)}" ${disabled()}></div>
    ${timeField('buffer_minutes', '缓冲分钟', state.planWindow, 'number')}
    <label class="field full rest-hours-toggle"><span>避开夜间休息（23:00–08:00）</span><input type="checkbox" role="switch" name="respect_rest_hours" ${state.planWindow.respect_rest_hours !== false ? 'checked' : ''} ${disabled()}></label></div><div class="form-footer"><button class="button" ${disabled()}>生成安排方案</button></div></form></section>
    <section class="panel panel-padding planning-section"><h2>${state.editEventId ? '修改固定日程' : '添加固定日程'}</h2><form id="event-form"><div class="form-grid"><div class="field full"><label for="event-title">日程名称</label><input id="event-title" class="field-input" name="title" maxlength="200" value="${esc(state.eventDraft.title || '')}" required ${disabled()}></div>${timeField('start_at', '日程开始', state.eventDraft)}${timeField('end_at', '日程结束', state.eventDraft)}</div><div class="form-footer"><button class="button" ${disabled()}>保存固定日程</button>${state.editEventId ? `<button class="text-button" type="button" data-action="cancel-event" ${disabled()}>取消编辑</button>` : ''}</div></form>
    <ul class="plan-list">${state.events.map(e => `<li><strong>${esc(e.title)}</strong><time>${esc(slot(e))}</time><div class="detail-actions"><button class="text-button" data-action="edit-event" data-id="${e.id}" aria-label="编辑日程：${esc(e.title)}" ${disabled()}>编辑</button><button class="text-button danger-text" data-action="delete-event" data-id="${e.id}" aria-label="删除日程：${esc(e.title)}" ${disabled()}>删除</button></div></li>`).join('') || '<li class="plan-hint">还没加固定日程。</li>'}</ul></section>
    </div>`;
}

function breadcrumb() {
  const page = { review: 'inbox', detail: 'tasks' }[state.page] || state.page;
  const label = { calendar: '周日历', plans: '生活计划', map: '地图规划', inbox: '信息收集箱', profile: '个人中心' }[page] || '我的任务';
  const subLabel = state.page === 'review' ? '确认候选任务' : state.page === 'detail' ? '任务详情' : '';
  return `<nav class="breadcrumb" aria-label="当前位置">
    <button type="button" class="breadcrumb-link" data-action="nav" data-page="today" aria-label="前往生活工作台" ${disabled()}>生活工作台</button>
    ${icon('arrow', 12)}
    <button type="button" class="breadcrumb-link" data-action="nav" data-page="${page}" aria-label="前往${label}" ${page === state.page ? 'aria-current="page"' : ''} ${disabled()}>${label}</button>
    ${subLabel ? `${icon('arrow', 12)}<span class="breadcrumb-current" aria-current="page">${subLabel}</span>` : ''}
  </nav>`;
}

// 全站主渲染入口：同步深浅色主题、最小化复用外层骨架更新主内容区、驱动进度条风暴特效，并按需挂载或销毁高德地图实例
function render() {
  const focus = focusTarget();
  const priorProgress = root.querySelector('.review-progress')?.dataset;
  const priorStorm = root.querySelector('.sakuga-storm-wrap')?.dataset.stormRatio;
  const darkTheme = state.connected && state.settings.dark;
  commandPalette?.syncFabVisibility();
  document.documentElement.dataset.workspaceTheme = darkTheme ? 'dark' : 'light';
  if (themeColorMeta) themeColorMeta.setAttribute('content', darkTheme ? '#12102B' : '#F7F6FC');
  const home = state.connected && state.page === 'today';
  const modeText = state.health?.vision_enabled
    ? 'AI 多模态'
    : state.health?.llm_configured
      ? (state.health?.ocr_available ? 'AI + OCR' : 'AI 文本')
      : state.health?.ocr_available
        ? 'OCR + 规则'
        : '规则解析';
  const topbar = home || !state.connected ? '' : `<header class="topbar">${breadcrumb()}<div class="topbar-actions"><button class="icon-button" data-action="workspace-search" aria-label="搜索工作空间" ${disabled()}>${icon('search')}</button><button class="button topbar-add" data-action="quick-add" aria-label="快速新增" ${disabled()}>${icon('plus')}<span>新增</span></button><span class="mode-label"><span class="dot"></span>${modeText}</span><button type="button" class="text-button" data-action="refresh" aria-label="刷新数据" ${disabled()}>${icon('refresh', 16)}<span>刷新</span></button>${profileEntry()}</div></header>`;
  const feedback = `${state.error ? `<div class="error-banner" role="alert" tabindex="-1">${icon('alert', 18)}<span>${esc(state.error)}</span>${state.connected && state.retry ? '<button type="button" class="text-button" data-action="retry">重试</button>' : ''}</div>` : ''}${state.notice ? `<div class="notice" role="status">${icon('check', 18)}${esc(state.notice)}</div>` : ''}`;
  const content = state.connected ? feedback + ({ today: () => todayPage(workspaceContext()), calendar: () => calendarPage(workspaceContext()), tasks: taskPage, inbox: inboxPage, review: reviewPage, detail: detailPage, plans: plansPage, map: () => mapPlanner.renderPage(), profile: profilePage }[state.page] || taskPage)() : accessPage(feedback);
  const brand = home || !state.connected ? brandSignature() : '';
  const workspace = `${brand}<main class="workspace" id="main" tabindex="-1" aria-busy="${state.busy}">${topbar}${state.connected && state.busy ? '<div class="loading-bar" role="progressbar" aria-label="正在处理"><canvas class="sakuga-orb-canvas sm" data-sakuga-orb="working" aria-hidden="true"></canvas></div>' : ''}${content}${state.connected ? workspaceFooter() : ''}</main>`;
  const shell = root.firstElementChild;
  if (state.connected && shell?.classList.contains('glass-shell')) {
    shell.classList.toggle('home-shell', home);
    const dock = shell.firstElementChild;
    while (dock.nextSibling) dock.nextSibling.remove();
    dock.insertAdjacentHTML('afterend', workspace);
  } else if (state.connected) {
    root.innerHTML = `<div class="glass-shell${home ? ' home-shell' : ''}">${navigation()}${workspace}</div>`;
  } else {
    root.innerHTML = `<div class="access-shell">${workspace}</div>`;
  }
  const dock = root.querySelector('.home-dock');
  if (dock) updateDock(dock, workspaceSection(), state.busy, root.querySelector('#main'));
  const progress = root.querySelector('.review-progress');
  if (progress) {
    const { source, total } = progress.dataset;
    const ratio = Number(progress.dataset.progress) / total;
    const fill = progress.querySelector('.review-track span');
    fill.style.transform = `scaleX(${ratio})`;
    if (priorProgress?.source === source && priorProgress.progress !== progress.dataset.progress) {
      playMotion(fill, { transform: [`scaleX(${Number(priorProgress.progress) / total})`, `scaleX(${Math.min(1, ratio + 0.025)})`, `scaleX(${ratio})`] }, { duration: 380 });
      const trackRect = progress.querySelector('.review-track')?.getBoundingClientRect();
      if (trackRect && trackRect.width > 10) sakugaStage.emitStormProgress(trackRect, ratio);
    }
  }
  const stormWrap = root.querySelector('.sakuga-storm-wrap');
  if (stormWrap) {
    const ratio = Number(stormWrap.dataset.stormRatio || 0);
    const stormFill = stormWrap.querySelector('.sakuga-storm-track span');
    if (stormFill) stormFill.style.transform = `scaleX(${ratio})`;
    if (priorStorm !== undefined && stormWrap.dataset.stormRatio !== priorStorm) {
      const trackRect = stormWrap.querySelector('.sakuga-storm-track')?.getBoundingClientRect();
      if (trackRect && trackRect.width > 10 && ratio > 0) sakugaStage.emitStormProgress(trackRect, ratio);
    }
  }
  renderEditors();
  refreshSakugaMotionDom();
  copilot?.renderIsland();
  syncHomeMotion();
  syncAuthMotion();
  if (state.connected && state.page === 'map') mapPlanner.mountAndPlot();
  else mapPlanner?.resetInstance();
  restoreFocus(focus);
}

function readFields(form) {
  const targetId = form.elements.update_task_id?.value || '';
  const previous = form.dataset.candidate !== undefined ? state.candidateDrafts.get(`${state.source.id}:${form.dataset.candidate}`) : null;
  return { updateTaskId: targetId, updateRevision: targetId === previous?.updateTaskId ? previous.updateRevision : state.tasks.find(t => t.id === targetId)?.revision,
    updateFields: [...form.querySelectorAll('[name="update_field"]:checked')].map(input => input.value), tagsLocal: form.elements.tags?.value || '', tags: [...new Set((form.elements.tags?.value || '').split(/[,，]/).map(tag => tag.trim()).filter(Boolean))], notes: form.elements.notes?.value || '', title: form.elements.title.value.trim(), location: form.elements.location.value.trim() || null,
    deadlineLocal: form.elements.deadline.value, originalDeadline: form.elements.deadline.dataset.original,
    duration_minutes: form.elements.duration_minutes.value === '' ? null : Number(form.elements.duration_minutes.value), priority: form.elements.priority.value };
}
// 构造任务提交数据：若用户未改动日期输入框的字符串，则沿用原始 `ISO-8601` 时间戳以保留秒级精度与原始时区偏移
function payload(draft, requireTitle = true) {
  const { deadlineLocal, originalDeadline, updateTaskId, updateRevision, updateFields, tagsLocal, ...rest } = draft;
  if (requireTitle && !rest.title) throw new Error('请填写任务名称，名称不能只有空格。');
  if (rest.tags?.length > 5 || rest.tags?.some(tag => tag.length > 20)) throw new Error('标签最多5个，每个不超过20字。');
  return { ...rest, deadline: deadlineLocal ? originalDeadline && deadlineLocal === localInput(originalDeadline) ? originalDeadline : new Date(deadlineLocal).toISOString() : null };
}
const sameValue = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const changesFrom = (values, baseline) => Object.fromEntries(Object.entries(values).filter(([key, value]) => !sameValue(value, baseline[key])));

document.addEventListener('input', event => {
  if (state.retry) { state.retry = null; document.querySelector('[data-action="retry"]')?.remove(); }
  if (event.target.id === 'source-text') {
    state.draft = event.target.value;
    sessionStorage.setItem('lifepilot.draft', state.draft);
    document.querySelector('#draft-counter').textContent = `${state.draft.length} / 10000`;
  }
  if (event.target.id === 'task-search') {
    state.search = event.target.value;
    document.querySelector('#task-results').innerHTML = tasksList();
  }
  if (event.target.id === 'tag-filter') {
    state.tagFilter = event.target.value;
    const results = document.querySelector('#task-results');
    results.innerHTML = tasksList();
    playMotion(results, { opacity: [0.65, 1], transform: ['translateY(4px)', 'none'] });
  }
  if (event.target.matches('.workspace-preferences input[role="switch"]')) {
    const { name, checked } = event.target;
    state.settings[name] = checked;
    saveWorkspaceSettings(state.settings);
    render();
    const current = root.querySelector(`.workspace-preferences input[name="${name}"]`);
    current?.focus({ preventScroll: true });
    const travel = 'translateX(var(--switch-travel))';
    playMotion(current, { transform: checked ? ['none', travel] : [travel, 'none'], scale: ['1.08 .93', '1'] }, { duration: 230, pseudoElement: '::before' });
    return;
  }
  const form = event.target.closest('form');
  if (form?.dataset.candidate !== undefined) {
    const draft = readFields(form);
    state.candidateDrafts.set(`${state.source.id}:${form.dataset.candidate}`, draft);
    if (event.target.name === 'update_task_id' || event.target.name === 'update_field') {
      const selector = `[data-candidate="${form.dataset.candidate}"] [name="${event.target.name}"]${event.target.name === 'update_field' ? `[value="${event.target.value}"]` : ''}`;
      render();
      document.querySelector(selector)?.focus({ preventScroll: true });
    }
    else {
      const questionPanel = form.querySelector('[data-questions]');
      if (questionPanel) {
        const html = keyQuestions(state.source.candidates[Number(form.dataset.candidate)], draft);
        questionPanel.innerHTML = html;
        questionPanel.hidden = !html;
      }
      const preview = form.querySelector('[data-update-preview]');
      if (preview) preview.innerHTML = updatePreview(draft);
    }
  }
  if (form?.id === 'task-form') state.taskDraft = readFields(form);
  if (form?.id === 'profile-form') state.profileDraft = Object.fromEntries(new FormData(form));
  if (form?.elements.confirm_password) form.elements.confirm_password.setCustomValidity('');
  if (form?.id === 'quick-form') {
    state.quickDraft = { ...readFields(form), startFocusAfter: Boolean(form.elements.start_focus_after?.checked) };
    syncQuickChipStates(form);
  }
  if (form?.id === 'event-modal-form') state.modalEvent.draft[event.target.name] = event.target.value;
  if (form?.id === 'plan-form') {
    if (event.target.id === 'buffer-slider') {
      form.elements.buffer_minutes.value = event.target.value;
      state.planWindow.buffer_minutes = event.target.value;
      playMotion(form.elements.buffer_minutes, { transform: ['scale(1.025)', 'none'] }, { duration: 150 });
    } else if (event.target.name === 'respect_rest_hours') {
      state.planWindow.respect_rest_hours = event.target.checked;
    } else {
      state.planWindow[event.target.name] = event.target.value;
      if (event.target.name === 'buffer_minutes') form.querySelector('#buffer-slider').value = event.target.value || 0;
    }
  }
  if (form?.id === 'event-form') state.eventDraft[event.target.name] = event.target.value;
});

document.addEventListener('submit', event => {
  const form = event.target;
  if (!['connection-form', 'profile-form', 'password-form', 'source-form', 'task-form', 'plan-form', 'event-form', 'quick-form', 'event-modal-form', 'map-scope-form'].includes(form.id) && form.dataset.candidate === undefined) return;
  event.preventDefault();
  if (form.id === 'map-scope-form') {
    const scopeInput = form.querySelector('#map-city-scope');
    mapPlanner.setCityScope(scopeInput?.value || '');
    run(async () => {
      await mapPlanner.loadDay(state.mapDay);
      render();
    });
    return;
  }
  if (state.busy) return;
  const confirmation = form.elements.confirm_password;
  if (confirmation && confirmation.value !== (form.elements.new_password || form.elements.password).value) {
    confirmation.setCustomValidity('两次输入的密码不一致。');
    confirmation.reportValidity();
    return;
  }
  if (form.id === 'connection-form') {
    const { confirm_password, ...values } = Object.fromEntries(new FormData(form));
    state.authUsername = values.username.trim();
    const path = state.settingUp ? '/account/setup' : '/account/login';
    run(async () => {
      let account;
      try { account = await api(path, 'POST', values); }
      catch (error) {
        if (error.status !== 409) throw error;
        const session = await api('/account/session');
        state.initialized = session.initialized;
        if (session.initialized) state.settingUp = false;
        if (session.profile) return connectWorkspace(session.profile);
        throw error;
      }
      state.initialized = true;
      state.settingUp = false;
      await connectWorkspace(account);
    }, false, { accessHandoff: true });
  } else if (form.id === 'profile-form') {
    state.profileDraft = Object.fromEntries(new FormData(form));
    run(async () => {
      state.profile = await api('/account/profile', 'PATCH', state.profileDraft);
      state.profileDraft = null;
      setNotice('个人资料已保存。');
    });
  } else if (form.id === 'password-form') {
    const { confirm_password, ...values } = Object.fromEntries(new FormData(form));
    run(async () => {
      await api('/account/password', 'POST', values);
      setNotice('密码已修改，其他会话已退出登录。');
    }, false);
  } else if (form.id === 'quick-form') {
    const draft = readFields(form), key = state.quickKey;
    const startFocusAfter = Boolean(form.elements.start_focus_after?.checked);
    run(async () => {
      const task = await api('/tasks', 'POST', { ...payload(draft), timezone }, key);
      updateTask(task);
      state.quickDraft = null; state.quickKey = null; quickDialog.close();
      state.sources = await api('/sources');
      setNotice('任务已添加。');
      if (startFocusAfter) {
        copilot.startFocus({ taskId: task.id, title: task.title, plannedMinutes: task.duration_minutes || 25 });
      }
    });
  } else if (form.id === 'event-modal-form') {
    const item = state.modalEvent;
    run(async () => {
      const body = { title: item.draft.title.trim(), start_at: new Date(item.draft.start_at).toISOString(), end_at: new Date(item.draft.end_at).toISOString() };
      if (!body.title) throw new Error('请填写日程名称。');
      if (item.id) for (const key of ['start_at', 'end_at']) if (item.draft[key] === localInput(item.baseline[key])) body[key] = item.baseline[key];
      await api(`/calendar/events${item.id ? `/${item.id}` : ''}`, item.id ? 'PATCH' : 'POST', item.id ? changesFrom(body, item.baseline) : body, item.id ? undefined : item.key);
      eventDialog.close(); state.modalEvent = null;
      await loadPlans(); setNotice('日程已保存。');
    });
  } else if (form.id === 'plan-form' || form.id === 'event-form') {
    const isPlan = form.id === 'plan-form';
    const draft = { ...(isPlan ? state.planWindow : state.eventDraft) };
    const editId = state.editEventId;
    const baseline = state.eventBaseline;
    run(async () => {
      const body = { ...draft, start_at: new Date(draft.start_at).toISOString(), end_at: new Date(draft.end_at).toISOString() };
      if (isPlan) {
        body.buffer_minutes = Number(body.buffer_minutes);
        body.respect_rest_hours = draft.respect_rest_hours !== false;
        body.timezone = timezone;
      }
      else { body.title = body.title.trim(); if (!body.title) throw new Error('请填写日程名称。'); }
      if (!isPlan && editId) for (const key of ['start_at', 'end_at']) {
        if (draft[key] === localInput(baseline[key])) body[key] = baseline[key];
      }
      await api(isPlan ? '/plans/generate' : `/calendar/events${editId ? `/${editId}` : ''}`, editId && !isPlan ? 'PATCH' : 'POST', !isPlan && editId ? changesFrom(body, baseline) : body);
      if (!isPlan) { state.eventDraft = {}; state.editEventId = null; }
      await loadPlans();
      if (isPlan) {
        const prop = state.plans.proposal;
        if (prop && !prop.items?.length && prop.unscheduled?.length) {
          setNotice(`有 ${prop.unscheduled.length} 项任务暂时排不进去，下面已展开原因（一般需要先补上预计耗时）。`);
        } else {
          setNotice('方案排好了，核对一下再确认。');
        }
      } else {
        setNotice('日程已保存。');
      }
    });
  } else if (form.id === 'source-form') {
    run(async () => {
      const text = state.draft.trim();
      const img = state.draftImage;
      if (!text && !img) throw new Error('先输入一段文字，或传张截图再提取。');
      const sig = `${text}|${img ? `${img.mime}:${img.data.length}:${img.data.slice(0, 32)}` : ''}`;
      if (!state.pendingSource || state.pendingSource.sig !== sig) {
        state.pendingSource = { id: crypto.randomUUID(), sig, saved: false };
      }
      if (!state.pendingSource.saved) {
        const body = { text, timezone, ...(img ? { image_data: img.data, image_mime: img.mime } : {}) };
        const source = await api('/sources', 'POST', body, state.pendingSource.id);
        state.pendingSource = { ...source, sig, saved: true };
        if (!state.sources.some(item => item.id === source.id)) state.sources.unshift(source);
      }
      await openSource(state.pendingSource.id);
      state.pendingSource = null;
      state.draft = '';
      state.draftImage = null;
      sessionStorage.removeItem('lifepilot.draft');
    });
  } else if (form.id === 'task-form') {
    const draft = readFields(form);
    const baseline = state.taskBaseline;
    run(async () => {
      const task = await api(`/tasks/${state.taskId}`, 'PATCH', changesFrom(payload(draft), baseline));
      updateTask(task);
      state.taskBaseline = task;
      state.taskDraft = null;
      setNotice('任务修改已保存。');
    });
  } else {
    const index = Number(form.dataset.candidate);
    const source = state.source;
    const draft = readFields(form);
    run(async () => {
      const updating = Boolean(draft.updateTaskId);
      if (updating && !state.tasks.some(t => t.id === draft.updateTaskId)) throw new Error('原任务已经没了，重新选一下处理方式。');
      const values = payload(draft, !updating || draft.updateFields.includes('title'));
      if (updating && !draft.updateFields.length) throw new Error('至少勾一个要改的字段再提交。');
      const body = updating ? { task_id: draft.updateTaskId, expected_revision: draft.updateRevision, fields: Object.fromEntries(draft.updateFields.map(key => [key, values[key]])) } : values;
      const task = await api(`/sources/${source.id}/candidates/${index}/${updating ? 'update-task' : 'confirm'}`, 'POST', body);
      updateTask(task);
      source.confirmed_indices = [...new Set([...source.confirmed_indices, index])];
      source.candidates[index] = { ...source.candidates[index], ...task, evidence: source.candidates[index].evidence };
      state.candidateDrafts.delete(`${source.id}:${index}`);
      setNotice(updating ? '任务已更新，去「生活计划」看看要不要重排。' : '任务已保存。');
    });
  }
});

function closeTagDropdown(focusTrigger = false) {
  const wrap = document.querySelector('#tag-filter-dropdown');
  if (!wrap?.classList.contains('is-open')) return;
  wrap.classList.remove('is-open');
  const trigger = wrap.querySelector('#tag-filter');
  const menu = wrap.querySelector('.sakuga-tag-menu');
  if (trigger) trigger.setAttribute('aria-expanded', 'false');
  if (menu) menu.hidden = true;
  if (focusTrigger) trigger?.focus({ preventScroll: true });
}

document.addEventListener('keydown', event => {
  const wrap = document.querySelector('#tag-filter-dropdown.is-open');
  if (!wrap) return;
  if (event.key === 'Escape') {
    event.preventDefault();
    closeTagDropdown(true);
    return;
  }
  if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    const opts = [...wrap.querySelectorAll('.sakuga-tag-option')];
    if (!opts.length) return;
    event.preventDefault();
    const cur = opts.indexOf(document.activeElement);
    const next = event.key === 'ArrowDown'
      ? (cur < 0 ? 0 : (cur + 1) % opts.length)
      : (cur <= 0 ? opts.length - 1 : cur - 1);
    opts[next].focus();
  }
});

document.addEventListener('click', event => {
  if (!event.target.closest('.sakuga-tag-dropdown')) closeTagDropdown(false);
  const button = event.target.closest('[data-action]');
  if (!button || button.disabled || state.busy) return;
  const { action, id } = button.dataset;
  if (action === 'nav') {
    const { page, filter, day } = button.dataset;
    if (button.classList.contains('breadcrumb-link') && page === state.page) {
      window.scrollTo({ top: 0 });
      document.querySelector('#main')?.focus({ preventScroll: true });
      return;
    }
    guardNavigation(() => {
      const targetParams = new URLSearchParams();
      if (page && page !== 'today') targetParams.set('page', page);
      if (page === 'tasks' && filter && filter !== 'all') targetParams.set('filter', filter);
      if (page === 'calendar') targetParams.set('week', day ? weekStartFor(day) : state.weekStart);
      const targetUrl = targetParams.toString() ? `/?${targetParams}` : '/';
      if (`${location.pathname}${location.search}` !== targetUrl) history.pushState({ page }, '', targetUrl);

      if (page === 'plans') run(async () => { await loadPlans(); show('plans', null, 'replace'); });
      else if (page === 'map') run(async () => {
        const targetDay = day || state.mapDay || dayKey(new Date());
        await mapPlanner.loadDay(targetDay);
        show('map', null, 'replace');
      });
      else if (['today', 'calendar', 'tasks'].includes(page)) run(async () => {
        await load();
        if (page === 'tasks') { state.search = ''; state.filter = filter || 'all'; state.tagFilter = ''; }
        if (page === 'today') state.todayDay = dayKey(new Date());
        if (page === 'calendar' && day) state.weekStart = weekStartFor(day);
        show(page, null, 'replace');
      }).then(() => {
        if (page !== 'calendar' || !day || state.error) return;
        const column = document.querySelector(`[data-calendar-day="${CSS.escape(day)}"]`);
        const scroll = column?.closest('.calendar-scroll');
        if (scroll) scroll.scrollLeft += column.getBoundingClientRect().left - scroll.getBoundingClientRect().left;
      });
      else show(page, null, 'replace');
    });
  }
  else if (action === 'toggle-tag-menu') {
    const wrap = button.closest('#tag-filter-dropdown');
    const menu = wrap?.querySelector('.sakuga-tag-menu');
    if (!wrap || !menu) return;
    const opening = !wrap.classList.contains('is-open');
    wrap.classList.toggle('is-open', opening);
    button.setAttribute('aria-expanded', String(opening));
    menu.hidden = !opening;
  }
  else if (action === 'select-tag') {
    state.tagFilter = button.dataset.tag || '';
    const wrap = document.querySelector('#tag-filter-dropdown');
    if (wrap) wrap.outerHTML = tagFilterDropdown();
    const results = document.querySelector('#task-results');
    if (results) {
      results.innerHTML = tasksList();
      playMotion(results, { opacity: [0.65, 1], transform: ['translateY(4px)', 'none'] });
    }
  }
  else if (action === 'quick-add') openQuick();
  else if (action === 'dismiss-candidate') {
    if (state.source && button.dataset.index !== undefined) {
      dismissedCandidates.add(`${state.source.id}:${button.dataset.index}`);
      render();
    }
  }
  else if (action === 'confirm-all-candidates') {
    const source = state.source;
    if (!source) return;
    run(async () => {
      const confirmed = new Set(source.confirmed_indices);
      let count = 0;
      for (let i = 0; i < source.candidates.length; i++) {
        if (confirmed.has(i) || dismissedCandidates.has(`${source.id}:${i}`)) continue;
        const form = root.querySelector(`form[data-candidate="${i}"]`);
        const draft = form ? readFields(form) : (state.candidateDrafts.get(`${source.id}:${i}`) || source.candidates[i]);
        const values = payload(draft, true);
        const task = await api(`/sources/${source.id}/candidates/${i}/confirm`, 'POST', values);
        updateTask(task);
        source.confirmed_indices = [...new Set([...source.confirmed_indices, i])];
        source.candidates[i] = { ...source.candidates[i], ...task, evidence: source.candidates[i].evidence };
        state.candidateDrafts.delete(`${source.id}:${i}`);
        count++;
      }
      if (count) setNotice(`已全部确认保存 ${count} 项任务。`);
    });
  }
  else if (action === 'locate-map') guardNavigation(() => {
    const task = state.tasks.find(t => t.id === id);
    const plannedItem = (state.plans.confirmed?.items || []).find(item => item.task_id === id);
    const targetDay = button.dataset.day || (plannedItem ? dayKey(plannedItem.start_at) : task?.deadline ? dayKey(task.deadline) : state.todayDay || dayKey(new Date()));
    run(async () => {
      await mapPlanner.loadDay(targetDay, { focusTaskId: id });
      show('map', null, 'push');
    });
  });
  else if (action === 'map-shift-day') {
    const nextDay = shiftDay(state.mapDay || dayKey(new Date()), Number(button.dataset.offset || 0));
    run(async () => { await mapPlanner.loadDay(nextDay); syncUrl('replace'); render(); });
  }
  else if (action === 'map-today') {
    const todayStr = dayKey(new Date());
    run(async () => { await mapPlanner.loadDay(todayStr); syncUrl('replace'); render(); });
  }
  else if (action === 'map-mode') {
    mapPlanner.setMode(button.dataset.mode);
    render();
  }
  else if (action === 'map-focus-stop') mapPlanner.focusStop(id);
  else if (action === 'map-fit-all') mapPlanner.fitAll();
  else if (action === 'map-open-selected-task') mapPlanner.openSelectedTask();
  else if (action === 'map-locate-me') mapPlanner.locateMe({ silent: false, panTo: true }).then(() => mapPlanner.mountAndPlot());
  else if (action === 'map-pick-origin') mapPlanner.togglePickOrigin();
  else if (action === 'map-select-all') mapPlanner.selectAllStops(false);
  else if (action === 'map-optimize-route') mapPlanner.optimizeRoute();
  else if (action === 'map-apply-plan') mapPlanner.applyRoutePlan();
  else if (action === 'map-reset-order') mapPlanner.resetOptimizedOrder();
  else if (action === 'map-retry-load') mapPlanner.mountAndPlot();
  else if (action === 'timeline-date') openTimelineDate(state.todayDay);
  else if (action === 'switch-theme') revealTheme(button, () => {
    state.settings.dark = !state.settings.dark;
    saveWorkspaceSettings(state.settings);
    render();
  });
  else if (action === 'toggle-fields') {
    const form = button.closest('form');
    const boxes = [...form.querySelectorAll('[name="update_field"]')];
    const checked = boxes.some(box => !box.checked);
    const changed = new Set(boxes.filter(box => box.checked !== checked).map(box => box.value));
    boxes.forEach(box => { box.checked = checked; });
    const index = form.dataset.candidate;
    state.candidateDrafts.set(`${state.source.id}:${index}`, readFields(form));
    render();
    root.querySelectorAll(`[data-candidate="${index}"] [name="update_field"]`).forEach((box, order) => {
      if (changed.has(box.value)) playMotion(box, { transform: ['scale(.55)', 'scale(1.13)', 'scale(1)'] }, { delay: order * 28, fill: 'backwards' });
    });
  }
  else if (action === 'switch-setup') {
    state.authUsername = document.querySelector('#account-username').value;
    state.settingUp = !state.settingUp;
    state.error = '';
    render();
    document.querySelector(state.settingUp ? '#setup-key' : '#account-username').focus();
  }
  else if (action === 'close-quick') quickDialog.close();
  else if (action === 'quick-clear') {
    state.quickDraft = { title: '', location: '', deadline: null, duration_minutes: null, priority: 'normal', tags: [], notes: '', startFocusAfter: false };
    renderEditors();
    quickDialog.querySelector('[name="title"]')?.focus();
  }
  else if (action === 'quick-template') {
    const tpl = quickTemplates.find(item => item.id === button.dataset.template);
    if (!tpl) return;
    state.quickDraft = {
      ...(state.quickDraft || {}),
      title: tpl.title,
      location: tpl.location,
      duration_minutes: tpl.duration,
      priority: tpl.priority,
      tags: [...tpl.tags],
      tagsLocal: tpl.tags.join(', '),
      notes: tpl.notes
    };
    renderEditors();
    quickDialog.querySelector('[name="title"]')?.focus();
  }
  else if (action === 'quick-priority') {
    const form = button.closest('#quick-form');
    if (form?.elements.priority) {
      form.elements.priority.value = button.dataset.priority;
      form.elements.priority.dispatchEvent(new Event('input', { bubbles: true }));
    }
  }
  else if (action === 'quick-deadline-preset') {
    const form = button.closest('#quick-form');
    const dl = form?.elements.deadline;
    if (dl) {
      dl.value = quickDeadlinePresetValue(button.dataset.preset);
      dl.dispatchEvent(new Event('input', { bubbles: true }));
      dl.dispatchEvent(new Event('change', { bubbles: true }));
    }
  }
  else if (action === 'quick-duration-preset') {
    const form = button.closest('#quick-form');
    const dur = form?.elements.duration_minutes;
    if (dur) {
      dur.value = button.dataset.minutes;
      dur.dispatchEvent(new Event('input', { bubbles: true }));
      dur.dispatchEvent(new Event('change', { bubbles: true }));
    }
  }
  else if (action === 'quick-location-preset') {
    const form = button.closest('#quick-form');
    const loc = form?.elements.location;
    if (loc) {
      loc.value = loc.value.trim() === button.dataset.location ? '' : button.dataset.location;
      loc.dispatchEvent(new Event('input', { bubbles: true }));
    }
  }
  else if (action === 'quick-tag-toggle') {
    const form = button.closest('#quick-form');
    const inp = form?.elements.tags;
    if (inp) {
      const target = button.dataset.tag;
      const list = inp.value.split(/[,，]/).map(s => s.trim()).filter(Boolean);
      const next = list.includes(target) ? list.filter(s => s !== target) : [...list, target].slice(0, 5);
      inp.value = next.join(', ');
      inp.dispatchEvent(new Event('input', { bubbles: true }));
    }
  }
  else if (action === 'close-event-modal') eventDialog.close();
  else if (action === 'add-event') openEvent(null, button.dataset.day);
  else if (action === 'open-event') openEvent(id);
  else if (action === 'task-view') {
    if (state.taskView === button.dataset.view) return;
    const from = getComputedStyle(button.closest('.view-switch'), '::before').transform;
    state.taskView = button.dataset.view;
    render();
    const to = state.taskView === 'board' ? 'translateX(100%)' : 'none';
    playMotion(root.querySelector('.view-switch'), { transform: [from, to] }, { duration: 260, pseudoElement: '::before' });
    playMotion(root.querySelector('#task-results'), { opacity: [.72, 1] }, { duration: 180 });
  }
  else if (action === 'workspace-search') guardNavigation(() => openTaskSearch());
  else if (action === 'calendar-week') { state.weekStart = shiftDay(state.weekStart, Number(button.dataset.offset)); syncUrl('replace'); render(); }
  else if (action === 'calendar-now') { state.weekStart = weekStartFor(); syncUrl('replace'); render(); }
  else if (action === 'plan-day') guardNavigation(() => {
    const day = state.todayDay, start = day === dayKey(new Date()) ? new Date(Date.now() + 60000) : new Date(`${day}T09:00`);
    let end = new Date(`${day}T21:00`);
    if (end <= start) end = new Date(start.getTime() + 2 * 60 * 60000);
    state.planWindow = { start_at: localInput(start), end_at: localInput(end), buffer_minutes: 10, respect_rest_hours: true };
    show('plans'); document.querySelector('#plan-form').scrollIntoView({ block: 'center' });
  });
  else if (action === 'export-calendar') run(async () => {
    const params = new URLSearchParams({ start_at: new Date(`${state.weekStart}T00:00`).toISOString(), end_at: new Date(`${shiftDay(state.weekStart, 7)}T00:00`).toISOString() });
    const blob = await api(`/calendar/export?${params}`, 'GET', undefined, undefined, true);
    const url = URL.createObjectURL(blob), link = document.createElement('a');
    link.href = url; link.download = `拾序-${state.weekStart}.ics`; link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    setNotice('本周日历已导出。');
  });
  else if (action === 'review-latest-task') {
    const form = button.closest('form');
    const key = `${state.source.id}:${form.dataset.candidate}`;
    const latest = state.tasks.find(t => t.id === id);
    if (!latest) return;
    state.candidateDrafts.set(key, { ...state.candidateDrafts.get(key), updateRevision: latest.revision });
    state.error = ''; state.retry = null;
    setNotice('已载入最新内容，核对差异后再提交。', { persistent: true });
    render();
  }
  else if (action === 'choose-plan') { state.planChoices.set(id, button.dataset.option); render(); }
  else if (['confirm-plan', 'reject-plan', 'replan'].includes(action)) run(async () => {
    await api(`/plans/${id}/${{ 'confirm-plan': 'confirm', 'reject-plan': 'reject', replan: 'replan' }[action]}`, 'POST', action === 'confirm-plan' ? { option: state.planChoices.get(id) || state.plans.proposal?.selected_option || 'stable' } : undefined);
    await loadPlans();
    setNotice({ 'confirm-plan': '计划已确认。', 'reject-plan': '方案已取消，保留原计划。', replan: '新方案排好了，对比一下变化吧。' }[action]);
  });
  else if (action === 'edit-event') {
    const item = state.events.find(e => e.id === id);
    state.editEventId = id;
    state.eventBaseline = item;
    state.eventDraft = { title: item.title, start_at: localInput(item.start_at), end_at: localInput(item.end_at) };
    render(); document.querySelector('#event-title').focus();
  }
  else if (action === 'cancel-event') { state.eventDraft = {}; state.editEventId = null; render(); }
  else if (action === 'new') guardNavigation(() => beginInput());
  else if (action === 'task') guardNavigation(() => run(() => openTask(id)));
  else if (action === 'source') guardNavigation(() => run(() => openSource(id)));
  else if (action === 'filter') {
    if (state.filter === button.dataset.filter) return;
    state.filter = button.dataset.filter;
    syncUrl('replace');
    render();
    playMotion(root.querySelector('.filter[aria-pressed="true"]'), { scale: ['.96', '1'] });
    playMotion(root.querySelector('#task-results'), { opacity: [0.62, 1], transform: ['translateY(4px)', 'none'] });
  }
  else if (action === 'pick-image') {
    document.querySelector('#source-image-input')?.click();
  }
  else if (action === 'clear-image') {
    state.draftImage = null;
    render();
  }
  else if (action === 'example') { state.draft = '明天下午五点前去图书馆还书，周五之前取快递。'; sessionStorage.setItem('lifepilot.draft', state.draft); render(); document.querySelector('#source-text').focus(); }
  else if (action === 'retry' && state.retry) { const retry = state.retry; run(retry); }
  else if (action === 'refresh') run(async () => {
    const draftChanges = state.page === 'detail' && state.taskDraft ? changesFrom(payload(state.taskDraft), state.taskBaseline) : null;
    const baseline = state.taskBaseline;
    await load();
    if (state.page === 'detail') state.taskUpdates = await api(`/tasks/${state.taskId}/updates`);
    let conflicts = [];
    if (state.page === 'detail') {
      const latest = state.tasks.find(task => task.id === state.taskId);
      if (latest && draftChanges) {
        conflicts = Object.keys(draftChanges).filter(key => !sameValue(latest[key], baseline[key]) && !sameValue(latest[key], draftChanges[key]));
        const merged = { ...latest, ...draftChanges };
        state.taskDraft = { title: merged.title, location: merged.location, duration_minutes: merged.duration_minutes, priority: merged.priority,
          deadlineLocal: localInput(merged.deadline), originalDeadline: merged.deadline, notes: merged.notes || '', tags: merged.tags || [] };
      }
      state.taskBaseline = latest;
    }
    if (state.page === 'review' && state.source) {
      if (state.sources.some(s => s.id === state.source.id)) state.source = await api(`/sources/${state.source.id}/extract`, 'POST');
      else state.page = 'inbox';
    }
    if (state.page === 'map') await mapPlanner.loadDay(state.mapDay);
    if (conflicts.length) setNotice('另一端刚改过这些字段，先保留你的内容，核对后再存。', { persistent: true });
    else setNotice('已刷新。');
  });
  else if (action === 'open-disruption') copilot.openModal('disruption');
  else if (action === 'open-focus') copilot.openModal('focus');
  else if (action === 'open-timetable') copilot.openModal('timetable');
  else if (action === 'open-rhythm') rhythmGuardrails?.openModal(button.dataset.tab || 'review');
  else if (action === 'start-focus-task') {
    const task = state.tasks.find(t => t.id === id);
    if (task) copilot.startFocus({ taskId: task.id, title: task.title, plannedMinutes: task.duration_minutes || 25 });
  }
  else if (action === 'breakdown-task') run(async () => {
    const res = await api(`/tasks/${id}/breakdown`, 'POST');
    const existing = state.tasks.find(t => t.id === id);
    if (existing && Array.isArray(res?.subtasks)) {
      updateTask({ ...existing, subtasks: res.subtasks });
    } else {
      await load();
    }
    setNotice('微步骤已拆解完成！');
  });
  else if (action === 'toggle' || action === 'postpone') {
    const task = state.tasks.find(task => task.id === id);
    const priorityBrick = action === 'toggle' && task?.status !== 'done' ? button.closest('.priority-task') : null;
    const performToggle = () => run(async () => {
      updateTask(await api(`/tasks/${id}`, 'PATCH', { status: action === 'postpone' ? 'postponed' : task.status === 'done' ? 'todo' : 'done' }));
      setNotice('任务状态已更新。');
    });
    if (priorityBrick) {
      animatePriorityBrickExit(priorityBrick, performToggle);
    } else {
      performToggle();
    }
  } else if (action === 'disconnect') {
    guardNavigation(() => run(async () => {
      await api('/account/logout', 'POST');
      clearWorkspace(true);
      accountEvents?.postMessage('logout');
    }, false, { accessHandoff: true }));
  } else if (['delete-task', 'delete-source', 'delete-event'].includes(action)) {
    state.deletion = { type: action.split('-')[1], id };
    document.querySelector('#delete-title').textContent = { 'delete-task': '删除这项任务？', 'delete-source': '删除这条来源？', 'delete-event': '删除固定日程？' }[action];
    document.querySelector('#delete-description').textContent = { 'delete-task': '这条任务会被删掉，原文仍留在收集箱里。', 'delete-source': '这条原文和由此建的任务会一起删掉，且无法恢复（用它改过的其他任务会保留现有内容）。', 'delete-event': '这段时间会空出来，已有计划不会自动改动，需要的话可以再去重排。' }[action];
    dialog.returnValue = '';
    dialog.showModal();
  }
});

// 校验并读取收集箱上传或剪贴板粘贴的截图：体积超过 `1.2MB` 时在前端等比缩放到长边 `1600px` 并转为 `JPEG`（上限 `5MB`）
async function attachImageFile(file) {
  if (!file) return;
  const allowed = ['image/jpeg', 'image/png', 'image/webp'];
  if (!allowed.includes(file.type)) {
    state.error = '仅支持 JPG、PNG 或 WebP 格式的截图。';
    render();
    return;
  }
  const dataUrl = await new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result);
    reader.onerror = () => reject(new Error('读取截图失败'));
    reader.readAsDataURL(file);
  });
  let finalDataUrl = dataUrl;
  let finalMime = file.type;
  if (file.size > 1200 * 1024) {
    const img = await new Promise((resolve, reject) => {
      const el = new Image();
      el.onload = () => resolve(el);
      el.onerror = () => reject(new Error('解析图片失败'));
      el.src = dataUrl;
    });
    const maxEdge = 1600;
    const scale = Math.min(1, maxEdge / Math.max(img.width, img.height));
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(img.width * scale));
    canvas.height = Math.max(1, Math.round(img.height * scale));
    canvas.getContext('2d').drawImage(img, 0, 0, canvas.width, canvas.height);
    finalMime = 'image/jpeg';
    finalDataUrl = canvas.toDataURL(finalMime, 0.85);
  }
  const base64 = String(finalDataUrl).split(',')[1] || '';
  if (!base64 || base64.length * 0.75 > 5 * 1024 * 1024) {
    state.error = '截图压缩后仍超过 5MB，请裁剪后重试。';
    render();
    return;
  }
  state.error = '';
  state.draftImage = { data: base64, mime: finalMime, name: file.name || '剪贴板截图.png', previewUrl: finalDataUrl };
  render();
}

document.addEventListener('change', event => {
  if (event.target.id === 'source-image-input' && event.target.files?.[0]) {
    attachImageFile(event.target.files[0]).catch(err => { state.error = err.message; render(); });
    event.target.value = '';
  }
  if (event.target.id === 'map-day-input' && /^\d{4}-\d{2}-\d{2}$/.test(event.target.value)) {
    run(async () => { await mapPlanner.loadDay(event.target.value); syncUrl('replace'); render(); });
  }
  if (event.target.id === 'map-include-backlog') {
    mapPlanner.setIncludeBacklog(event.target.checked);
    render();
  }
  if (event.target.dataset?.action === 'map-toggle-stop') {
    mapPlanner.toggleStopCheck(event.target.dataset.id, event.target.checked);
  }
});

document.addEventListener('paste', event => {
  if (!state.connected || state.busy || state.page !== 'inbox') return;
  const item = [...(event.clipboardData?.items || [])].find(entry => entry.kind === 'file' && entry.type.startsWith('image/'));
  if (!item) return;
  event.preventDefault();
  attachImageFile(item.getAsFile()).catch(err => { state.error = err.message; render(); });
});

document.addEventListener('keydown', event => {
  if (!state.connected || state.busy || quickDialog.open || eventDialog.open || timelineDateDialog.open || dialog.open || unsavedDialog.open) return;
  const typing = event.target.matches('input, textarea, select, [contenteditable="true"]');
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault();
    guardNavigation(() => openTaskSearch());
  } else if (!typing && !event.ctrlKey && !event.metaKey && event.key.toLowerCase() === 'n') { event.preventDefault(); openQuick(); }
});

unsavedDialog.addEventListener('close', () => {
  const proceed = state.pendingNavigation;
  state.pendingNavigation = null;
  if (unsavedDialog.returnValue !== 'discard' || !proceed) return;
  state.taskDraft = null;
  state.profileDraft = null;
  proceed();
});

window.addEventListener('beforeunload', event => {
  if (!state.connected || !hasUnsavedChanges()) return;
  event.preventDefault();
  event.returnValue = '';
});

window.addEventListener('popstate', () => {
  if (!state.connected || state.busy) return;
  if (hasUnsavedChanges()) {
    const targetSearch = location.search;
    history.pushState({ page: state.page }, '', buildRouteUrl());
    guardNavigation(() => {
      history.replaceState(null, '', targetSearch ? `/${targetSearch}` : '/');
      run(() => restoreRouteFromLocation('none'), false);
    });
    return;
  }
  run(() => restoreRouteFromLocation('none'), false);
});

for (const editor of [quickDialog, eventDialog]) {
  editor.addEventListener('cancel', event => { if (state.busy) event.preventDefault(); });
  editor.addEventListener('close', () => {
    editor.replaceChildren();
    if (!state.busy) restoreFocus(editorOpeners.get(editor), true);
  });
}

dialog.addEventListener('close', () => {
  const target = state.deletion;
  state.deletion = null;
  if (dialog.returnValue !== 'delete' || !target) return;
  run(async () => {
    await api(`/${target.type === 'event' ? 'calendar/events' : target.type === 'task' ? 'tasks' : 'sources'}/${target.id}`, 'DELETE');
    const id = CSS.escape(target.id);
    const card = target.type === 'source' ? root.querySelector(`[data-source-row="${id}"]`)
      : root.querySelector(`[data-action="delete-${target.type}"][data-id="${id}"]`)?.closest('.panel, .plan-list > li');
    const exit = playMotion(card, [
      { transform: 'none', opacity: 1 },
      { offset: 0.3, transform: 'translateX(-4px) rotate(-.5deg)', opacity: 1 },
      { transform: 'translateY(-5px) rotate(.8deg) scale(.96)', opacity: 0 }
    ], { fill: 'forwards' });
    if (exit) {
      await exit.finished.catch(() => {});
      if (target.type === 'source') {
        const height = `${card.getBoundingClientRect().height}px`;
        const collapse = playMotion(card, [{ height, overflow: 'hidden' }, { height: '0px', paddingBlock: '0px', borderBlockWidth: '0px', overflow: 'hidden' }], { duration: 120, fill: 'forwards' });
        if (collapse) await collapse.finished.catch(() => {});
      }
    }
    if (target.type === 'event') {
      state.events = state.events.filter(e => e.id !== target.id);
      if (state.editEventId === target.id) { state.editEventId = null; state.eventDraft = {}; }
    } else if (target.type === 'task') {
      state.tasks = state.tasks.filter(task => task.id !== target.id);
      state.taskId = null;
      state.page = 'tasks';
      syncUrl('replace');
    } else {
      state.sources = state.sources.filter(source => source.id !== target.id);
      state.tasks = state.tasks.filter(task => task.source_id !== target.id);
      if (state.source?.id === target.id) state.source = null;
      if (state.pendingSource?.id === target.id) state.pendingSource = null;
      for (const key of state.candidateDrafts.keys()) if (key.startsWith(`${target.id}:`)) state.candidateDrafts.delete(key);
      state.page = 'inbox';
      syncUrl('replace');
    }
    await loadPlans();
    setNotice('已删除。');
  });
});

document.addEventListener('change', event => {
  const t = event.target;
  if (t?.dataset?.subtaskTask && t?.dataset?.subtaskId) {
    run(async () => {
      const updated = await api(`/tasks/${t.dataset.subtaskTask}/subtasks/${t.dataset.subtaskId}`, 'PATCH', { done: t.checked });
      updateTask(updated);
      setNotice('微步骤状态已更新。');
    });
  }
});

copilot = createWebCopilot({ api, state, load, loadPlans, show, setNotice, render });
window.__lifepilotOpenDisruption = text => copilot?.openModal('disruption', { text });
assistant = createWebAssistant({ api, state, load, loadPlans, show, openQuick, copilot, setNotice, render, timezone, icon });
mapPlanner = createMapPlanner({
  api, state, esc, icon, disabled, heading, shiftDay, dayKey, updateTask, loadPlans, render, setNotice,
  openTask: id => guardNavigation(() => run(() => openTask(id)))
});
mapPlanner.installAutocomplete();
rhythmGuardrails = createRhythmGuardrails({
  api, state, load, loadPlans, show, setNotice, render, copilot, mapPlanner, timezone
});
commandPalette = createCommandPalette({
  api, state, show, openQuick, copilot, assistant, mapPlanner, rhythmGuardrails, timezone, load, setNotice, render,
  openTask: id => guardNavigation(() => run(() => openTask(id))),
  toggleTheme: () => {
    state.settings.dark = !state.settings.dark;
    saveWorkspaceSettings(state.settings);
    render();
  }
});
render();
sessionStorage.removeItem('lifepilot.token');
run(async () => {
  const session = await api('/account/session');
  state.initialized = session.initialized;
  if (session.profile) await connectWorkspace(session.profile);
}, false);
