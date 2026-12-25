/*
 * 全局快捷指令面板（`Ctrl+K` / `⌘K`）与下一步行动推荐浮层。
 * 聚合页面跳转、工具直达、待办模糊检索与自然语言快捷动作，支持全键盘上下选择与回车执行。
 */

const esc = v => String(v ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

const ICON_PATHS = {
  search: '<circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/>',
  close: '<path d="M6 6l12 12M18 6 6 18"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  map: '<path d="M3 6.5 9 4l6 2.5L21 4v13.5L15 20l-6-2.5L3 20V6.5Z"/><path d="M9 4v13.5M15 6.5V20"/>',
  scan: '<path d="M4 8V6a2 2 0 0 1 2-2h2M16 4h2a2 2 0 0 1 2 2v2M20 16v2a2 2 0 0 1-2 2h-2M8 20H6a2 2 0 0 1-2-2v-2"/><path d="M8 12h8"/>',
  focus: '<circle cx="12" cy="12" r="8"/><circle cx="12" cy="12" r="3"/>',
  bolt: '<path d="M13 2 5 13h6l-1 9 9-12h-6l0-8Z"/>',
  chart: '<path d="M4 19h16M7 15v-4M12 15V7M17 15v-6"/>',
  mic: '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M6 11a6 6 0 0 0 12 0M12 17v4M9 21h6"/>',
  home: '<path d="M4 10.5 12 4l8 6.5V19a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 19v-8.5Z"/><path d="M9.5 20.5V14h5v6.5"/>',
  inbox: '<path d="M4 13V7a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v6l-2 6H6l-2-6Z"/><path d="M4 13h4.5l1.5 2h4l1.5-2H20"/>',
  tasks: '<rect x="4" y="4" width="16" height="16" rx="3.5"/><path d="m8.5 12 2.4 2.4L15.8 9.5"/>',
  calendar: '<rect x="3.5" y="5" width="17" height="15.5" rx="2.5"/><path d="M3.5 9.5h17M8 3.5v3M16 3.5v3"/>',
  plans: '<circle cx="12" cy="12" r="8.5"/><path d="M12 7.5v4.8l3.2 2"/>',
  theme: '<circle cx="12" cy="12" r="8.5"/><path d="M12 3.5a8.5 8.5 0 0 0 0 17V3.5Z" fill="currentColor" stroke="none"/>',
  ai: '<path d="M12 3.5 14 9l5.5 2-5.5 2-2 5.5-2-5.5L4.5 11 10 9l2-5.5Z"/>',
  flag: '<path d="M6 4v16M6 5h10l-2 4 2 4H6"/>',
  dot: '<circle cx="12" cy="12" r="4"/>'
};

function cmdIcon(name, size = 16) {
  const path = ICON_PATHS[name] || ICON_PATHS.dot;
  return `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${path}</svg>`;
}

export function createCommandPalette({
  api, state, show, openTask, openQuick, copilot, assistant, mapPlanner, rhythmGuardrails,
  toggleTheme, timezone, load, setNotice, render
}) {
  // 面板核心状态：`activeIndex` 跟踪键盘与点击高亮项，`nextAction` 缓存空输入时的下一步推荐结果
  let open = false;
  let query = '';
  let activeIndex = 0;
  let nextAction = null;
  let nextActionLoading = false;

  const backdrop = document.createElement('div');
  backdrop.className = 'cmdk-backdrop';
  backdrop.hidden = true;
  backdrop.setAttribute('role', 'dialog');
  backdrop.setAttribute('aria-modal', 'true');
  backdrop.setAttribute('aria-label', '快捷指令面板');
  document.body.appendChild(backdrop);

  const fab = document.createElement('button');
  fab.type = 'button';
  fab.className = 'cmdk-fab';
  fab.setAttribute('aria-label', '打开快捷指令面板 (Ctrl+K)');
  fab.innerHTML = `<span class="cmdk-fab-ico" aria-hidden="true">${cmdIcon('search', 14)}</span><span>快捷指令</span><kbd>Ctrl+K</kbd>`;
  fab.hidden = true;
  document.body.appendChild(fab);

  function syncFabVisibility() {
    fab.hidden = !state.connected || open;
  }

  function baseCommands() {
    return [
      {
        id: 'tool-quick-add', group: '常用工具', icon: 'plus', tone: 'yellow', title: '新建任务',
        sub: '快速添加待办', keywords: '新建 添加 任务 quick add task',
        run: () => openQuick?.()
      },
      {
        id: 'nav-map', group: '常用工具', icon: 'map', tone: 'sky', title: '地图规划',
        sub: '定位与顺路路线', keywords: '地图 路线 顺路 定位 导航 map route',
        run: async () => {
          const day = state.mapDay || state.todayDay;
          if (mapPlanner) await mapPlanner.loadDay(day);
          show('map');
        }
      },
      {
        id: 'tool-timetable', group: '常用工具', icon: 'scan', tone: 'mint', title: '导入课表',
        sub: '识图或导入课表文件', keywords: '课表 ocr ics csv html wakeup 拍课表 导入',
        run: () => copilot?.openModal('timetable')
      },
      {
        id: 'tool-focus', group: '常用工具', icon: 'focus', tone: 'pink', title: '番茄专注',
        sub: '25 分钟专注计时', keywords: '专注 番茄 计时 focus timer',
        run: () => {
          const first = (state.tasks || []).find(t => t.status !== 'done');
          copilot?.startFocus({
            taskId: first?.id || null,
            title: first?.title || '专注时段',
            plannedMinutes: 25
          });
        }
      },
      {
        id: 'tool-disruption', group: '常用工具', icon: 'bolt', tone: 'peach', title: '突发重排',
        sub: '临时有事快速调整', keywords: '突发 改期 变动 重排 disruption',
        run: () => copilot?.openModal('disruption')
      },
      {
        id: 'tool-rhythm-review', group: '常用工具', icon: 'chart', tone: 'mint', title: '生活节奏回顾',
        sub: '查看近 7 天负荷、拖延与睡眠边界诊断', keywords: '节奏 回顾 复盘 睡眠 拖延 过满 rhythm review',
        run: () => rhythmGuardrails?.openModal('review')
      },
      {
        id: 'tool-ai-guardrails', group: '常用工具', icon: 'ai', tone: 'sky', title: '隐私与 AI 介入边界',
        sub: '可选择、可暂停、纯本地隐私与免打扰设置', keywords: '隐私 边界 暂停 免打扰 本地 授权 privacy guardrails',
        run: () => rhythmGuardrails?.openModal('guardrails')
      },
      {
        id: 'nav-today', group: '页面', icon: 'home', tone: 'yellow', title: '今日总览',
        sub: '今日日程与待办', keywords: '今日 总览 首页 today home',
        run: () => show('today')
      },
      {
        id: 'nav-inbox', group: '页面', icon: 'inbox', tone: 'sky', title: '信息收集箱',
        sub: '粘贴文本或截图提取', keywords: '收集箱 inbox 拆解 提取',
        run: () => show('inbox')
      },
      {
        id: 'nav-tasks', group: '页面', icon: 'tasks', tone: 'mint', title: '我的任务',
        sub: '清单与看板视图', keywords: '任务 清单 看板 tasks board',
        run: () => show('tasks')
      },
      {
        id: 'nav-calendar', group: '页面', icon: 'calendar', tone: 'peach', title: '周日历',
        sub: '查看每周固定日程', keywords: '日历 课表 calendar week',
        run: () => show('calendar')
      },
      {
        id: 'nav-plans', group: '页面', icon: 'plans', tone: 'lavender', title: '生活计划',
        sub: '查看或确认日程安排', keywords: '计划 排程 plans schedule',
        run: () => show('plans')
      },
      {
        id: 'tool-theme', group: '外观', icon: 'theme', tone: 'lavender', title: '切换主题',
        sub: '浅色 / 深色模式', keywords: '主题 深色 浅色 dark light theme',
        run: () => toggleTheme?.()
      }
    ];
  }

  // 按“自然语言动作 -> 匹配指令 -> 未完成待办”顺序组装结果列表；搜索态最多展示 8 条待办，默认展示 5 条
  function buildItems() {
    const q = query.trim().toLowerCase();
    const items = [];

    if (q) {
      items.push({
        id: 'nl-ai', group: '快捷执行', icon: 'ai', tone: 'pink',
        title: `交给小序处理：「${query.trim()}」`,
        sub: '让小序直接帮你办',
        run: () => {
          show('today');
          assistant?.sendMessage(query.trim());
        }
      });
      items.push({
        id: 'nl-task', group: '快捷执行', icon: 'plus', tone: 'yellow',
        title: `新建任务：「${query.trim()}」`,
        sub: '直接加入待办',
        run: async () => {
          try {
            await api('/tasks', 'POST', { title: query.trim(), timezone });
            await load?.();
            setNotice?.(`已创建任务「${query.trim()}」。`);
            render?.();
          } catch (err) {
            setNotice?.(err.message || '创建任务失败');
          }
        }
      });
    }

    const cmds = baseCommands().filter(c => {
      if (!q) return true;
      return `${c.title} ${c.sub} ${c.keywords}`.toLowerCase().includes(q);
    });
    items.push(...cmds);

    const pendingTasks = (state.tasks || [])
      .filter(t => t.status !== 'done')
      .filter(t => !q || `${t.title} ${t.location || ''} ${(t.tags || []).join(' ')}`.toLowerCase().includes(q))
      .slice(0, q ? 8 : 5);

    for (const t of pendingTasks) {
      items.push({
        id: `task-${t.id}`,
        group: '待办',
        icon: t.priority === 'high' ? 'flag' : 'dot',
        tone: t.priority === 'high' ? 'pink' : 'sky',
        urgent: t.priority === 'high',
        title: t.title,
        sub: [t.location || '', t.duration_minutes ? `${t.duration_minutes} 分钟` : '', t.deadline ? t.deadline.slice(5, 16).replace('T', ' ') : ''].filter(Boolean).join(' · ') || '查看详情',
        task: t,
        run: () => openTask?.(t.id)
      });
    }

    return items;
  }

  function renderPalette() {
    if (!open) return;
    const items = buildItems();
    if (activeIndex >= items.length) activeIndex = Math.max(0, items.length - 1);

    const primary = nextAction?.primary;
    const advisorHtml = !query.trim() ? `<div class="cmdk-advisor">
      <div class="cmdk-advisor-head">
        <span class="cmdk-advisor-pill">此刻建议</span>
        <small>${esc(nextActionLoading ? '正在看今天的空档…' : (nextAction?.free_window_label || '结合截止时间和空档推荐'))}</small>
      </div>
      ${primary ? `<div class="cmdk-advisor-card">
        <div class="cmdk-advisor-copy">
          <strong>${esc(primary.title)}</strong>
          <span>${esc(primary.reason)}</span>
        </div>
        <div class="cmdk-advisor-acts">
          <button type="button" class="button cmdk-mini-btn" data-cmdk-act="focus-primary">专注 ${primary.recommended_focus_minutes}m</button>
          ${primary.location ? '<button type="button" class="button secondary cmdk-mini-btn" data-cmdk-act="map-primary">定位</button>' : ''}
        </div>
      </div>` : (!nextActionLoading ? '<p class="cmdk-advisor-empty">暂无待办。</p>' : '')}
    </div>` : '';

    let lastGroup = '';
    const listHtml = items.length ? items.map((item, idx) => {
      const groupHead = item.group !== lastGroup
        ? `<div class="cmdk-group">${esc(item.group)}</div>`
        : '';
      lastGroup = item.group;
      const taskQuick = item.task ? `<span class="cmdk-row-quick">
        <button type="button" class="cmdk-tiny-pill" data-cmdk-focus="${esc(item.task.id)}" title="开始专注">专注</button>
        ${item.task.location ? `<button type="button" class="cmdk-tiny-pill" data-cmdk-locate="${esc(item.task.id)}" title="地图定位">定位</button>` : ''}
      </span>` : '';
      return `${groupHead}<div class="cmdk-item ${idx === activeIndex ? 'is-active' : ''}" data-cmdk-idx="${idx}" role="option" aria-selected="${idx === activeIndex}">
        <span class="cmdk-item-icon ${item.tone || 'lavender'} ${item.urgent ? 'is-urgent' : ''}" aria-hidden="true">${cmdIcon(item.icon, 16)}</span>
        <span class="cmdk-item-body">
          <strong>${esc(item.title)}</strong>
          <small>${esc(item.sub)}</small>
        </span>
        ${taskQuick}
      </div>`;
    }).join('') : '<div class="cmdk-empty">无匹配项，回车交给小序处理</div>';

    // 重绘整个面板 `HTML` 前记录输入框光标偏移量，避免每次按键后光标跳到句尾
    const prevFocus = document.activeElement?.classList?.contains('cmdk-input');
    const selStart = prevFocus ? document.activeElement.selectionStart : null;

    backdrop.innerHTML = `<div class="cmdk-panel">
      <div class="cmdk-search-row">
        <span class="cmdk-search-ico" aria-hidden="true">${cmdIcon('search', 17)}</span>
        <input type="text" class="cmdk-input" value="${esc(query)}" placeholder="搜索任务、页面或输入指令…" autocomplete="off" aria-label="全局指令搜索">
        <button type="button" class="cmdk-close-btn" data-cmdk-close aria-label="关闭快捷指令面板" title="关闭 (Esc)">${cmdIcon('close', 16)}</button>
      </div>
      ${advisorHtml}
      <div class="cmdk-list" role="listbox">${listHtml}</div>
    </div>`;

    const input = backdrop.querySelector('.cmdk-input');
    if (input) {
      input.focus();
      if (selStart !== null) input.setSelectionRange(selStart, selStart);
      else input.setSelectionRange(input.value.length, input.value.length);
    }
    const activeEl = backdrop.querySelector('.cmdk-item.is-active');
    if (activeEl) activeEl.scrollIntoView({ block: 'nearest' });
  }

  // 打开面板时异步拉取结合当前空档与截止时间的下一步行动建议，失败时静默隐藏建议卡
  async function refreshNextAction() {
    nextActionLoading = true;
    renderPalette();
    try {
      nextAction = await api(`/copilot/next-action?tz_name=${encodeURIComponent(timezone || 'Asia/Shanghai')}`);
    } catch {
      nextAction = null;
    } finally {
      nextActionLoading = false;
      renderPalette();
    }
  }

  function openPalette() {
    if (!state.connected) return;
    open = true;
    query = '';
    activeIndex = 0;
    backdrop.hidden = false;
    syncFabVisibility();
    refreshNextAction();
  }

  function closePalette() {
    open = false;
    backdrop.hidden = true;
    syncFabVisibility();
  }

  async function runIndex(idx) {
    const items = buildItems();
    const item = items[idx];
    if (!item) return;
    closePalette();
    await item.run();
  }

  fab.addEventListener('click', () => openPalette());

  backdrop.addEventListener('click', async event => {
    if (event.target === backdrop || event.target.closest('[data-cmdk-close]')) {
      closePalette();
      return;
    }
    const focusTaskId = event.target.closest('[data-cmdk-focus]')?.dataset.cmdkFocus;
    if (focusTaskId) {
      event.stopPropagation();
      const t = (state.tasks || []).find(x => x.id === focusTaskId);
      closePalette();
      if (t) copilot?.startFocus({ taskId: t.id, title: t.title, plannedMinutes: Math.min(45, t.duration_minutes || 25) });
      return;
    }
    const locateTaskId = event.target.closest('[data-cmdk-locate]')?.dataset.cmdkLocate;
    if (locateTaskId) {
      event.stopPropagation();
      closePalette();
      if (mapPlanner) {
        await mapPlanner.loadDay(state.mapDay || state.todayDay, { focusTaskId: locateTaskId });
        show('map');
      }
      return;
    }
    const advAct = event.target.closest('[data-cmdk-act]')?.dataset.cmdkAct;
    if (advAct && nextAction?.primary) {
      const p = nextAction.primary;
      closePalette();
      if (advAct === 'focus-primary') {
        copilot?.startFocus({ taskId: p.task_id, title: p.title, plannedMinutes: p.recommended_focus_minutes || 25 });
      } else if (advAct === 'map-primary' && mapPlanner) {
        await mapPlanner.loadDay(state.mapDay || state.todayDay, { focusTaskId: p.task_id });
        show('map');
      }
      return;
    }
    const row = event.target.closest('[data-cmdk-idx]');
    if (row) {
      await runIndex(Number(row.dataset.cmdkIdx));
    }
  });

  backdrop.addEventListener('input', event => {
    if (!event.target.classList.contains('cmdk-input')) return;
    query = event.target.value;
    activeIndex = 0;
    renderPalette();
  });

  // 全局监听 `Ctrl+K` / `⌘K` 切换面板开关，面板打开时接管 `Escape`、方向键循环移动与回车触发
  document.addEventListener('keydown', event => {
    if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
      if (!state.connected) return;
      event.preventDefault();
      if (open) closePalette();
      else openPalette();
      return;
    }
    if (!open) return;
    const items = buildItems();
    if (event.key === 'Escape') {
      event.preventDefault();
      closePalette();
    } else if (event.key === 'ArrowDown') {
      event.preventDefault();
      activeIndex = items.length ? (activeIndex + 1) % items.length : 0;
      renderPalette();
    } else if (event.key === 'ArrowUp') {
      event.preventDefault();
      activeIndex = items.length ? (activeIndex - 1 + items.length) % items.length : 0;
      renderPalette();
    } else if (event.key === 'Enter') {
      event.preventDefault();
      runIndex(activeIndex);
    }
  });

  return {
    open: openPalette,
    close: closePalette,
    syncFabVisibility
  };
}
