/*
 * Web AI Copilot Studio & #1-238 Dynamic Island Focus Controller
 * Synchronizes all 5 Android AI Innovations + #1-173 Voice Orb + #1-238 Dynamic Island
 * + #1-268 Goal Slider + #1-270 Focus Storm Progress into the Web workspace.
 */

import { refreshSakugaMotionDom } from './sakuga-motion.js';
import { sakugaStage } from './sakuga-vfx.js';

const esc = v => String(v ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

export function createWebCopilot({ api, state, load, loadPlans, show, setNotice, render }) {
  const dialog = document.getElementById('copilot-dialog');
  const island = document.getElementById('sakuga-dynamic-island');

  let activeModal = null; // 'voice' | 'disruption' | 'focus' | 'timetable' | 'insights'
  let focus = null; // { taskId, title, plannedMinutes, totalSeconds, remainingSeconds, elapsedSeconds, paused, islandExpanded }
  let focusTicker = 0;

  let voiceMode = 'inbox';
  let voiceText = '';
  let voiceListening = false;
  let voiceStatus = '轻触 3D 声波球开始随口说，或直接编辑 / 点示例语料…';
  let speechRec = null;

  let disruptionText = '';
  let disruptionPreview = null;

  const DEFAULT_BELL_PRESETS = {
    standard_800: {
      name: '标准高校作息（08:00 上课）',
      periods: [
        { period: 1, start: '08:00', end: '08:45' }, { period: 2, start: '08:55', end: '09:40' },
        { period: 3, start: '10:00', end: '10:45' }, { period: 4, start: '10:55', end: '11:40' },
        { period: 5, start: '14:00', end: '14:45' }, { period: 6, start: '14:55', end: '15:40' },
        { period: 7, start: '16:00', end: '16:45' }, { period: 8, start: '16:55', end: '17:40' },
        { period: 9, start: '19:00', end: '19:45' }, { period: 10, start: '19:55', end: '20:40' },
        { period: 11, start: '20:50', end: '21:35' }, { period: 12, start: '21:45', end: '22:30' }
      ]
    },
    upc_820: {
      name: '中国石油大学（华东）/ 08:20 作息',
      periods: [
        { period: 1, start: '08:20', end: '09:05' }, { period: 2, start: '09:10', end: '09:55' },
        { period: 3, start: '10:15', end: '11:00' }, { period: 4, start: '11:05', end: '11:50' },
        { period: 5, start: '14:00', end: '14:45' }, { period: 6, start: '14:50', end: '15:35' },
        { period: 7, start: '15:55', end: '16:40' }, { period: 8, start: '16:45', end: '17:30' },
        { period: 9, start: '19:00', end: '19:45' }, { period: 10, start: '19:50', end: '20:35' },
        { period: 11, start: '20:45', end: '21:30' }, { period: 12, start: '21:35', end: '22:20' }
      ]
    },
    morning_830: {
      name: '08:30 上课作息',
      periods: [
        { period: 1, start: '08:30', end: '09:15' }, { period: 2, start: '09:20', end: '10:05' },
        { period: 3, start: '10:25', end: '11:10' }, { period: 4, start: '11:15', end: '12:00' },
        { period: 5, start: '14:00', end: '14:45' }, { period: 6, start: '14:50', end: '15:35' },
        { period: 7, start: '15:55', end: '16:40' }, { period: 8, start: '16:45', end: '17:30' },
        { period: 9, start: '19:00', end: '19:45' }, { period: 10, start: '19:50', end: '20:35' },
        { period: 11, start: '20:45', end: '21:30' }, { period: 12, start: '21:35', end: '22:20' }
      ]
    }
  };

  function loadStoredJson(key, fallback) {
    try {
      const raw = localStorage.getItem(key);
      return raw ? JSON.parse(raw) : fallback;
    } catch {
      return fallback;
    }
  }

  function isoToLocalInput(iso) {
    if (!iso || typeof iso !== 'string') return '';
    return iso.slice(0, 16);
  }

  function localInputToIso(val, fallbackIso = '') {
    if (!val) return fallbackIso;
    const match = String(fallbackIso || '').match(/([+-]\d{2}:\d{2}|Z)$/);
    const tz = match ? match[1] : '+08:00';
    return val.length === 16 ? `${val}:00${tz}` : `${val}${tz}`;
  }

  let timetableMode = 'image'; // 'image' | 'file'
  let timetableText = '';
  let timetableImg = null; // { base64, mime, name }
  let timetableFile = null; // { name, content }
  let timetableBellPreset = localStorage.getItem('lifepilot.bellPreset') || 'upc_820';
  let timetableCustomPeriods = loadStoredJson('lifepilot.customPeriods', null);
  let timetableShowBellEditor = false;
  let timetableTargetWeek = localStorage.getItem('lifepilot.targetWeek') || '';
  let timetableEnhanceImage = true;
  let timetableShowFreeApi = false;
  let freeProviderId = localStorage.getItem('lifepilot.freeProviderId') || 'zhipu_free';
  let freeApiKey = '';
  let freeSecretKey = '';
  let freeApiStatus = '';
  let timetableBusy = false;
  let timetablePreview = null;
  let timetableSelected = new Set();

  function getActivePeriods() {
    if (Array.isArray(timetableCustomPeriods) && timetableCustomPeriods.length) {
      return timetableCustomPeriods;
    }
    return (DEFAULT_BELL_PRESETS[timetableBellPreset] || DEFAULT_BELL_PRESETS.standard_800).periods;
  }

  let insightsData = null;
  let weeklyGoalMins = 120;

  function formatMMSS(sec) {
    const s = Math.max(0, Math.floor(sec));
    return `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`;
  }

  function renderIsland() {
    if (!island) return;
    const visible = Boolean(focus && !(dialog?.open && activeModal === 'focus') && state.connected);
    island.hidden = !visible;
    if (!visible) return;
    island.classList.toggle('is-expanded', Boolean(focus.islandExpanded));
    const timeStr = formatMMSS(focus.remainingSeconds);
    if (!focus.islandExpanded) {
      island.innerHTML = `<button type="button" class="sakuga-island-compact" data-island="toggle">
        <span class="sakuga-island-dot ${focus.paused ? 'paused' : ''}"></span>
        <span class="sakuga-island-title">${esc(focus.title)}</span>
        <strong class="sakuga-island-time">${timeStr}</strong>
      </button>`;
    } else {
      island.innerHTML = `<div class="sakuga-island-expanded">
        <div class="sakuga-island-row" data-island="toggle">
          <span class="sakuga-island-dot ${focus.paused ? 'paused' : ''}"></span>
          <span class="sakuga-island-title">${esc(focus.title)}</span>
          <strong class="sakuga-island-time gold">${timeStr}</strong>
        </div>
        <div class="sakuga-island-actions">
          <button type="button" class="sakuga-island-pill" data-island="pause">${focus.paused ? '继续' : '暂停'}</button>
          <button type="button" class="sakuga-island-pill" data-island="extend">+15分</button>
          <button type="button" class="sakuga-island-pill violet" data-island="expand">展开</button>
          <button type="button" class="sakuga-island-pill accent" data-island="complete">✓ 完成</button>
        </div>
      </div>`;
    }
  }

  function ensureTicker() {
    if (focusTicker) return;
    focusTicker = setInterval(() => {
      if (!focus || focus.paused) return;
      focus.elapsedSeconds += 1;
      focus.remainingSeconds = Math.max(0, focus.remainingSeconds - 1);
      renderIsland();
      if (dialog?.open && activeModal === 'focus') {
        const clock = dialog.querySelector('[data-focus-clock]');
        const meta = dialog.querySelector('[data-focus-meta]');
        const pctEl = dialog.querySelector('[data-focus-pct]');
        const bar = dialog.querySelector('.sakuga-storm-track span');
        const ratio = Math.min(1, 1 - focus.remainingSeconds / Math.max(1, focus.totalSeconds));
        if (clock) clock.textContent = formatMMSS(focus.remainingSeconds);
        if (meta) meta.textContent = `预计 ${focus.plannedMinutes} 分钟 · 已专注 ${Math.floor(focus.elapsedSeconds / 60)} 分`;
        if (pctEl) pctEl.textContent = `${Math.round(ratio * 100)}%`;
        if (bar) bar.style.transform = `scaleX(${ratio})`;
      }
    }, 1000);
  }

  function stopTickerIfIdle() {
    if (!focus && focusTicker) {
      clearInterval(focusTicker);
      focusTicker = 0;
    }
  }

  function startFocus({ taskId = null, title = '沉浸专注时段', plannedMinutes = 25 } = {}) {
    const mins = Math.max(5, Math.min(180, Number(plannedMinutes) || 25));
    focus = {
      taskId,
      title,
      plannedMinutes: mins,
      totalSeconds: mins * 60,
      remainingSeconds: mins * 60,
      elapsedSeconds: 0,
      paused: false,
      islandExpanded: false
    };
    ensureTicker();
    openModal('focus');
  }

  async function completeFocus() {
    if (!focus) return;
    const f = focus;
    focus = null;
    stopTickerIfIdle();
    closeModal();
    renderIsland();
    try {
      const actualMins = Math.max(1, Math.round(f.elapsedSeconds / 60));
      await api('/focus/sessions', 'POST', {
        task_id: f.taskId,
        title: f.title,
        planned_minutes: f.plannedMinutes,
        actual_minutes: actualMins,
        mark_task_done: Boolean(f.taskId)
      });
      await load();
      setNotice(f.taskId ? `已完成「${f.title}」并记录 ${actualMins} 分钟专注！` : `已记录 ${actualMins} 分钟沉浸专注！`);
      render();
    } catch (err) {
      setNotice(err.message || '专注记录保存失败');
      render();
    }
  }

  function stopVoiceRecognition() {
    voiceListening = false;
    try { speechRec?.stop(); } catch {}
    speechRec = null;
  }

  function toggleVoiceRecognition() {
    if (voiceListening) {
      stopVoiceRecognition();
      voiceStatus = '已停止聆听，可核对文字或直接提交 AI 处理';
      renderModal();
      return;
    }
    const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SR) {
      voiceStatus = '当前浏览器未开放 Web 语音接口，可直接输入文字或点击下方快捷示例体验';
      renderModal();
      return;
    }
    try {
      const rec = new SR();
      rec.lang = 'zh-CN';
      rec.continuous = true;
      rec.interimResults = true;
      const baseText = (dialog?.querySelector('#web-voice-input')?.value ?? voiceText).trim();
      rec.onstart = () => {
        voiceListening = true;
        voiceStatus = '正在实时聆听中文语音… 说完点击声波球即可停止';
        renderModal();
      };
      rec.onresult = e => {
        const finalParts = [];
        let interimStr = '';
        for (let i = 0; i < e.results.length; i++) {
          const piece = (e.results[i]?.[0]?.transcript || '').trim();
          if (!piece) continue;
          if (e.results[i].isFinal) finalParts.push(piece);
          else interimStr += piece;
        }
        const spoken = [...finalParts, interimStr.trim()].filter(Boolean).join('，');
        if (spoken) {
          voiceText = baseText ? `${baseText.replace(/[，。\s]+$/, '')}，${spoken}` : spoken;
          const area = dialog?.querySelector('#web-voice-input');
          if (area) area.value = voiceText;
          const orb = dialog?.querySelector('canvas[data-sakuga-orb="listening"]');
          if (orb) orb.dataset.amp = String(0.55 + Math.random() * 0.4);
        }
      };
      rec.onerror = () => {
        voiceListening = false;
        voiceStatus = '语音识别已暂停，可重试或直接编辑下方文本';
        renderModal();
      };
      rec.onend = () => {
        voiceListening = false;
        renderModal();
      };
      speechRec = rec;
      rec.start();
    } catch {
      voiceListening = false;
      voiceStatus = '麦克风初始化受限，可直接编辑或点下方快捷示例';
      renderModal();
    }
  }

  function renderModal() {
    if (!dialog || !dialog.open || !activeModal) return;

    if (activeModal === 'voice') {
      const samples = voiceMode === 'disruption'
        ? ['今天下午三点临时多了个组会开一小时', '把取快递挪到明天，今晚九点后别排事']
        : ['明天下午五点前去图书馆还书，顺路去菜鸟驿站取快递', '周五晚上八点前提交软件创新大赛答辩PPT，预计需要90分钟'];
      dialog.innerHTML = `<div class="sakuga-modal-body">
        <header class="editor-heading">
          <div class="sakuga-modal-title-row"><span class="sakuga-live-dot ${voiceListening ? 'active' : ''}"></span><h2>拾序语音助手</h2></div>
          <button type="button" class="icon-button" data-copilot="close" aria-label="关闭语音助手">✕</button>
        </header>
        <div class="sakuga-mode-pills">
          <button type="button" class="button ${voiceMode === 'inbox' ? '' : 'secondary'}" data-copilot="voice-mode" data-mode="inbox">随口记待办</button>
          <button type="button" class="button ${voiceMode === 'disruption' ? '' : 'secondary'}" data-copilot="voice-mode" data-mode="disruption">突发一句话调整</button>
        </div>
        <div class="sakuga-voice-stage">
          <button type="button" class="sakuga-voice-orb-btn ${voiceListening ? 'listening' : ''}" data-copilot="voice-toggle" aria-label="${voiceListening ? '停止聆听' : '开始语音录入'}">
            <canvas class="sakuga-orb-canvas lg" data-sakuga-orb="listening" data-active="${voiceListening}" data-amp="${voiceListening ? '0.68' : '0.18'}"></canvas>
            <span class="sakuga-orb-center-badge">${voiceListening ? '<svg width="16" height="16" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><rect x="5" y="5" width="14" height="14" rx="3"/></svg>' : '<svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="9" y="4.2" width="6" height="10.2" rx="3"/><path d="M6.5 11.2a5.5 5.5 0 0 0 11 0M12 17v3.2M9.2 20.2h5.6"/></svg>'}</span>
          </button>
          <p class="sakuga-voice-status">${esc(voiceStatus)}</p>
        </div>
        <div class="field">
          <label for="web-voice-input">${voiceMode === 'disruption' ? '突发变动转写' : '语音内容转写'}</label>
          <textarea id="web-voice-input" class="field-input" rows="3" placeholder="点击上方 3D 声波球说话，或直接在此输入…">${esc(voiceText)}</textarea>
        </div>
        <div class="sakuga-sample-strip">
          ${samples.map(s => `<button type="button" class="sakuga-sample-chip" data-copilot="voice-sample" data-text="${esc(s)}">“${esc(s.slice(0, 18))}…”</button>`).join('')}
        </div>
        <div class="editor-footer">
          <button type="button" class="button secondary" data-copilot="voice-clear">清空</button>
          <button type="button" class="button" data-copilot="voice-submit">${voiceMode === 'disruption' ? '解析突发变动 →' : 'AI 提取候选任务 →'}</button>
        </div>
      </div>`;
    } else if (activeModal === 'disruption') {
      const actions = disruptionPreview?.actions || [];
      dialog.innerHTML = `<div class="sakuga-modal-body">
        <header class="editor-heading">
          <div><h2>突发变动 · 一句话智能重排</h2></div>
          <button type="button" class="icon-button" data-copilot="close" aria-label="关闭突发重排">✕</button>
        </header>
        <p class="editor-help">临时加会、状态不佳或计划被打乱？用自然语言告诉拾序，先预览变动再一键生成双策略重排方案。</p>
        <div class="field">
          <label for="web-disruption-input">描述你的突发变动</label>
          <textarea id="web-disruption-input" class="field-input" rows="3" placeholder="例如：今天下午三点临时多了个组会开一小时，顺便把取快递挪到明天">${esc(disruptionText)}</textarea>
        </div>
        <div class="sakuga-sample-strip">
          <button type="button" class="sakuga-sample-chip" data-copilot="disruption-sample" data-text="今天下午三点临时多了个组会开一小时">临时加组会 1 小时</button>
          <button type="button" class="sakuga-sample-chip" data-copilot="disruption-sample" data-text="把取快递挪到明天，今晚九点后不排任务">顺延并避开晚间</button>
        </div>
        ${disruptionPreview ? `<div class="sakuga-preview-box">
          <strong>AI 变动预览（${esc(disruptionPreview.summary || `识别到 ${actions.length} 项动作`)}）</strong>
          ${actions.length ? `<ul>${actions.map(a => `<li><span class="tag">${esc(a.kind || '调整')}</span> ${esc(a.title || a.reason || JSON.stringify(a))}</li>`).join('')}</ul>` : '<p class="muted">未识别到明确变动动作，可补充具体时间或事项名称。</p>'}
        </div>` : ''}
        <div class="editor-footer">
          <button type="button" class="button secondary" data-copilot="disruption-preview">预览变动清单</button>
          <button type="button" class="button" data-copilot="disruption-apply" ${disruptionPreview ? '' : 'disabled'}>应用并生成双策略方案 →</button>
        </div>
      </div>`;
    } else if (activeModal === 'focus' && focus) {
      const ratio = Math.min(1, 1 - focus.remainingSeconds / Math.max(1, focus.totalSeconds));
      const task = focus.taskId ? state.tasks.find(t => t.id === focus.taskId) : null;
      const subtasks = task?.subtasks || [];
      dialog.innerHTML = `<div class="sakuga-modal-body">
        <header class="editor-heading">
          <div class="sakuga-modal-title-row"><canvas class="sakuga-orb-canvas sm" data-sakuga-orb="working"></canvas><h2>沉浸专注计时</h2></div>
          <button type="button" class="button secondary" data-copilot="focus-minimize">收起到灵动岛</button>
        </header>
        <div class="sakuga-focus-hero">
          <p class="sakuga-focus-title">${esc(focus.title)}</p>
          <div class="sakuga-focus-clock" data-focus-clock>${formatMMSS(focus.remainingSeconds)}</div>
          <small class="muted" data-focus-meta>预计 ${focus.plannedMinutes} 分钟 · 已专注 ${Math.floor(focus.elapsedSeconds / 60)} 分</small>
        </div>
        <div class="sakuga-storm-wrap">
          <div class="sakuga-storm-head"><span>专注风暴推进（#1-270）</span><strong data-focus-pct>${Math.round(ratio * 100)}%</strong></div>
          <div class="sakuga-storm-track"><span style="transform:scaleX(${ratio})"></span></div>
        </div>
        ${subtasks.length ? `<div class="sakuga-preview-box"><strong>微步骤清单</strong><div class="sakuga-subtask-list">${subtasks.map(st => `<label class="sakuga-subtask-row"><input type="checkbox" data-copilot="subtask-toggle" data-task-id="${esc(task.id)}" data-subtask-id="${esc(st.id)}" ${st.done ? 'checked' : ''}><span class="${st.done ? 'done' : ''}">${esc(st.title)}</span><small>${st.minutes || 15}m</small></label>`).join('')}</div></div>` : ''}
        <div class="editor-footer">
          <button type="button" class="button secondary" data-copilot="focus-pause">${focus.paused ? '继续计时' : '暂停'}</button>
          <button type="button" class="button secondary" data-copilot="focus-extend">+15分顺延</button>
          <button type="button" class="button danger" data-copilot="focus-stop">结束</button>
          <button type="button" class="button" data-copilot="focus-complete">✓ 完成并记录</button>
        </div>
      </div>`;
      // Set scaleX via JS for strict CSP compliance
      const bar = dialog.querySelector('.sakuga-storm-track span');
      if (bar) bar.style.transform = `scaleX(${ratio})`;
    } else if (activeModal === 'timetable') {
      const events = timetablePreview?.events || [];
      const activePeriods = getActivePeriods();
      const sourceLabels = {
        'vision-schedule-v1': '多模态视觉直读',
        'ocr-grid-2d-v1': 'RapidOCR 2D 网格重构',
        'llm-schedule-grid-v1': 'AI + 2D 网格联合解析',
        'llm-grid-ocr-v2': 'AI + 2D 网格联合解析',
        'llm-schedule-v1': 'AI 语义解析',
        'ics-import-v1': 'ICS 日历精准导入',
        'html-import-v1': '教务网页 HTML 精准导入',
        'csv-import-v1': 'CSV 表格精准导入',
        'wakeup-import-v1': 'WakeUp 课表精准导入',
        'rules-schedule-v2': '节次/时间规则解析',
        'rules-schedule-v1': '时间规则解析',
        manual: '手动编辑'
      };
      const engineKey = timetablePreview?.engine || timetablePreview?.source || '';
      const sourceBadge = engineKey ? (sourceLabels[engineKey] || engineKey) : '';
      const previewNotice = timetablePreview?.notice || timetablePreview?.summary || '';
      const rawOcrText = timetablePreview?.ocr_text || timetablePreview?.raw_text || '';
      dialog.innerHTML = `<div class="sakuga-modal-body tt-modal-body">
        <header class="editor-heading">
          <div><h2>智能课表 / 固定日程导入</h2></div>
          <button type="button" class="icon-button" data-copilot="close" aria-label="关闭课表导入">✕</button>
        </header>
        <p class="editor-help">支持「截图/文字 OCR（2D 网格 + 高清增强 + 视觉大模型）」或「.ics / .csv / WakeUp 文件 100% 精准导入」，按当前周（${esc(state.weekStart)} 起）批量写入。</p>
        <div class="sakuga-mode-pills">
          <button type="button" class="button ${timetableMode === 'image' ? '' : 'secondary'}" data-copilot="timetable-mode" data-mode="image">📸 截图 / 文字识别</button>
          <button type="button" class="button ${timetableMode === 'file' ? '' : 'secondary'}" data-copilot="timetable-mode" data-mode="file">📄 导入 .ics / .html / WakeUp</button>
        </div>
        <div class="tt-free-api-strip">
          <span>${state.health?.vision_enabled ? '🟢 已启用免费/云端视觉多模态直读' : '💡 本地 RapidOCR 2D 网格已就绪 · 可选接入免费云端视觉大模型提升复杂彩图精度'}</span>
          <button type="button" class="button secondary tt-mini-btn" data-copilot="tt-free-api-toggle">${timetableShowFreeApi ? '收起配置' : '🎁 接入免费 API'}</button>
        </div>
        ${timetableShowFreeApi ? `<div class="sakuga-preview-box">
          <strong>一键接入有免费额度的视觉大模型 / 高精度位置 OCR（免重启即刻生效）</strong>
          <div class="field">
            <label for="web-free-provider">选择免费服务商</label>
            <select id="web-free-provider" class="field-input" data-copilot="free-provider-select">
              <option value="deepseek" ${freeProviderId === 'deepseek' ? 'selected' : ''}>DeepSeek 官方 · deepseek-chat（国内直连 · 全站小序 AI + 2D OCR 联合解析）</option>
              <option value="zhipu_free" ${freeProviderId === 'zhipu_free' ? 'selected' : ''}>智谱 BigModel · GLM-4V-Flash 视觉 + GLM-4-Flash（永久免费 · 国内直连）</option>
              <option value="siliconflow_free" ${freeProviderId === 'siliconflow_free' ? 'selected' : ''}>硅基流动 · Qwen2.5-VL-7B 视觉（免费模型 · 国内直连）</option>
              <option value="baidu_ocr_free" ${freeProviderId === 'baidu_ocr_free' ? 'selected' : ''}>百度智能云 · 高精度含位置版 OCR（每月免费 1000 次）</option>
              <option value="gemini_free" ${freeProviderId === 'gemini_free' ? 'selected' : ''}>Google Gemini 2.5 Flash（免费额度 · 需代理）</option>
            </select>
          </div>
          <div class="tt-config-grid">
            <div class="field">
              <label for="web-free-apikey">API Key</label>
              <input id="web-free-apikey" class="field-input" type="password" placeholder="粘贴申请的免费 API Key" value="${esc(freeApiKey)}">
            </div>
            ${freeProviderId === 'baidu_ocr_free' ? `<div class="field">
              <label for="web-free-secret">Secret Key（仅百度需要）</label>
              <input id="web-free-secret" class="field-input" type="password" placeholder="百度 Secret Key" value="${esc(freeSecretKey)}">
            </div>` : `<div class="field">
              <label>密钥申请入口</label>
              <a class="button secondary tt-mini-btn" target="_blank" rel="noopener noreferrer" href="${freeProviderId === 'deepseek' ? 'https://platform.deepseek.com/api_keys' : freeProviderId === 'zhipu_free' ? 'https://open.bigmodel.cn/usercenter/apikeys' : freeProviderId === 'siliconflow_free' ? 'https://cloud.siliconflow.cn/account/ak' : 'https://aistudio.google.com/apikey'}">↗ 前往官网获取 Key</a>
            </div>`}
          </div>
          <div class="tt-preview-head">
            <small class="muted">${esc(freeApiStatus || '密钥仅保存在您本机 .env（已进 .gitignore，不会上传）')}</small>
            <button type="button" class="button tt-mini-btn" data-copilot="free-provider-save" ${timetableBusy ? 'disabled' : ''}>连接并实测激活</button>
          </div>
        </div>` : ''}
        <div class="tt-config-grid">
          <div class="field">
            <label for="web-timetable-preset">学校作息节次</label>
            <div class="tt-preset-row">
              <select id="web-timetable-preset" class="field-input" data-copilot="timetable-preset">
                ${Object.entries(DEFAULT_BELL_PRESETS).map(([k, v]) => `<option value="${esc(k)}" ${timetableBellPreset === k ? 'selected' : ''}>${esc(v.name)}</option>`).join('')}
              </select>
              <button type="button" class="button secondary tt-mini-btn" data-copilot="timetable-bell-toggle">${timetableShowBellEditor ? '收起节次' : '自定义节次'}</button>
            </div>
          </div>
          <div class="field">
            <label for="web-timetable-week">当前周次（可选，过滤单双周）</label>
            <input id="web-timetable-week" class="field-input" type="number" min="1" max="30" placeholder="如 6（留空不过滤）" value="${esc(timetableTargetWeek)}">
          </div>
        </div>
        ${timetableShowBellEditor ? `<div class="sakuga-preview-box tt-bell-editor">
          <div class="tt-preview-head">
            <strong>自定义每节课起止时间（自动保存）</strong>
            <button type="button" class="button secondary tt-mini-btn" data-copilot="timetable-bell-reset">恢复预设</button>
          </div>
          <div class="tt-bell-grid">
            ${activePeriods.map((p, idx) => `<div class="tt-bell-item">
              <span>第${p.period}节</span>
              <input type="time" class="field-input tt-time-sm" data-bell-idx="${idx}" data-bell-field="start" value="${esc(p.start)}">
              <span>-</span>
              <input type="time" class="field-input tt-time-sm" data-bell-idx="${idx}" data-bell-field="end" value="${esc(p.end)}">
            </div>`).join('')}
          </div>
        </div>` : ''}
        ${timetableMode === 'image' ? `
        <div class="field">
          <label for="web-timetable-file">选择课表截图（支持教务系统 / WakeUp 截图）</label>
          <input id="web-timetable-file" class="field-input" type="file" accept="image/*" data-copilot="timetable-file">
          <div class="tt-img-meta">
            ${timetableImg ? `<small class="muted">已选截图：${esc(timetableImg.name)}</small>` : '<small class="muted">建议上传清晰原图，将自动执行 2D 表格坐标重构</small>'}
            <label class="tt-checkbox-inline"><input type="checkbox" data-copilot="timetable-enhance" ${timetableEnhanceImage ? 'checked' : ''}> 高清增强（超分+锐化）</label>
          </div>
        </div>
        <div class="field">
          <label for="web-timetable-text">或粘贴课表 / 节次文字</label>
          <textarea id="web-timetable-text" class="field-input" rows="3" placeholder="支持具体时间或节次，例如：&#10;周一 第1-2节 高等数学 南教101&#10;周三 14:00-15:40 软件工程实验 实验楼302">${esc(timetableText)}</textarea>
        </div>` : `
        <div class="field">
          <label for="web-timetable-doc">选择课表文件（.ics / .html 教务保存网页 / .csv / .wakeup_schedule）</label>
          <input id="web-timetable-doc" class="field-input" type="file" accept=".ics,.html,.htm,.csv,.tsv,.txt,.wakeup_schedule,.json" data-copilot="timetable-doc">
          ${timetableFile ? `<small class="muted">已载入文件：${esc(timetableFile.name)}（${timetableFile.content.length} 字符）</small>` : '<small class="muted">支持教务系统 Ctrl+S 保存的 .html 课表网页、WakeUp 导出文件或 .ics/.csv，准确率 100%</small>'}
        </div>`}
        ${timetablePreview ? `<div class="sakuga-preview-box tt-preview-box">
          <div class="tt-preview-head">
            <div>
              <strong>识别预览：共 ${events.length} 条（可逐行编辑）</strong>
              ${sourceBadge ? `<span class="tag success">${esc(sourceBadge)}</span>` : ''}
            </div>
            <button type="button" class="button secondary tt-mini-btn" data-copilot="timetable-add-row">+ 手动补加</button>
          </div>
          ${previewNotice ? `<small class="muted">${esc(previewNotice)}</small>` : ''}
          ${events.length ? `<div class="tt-edit-list">${events.map((ev, i) => `<div class="tt-edit-row">
            <input type="checkbox" data-copilot="timetable-check" data-idx="${i}" ${timetableSelected.has(i) ? 'checked' : ''} aria-label="选择第${i + 1}条">
            <input type="text" class="field-input tt-title-input" data-tt-field="title" data-idx="${i}" value="${esc(ev.title)}" placeholder="课程名称与地点">
            <input type="datetime-local" class="field-input tt-dt-input" data-tt-field="start_at" data-idx="${i}" value="${esc(isoToLocalInput(ev.start_at))}" aria-label="开始时间">
            <input type="datetime-local" class="field-input tt-dt-input" data-tt-field="end_at" data-idx="${i}" value="${esc(isoToLocalInput(ev.end_at))}" aria-label="结束时间">
            ${ev.conflict_with ? '<span class="tag warning">冲突</span>' : '<span class="tag success">可导</span>'}
            <button type="button" class="icon-button tt-del-btn" data-copilot="timetable-delete" data-idx="${i}" aria-label="删除">✕</button>
          </div>`).join('')}</div>` : '<p class="muted">未自动解析出课程，可点击右上角「+ 手动补加」或切换文件导入。</p>'}
          ${rawOcrText ? `<details class="tt-raw-details"><summary>查看原始 OCR 提取文本</summary><pre class="tt-raw-pre">${esc(rawOcrText)}</pre></details>` : ''}
        </div>` : ''}
        <div class="editor-footer">
          ${timetableMode === 'image' ? '<button type="button" class="button secondary" data-copilot="timetable-sample">示例课表</button>' : ''}
          <button type="button" class="button secondary" data-copilot="timetable-parse" ${timetableBusy ? 'disabled' : ''}>${timetableBusy ? '正在解析…' : (timetableMode === 'image' ? 'AI + 2D OCR 解析' : '解析课表文件')}</button>
          <button type="button" class="button" data-copilot="timetable-import" ${timetableSelected.size && !timetableBusy ? '' : 'disabled'}>批量写入 (${timetableSelected.size})</button>
        </div>
      </div>`;
    } else if (activeModal === 'insights') {
      const brief = insightsData?.daily_brief || insightsData?.morning_brief;
      const rev = insightsData?.weekly_review;
      const cal = rev?.calibration;
      const completed7d = rev?.completed_7d ?? rev?.completed_tasks_7d ?? 0;
      const savedBuf = rev?.saved_buffer_minutes ?? rev?.saved_buffer_minutes_7d ?? 0;
      const focusMins = rev?.total_focus_minutes ?? rev?.focus_minutes_7d ?? 0;
      const goalRatio = Math.min(1, focusMins / Math.max(15, weeklyGoalMins));
      dialog.innerHTML = `<div class="sakuga-modal-body">
        <header class="editor-heading">
          <div class="sakuga-modal-title-row"><canvas class="sakuga-orb-canvas sm" data-sakuga-orb="searching"></canvas><h2>每日效能复盘与耗时自校准</h2></div>
          <button type="button" class="icon-button" data-copilot="close" aria-label="关闭复盘洞察">✕</button>
        </header>
        ${!insightsData ? '<p class="muted">正在从后端拉取真实效能复盘数据…</p>' : `
        <div class="sakuga-metrics-grid">
          <div class="sakuga-metric-tile"><span>近7天完成</span><strong>${completed7d} <small>项</small></strong></div>
          <div class="sakuga-metric-tile"><span>顺路省时</span><strong>${savedBuf} <small>分</small></strong></div>
          <div class="sakuga-metric-tile"><span>累计专注</span><strong>${focusMins} <small>分</small></strong></div>
        </div>
        <div class="sakuga-storm-wrap">
          <div class="sakuga-storm-head"><span>本周专注目标进度（拖动 #1-268 滑块设定）</span><strong data-goal-label>${Math.round(goalRatio * 100)}%（${focusMins} / ${weeklyGoalMins}分）</strong></div>
          <div class="sakuga-storm-track"><span data-goal-bar></span></div>
          <input type="range" class="sakuga-slider" id="web-goal-slider" min="30" max="300" step="15" value="${weeklyGoalMins}" aria-label="本周专注目标分钟">
        </div>
        <div class="sakuga-preview-box">
          <strong>估算偏差与 AI 建议</strong>
          <p>${esc(cal?.suggestion || brief?.headline || '完成首次专注后即可自动分析估算偏差并校准后续排程。')}</p>
        </div>`}
        <div class="editor-footer">
          <button type="button" class="button secondary" data-copilot="insights-refresh">刷新复盘</button>
          <button type="button" class="button" data-copilot="focus-quick">立即开启 25 分钟专注 →</button>
        </div>
      </div>`;
      const gbar = dialog.querySelector('[data-goal-bar]');
      if (gbar) gbar.style.transform = `scaleX(${goalRatio})`;
    }
    refreshSakugaMotionDom();
  }

  async function openModal(kind, opts = {}) {
    if (!dialog) return;
    activeModal = kind;
    if (kind === 'voice' && opts.mode) voiceMode = opts.mode;
    if (kind === 'disruption' && typeof opts.text === 'string' && opts.text.trim()) {
      disruptionText = opts.text.trim();
      disruptionPreview = null;
    }
    if (kind === 'focus' && !focus) {
      const firstPending = state.tasks.find(t => t.status !== 'done');
      startFocus({
        taskId: firstPending?.id || null,
        title: firstPending?.title || '沉浸专注时段',
        plannedMinutes: firstPending?.duration_minutes || 25
      });
      return;
    }
    if (!dialog.open) dialog.showModal();
    renderIsland();
    renderModal();
    if (kind === 'disruption' && typeof opts.text === 'string' && opts.text.trim()) {
      try {
        disruptionPreview = await api('/copilot/disruption', 'POST', { text: disruptionText, apply: false });
        renderModal();
      } catch (err) {
        setNotice(err.message || '突发变动解析失败');
      }
    } else if (kind === 'insights') {
      try {
        insightsData = await api('/insights/daily');
        renderModal();
      } catch (err) {
        setNotice(err.message || '复盘数据加载失败');
      }
    }
  }

  function closeModal() {
    stopVoiceRecognition();
    activeModal = null;
    if (dialog?.open) dialog.close();
    renderIsland();
  }

  // Dynamic Island interactions (#1-238)
  island?.addEventListener('click', event => {
    const btn = event.target.closest('[data-island]');
    if (!btn || !focus) return;
    const act = btn.dataset.island;
    if (act === 'toggle') {
      focus.islandExpanded = !focus.islandExpanded;
      renderIsland();
    } else if (act === 'pause') {
      focus.paused = !focus.paused;
      renderIsland();
    } else if (act === 'extend') {
      focus.remainingSeconds += 15 * 60;
      focus.totalSeconds += 15 * 60;
      focus.plannedMinutes += 15;
      setNotice('专注已顺延 +15 分钟。');
      renderIsland();
    } else if (act === 'expand') {
      focus.islandExpanded = false;
      openModal('focus');
    } else if (act === 'complete') {
      completeFocus();
    }
  });

  // Copilot Dialog interactions
  dialog?.addEventListener('close', () => {
    stopVoiceRecognition();
    activeModal = null;
    renderIsland();
  });

  dialog?.addEventListener('input', event => {
    const t = event.target;
    if (t.id === 'web-voice-input') voiceText = t.value;
    else if (t.id === 'web-disruption-input') disruptionText = t.value;
    else if (t.id === 'web-timetable-text') timetableText = t.value;
    else if (t.id === 'web-free-apikey') freeApiKey = t.value.trim();
    else if (t.id === 'web-free-secret') freeSecretKey = t.value.trim();
    else if (t.id === 'web-timetable-week') {
      timetableTargetWeek = t.value.trim();
      localStorage.setItem('lifepilot.targetWeek', timetableTargetWeek);
    } else if (t.dataset.ttField && timetablePreview?.events) {
      const idx = Number(t.dataset.idx);
      const ev = timetablePreview.events[idx];
      if (!ev) return;
      if (t.dataset.ttField === 'title') ev.title = t.value;
      else if (t.dataset.ttField === 'start_at') ev.start_at = localInputToIso(t.value, ev.start_at);
      else if (t.dataset.ttField === 'end_at') ev.end_at = localInputToIso(t.value, ev.end_at);
    } else if (t.dataset.bellField) {
      const idx = Number(t.dataset.bellIdx);
      const list = getActivePeriods().map(p => ({ ...p }));
      if (list[idx]) {
        list[idx][t.dataset.bellField] = t.value;
        timetableCustomPeriods = list;
        localStorage.setItem('lifepilot.customPeriods', JSON.stringify(list));
      }
    } else if (t.id === 'web-goal-slider') {
      weeklyGoalMins = Number(t.value || 120);
      const rev = insightsData?.weekly_review;
      const focusMins = rev?.total_focus_minutes ?? rev?.focus_minutes_7d ?? 0;
      const ratio = Math.min(1, focusMins / Math.max(15, weeklyGoalMins));
      const lbl = dialog.querySelector('[data-goal-label]');
      const bar = dialog.querySelector('[data-goal-bar]');
      if (lbl) lbl.textContent = `${Math.round(ratio * 100)}%（${focusMins} / ${weeklyGoalMins}分）`;
      if (bar) bar.style.transform = `scaleX(${ratio})`;
      const rect = dialog.querySelector('.sakuga-storm-track')?.getBoundingClientRect();
      if (rect && ratio > 0) sakugaStage.emitStormProgress(rect, ratio);
    }
  });

  dialog?.addEventListener('change', async event => {
    const t = event.target;
    if (t.dataset.copilot === 'timetable-file') {
      const file = t.files?.[0];
      if (!file) return;
      // Fast client-side downscale for huge 4K/12MP phone photos (>2000px or >1.8MB)
      const readRaw = () => new Promise(resolve => {
        const reader = new FileReader();
        reader.onload = () => resolve(String(reader.result || ''));
        reader.readAsDataURL(file);
      });
      const dataUrl = await readRaw();
      let finalB64 = dataUrl.includes(',') ? dataUrl.split(',')[1] : dataUrl;
      let finalMime = file.type || 'image/png';
      if (file.size > 1800000 && typeof Image === 'function') {
        try {
          const compressed = await new Promise(resolve => {
            const im = new Image();
            im.onload = () => {
              const maxW = 1950;
              if (im.width <= maxW && file.size <= 3500000) return resolve(null);
              const scale = Math.min(1, maxW / Math.max(1, im.width));
              const cv = document.createElement('canvas');
              cv.width = Math.round(im.width * scale);
              cv.height = Math.round(im.height * scale);
              const ctx = cv.getContext('2d');
              if (!ctx) return resolve(null);
              ctx.drawImage(im, 0, 0, cv.width, cv.height);
              resolve(cv.toDataURL('image/jpeg', 0.92));
            };
            im.onerror = () => resolve(null);
            im.src = dataUrl;
          });
          if (compressed && compressed.includes(',')) {
            finalB64 = compressed.split(',')[1];
            finalMime = 'image/jpeg';
          }
        } catch {
          // fallback to original
        }
      }
      timetableImg = { base64: finalB64, mime: finalMime, name: file.name };
      renderModal();
    } else if (t.dataset.copilot === 'timetable-doc') {
      const file = t.files?.[0];
      if (!file) return;
      const buf = await file.arrayBuffer();
      let content = new TextDecoder('utf-8', { fatal: false }).decode(buf);
      if (content.includes('\uFFFD')) {
        try {
          content = new TextDecoder('gb18030').decode(buf);
        } catch {
          // keep utf-8 decoded fallback
        }
      }
      timetableFile = { name: file.name, content };
      renderModal();
    } else if (t.dataset.copilot === 'free-provider-select') {
      freeProviderId = t.value;
      localStorage.setItem('lifepilot.freeProviderId', freeProviderId);
      freeApiStatus = '';
      renderModal();
    } else if (t.dataset.copilot === 'timetable-preset') {
      timetableBellPreset = t.value;
      localStorage.setItem('lifepilot.bellPreset', timetableBellPreset);
      timetableCustomPeriods = null;
      localStorage.removeItem('lifepilot.customPeriods');
      renderModal();
    } else if (t.dataset.copilot === 'timetable-enhance') {
      timetableEnhanceImage = Boolean(t.checked);
    } else if (t.dataset.copilot === 'timetable-check') {
      const idx = Number(t.dataset.idx);
      if (t.checked) timetableSelected.add(idx);
      else timetableSelected.delete(idx);
      const btn = dialog.querySelector('[data-copilot="timetable-import"]');
      if (btn) {
        btn.textContent = `批量写入 (${timetableSelected.size})`;
        btn.disabled = timetableSelected.size === 0;
      }
    } else if (t.dataset.copilot === 'subtask-toggle') {
      const taskId = t.dataset.taskId;
      const subId = t.dataset.subtaskId;
      try {
        const updated = await api(`/tasks/${taskId}/subtasks/${subId}`, 'PATCH', { done: t.checked });
        const idx = state.tasks.findIndex(x => x.id === taskId);
        if (idx >= 0) state.tasks[idx] = updated;
        renderModal();
      } catch (err) {
        setNotice(err.message || '子步骤更新失败');
      }
    }
  });

  dialog?.addEventListener('click', async event => {
    const btn = event.target.closest('[data-copilot]');
    if (!btn) return;
    const act = btn.dataset.copilot;
    if (act === 'close') closeModal();
    else if (act === 'voice-mode') {
      voiceMode = btn.dataset.mode;
      renderModal();
    } else if (act === 'voice-toggle') {
      toggleVoiceRecognition();
    } else if (act === 'voice-sample') {
      stopVoiceRecognition();
      voiceText = btn.dataset.text || '';
      voiceStatus = '已填入示例语料，可直接点击提交体验 AI 解析';
      renderModal();
    } else if (act === 'voice-clear') {
      voiceText = '';
      renderModal();
    } else if (act === 'voice-submit') {
      const text = (dialog.querySelector('#web-voice-input')?.value || voiceText).trim();
      if (!text) return;
      stopVoiceRecognition();
      if (voiceMode === 'disruption') {
        disruptionText = text;
        disruptionPreview = null;
        activeModal = 'disruption';
        renderModal();
        try {
          disruptionPreview = await api('/copilot/disruption', 'POST', { text, apply: false });
          renderModal();
        } catch (err) {
          setNotice(err.message || '突发变动解析失败');
        }
      } else {
        closeModal();
        state.draft = text;
        sessionStorage.setItem('lifepilot.draft', text);
        show('inbox');
        setNotice('语音转写已填入收集箱，点击「提取候选任务」即可整理！');
        render();
      }
    } else if (act === 'disruption-sample') {
      disruptionText = btn.dataset.text || '';
      renderModal();
    } else if (act === 'disruption-preview') {
      const text = (dialog.querySelector('#web-disruption-input')?.value || disruptionText).trim();
      if (!text) return;
      disruptionText = text;
      try {
        disruptionPreview = await api('/copilot/disruption', 'POST', { text, apply: false });
        renderModal();
      } catch (err) {
        setNotice(err.message || '突发变动解析失败');
      }
    } else if (act === 'disruption-apply') {
      const text = (dialog.querySelector('#web-disruption-input')?.value || disruptionText).trim();
      if (!text) return;
      try {
        await api('/copilot/disruption', 'POST', { text, apply: true });
        await load();
        await loadPlans();
        closeModal();
        show('plans');
        setNotice('已应用突发变动并生成双策略重排方案！');
        render();
      } catch (err) {
        setNotice(err.message || '应用突发变动失败');
      }
    } else if (act === 'focus-minimize') {
      closeModal();
    } else if (act === 'focus-pause' && focus) {
      focus.paused = !focus.paused;
      renderModal();
    } else if (act === 'focus-extend' && focus) {
      focus.remainingSeconds += 15 * 60;
      focus.totalSeconds += 15 * 60;
      focus.plannedMinutes += 15;
      setNotice('已顺延 +15 分钟！');
      renderModal();
    } else if (act === 'focus-stop') {
      focus = null;
      stopTickerIfIdle();
      closeModal();
      setNotice('已结束本次专注计时。');
      render();
    } else if (act === 'focus-complete') {
      await completeFocus();
    } else if (act === 'focus-quick') {
      const firstPending = state.tasks.find(t => t.status !== 'done');
      startFocus({
        taskId: firstPending?.id || null,
        title: firstPending?.title || '沉浸专注时段',
        plannedMinutes: 25
      });
    } else if (act === 'tt-free-api-toggle') {
      timetableShowFreeApi = !timetableShowFreeApi;
      renderModal();
    } else if (act === 'free-provider-save') {
      const keyVal = (dialog.querySelector('#web-free-apikey')?.value || freeApiKey).trim();
      const secVal = (dialog.querySelector('#web-free-secret')?.value || freeSecretKey).trim();
      if (!keyVal) {
        freeApiStatus = '请先粘贴免费 API Key';
        renderModal();
        return;
      }
      timetableBusy = true;
      freeApiStatus = '正在实测连通性并激活…';
      renderModal();
      try {
        const res = await api('/copilot/configure-provider', 'POST', {
          provider_id: freeProviderId,
          api_key: keyVal,
          secret_key: secVal || null,
          persist_env: true,
          verify: true
        });
        state.health = await api('/health').catch(() => state.health);
        freeApiStatus = `✅ 已成功激活：${res.provider_name}`;
        setNotice(`已连接并激活免费服务：${res.provider_name}`);
      } catch (err) {
        freeApiStatus = `❌ ${err.message || '连接验证失败'}`;
      } finally {
        timetableBusy = false;
        renderModal();
      }
    } else if (act === 'timetable-mode') {
      timetableMode = btn.dataset.mode || 'image';
      renderModal();
    } else if (act === 'timetable-bell-toggle') {
      timetableShowBellEditor = !timetableShowBellEditor;
      renderModal();
    } else if (act === 'timetable-bell-reset') {
      timetableCustomPeriods = null;
      localStorage.removeItem('lifepilot.customPeriods');
      renderModal();
    } else if (act === 'timetable-sample') {
      timetableText = '周一 第1-2节 高等数学 南教101\n周三 第5-6节 软件工程实验 实验楼302\n周五 10:15-11:50 人工智能导论 主楼105';
      renderModal();
    } else if (act === 'timetable-add-row') {
      if (!timetablePreview) timetablePreview = { events: [], source: 'manual', summary: '手动添加课表项' };
      const baseDay = state.weekStart || new Date().toISOString().slice(0, 10);
      const newIdx = timetablePreview.events.length;
      timetablePreview.events.push({
        title: '新课程 / 固定日程',
        start_at: `${baseDay}T08:20:00+08:00`,
        end_at: `${baseDay}T09:55:00+08:00`,
        conflict_with: null
      });
      timetableSelected.add(newIdx);
      renderModal();
    } else if (act === 'timetable-delete') {
      const delIdx = Number(btn.dataset.idx);
      if (timetablePreview?.events && delIdx >= 0 && delIdx < timetablePreview.events.length) {
        timetablePreview.events.splice(delIdx, 1);
        const nextSel = new Set();
        for (const i of timetableSelected) {
          if (i < delIdx) nextSel.add(i);
          else if (i > delIdx) nextSel.add(i - 1);
        }
        timetableSelected = nextSel;
        renderModal();
      }
    } else if (act === 'timetable-parse') {
      const targetWeekNum = timetableTargetWeek ? Number(timetableTargetWeek) : null;
      const customPeriodsPayload = Array.isArray(timetableCustomPeriods) && timetableCustomPeriods.length ? timetableCustomPeriods : null;
      if (timetableMode === 'file') {
        if (!timetableFile) {
          setNotice('请先选择 .ics / .csv / .wakeup_schedule 文件');
          return;
        }
        timetableBusy = true;
        renderModal();
        try {
          timetablePreview = await api('/calendar/import-file', 'POST', {
            week_start: state.weekStart,
            filename: timetableFile.name,
            content: timetableFile.content,
            bell_preset: timetableBellPreset,
            custom_periods: customPeriodsPayload,
            target_week: targetWeekNum
          });
          timetableSelected = new Set((timetablePreview.events || []).map((ev, i) => (!ev.conflict_with ? i : -1)).filter(i => i >= 0));
        } catch (err) {
          setNotice(err.message || '课表文件解析失败');
        } finally {
          timetableBusy = false;
          renderModal();
        }
      } else {
        const text = (dialog.querySelector('#web-timetable-text')?.value || timetableText).trim();
        timetableText = text;
        if (!text && !timetableImg) {
          setNotice('请先上传课表截图或输入课表文字');
          return;
        }
        timetableBusy = true;
        renderModal();
        try {
          timetablePreview = await api('/calendar/import-image', 'POST', {
            week_start: state.weekStart,
            text,
            image_data: timetableImg?.base64 || null,
            image_mime: timetableImg?.mime || null,
            bell_preset: timetableBellPreset,
            custom_periods: customPeriodsPayload,
            target_week: targetWeekNum,
            enhance_image: timetableEnhanceImage
          });
          timetableSelected = new Set((timetablePreview.events || []).map((ev, i) => (!ev.conflict_with ? i : -1)).filter(i => i >= 0));
        } catch (err) {
          setNotice(err.message || '课表解析失败');
        } finally {
          timetableBusy = false;
          renderModal();
        }
      }
    } else if (act === 'timetable-import') {
      const events = (timetablePreview?.events || [])
        .filter((_, i) => timetableSelected.has(i))
        .map(ev => ({
          title: (ev.title || '').trim(),
          start_at: ev.start_at,
          end_at: ev.end_at
        }))
        .filter(ev => ev.title && ev.start_at && ev.end_at);
      if (!events.length) return;
      try {
        await api('/calendar/events/batch', 'POST', { events });
        await load();
        closeModal();
        show('calendar');
        setNotice(`已批量导入 ${events.length} 条固定日程到周日历！`);
        render();
      } catch (err) {
        setNotice(err.message || '批量导入失败');
      }
    } else if (act === 'insights-refresh') {
      insightsData = await api('/insights/daily');
      renderModal();
    }
  });

  return {
    openModal,
    startFocus,
    renderIsland,
    isFocusActive: () => Boolean(focus)
  };
}
