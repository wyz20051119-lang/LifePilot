/*
 * Sakuga Full-Workspace AI Pilot ("拾序 · 小序 AI 领航员")
 * Powered by backend DeepSeek Function Calling (/assistant/chat).
 * Architectural inspiration: CopilotKit (MIT) inline action receipts + client UI commands.
 */

const STORAGE_KEY = 'lifepilot.ai.history.v1';

const DEFAULT_PROMPTS = [
  { label: '✨ 此刻最该做什么？', prompt: '结合我现在的时间空档和截止时间，告诉我此刻最该做什么', tone: 'mint' },
  { label: '总结今日待办与重点', prompt: '帮我总结一下今天最紧要的待办和安排建议', tone: 'gold' },
  { label: '一键规划今天时间线', prompt: '帮我基于现有待办和固定日程，生成一份今天的时空顺路排程方案', tone: 'sky' },
  { label: '地图顺路导航', prompt: '帮我打开地图规划查看今天任务的最优顺路路线', tone: 'pink' },
  { label: '汇报今日复盘数据', prompt: '查一下我今天和本周的复盘数据，给点鼓励或提醒', tone: 'lavender' }
];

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

function formatReplyMarkdown(text) {
  const safe = escapeHtml(text || '');
  return safe
    .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
    .replace(/`([^`]+)`/g, '<code>$1</code>')
    .replace(/\n{2,}/g, '</p><p>')
    .replace(/\n/g, '<br>');
}

export function createWebAssistant({ api, state, load, loadPlans, show, openQuick, copilot, setNotice, render, timezone, icon }) {
  const saved = loadSavedHistory();
  const aiState = {
    messages: saved,
    expanded: saved.length > 0,
    busy: false,
    draft: '',
    listening: false,
    suggestions: []
  };

  let recognition = null;

  function isLlmOnline() {
    return Boolean(state.health?.llm_configured);
  }

  function modelBadgeText() {
    if (isLlmOnline()) {
      return `DeepSeek · ${state.health?.llm_model || 'deepseek-chat'}`;
    }
    return '本地智能引擎（配置 API Key 可直连 DeepSeek）';
  }

  function renderPanelMarkup() {
    const hasHistory = aiState.messages.length > 0;
    const isOpen = aiState.expanded || aiState.busy;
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
      ? `<div class="sakuga-ai-row assistant"><div class="sakuga-ai-avatar thinking" aria-hidden="true">序</div><div class="sakuga-ai-bubble assistant thinking"><span class="sakuga-ai-dots"><i></i><i></i><i></i></span><span>小序正在通过 ${online ? 'DeepSeek' : '工作空间引擎'} 思考并执行操作…</span></div></div>`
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
            <p class="sakuga-ai-sub">一句话直接增改待办、写日历、排计划、拆步骤或拉起专注，所说即所办。</p>
          </div>
        </div>
        <div class="sakuga-ai-head-actions">
          ${hasHistory ? `<button type="button" class="text-button sakuga-ai-mini-btn" data-ai-action="toggle-expand">${isOpen ? '收起对话' : `展开对话 (${aiState.messages.length})`}</button><button type="button" class="text-button sakuga-ai-mini-btn" data-ai-action="clear">清空</button>` : ''}
        </div>
      </div>
      ${isOpen && (hasHistory || aiState.busy) ? `<div class="sakuga-ai-thread" data-ai-thread role="log" aria-live="polite">${messagesHtml}${thinkingHtml}</div>` : ''}
      <form class="sakuga-ai-composer" data-ai-form autocomplete="off">
        <div class="sakuga-ai-input-wrap">
          <input type="text" class="field-input sakuga-ai-input" name="ai_prompt" value="${escapeHtml(aiState.draft)}" placeholder="告诉小序想做什么… 例如：帮我记一条明晚18点前交实验报告、规划今天安排、或开启25分钟专注" maxlength="1000" aria-label="向小序 AI 发送指令" ${aiState.busy ? 'disabled' : ''}>
          <button type="button" class="sakuga-ai-mic ${aiState.listening ? 'is-listening' : ''}" data-ai-action="voice" aria-label="语音输入指令" title="语音输入指令" ${aiState.busy ? 'disabled' : ''}>${icon('mic', 16)}</button>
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
        else if (['insights', 'disruption', 'voice', 'timetable'].includes(cmd.tool)) {
          copilot?.openModal(cmd.tool);
        }
      }
    }
  }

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
        content: `刚刚连接小序时遇到一点小状况：${err?.message || '请求失败'}。请稍后再试一次～`,
        actions: [],
        suggestions: ['重试上一句', '总结今日待办']
      });
      saveHistory(aiState.messages);
      aiState.busy = false;
      render();
      scrollThreadToBottom();
    }
  }

  function toggleVoiceDictation() {
    const SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SpeechRec) {
      copilot?.openModal('voice', { mode: 'inbox' });
      return;
    }
    if (aiState.listening && recognition) {
      recognition.stop();
      aiState.listening = false;
      render();
      return;
    }
    try {
      recognition = new SpeechRec();
      recognition.lang = 'zh-CN';
      recognition.interimResults = true;
      recognition.continuous = false;
      const baseDraft = (document.querySelector('.sakuga-ai-input')?.value || aiState.draft || '').trim();
      aiState.listening = true;
      render();
      recognition.onresult = ev => {
        let finalPart = '';
        let interimPart = '';
        for (let i = 0; i < ev.results.length; i++) {
          const piece = ev.results[i][0]?.transcript || '';
          if (ev.results[i].isFinal) finalPart += piece;
          else interimPart += piece;
        }
        const spoken = (finalPart + interimPart).trim();
        if (spoken) {
          const merged = baseDraft ? `${baseDraft} ${spoken}` : spoken;
          aiState.draft = merged;
          const inp = document.querySelector('.sakuga-ai-input');
          if (inp) inp.value = merged;
        }
      };
      recognition.onerror = () => {
        aiState.listening = false;
        render();
      };
      recognition.onend = () => {
        aiState.listening = false;
        render();
        document.querySelector('.sakuga-ai-input')?.focus();
      };
      recognition.start();
    } catch {
      aiState.listening = false;
      copilot?.openModal('voice', { mode: 'inbox' });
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
    } else if (act === 'voice') {
      toggleVoiceDictation();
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
