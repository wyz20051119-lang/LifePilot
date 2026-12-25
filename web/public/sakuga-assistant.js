/*
 * 全站嵌入式领航助手（小序 `AI`），对接后端 `/assistant/chat` 工具调用接口。
 * 渲染对话气泡、操作回执按钮与后续追问建议，并执行后端返回的客户端界面指令。
 */

const STORAGE_KEY = 'lifepilot.ai.history.v1';

const DEFAULT_PROMPTS = [
  { label: '此刻最该做什么？', prompt: '结合我现在的时间空档和截止时间，告诉我此刻最该做什么', tone: 'mint' },
  { label: '总结今日待办与重点', prompt: '帮我总结一下今天最紧要的待办和安排建议', tone: 'gold' },
  { label: '一键规划今天时间线', prompt: '帮我把今天的待办和固定日程排个顺路顺序', tone: 'sky' },
  { label: '地图顺路导航', prompt: '帮我打开地图，看看今天几个任务怎么走最顺路', tone: 'pink' },
  { label: '开启 25 分钟专注', prompt: '帮我开启 25 分钟沉浸专注计时', tone: 'lavender' }
];

// 仅在当前浏览器会话中保留最近 16 条对话消息，控制上下文长度并防止刷新丢失
function loadSavedHistory() {
  try {
    const raw = sessionStorage.getItem(STORAGE_KEY);
    const parsed = raw ? JSON.parse(raw) : [];
    return Array.isArray(parsed) ? parsed.slice(-16) : [];
  } catch {
    return [];
  }
}

function saveHistory(messages) {
  try {
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify(messages.slice(-16)));
  } catch {}
}

function escapeHtml(value) {
  return String(value ?? '').replace(/[&<>"']/g, ch => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch]));
}

// 先转义 `HTML` 特殊字符，再转换加粗、行内代码与换行，防止模型输出注入标签
function formatReplyMarkdown(text) {
  const safe = escapeHtml(text || '');
  return safe
    .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
    .replace(/`([^`]+)`/g, '<code>$1</code>')
    .replace(/\n{2,}/g, '</p><p>')
    .replace(/\n/g, '<br>');
}

export function createWebAssistant({ api, state, load, loadPlans, show, openQuick, copilot, setNotice, render, timezone, icon }) {
  // 助手对话状态：存在历史记录时默认展开对话区，`busy` 期间锁定输入框与快捷指令按钮
  const saved = loadSavedHistory();
  const aiState = {
    messages: saved,
    expanded: saved.length > 0,
    busy: false,
    draft: '',
    suggestions: []
  };

  function isLlmOnline() {
    return Boolean(state.health?.llm_configured);
  }

  function modelBadgeText() {
    if (isLlmOnline()) {
      return `DeepSeek · ${state.health?.llm_model || 'deepseek-chat'}`;
    }
    return '本地模式（配好 Key 可连 DeepSeek）';
  }

  function renderPanelMarkup() {
    const hasHistory = aiState.messages.length > 0;
    const isOpen = aiState.expanded;
    const online = isLlmOnline();

    const messagesHtml = aiState.messages.map((msg, idx) => {
      if (msg.role === 'user') {
        return `<div class="sakuga-ai-row user"><div class="sakuga-ai-bubble user">${escapeHtml(msg.content)}</div></div>`;
      }
      const receipts = (msg.actions || []).length
        ? `<div class="sakuga-ai-receipts">${msg.actions.map(act => {
            const clickable = act.target_type === 'task' && act.target_id && act.tool !== 'delete_task';
            const attrs = clickable ? `data-action="task" data-id="${escapeHtml(act.target_id)}"` : act.target_type === 'plan' ? 'data-action="nav" data-page="plans"' : act.target_type === 'event' ? 'data-action="nav" data-page="calendar"' : '';
            if (attrs) {
              return `<button type="button" class="sakuga-ai-receipt clickable" ${attrs}><span>✓ ${escapeHtml(act.label)}</span><i>→</i></button>`;
            }
            return `<span class="sakuga-ai-receipt"><span>✓ ${escapeHtml(act.label)}</span></span>`;
          }).join('')}</div>`
        : '';
      const followups = idx === aiState.messages.length - 1 && !aiState.busy && (msg.suggestions || []).length
        ? `<div class="sakuga-ai-followups">${msg.suggestions.map(s => `<button type="button" class="sakuga-ai-followup" data-ai-prompt="${escapeHtml(s)}">${escapeHtml(s)}</button>`).join('')}</div>`
        : '';
      return `<div class="sakuga-ai-row assistant">
        <div class="sakuga-ai-avatar" aria-hidden="true">序</div>
        <div class="sakuga-ai-bubble assistant">
          ${receipts}
          <div class="sakuga-ai-text"><p>${formatReplyMarkdown(msg.content)}</p></div>
          ${followups}
        </div>
      </div>`;
    }).join('');

    const thinkingHtml = aiState.busy
      ? `<div class="sakuga-ai-row assistant"><div class="sakuga-ai-avatar thinking" aria-hidden="true">序</div><div class="sakuga-ai-bubble assistant thinking"><span class="sakuga-ai-dots"><i></i><i></i><i></i></span><span>小序正在处理…</span></div></div>`
      : '';

    return `<section class="panel sakuga-ai-pilot ${isOpen ? 'is-expanded' : ''}" aria-labelledby="sakuga-ai-title">
      <div class="sakuga-ai-head">
        <div class="sakuga-ai-brand">
          <canvas class="sakuga-orb-canvas sm" data-sakuga-orb="${aiState.busy ? 'searching' : 'thinking'}" aria-hidden="true"></canvas>
          <div class="sakuga-ai-brand-copy">
            <div class="sakuga-ai-title-row">
              <h2 id="sakuga-ai-title">小序 AI · 全站领航</h2>
              <span class="sakuga-ai-model-pill ${online ? 'online' : ''}"><i aria-hidden="true"></i>${escapeHtml(modelBadgeText())}</span>
            </div>
          </div>
        </div>
        <div class="sakuga-ai-head-actions">
          ${hasHistory ? `<button type="button" class="text-button sakuga-ai-mini-btn" data-ai-action="toggle-expand">${isOpen ? '收起对话' : `展开对话 (${aiState.messages.length})`}</button><button type="button" class="text-button sakuga-ai-mini-btn" data-ai-action="clear">清空</button>` : ''}
        </div>
      </div>
      ${isOpen && (hasHistory || aiState.busy) ? `<div class="sakuga-ai-thread" data-ai-thread role="log" aria-live="polite">${messagesHtml}${thinkingHtml}</div>` : ''}
      <form class="sakuga-ai-composer" data-ai-form autocomplete="off">
        <div class="sakuga-ai-input-wrap">
          <input type="text" class="field-input sakuga-ai-input" name="ai_prompt" value="${escapeHtml(aiState.draft)}" placeholder="告诉小序想做什么......" maxlength="1000" aria-label="向小序 AI 发送指令" ${aiState.busy ? 'disabled' : ''}>
          <button type="submit" class="button sakuga-ai-send" ${aiState.busy ? 'disabled' : ''}>${aiState.busy ? '思考中…' : '发送'}</button>
        </div>
        <div class="sakuga-ai-prompts" aria-label="快捷指令">${DEFAULT_PROMPTS.map(item => `<button type="button" class="sakuga-ai-chip ${item.tone}" data-ai-prompt="${escapeHtml(item.prompt)}" ${aiState.busy ? 'disabled' : ''}>${escapeHtml(item.label)}</button>`).join('')}</div>
      </form>
    </section>`;
  }

  function scrollThreadToBottom() {
    requestAnimationFrame(() => {
      const thread = document.querySelector('[data-ai-thread]');
      if (thread) thread.scrollTop = thread.scrollHeight;
    });
  }

  // 执行后端随响应下发的前端联动指令（开启专注计时、跨页跳转、唤起工具弹窗）
  function applyClientCommands(commands) {
    for (const cmd of commands || []) {
      if (cmd.type === 'start_focus') {
        copilot?.startFocus({
          taskId: cmd.task_id || null,
          title: cmd.title || '沉浸专注',
          plannedMinutes: Number(cmd.planned_minutes) || 25
        });
      } else if (cmd.type === 'navigate' && cmd.page) {
        if (cmd.page !== state.page) show(cmd.page);
      } else if (cmd.type === 'open_tool') {
        if (cmd.tool === 'quick_add') openQuick?.();
        else if (['disruption', 'timetable'].includes(cmd.tool)) {
          copilot?.openModal(cmd.tool);
        }
      }
    }
  }

  // 携带最近 10 条历史与当前页面上下文请求助手接口；若后端修改了工作台数据则刷新任务与计划
  async function sendMessage(rawText) {
    const text = String(rawText || '').trim();
    if (!text || aiState.busy) return;

    const priorHistory = aiState.messages.slice(-10).map(m => ({ role: m.role, content: m.content }));
    aiState.messages.push({ role: 'user', content: text });
    aiState.draft = '';
    aiState.expanded = true;
    aiState.busy = true;
    saveHistory(aiState.messages);
    render();
    scrollThreadToBottom();

    try {
      const res = await api('/assistant/chat', 'POST', {
        message: text,
        history: priorHistory,
        timezone,
        current_page: state.page,
        today_day: state.todayDay
      });
      aiState.messages.push({
        role: 'assistant',
        content: res.reply || '已处理完成。',
        actions: res.actions_executed || [],
        suggestions: res.suggestions || [],
        engine: res.engine || '',
        model: res.model || ''
      });
      saveHistory(aiState.messages);
      if (res.workspace_mutated) {
        await load();
        await loadPlans();
        if ((res.actions_executed || []).length) {
          setNotice(res.actions_executed[0].label);
        }
      }
      aiState.busy = false;
      render();
      scrollThreadToBottom();
      if ((res.client_commands || []).length) {
        applyClientCommands(res.client_commands);
      }
    } catch (err) {
      aiState.messages.push({
        role: 'assistant',
        content: `没连上小序：${err?.message || '请求失败'}，稍后再试。`,
        actions: [],
        suggestions: ['重试上一句', '总结今日待办']
      });
      saveHistory(aiState.messages);
      aiState.busy = false;
      render();
      scrollThreadToBottom();
    }
  }

  document.addEventListener('input', event => {
    if (event.target.matches('.sakuga-ai-input')) {
      aiState.draft = event.target.value;
    }
  });

  document.addEventListener('submit', event => {
    const form = event.target;
    if (!form.matches?.('[data-ai-form]')) return;
    event.preventDefault();
    const val = form.elements.ai_prompt?.value || aiState.draft;
    sendMessage(val);
  });

  document.addEventListener('click', event => {
    const promptBtn = event.target.closest('[data-ai-prompt]');
    if (promptBtn) {
      event.preventDefault();
      const text = promptBtn.dataset.aiPrompt;
      if (text === '重试上一句') {
        const lastUser = [...aiState.messages].reverse().find(m => m.role === 'user');
        if (lastUser) sendMessage(lastUser.content);
      } else {
        sendMessage(text);
      }
      return;
    }
    const actionBtn = event.target.closest('[data-ai-action]');
    if (!actionBtn) return;
    event.preventDefault();
    const act = actionBtn.dataset.aiAction;
    if (act === 'clear') {
      aiState.messages = [];
      aiState.expanded = false;
      saveHistory([]);
      render();
    } else if (act === 'toggle-expand') {
      aiState.expanded = !aiState.expanded;
      render();
      if (aiState.expanded) scrollThreadToBottom();
    }
  });

  return {
    renderPanelMarkup,
    sendMessage,
    reset() {
      aiState.messages = [];
      aiState.expanded = false;
      aiState.draft = '';
      saveHistory([]);
    }
  };
}
