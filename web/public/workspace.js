/*
 * 工作台日期换算工具、无障碍月历选择器、今日总览视图与周日历视图模板。
 * 统一以当地中午 `12:00` 构造日期对象，规避夏令时或跨时区午夜偏移导致的日期错位。
 */
export const dayKey = value => {
  const date = new Date(value);
  return `${String(date.getFullYear()).padStart(4, '0')}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;
};
export function shiftDay(day, count) {
  const date = new Date(`${day}T12:00`); date.setDate(date.getDate() + count); return dayKey(date);
}
export function weekStartFor(day = dayKey(new Date())) {
  const date = new Date(`${day}T12:00`);
  return shiftDay(day, -((date.getDay() + 6) % 7));
}
function weekDays(start) {
  return Array.from({ length: 7 }, (_, index) => shiftDay(start, index));
}
export function taskMatchesStatus(task, filter, now) {
  if (filter === 'all') return true;
  if (filter === 'pending') return task.status !== 'done';
  if (filter === 'overdue') return task.status !== 'done' && Boolean(task.deadline) && new Date(task.deadline) < now;
  return task.status === filter;
}
const clock = value => new Date(value).toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false });
const timeLabel = (value, day) => `${dayKey(value) === day ? '' : new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric' }).format(new Date(value)) + ' '}${clock(value)}`;
const friendlyDay = day => new Date(`${day}T12:00`).toLocaleDateString('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' });

// 初始化时间线月历弹窗：支持网格点击、方向键与 `PageUp`/`PageDown` 跨月导航以及 8 位数字快捷输入
export function installTimelineDatePicker(dialog, icon, selectDay) {
  dialog.innerHTML = `<header class="editor-heading"><h2 id="timeline-date-title">查看日期</h2><button type="button" class="icon-button" aria-label="关闭日期选择器" data-close>${icon('close')}</button></header>
    <div class="date-month-bar"><button type="button" class="icon-button" aria-label="上个月" data-month="-1">${icon('arrow', 17)}</button><strong id="timeline-month" aria-live="polite"></strong><button type="button" class="icon-button" aria-label="下个月" data-month="1">${icon('arrow', 17)}</button></div>
    <div class="date-grid" role="grid" aria-labelledby="timeline-month"></div>
    <footer class="date-picker-footer"><button type="button" class="text-button" data-today>回到今天</button>
      <form><input class="field-input" type="text" inputmode="numeric" autocomplete="off" aria-label="直接输入日期" placeholder="年月日 8 位数字" maxlength="10" required><button type="submit" class="button secondary">查看</button></form>
    </footer>`;
  const grid = dialog.querySelector('.date-grid');
  const monthTitle = dialog.querySelector('#timeline-month');
  const input = dialog.querySelector('input');
  let selected, cursor;

  function paint(day, focus = false) {
    if (day.length !== 10 || day.startsWith('0000')) return;
    cursor = day;
    const month = day.slice(0, 7), start = weekStartFor(`${month}-01`), today = dayKey(new Date());
    const date = new Date(`${day}T12:00`);
    const title = date.toLocaleDateString('zh-CN', { year: 'numeric', month: 'long' });
    if (monthTitle.textContent !== title) monthTitle.textContent = title;
    grid.innerHTML = `<div class="date-week date-week-labels" role="row">${'一二三四五六日'.split('').map(label => `<span role="columnheader" aria-label="星期${label}">${label}</span>`).join('')}</div>` +
      Array.from({ length: 6 }, (_, week) => `<div class="date-week" role="row">${Array.from({ length: 7 }, (_, weekday) => {
        const key = shiftDay(start, week * 7 + weekday);
        if (key.length !== 10 || key.startsWith('0000')) return '<div role="gridcell"></div>';
        return `<div role="gridcell" aria-selected="${key === selected}"><button type="button" data-day="${key}" tabindex="${key === cursor ? 0 : -1}" aria-label="${new Date(`${key}T12:00`).toLocaleDateString('zh-CN', { dateStyle: 'full' })}" ${key === today ? 'aria-current="date"' : ''} class="${key.startsWith(month) ? '' : 'other-month'}">${Number(key.slice(-2))}</button></div>`;
      }).join('')}</div>`).join('');
    if (focus) grid.querySelector('[tabindex="0"]').focus({ preventScroll: true });
  }

  // 先将日期置为 `1` 号再切到目标月末，防止从 `31` 号切到小月时月份溢出跨月
  function moveMonth(day, offset) {
    const date = new Date(`${day}T12:00`);
    const ordinal = date.getDate();
    date.setDate(1);
    date.setMonth(date.getMonth() + offset + 1, 0);
    date.setDate(Math.min(ordinal, date.getDate()));
    return dayKey(date);
  }

  function pick(day) { dialog.close(); selectDay(day); }

  dialog.addEventListener('click', event => {
    const button = event.target.closest('button');
    if (!button) return;
    if (button.hasAttribute('data-close')) dialog.close();
    else if (button.hasAttribute('data-today')) pick(dayKey(new Date()));
    else if (button.dataset.month) paint(moveMonth(cursor, Number(button.dataset.month)));
    else if (button.dataset.day) pick(button.dataset.day);
  });
  grid.addEventListener('keydown', event => {
    const day = event.target.dataset.day;
    if (!day || event.altKey || event.ctrlKey || event.metaKey) return;
    const delta = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7 }[event.key];
    let next;
    if (delta) next = shiftDay(day, delta);
    else if (event.key === 'Home' || event.key === 'End') next = shiftDay(weekStartFor(day), event.key === 'End' ? 6 : 0);
    else if (event.key === 'PageUp' || event.key === 'PageDown') next = moveMonth(day, (event.key === 'PageUp' ? -1 : 1) * (event.shiftKey ? 12 : 1));
    if (!next) return;
    event.preventDefault();
    paint(next, true);
  });
  input.addEventListener('input', () => input.setCustomValidity(''));
  dialog.querySelector('form').addEventListener('submit', event => {
    event.preventDefault();
    const key = input.value.trim().replace(/^(\d{4})(\d{2})(\d{2})$/, '$1-$2-$3');
    if (!/^(?!0000)\d{4}-\d{2}-\d{2}$/.test(key) || dayKey(`${key}T12:00`) !== key) {
      input.setCustomValidity('请输入有效日期，例如 20261128。');
      input.reportValidity();
      return;
    }
    pick(key);
  });

  return day => {
    selected = day;
    input.value = '';
    input.setCustomValidity('');
    paint(day);
    dialog.showModal();
    grid.querySelector('[tabindex="0"]').focus({ preventScroll: true });
  };
}

// 合并指定日期 `[00:00, 24:00)` 内重叠的固定日程与已确认计划任务，并按开始时间升序排列
function entries(state, day) {
  const start = new Date(`${day}T00:00`), end = new Date(`${shiftDay(day, 1)}T00:00`);
  const overlaps = item => new Date(item.start_at) < end && new Date(item.end_at) > start;
  const fixed = state.events.filter(overlaps).map(event => ({ ...event, kind: 'event' }));
  const tasks = (state.plans.confirmed?.items || []).filter(overlaps).filter(item => state.tasks.some(t => t.id === item.task_id))
    .map(item => ({ ...item, id: item.task_id, kind: 'task', done: state.tasks.find(t => t.id === item.task_id)?.status === 'done' }));
  return [...fixed, ...tasks].sort((a, b) => new Date(a.start_at) - new Date(b.start_at));
}

// 渲染今日总览页：汇总待办、逾期与跨午夜截断后的当日已排时长，并按用户自定义顺序展示前 4 项优先任务
export function todayPage({ state, esc, icon, disabled, date, assistantMarkup = '', rhythmHubMarkup = '' }) {
  const day = state.todayDay, now = new Date(), schedule = entries(state, day);
  const pending = state.tasks.filter(t => taskMatchesStatus(t, 'pending', now));
  const completed = state.tasks.filter(t => t.completed_at && dayKey(t.completed_at) === day).length;
  const overdue = pending.filter(t => taskMatchesStatus(t, 'overdue', now)).length;
  const first = [...pending].sort((a, b) => Number(b.priority === 'high') - Number(a.priority === 'high') || (new Date(a.deadline || '9999-01-01') - new Date(b.deadline || '9999-01-01'))).slice(0, 4);
  const ranks = new Map(state.settings.priorityOrder.map((id, rank) => [id, rank]));
  first.sort((a, b) => (ranks.get(a.id) ?? ranks.size) - (ranks.get(b.id) ?? ranks.size));
  const dayStart = new Date(`${day}T00:00`).getTime(), dayEnd = new Date(`${shiftDay(day, 1)}T00:00`).getTime();
  const plannedMinutes = schedule.filter(t => t.kind === 'task' && !t.done).reduce((sum, t) => sum + (Math.min(new Date(t.end_at).getTime(), dayEnd) - Math.max(new Date(t.start_at).getTime(), dayStart)) / 60000, 0);
  const dayTotal = pending.length + completed;
  const dayRatio = dayTotal ? completed / dayTotal : 0;
  return `${assistantMarkup}${rhythmHubMarkup}<div class="daily-layout"><section class="today-hero panel" aria-labelledby="today-title">
    <div class="home-overview-head">
      <div><h1 id="today-title">${day === dayKey(now) ? '今天的安排' : `${friendlyDay(day)}的安排`}</h1><p><time datetime="${day}">${friendlyDay(day)}</time>${schedule.length ? ` · 已排待办约 ${Math.round(plannedMinutes)} 分钟` : ''}</p></div>
      <div class="home-overview-actions">
        <button type="button" class="icon-button" data-action="workspace-search" aria-label="搜索工作空间" ${disabled()}>${icon('search')}</button>
        <button type="button" class="icon-button" data-action="refresh" aria-label="刷新数据" ${disabled()}>${icon('refresh')}</button>
        <div class="sakuga-liquid-create">
          <button type="button" class="button sakuga-liquid-trigger" data-liquid-create-trigger aria-expanded="false" aria-haspopup="menu" ${disabled()}>✦ 速创</button>
          <div class="sakuga-liquid-menu" role="menu" aria-label="灵感速创菜单">
            <div class="sakuga-liquid-menu-head"><span>快捷创建</span><small>4 项直达</small></div>
            <button type="button" class="sakuga-liquid-row" role="menuitem" data-action="quick-add"><i class="sakuga-liquid-badge yellow" aria-hidden="true">${icon('tasks', 16)}</i><span><strong>快速记任务</strong><small>记下待办和截止时间</small></span></button>
            <button type="button" class="sakuga-liquid-row" role="menuitem" data-action="add-event" data-day="${day}"><i class="sakuga-liquid-badge sky" aria-hidden="true">${icon('calendar', 16)}</i><span><strong>添加固定日程</strong><small>记下课程、会议或固定安排</small></span></button>
            <button type="button" class="sakuga-liquid-row" role="menuitem" data-action="open-disruption"><i class="sakuga-liquid-badge peach" aria-hidden="true">${icon('bolt', 16)}</i><span><strong>临时变动重排</strong><small>说一句变动，重新排计划</small></span></button>
            <button type="button" class="sakuga-liquid-row" role="menuitem" data-action="open-timetable"><i class="sakuga-liquid-badge mint" aria-hidden="true">${icon('scan', 16)}</i><span><strong>导入课表</strong><small>拍照或传文件写进周日历</small></span></button>
          </div>
        </div>
        <button type="button" class="button home-primary" data-action="quick-add" ${disabled()}>${icon('plus')}快速新增</button>
      </div>
    </div>
    <div class="overview-strip"><button data-action="nav" data-page="tasks" data-filter="pending" ${disabled()}><span>${icon('tasks')}待办任务</span><strong>${pending.length}<small> 件</small></strong></button><button data-action="nav" data-page="calendar" data-day="${day}" ${disabled()}><span>${icon('calendar')}当日安排</span><strong>${schedule.length}<small> 项</small></strong></button><div><span>${icon('check')}当日完成</span><strong data-today-completed>${completed}<small> 件</small></strong></div><button data-action="nav" data-page="tasks" data-filter="overdue" ${disabled()}><span>${icon('clock')}已经逾期</span><strong class="${overdue ? 'warm-text' : ''}">${overdue}<small> 件</small></strong></button></div>
    <div class="sakuga-storm-wrap" data-storm-ratio="${dayRatio}"><div class="sakuga-storm-head"><span>今日完成进度</span><strong>${dayTotal ? `${Math.round(dayRatio * 100)}%（${completed} / ${dayTotal}）` : '待开始'}</strong></div><div class="sakuga-storm-track" role="progressbar" aria-label="今日完成进度" aria-valuemin="0" aria-valuemax="${dayTotal}" aria-valuenow="${completed}"><span></span></div></div></section>
    <section class="panel daily-schedule" aria-labelledby="timeline-title"><div class="section-title"><h2 id="timeline-title">当日时间线</h2><div class="home-timeline-actions"><button type="button" class="text-button" data-action="nav" data-page="map" data-day="${day}" ${disabled()}>${icon('location', 15)}地图路线</button><button type="button" class="text-button" data-action="plan-day" ${disabled()}>排一下今天</button><button type="button" id="today-date" class="button secondary compact-date" aria-label="查看日期" aria-describedby="timeline-selected-date" aria-haspopup="dialog" aria-controls="timeline-date-dialog" data-action="timeline-date" ${disabled()}>${icon('calendar', 16)}<time id="timeline-selected-date" datetime="${day}">${day.replaceAll('-', '/')}</time></button></div></div>
      <div class="home-card-body">
      ${state.plans.confirmed?.is_stale ? `<div class="plan-warning">任务有变动，这里还是上次确认的安排。<button class="text-button" data-action="nav" data-page="plans" ${disabled()}>去看看</button></div>` : ''}
      ${schedule.length ? `<ol class="day-timeline">${schedule.map(item => `<li class="${item.done ? 'completed' : ''}"><time>${timeLabel(item.start_at, day)}<small>${timeLabel(item.end_at, day)}</small></time><span class="timeline-node ${item.kind}"></span><button data-action="${item.kind === 'event' ? 'open-event' : 'task'}" data-id="${item.id}" ${disabled()}><strong>${esc(item.title)}</strong><small>${item.kind === 'event' ? '固定日程' : item.done ? '已完成' : '已排进日程'}${item.location ? ` · ${esc(item.location)}` : ''}</small></button>${item.kind === 'task' && item.location ? `<button type="button" class="map-inline-locate timeline-locate-btn" data-action="locate-map" data-id="${item.id}" data-day="${day}" aria-label="在地图中定位：${esc(item.title)}" title="在地图中定位" ${disabled()}>${icon('location', 13)}定位</button>` : ''}</li>`).join('')}</ol>` : `<div class="day-empty">${icon('calendar', 32)}<h3>今天还空着</h3><p>记个日程，或者让系统帮你把今天的待办排一排。</p><button class="button secondary" data-action="add-event" data-day="${day}" ${disabled()}>添加日程</button></div>`}</div></section>
    <section class="panel priority-panel" aria-labelledby="priority-title"><div class="section-title"><h2 id="priority-title">优先任务</h2><button class="text-button" data-action="nav" data-page="tasks" ${disabled()}>全部${icon('arrow', 14)}</button></div><div class="home-card-body priority-order">${first.length ? first.map(t => `<article class="priority-task" data-priority-id="${t.id}"><button class="check-button" data-action="toggle" data-id="${t.id}" aria-label="标记完成：${esc(t.title)}" ${disabled()}></button><button class="priority-open" data-action="task" data-id="${t.id}" ${disabled()}>${t.priority === 'high' ? '<span class="sakuga-urgent-pill" aria-hidden="true">急</span>' : ''}<strong>${esc(t.title)}</strong><small>${t.deadline ? esc(date(t.deadline)) : '没设截止时间'}${t.duration_minutes ? ` · ${t.duration_minutes} 分钟` : ''}</small></button>${first.length > 1 ? `<button type="button" class="priority-grip icon-button" data-priority-grip aria-label="调整顺序：${esc(t.title)}" title="拖动或按方向键调整顺序" ${disabled()}>${icon('grip', 15)}</button>` : ''}</article>`).join('') : '<p class="plan-hint">今天没待办，正好歇会儿。</p>'}</div></section></div>
    `;
}

// 渲染周日历页：按周一至周日分栏展示固定日程、已排任务与当日仅截止未排程事项
export function calendarPage({ state, esc, icon, disabled, heading }) {
  const days = weekDays(state.weekStart), today = dayKey(new Date());
  const caption = `${friendlyDay(days[0])} — ${friendlyDay(days[6])}`;
  return `${heading('周日历', '', `<button class="button secondary" data-action="export-calendar" ${disabled()}>${icon('download')}导出本周日历</button>`)}
    <div class="calendar-toolbar"><div class="week-navigation"><button class="icon-button" data-action="calendar-week" data-offset="-7" aria-label="上一周" ${disabled()}>${icon('back')}</button><strong>${esc(caption)}</strong><button class="icon-button" data-action="calendar-week" data-offset="7" aria-label="下一周" ${disabled()}>${icon('arrow')}</button><button class="button secondary" data-action="calendar-now" ${disabled()}>回到本周</button></div><div class="calendar-legend"><span class="legend-fixed">固定日程</span><span class="legend-task">已排任务</span><span class="legend-due">截止事项</span></div></div>
    ${state.plans.confirmed?.is_stale ? '<p class="plan-warning">任务有变动，去「生活计划」重新核对一下吧，日历里还是上次确认的时段。</p>' : ''}
    <div class="calendar-scroll" tabindex="0" aria-label="一周日历"><div class="week-grid">${days.map(day => {
      const items = entries(state, day).filter(item => item.kind === 'event' || state.settings.showTasks && (state.settings.showCompleted || !item.done));
      const due = state.tasks.filter(t => t.status !== 'done' && t.deadline && dayKey(t.deadline) === day);
      return `<section class="calendar-day ${day === today ? 'is-today' : ''}" data-calendar-day="${day}"><header><span>${new Date(`${day}T12:00`).toLocaleDateString('zh-CN', { weekday: 'short' })}</span><strong>${new Date(`${day}T12:00`).getDate()}</strong></header><div class="day-entries">${items.map(item => `<button class="calendar-entry ${item.kind} ${item.done ? 'completed' : ''}" data-action="${item.kind === 'event' ? 'open-event' : 'task'}" data-id="${item.id}" aria-label="${item.kind === 'event' ? '查看日程' : '查看任务'}：${esc(item.title)}" ${disabled()}><time>${timeLabel(item.start_at, day)} — ${timeLabel(item.end_at, day)}</time><strong>${esc(item.title)}</strong><small>${item.kind === 'event' ? '固定日程' : item.done ? '已完成' : '已排任务'}</small></button>`).join('')}${due.map(task => `<button class="calendar-entry due" data-action="task" data-id="${task.id}" ${disabled()}><time>${clock(task.deadline)} 截止</time><strong>${esc(task.title)}</strong><small>仅截止提醒，还没排进时段</small></button>`).join('')}${!items.length && !due.length ? '<p class="calendar-free">这一天还空着</p>' : ''}</div><button class="day-add" data-action="add-event" data-day="${day}" aria-label="添加日程" ${disabled()}>${icon('plus', 14)}添加日程</button></section>`;
    }).join('')}</div></div>`;
}
