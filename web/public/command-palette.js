/*
 * LifePilot Global Smart Command Palette (Ctrl+K / ⌘K) + Smart Next-Action Advisor
 * Provides instant fuzzy search across pages, AI tools, live tasks, natural-language AI execution,
 * and context-aware "What should I do right now?" recommendations.
 */

const esc = v => String(v ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

export function createCommandPalette({
  api, state, show, openTask, openQuick, copilot, assistant, mapPlanner,
  toggleTheme, timezone, load, setNotice, render
}) {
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
  backdrop.setAttribute('aria-label', '拾序智能速达指令面板');
  document.body.appendChild(backdrop);

  const fab = document.createElement('button');
  fab.type = 'button';
  fab.className = 'cmdk-fab';
  fab.setAttribute('aria-label', '打开智能速达指令面板 (Ctrl+K)');
  fab.innerHTML = `<span class="cmdk-fab-spark">✦</span><span>智能速达</span><kbd>Ctrl+K</kbd>`;
  fab.hidden = true;
  document.body.appendChild(fab);

  function syncFabVisibility() {
    fab.hidden = !state.connected || open;
  }

  function baseCommands() {
    return [
      {
        id: 'tool-quick-add', group: '智能工具', icon: '➕', title: '快速新建任务',
        sub: '支持自然语言与高德周边地点联想', keywords: '新建 添加 任务 quick add task',
        run: () => openQuick?.()
      },
      {
        id: 'nav-map', group: '智能工具', icon: '🗺️', title: '地图规划 · 实时定位与多任务最优路线',
        sub: '查看当前位置蓝点，一键算最高效率顺路顺序', keywords: '地图 路线 顺路 定位 导航 map route',
        run: async () => {
          const day = state.mapDay || state.todayDay;
          if (mapPlanner) await mapPlanner.loadDay(day);
          show('map');
        }
      },
      {
        id: 'tool-timetable', group: '智能工具', icon: '📸', title: '智能课表导入（2D OCR / .ics / WakeUp）',
        sub: '拍课表截图或 100% 精准导入课表文件', keywords: '课表 ocr ics csv wakeup 拍课表 导入',
        run: () => copilot?.openModal('timetable')
      },
      {
        id: 'tool-focus', group: '智能工具', icon: '🎯', title: '开启 25 分钟沉浸专注（灵动岛）',
        sub: '立即进入心流模式，结束后自动校准耗时', keywords: '专注 番茄 计时 focus timer',
        run: () => {
          const first = (state.tasks || []).find(t => t.status !== 'done');
          copilot?.startFocus({
            taskId: first?.id || null,
            title: first?.title || '沉浸专注时段',
            plannedMinutes: 25
          });
        }
      },
      {
        id: 'tool-disruption', group: '智能工具', icon: '⚡', title: '突发变动一键重排',
        sub: '临时有事/会议改期，秒出双策略重排方案', keywords: '突发 改期 变动 重排 disruption',
        run: () => copilot?.openModal('disruption')
      },
      {
        id: 'tool-insights', group: '智能工具', icon: '📊', title: '每日效能复盘与耗时自校准',
        sub: '查看近 7 天完成、顺路省时与专注偏差', keywords: '复盘 统计 洞察 效能 insights review',
        run: () => copilot?.openModal('insights')
      },
      {
        id: 'tool-voice', group: '智能工具', icon: '🎙️', title: '3D 声波球语音速记',
        sub: '随口说出待办或突发变动', keywords: '语音 说话 听写 voice mic',
        run: () => copilot?.openModal('voice', { mode: 'inbox' })
      },
      {
        id: 'nav-today', group: '页面跳转', icon: '☀️', title: '今日总览',
        sub: '返回小序 AI 领航与今日日程总览', keywords: '今日 总览 首页 today home',
        run: () => show('today')
      },
      {
        id: 'nav-inbox', group: '页面跳转', icon: '📥', title: '收集箱（AI 拆解文本/截图）',
        sub: '粘贴通知、聊天记录或截图批量提取待办', keywords: '收集箱 inbox 拆解 提取',
        run: () => show('inbox')
      },
      {
        id: 'nav-tasks', group: '页面跳转', icon: '✅', title: '任务清单 / 看板',
        sub: '管理全部待办、优先级与子步骤', keywords: '任务 清单 看板 tasks board',
        run: () => show('tasks')
      },
      {
        id: 'nav-calendar', group: '页面跳转', icon: '📅', title: '周日历',
        sub: '查看每周固定课程与会议安排', keywords: '日历 课表 calendar week',
        run: () => show('calendar')
      },
      {
        id: 'nav-plans', group: '页面跳转', icon: '🧭', title: '生活计划（双策略排程）',
        sub: '生成并对比时空顺路排程方案', keywords: '计划 排程 plans schedule',
        run: () => show('plans')
      },
      {
        id: 'tool-theme', group: '个性化', icon: '🌗', title: '切换深色 / 浅色主题',
        sub: '一键切换日间纸感 / 夜间护眼主题', keywords: '主题 深色 浅色 dark light theme',
        run: () => toggleTheme?.()
      }
    ];
  }

  function buildItems() {
    const q = query.trim().toLowerCase();
    const items = [];

    if (q) {
      items.push({
        id: 'nl-ai', group: '自然语言直达', icon: '✨',
        title: `让小序 AI 执行：「${query.trim()}」`,
        sub: '自动理解意图并调用工具完成（建任务/排日程/查复盘/开启专注）',
        run: () => {
          show('today');
          assistant?.sendMessage(query.trim());
        }
      });
      items.push({
        id: 'nl-task', group: '自然语言直达', icon: '➕',
        title: `极速新建任务：「${query.trim()}」`,
        sub: '直接写入待办清单',
        run: async () => {
          try {
            await api('/tasks', 'POST', { title: query.trim(), timezone });
            await load?.();
            setNotice?.(`已极速创建任务「${query.trim()}」！`);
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
        group: '待办任务',
        icon: t.priority === 'high' ? '🔥' : '📌',
        title: t.title,
        sub: [t.location ? `地点：${t.location}` : '', t.duration_minutes ? `${t.duration_minutes} 分钟` : '', t.deadline ? `截止 ${t.deadline.slice(5, 16).replace('T', ' ')}` : ''].filter(Boolean).join(' · ') || '点击查看任务详情',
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
        <span class="cmdk-advisor-pill">✦ 此刻智能决策</span>
        <small>${esc(nextActionLoading ? '正在分析你的空档与截止时间…' : (nextAction?.free_window_label || '随时为你推荐当下最高性价比行动'))}</small>
      </div>
      ${primary ? `<div class="cmdk-advisor-card">
        <div class="cmdk-advisor-copy">
          <strong>${esc(primary.title)}</strong>
          <span>${esc(primary.reason)}</span>
        </div>
        <div class="cmdk-advisor-acts">
          <button type="button" class="button cmdk-mini-btn" data-cmdk-act="focus-primary">🚀 专注 ${primary.recommended_focus_minutes}m</button>
          ${primary.location ? '<button type="button" class="button secondary cmdk-mini-btn" data-cmdk-act="map-primary">📍 定位</button>' : ''}
        </div>
      </div>` : (!nextActionLoading ? '<p class="cmdk-advisor-empty">当前没有积压待办，享受这段轻松空档吧～</p>' : '')}
    </div>` : '';

    let lastGroup = '';
    const listHtml = items.length ? items.map((item, idx) => {
      const groupHead = item.group !== lastGroup
        ? `<div class="cmdk-group">${esc(item.group)}</div>`
        : '';
      lastGroup = item.group;
      const taskQuick = item.task ? `<span class="cmdk-row-quick">
        <button type="button" class="cmdk-tiny-pill" data-cmdk-focus="${esc(item.task.id)}" title="立刻专注此任务">专注</button>
        ${item.task.location ? `<button type="button" class="cmdk-tiny-pill" data-cmdk-locate="${esc(item.task.id)}" title="在地图定位">定位</button>` : ''}
      </span>` : '';
      return `${groupHead}<div class="cmdk-item ${idx === activeIndex ? 'is-active' : ''}" data-cmdk-idx="${idx}" role="option" aria-selected="${idx === activeIndex}">
        <span class="cmdk-item-icon" aria-hidden="true">${item.icon}</span>
        <span class="cmdk-item-body">
          <strong>${esc(item.title)}</strong>
          <small>${esc(item.sub)}</small>
        </span>
        ${taskQuick}
      </div>`;
    }).join('') : '<div class="cmdk-empty">没有匹配项，直接回车即可交给小序 AI 处理</div>';

    const prevFocus = document.activeElement?.classList?.contains('cmdk-input');
    const selStart = prevFocus ? document.activeElement.selectionStart : null;

    backdrop.innerHTML = `<div class="cmdk-panel">
      <div class="cmdk-search-row">
        <span class="cmdk-search-ico" aria-hidden="true">⌘</span>
        <input type="text" class="cmdk-input" value="${esc(query)}" placeholder="搜任务、跳转页面、或直接输入一句指令让小序 AI 办…" autocomplete="off" aria-label="全局指令搜索">
        <kbd class="cmdk-esc">ESC</kbd>
      </div>
      ${advisorHtml}
      <div class="cmdk-list" role="listbox">${listHtml}</div>
      <div class="cmdk-foot">
        <span>↑↓ 选择 · Enter 执行 · Esc 关闭</span>
        <span>拾序 LifePilot 智能速达</span>
      </div>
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
    if (event.target === backdrop) {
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
