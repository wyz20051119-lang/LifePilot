/*
 * 个人生活节奏回顾、终端状态感知、四类生活琐事服务连接与 `AI` 隐私介入边界模块。
 * 提供今日总览状态建议卡、收集箱授权剪贴板发现与场景试填、任务级一步服务动作条，以及 7 天节奏回顾与隐私边界弹窗。
 */

const esc = v => String(v ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

const RHYTHM_SVG = {
  shield: '<path d="m12 3 8 3v6c0 4.2-8 9-8 9s-8-4.8-8-9V6Z"/><path d="m8.5 12 2.4 2.4 4.8-5"/>',
  pause: '<circle cx="12" cy="12" r="9"/><path d="M10 9v6M14 9v6"/>',
  play: '<circle cx="12" cy="12" r="9"/><path d="m10 8.5 6 3.5-6 3.5Z"/>',
  chart: '<path d="M4 19h16M7.5 16v-4.5M12 16V7M16.5 16v-6.5"/>',
  route: '<circle cx="6" cy="18" r="2.3"/><circle cx="18" cy="6" r="2.3"/><path d="M8.3 18h4.2a3.5 3.5 0 0 0 0-7h-1a3.5 3.5 0 0 1 0-7h4.2"/>',
  copy: '<rect x="9" y="9" width="11" height="11" rx="2.2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/>',
  calendar: '<rect x="3.5" y="5" width="17" height="15.5" rx="2.5"/><path d="M3.5 9.5h17M8 3.5v3M16 3.5v3"/>',
  clipboard: '<path d="M9 4.5h6a1.5 1.5 0 0 1 1.5 1.5v1H18a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2h1.5V6A1.5 1.5 0 0 1 9 4.5Z"/>',
  bell: '<path d="M6 10a6 6 0 1 1 12 0c0 4 1.8 5.5 1.8 5.5H4.2S6 14 6 10Z"/><path d="M10 18.5a2.2 2.2 0 0 0 4 0"/>',
  info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v5M12 8h.01"/>',
  check: '<path d="m5 12 4 4L19 6"/>',
  close: '<path d="m6 6 12 12M6 18 18 6"/>',
  lock: '<rect x="5" y="11" width="14" height="10" rx="2.5"/><path d="M8 11V7.5a4 4 0 0 1 8 0V11"/>',
  spark: '<path d="M12 3.5 14 9l5.5 2-5.5 2-2 5.5-2-5.5L4.5 11 10 9l2-5.5Z"/>'
};

function rIcon(name, size = 15) {
  return `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${RHYTHM_SVG[name] || RHYTHM_SVG.info}</svg>`;
}

export const LIFE_SCENARIO_SAMPLES = [
  {
    id: 'parcel',
    label: '快递领取',
    tone: 'yellow',
    text: '【菜鸟驿站】您的包裹已到北门菜鸟驿站，请今天晚上八点前凭取件码 5-2-3018 前往领取，预计耗时15分钟；顺便去打印店打印实验报告，预计10分钟。'
  },
  {
    id: 'bill',
    label: '缴费续费',
    tone: 'pink',
    text: '【后勤水电通知】宿舍当前电费余额不足，请明天中午十二点前缴纳宿舍电费 50元，预计耗时10分钟；另外明天晚上九点前办理校园网续费 30元，预计10分钟。'
  },
  {
    id: 'return',
    label: '物品归还',
    tone: 'sky',
    text: '【图书馆借阅提醒】您借阅的《算法导论》等图书即将到期，请明天下午五点前去图书馆还书，预计20分钟。'
  },
  {
    id: 'appointment',
    label: '预约办理',
    tone: 'mint',
    text: '【校医院预约成功】您已预约后天上午十点前去校医院体检复查，请携带身份证、校园卡并保持空腹，预计耗时45分钟。'
  }
];

const MOOD_OPTIONS = [
  { key: 'auto', label: '自动感知' },
  { key: 'energetic', label: '精力充沛' },
  { key: 'sleep_deprived', label: '睡眠不足' },
  { key: 'overwhelmed', label: '忙碌过满' },
  { key: 'procrastinating', label: '有点拖延' }
];

export function createRhythmGuardrails({
  api, state, load, loadPlans, show, setNotice, render, copilot, mapPlanner, timezone
}) {
  const sessionStartMs = Date.now();
  let pulseData = null;
  let loading = false;
  let modalOpen = false;
  let modalTab = 'review';
  let askClipboardConsent = false;
  let notifiedKeys = new Set();

  const modal = document.createElement('dialog');
  modal.id = 'rhythm-dialog';
  modal.className = 'editor-dialog copilot-dialog rhythm-dialog';
  modal.setAttribute('aria-label', '生活节奏回顾与 AI 隐私介入边界');
  document.body.appendChild(modal);

  // 读取浏览器瞬时终端信号（电量、充电状态、在线状态与当前会话连续在屏时长），仅用于当次计算
  async function collectDeviceContext() {
    let batteryLevel = null;
    let batteryCharging = null;
    if (typeof navigator.getBattery === 'function') {
      try {
        const bat = await navigator.getBattery();
        if (Number.isFinite(bat?.level)) batteryLevel = Number(bat.level.toFixed(2));
        if (typeof bat?.charging === 'boolean') batteryCharging = bat.charging;
      } catch {}
    }
    const screenMins = Math.max(0, Math.round((Date.now() - sessionStartMs) / 60000));
    return {
      tz_name: timezone || 'Asia/Shanghai',
      battery_level: batteryLevel,
      battery_charging: batteryCharging,
      network_online: navigator.onLine !== false,
      continuous_screen_minutes: screenMins
    };
  }

  // 在用户显式开启桌面通知且处于非免打扰时段时，按提醒频率上限发送单次顺路提醒，绝不重复打扰
  function maybeFireGentleNotification(data) {
    if (!data?.guardrails?.proactive_allowed) return;
    if (typeof Notification === 'undefined' || Notification.permission !== 'granted') return;
    if (localStorage.getItem('lifepilot.desktopNotify') !== '1') return;
    const freq = data.guardrails?.preferences?.reminder_frequency || 'minimal';
    if (freq === 'off') return;
    const cap = freq === 'minimal' ? 2 : 4;
    if (notifiedKeys.size >= cap) return;

    const rem = data.opportunistic_reminder;
    if (!rem) return;
    const key = `${rem.kind}:${rem.headline}`;
    if (notifiedKeys.has(key)) return;
    notifiedKeys.add(key);
    try {
      new Notification('拾序 · 适当时机提醒', {
        body: `${rem.headline} — ${rem.summary}`,
        tag: 'lifepilot-opportunistic'
      });
    } catch {}
  }

  async function refresh(silent = true) {
    if (!state.connected || loading) return pulseData;
    loading = true;
    try {
      const ctx = await collectDeviceContext();
      pulseData = await api('/copilot/rhythm-pulse', 'POST', ctx);
      state.rhythmPulse = pulseData;
      maybeFireGentleNotification(pulseData);
      if (modal.open) renderModal();
      else if (!silent) render();
      else {
        const host = document.getElementById('today-rhythm-host');
        if (host) host.outerHTML = renderTodayHub();
      }
      return pulseData;
    } catch {
      return pulseData;
    } finally {
      loading = false;
    }
  }

  function renderExplainDetails(explain, summaryLabel = '为什么这样建议？') {
    if (!explain) return '';
    const sources = (explain.data_used || []).map(s => `<span class="rhythm-source-chip">${esc(s)}</span>`).join('');
    return `<details class="rhythm-explain">
      <summary>${rIcon('info', 13)}<span>${esc(summaryLabel)}</span></summary>
      <div class="rhythm-explain-body">
        <p><strong>判断依据：</strong>${esc(explain.why)}</p>
        ${sources ? `<div class="rhythm-source-row"><span>参考信号：</span>${sources}</div>` : ''}
        <small>${esc(explain.control_hint || '')}</small>
      </div>
    </details>`;
  }

  function renderTodayHub() {
    if (!state.connected) return '';
    const data = pulseData || state.rhythmPulse;
    if (!data) {
      return `<section id="today-rhythm-host" class="panel rhythm-hub-shell is-loading" aria-label="状态节奏与适时辅助">
        <div class="rhythm-hub-bar">
          <span class="rhythm-hub-badge">${rIcon('spark', 14)}<span>正在结合日程与状态评估今日节奏…</span></span>
          <button type="button" class="text-button" data-rhythm="open-modal" data-tab="guardrails">${rIcon('shield', 14)}隐私与边界</button>
        </div>
      </section>`;
    }

    const g = data.guardrails || {};
    const prefs = g.preferences || {};
    const isPaused = Boolean(g.is_paused);
    const inQuiet = Boolean(g.in_quiet_hours);
    const localOnly = Boolean(prefs.local_only_privacy);
    const activeMood = data.active_mood || 'auto';
    const signals = (data.device_signals || []).slice(0, 3);

    if (isPaused || prefs.reminder_frequency === 'off') {
      return `<section id="today-rhythm-host" class="panel rhythm-hub-shell is-paused" aria-label="AI 主动介入已暂停">
        <div class="rhythm-paused-bar">
          <div class="rhythm-paused-copy">
            <span class="rhythm-pill-tag muted">${rIcon('pause', 13)}${isPaused ? `已暂停主动建议（剩余约 ${g.paused_remaining_minutes} 分钟）` : '已设为静默不打扰'}</span>
            <span>保留全部手动操作与知情权，不会推送任何提醒。</span>
          </div>
          <div class="rhythm-paused-acts">
            <button type="button" class="button secondary rhythm-sm-btn" data-rhythm="resume">${rIcon('play', 13)}恢复建议</button>
            <button type="button" class="button secondary rhythm-sm-btn" data-rhythm="open-modal" data-tab="review">${rIcon('chart', 13)}节奏回顾</button>
            <button type="button" class="button secondary rhythm-sm-btn" data-rhythm="open-modal" data-tab="guardrails">${rIcon('shield', 13)}隐私边界</button>
          </div>
        </div>
      </section>`;
    }

    const advice = data.rhythm_advice;
    const opp = data.opportunistic_reminder;
    const notifyOn = typeof Notification !== 'undefined' && Notification.permission === 'granted' && localStorage.getItem('lifepilot.desktopNotify') === '1';

    return `<section id="today-rhythm-host" class="panel rhythm-hub-shell" aria-label="状态感知与顺路提醒">
      <div class="rhythm-hub-top">
        <div class="rhythm-mood-strip" role="group" aria-label="我当前的状态">
          <span class="rhythm-mood-label">当前状态</span>
          ${MOOD_OPTIONS.map(m => `<button type="button" class="rhythm-mood-chip ${activeMood === m.key ? 'is-active' : ''}" data-rhythm="mood" data-mood="${m.key}" aria-pressed="${activeMood === m.key}">${esc(m.label)}</button>`).join('')}
        </div>
        <div class="rhythm-top-controls">
          ${localOnly ? `<span class="rhythm-pill-tag mint" title="数据不外发至云端">${rIcon('lock', 12)}纯本地隐私</span>` : ''}
          ${inQuiet ? `<span class="rhythm-pill-tag lavender">夜间免打扰时段</span>` : ''}
          ${signals.map(sig => `<span class="rhythm-signal-chip">${esc(sig)}</span>`).join('')}
          <button type="button" class="text-button rhythm-top-link" data-rhythm="pause-2h" title="暂停主动建议 2 小时">${rIcon('pause', 14)}暂停 2h</button>
          <button type="button" class="button secondary rhythm-sm-btn" data-rhythm="open-modal" data-tab="review">${rIcon('chart', 14)}节奏回顾</button>
          <button type="button" class="button secondary rhythm-sm-btn" data-rhythm="open-modal" data-tab="guardrails">${rIcon('shield', 14)}AI 边界</button>
        </div>
      </div>
      <div class="rhythm-cards-grid ${advice && opp ? 'two-cols' : 'one-col'}">
        ${advice ? `<article class="rhythm-card tone-${esc(advice.tone || 'mint')}">
          <div class="rhythm-card-head">
            <span class="rhythm-card-tag">${esc(advice.state_tag)}</span>
            <span class="rhythm-load-meter">今日负荷 ${data.today_load?.total_minutes || 0} / ${data.today_load?.max_minutes || 360} 分钟</span>
          </div>
          <h3>${esc(advice.headline)}</h3>
          <p>${esc(advice.suggestion)}</p>
          <div class="rhythm-card-actions">
            <button type="button" class="button rhythm-sm-btn" data-rhythm="advice-act" data-act="${esc(advice.action_type)}" data-task-id="${esc(advice.target_task_id || '')}" data-task-title="${esc(advice.target_task_title || '')}">${esc(advice.action_label)}</button>
            ${advice.secondary_action ? `<button type="button" class="button secondary rhythm-sm-btn" data-rhythm="advice-act" data-act="${esc(advice.secondary_action)}">${esc(advice.secondary_label)}</button>` : ''}
          </div>
          ${renderExplainDetails(advice.explain, '为什么这样建议？')}
        </article>` : ''}
        ${opp ? `<article class="rhythm-card tone-yellow">
          <div class="rhythm-card-head">
            <span class="rhythm-card-tag">${rIcon('route', 12)}适当时机 · 顺路辅助</span>
            <button type="button" class="rhythm-notify-toggle ${notifyOn ? 'is-on' : ''}" data-rhythm="toggle-desktop-notify" title="切换适当时机桌面提醒">${rIcon('bell', 12)}${notifyOn ? '适时通知已开' : '开启适时通知'}</button>
          </div>
          <h3>${esc(opp.headline)}</h3>
          <p>${esc(opp.summary)}</p>
          <div class="rhythm-card-actions">
            <button type="button" class="button rhythm-sm-btn" data-rhythm="opp-act" data-act="${esc(opp.action_type)}" data-task-id="${esc((opp.task_ids || [])[0] || '')}" data-pickup="${esc(opp.service?.pickup_code || '')}">${esc(opp.action_label)}</button>
            ${opp.action_type !== 'open_map' && opp.service?.map_query ? `<button type="button" class="button secondary rhythm-sm-btn" data-rhythm="opp-act" data-act="open_map" data-task-id="${esc((opp.task_ids || [])[0] || '')}">${rIcon('route', 13)}顺路导航</button>` : ''}
          </div>
          ${renderExplainDetails(opp.explain, '为什么现在提醒？')}
        </article>` : ''}
      </div>
    </section>`;
  }

  function renderInboxDiscoveryStrip() {
    const prefs = (pulseData || state.rhythmPulse)?.guardrails?.preferences || {};
    const authorized = Boolean(prefs.authorized_discovery);
    const localOnly = Boolean(prefs.local_only_privacy);
    return `<div class="inbox-discovery-box" id="inbox-discovery-box">
      <div class="inbox-discovery-head">
        <div class="inbox-discovery-title">
          ${rIcon('clipboard', 15)}
          <strong>授权碎片发现与高频场景</strong>
          <span class="rhythm-pill-tag ${localOnly ? 'mint' : 'lavender'}">${localOnly ? '纯本地离线解析' : '支持聊天/短信/截图提取'}</span>
        </div>
        <div class="inbox-discovery-btns">
          <button type="button" class="button secondary rhythm-sm-btn" data-rhythm="clipboard-discover">
            ${rIcon('clipboard', 13)}${authorized ? '从剪贴板读取待办（已授权）' : '授权读取剪贴板发现待办'}
          </button>
          <button type="button" class="text-button" data-rhythm="open-modal" data-tab="guardrails">${rIcon('shield', 13)}权限边界</button>
        </div>
      </div>
      ${askClipboardConsent ? `<div class="inbox-consent-banner" role="region" aria-label="剪贴板读取授权确认">
        <p><strong>知情授权确认：</strong>开启后，仅在你主动点击「从剪贴板读取待办」按钮时读取一次剪贴板文字填入下方输入框，不会后台监听其他应用，且可随时在「AI 边界」关闭。</p>
        <div class="inbox-consent-acts">
          <button type="button" class="button rhythm-sm-btn" data-rhythm="confirm-clipboard-auth">同意授权并读取</button>
          <button type="button" class="button secondary rhythm-sm-btn" data-rhythm="cancel-clipboard-auth">暂不开启</button>
        </div>
      </div>` : ''}
      <div class="inbox-scenario-chips" role="group" aria-label="四类生活琐事示例">
        <span class="inbox-scenario-hint">点选试填场景：</span>
        ${LIFE_SCENARIO_SAMPLES.map(s => `<button type="button" class="inbox-scenario-chip ${s.tone}" data-rhythm="fill-scenario" data-scenario="${s.id}">${esc(s.label)}</button>`).join('')}
      </div>
    </div>`;
  }

  // 为识别出快递领取、缴费续费、物品归还、预约办理的任务或候选卡片渲染一步连接服务的快捷动作条
  function renderServiceActionBar(item, { taskId = '' } = {}) {
    const svc = item?.service_action;
    if (!svc) return '';
    const tid = taskId || item.id || '';
    const chips = [];
    chips.push(`<span class="svc-badge kind-${esc(svc.kind)}">${esc(svc.category_label)}</span>`);
    if (svc.pickup_code) {
      chips.push(`<button type="button" class="svc-act-btn primary" data-rhythm="copy-code" data-code="${esc(svc.pickup_code)}">${rIcon('copy', 12)}复制取件码 ${esc(svc.pickup_code)}</button>`);
    }
    if (svc.amount) {
      chips.push(`<span class="svc-meta-pill">待缴 ${esc(svc.amount)}</span>`);
    }
    if (Array.isArray(svc.materials) && svc.materials.length) {
      chips.push(`<span class="svc-meta-pill">需带：${esc(svc.materials.join('、'))}</span>`);
    }
    if (tid && (svc.kind === 'appointment' || svc.calendar_exportable)) {
      chips.push(`<button type="button" class="svc-act-btn" data-rhythm="export-task-ics" data-task-id="${esc(tid)}">${rIcon('calendar', 12)}写入系统日历</button>`);
    }
    if (tid && svc.map_query) {
      chips.push(`<button type="button" class="svc-act-btn" data-action="locate-map" data-id="${esc(tid)}">${rIcon('route', 12)}顺路路线</button>`);
    }
    if (tid && svc.kind === 'bill' && item.status !== 'done') {
      chips.push(`<button type="button" class="svc-act-btn" data-action="toggle" data-id="${esc(tid)}">${rIcon('check', 12)}标记已缴</button>`);
    }
    return `<div class="svc-action-bar" aria-label="场景服务连接">${chips.join('')}${svc.venue_hint ? `<small class="svc-hint">${esc(svc.venue_hint)}</small>` : ''}</div>`;
  }

  function renderProfileGuardrailsCard() {
    const g = (pulseData || state.rhythmPulse)?.guardrails || {};
    const prefs = g.preferences || {};
    return `<section class="panel panel-padding" aria-labelledby="profile-ai-guardrails">
      <div class="section-heading">
        <div>
          <h2 id="profile-ai-guardrails">数据隐私与 AI 介入边界</h2>
          <small>所有智能辅助均可选择、可暂停、可解释</small>
        </div>
        <button type="button" class="button secondary" data-rhythm="open-modal" data-tab="guardrails">${rIcon('shield', 15)}打开完整边界控制台</button>
      </div>
      <div class="workspace-preferences">
        <div class="preference-row">
          <span>当前主动建议状态</span>
          <strong>${g.is_paused ? `已暂停（剩余 ${g.paused_remaining_minutes} 分钟）` : prefs.reminder_frequency === 'off' ? '完全静默' : '克制适度提醒中'}</strong>
        </div>
        <div class="preference-row">
          <span>纯本地隐私模式（数据不出本机）</span>
          <button type="button" class="button secondary" data-rhythm="quick-toggle-local">${prefs.local_only_privacy ? '已开启（点击切换云端协同）' : '未开启（点击开启纯本地）'}</button>
        </div>
        <div class="preference-row">
          <span>近 7 天生活节奏诊断</span>
          <button type="button" class="button secondary" data-rhythm="open-modal" data-tab="review">${rIcon('chart', 15)}查看节奏回顾</button>
        </div>
      </div>
    </section>`;
  }

  function renderModal() {
    if (!modal.open) return;
    const data = pulseData || state.rhythmPulse || {};
    const g = data.guardrails || {};
    const prefs = g.preferences || {};
    const rev = data.period_review || { daily_bars: [], findings: [] };
    const manifest = g.privacy_manifest || {};
    const maxBar = Math.max(120, prefs.max_daily_load_minutes || 360, ...(rev.daily_bars || []).map(b => b.total_minutes || 0));

    modal.innerHTML = `<div class="sakuga-modal-body rhythm-modal-body">
      <header class="editor-heading">
        <div>
          <h2>${modalTab === 'review' ? '近 7 天生活节奏回顾' : '数据隐私与 AI 介入边界'}</h2>
          <small>${modalTab === 'review' ? '回顾忙碌、拖延与睡眠边界，发现值得调整的问题' : '知情权 · 选择权 · 控制权：可选择、可暂停、可解释'}</small>
        </div>
        <button type="button" class="icon-button" data-rhythm="close-modal" aria-label="关闭窗口">${rIcon('close', 16)}</button>
      </header>
      <div class="sakuga-mode-pills">
        <button type="button" class="button ${modalTab === 'review' ? '' : 'secondary'}" data-rhythm="switch-tab" data-tab="review">${rIcon('chart', 14)}阶段节奏回顾</button>
        <button type="button" class="button ${modalTab === 'guardrails' ? '' : 'secondary'}" data-rhythm="switch-tab" data-tab="guardrails">${rIcon('shield', 14)}隐私与介入边界</button>
      </div>
      ${modalTab === 'review' ? `
        <div class="rhythm-metrics-row">
          <div class="rhythm-metric-box"><span>7 天完成</span><strong>${rev.completed_7d ?? 0}<small> 件</small></strong></div>
          <div class="rhythm-metric-box"><span>累计专注</span><strong>${rev.total_focus_minutes_7d ?? 0}<small> 分钟</small></strong></div>
          <div class="rhythm-metric-box"><span>顺路省时</span><strong>${rev.saved_buffer_minutes ?? 0}<small> 分钟</small></strong></div>
          <div class="rhythm-metric-box"><span>超负荷天数</span><strong class="${(rev.overload_days || 0) > 0 ? 'warm-text' : ''}">${rev.overload_days ?? 0}<small> 天</small></strong></div>
        </div>
        <section class="rhythm-chart-card" aria-label="近 7 天每日负荷分布">
          <div class="rhythm-chart-head">
            <strong>近 7 天日程与专注负荷曲线</strong>
            <small>虚线为你的单日舒适上限（${prefs.max_daily_load_minutes || 360} 分钟）</small>
          </div>
          <div class="rhythm-bars-stage">
            ${(rev.daily_bars || []).map(bar => {
              const pct = Math.min(100, Math.round(((bar.total_minutes || 0) / maxBar) * 100));
              const focPct = bar.total_minutes ? Math.round((bar.focus_minutes / bar.total_minutes) * 100) : 0;
              return `<div class="rhythm-bar-col ${bar.overloaded ? 'is-over' : ''}">
                <span class="rhythm-bar-val">${bar.total_minutes || 0}m</span>
                <div class="rhythm-bar-track">
                  <div class="rhythm-bar-fill" style="height:${Math.max(4, pct)}%">
                    <span class="rhythm-bar-focus" style="height:${focPct}%"></span>
                  </div>
                </div>
                <span class="rhythm-bar-day">${esc(bar.weekday)}</span>
              </div>`;
            }).join('')}
          </div>
        </section>
        <section class="rhythm-findings-sec">
          <h3>发现值得调整的问题</h3>
          <ul class="rhythm-findings-list">
            ${(rev.findings || []).map(f => `<li>
              <div class="rhythm-finding-copy">
                <strong>${esc(f.issue)}</strong>
                <p>${esc(f.advice)}</p>
              </div>
              <button type="button" class="button secondary rhythm-sm-btn" data-rhythm="finding-fix" data-fix="${esc(f.fix_action)}">${esc(f.fix_label)}</button>
            </li>`).join('')}
          </ul>
        </section>
      ` : `
        <section class="rhythm-pause-box">
          <div>
            <strong>${g.is_paused ? `主动介入暂停中（剩余约 ${g.paused_remaining_minutes} 分钟）` : '一键暂停 AI 主动介入'}</strong>
            <p>忙碌、想静静或不想被打扰时，可随时暂停所有主动提醒与节奏建议。</p>
          </div>
          <div class="rhythm-pause-btns">
            ${g.is_paused
              ? `<button type="button" class="button rhythm-sm-btn" data-rhythm="resume">${rIcon('play', 13)}立即恢复</button>`
              : `<button type="button" class="button secondary rhythm-sm-btn" data-rhythm="pause-2h">暂停 2 小时</button>
                 <button type="button" class="button secondary rhythm-sm-btn" data-rhythm="pause-morning">免打扰至明早 08:00</button>`}
          </div>
        </section>
        <form id="guardrails-form" class="rhythm-guardrails-form">
          <div class="rhythm-switches-card">
            <h3>功能边界（可选择）</h3>
            <label class="preference-row">
              <span><strong>授权剪贴板快捷发现</strong><small>仅在点击收集箱读取按钮时读取一次剪贴板，绝不后台监听</small></span>
              <input type="checkbox" name="authorized_discovery" ${prefs.authorized_discovery ? 'checked' : ''}>
            </label>
            <label class="preference-row">
              <span><strong>顺路集中办与适当时机提醒</strong><small>识别同片区多件跑腿事务并在课程空档给出顺路合并提示</small></span>
              <input type="checkbox" name="opportunistic_reminders" ${prefs.opportunistic_reminders !== false ? 'checked' : ''}>
            </label>
            <label class="preference-row">
              <span><strong>状态、设备感知与休息建议</strong><small>结合睡眠目标、日程密度与低电量等终端状态提供减负与留白建议</small></span>
              <input type="checkbox" name="rhythm_rest_advice" ${prefs.rhythm_rest_advice !== false ? 'checked' : ''}>
            </label>
            <label class="preference-row">
              <span><strong>纯本地隐私模式（数据不出本机）</strong><small>开启后停用一切外部云端大模型与云端识图调用，全程使用本地引擎</small></span>
              <input type="checkbox" name="local_only_privacy" ${prefs.local_only_privacy ? 'checked' : ''}>
            </label>
          </div>
          <div class="form-grid rhythm-goals-grid">
            <div class="field">
              <label for="gr-freq">提醒克制度</label>
              <select id="gr-freq" name="reminder_frequency" class="field-input">
                <option value="minimal" ${prefs.reminder_frequency === 'minimal' ? 'selected' : ''}>克制低频（每日最多 2 次）</option>
                <option value="balanced" ${prefs.reminder_frequency === 'balanced' ? 'selected' : ''}>标准适度（空档与顺路时）</option>
                <option value="off" ${prefs.reminder_frequency === 'off' ? 'selected' : ''}>完全静默（仅手动查看）</option>
              </select>
            </div>
            <div class="field">
              <label for="gr-sleep">目标入睡时间</label>
              <input id="gr-sleep" type="time" name="target_sleep_time" class="field-input" value="${esc(prefs.target_sleep_time || '23:30')}">
            </div>
            <div class="field">
              <label for="gr-qstart">夜间免打扰开始</label>
              <input id="gr-qstart" type="time" name="quiet_hours_start" class="field-input" value="${esc(prefs.quiet_hours_start || '22:30')}">
            </div>
            <div class="field">
              <label for="gr-qend">夜间免打扰结束</label>
              <input id="gr-qend" type="time" name="quiet_hours_end" class="field-input" value="${esc(prefs.quiet_hours_end || '08:00')}">
            </div>
            <div class="field">
              <label for="gr-load">单日舒适负荷上限（分钟）</label>
              <input id="gr-load" type="number" min="60" max="960" step="15" name="max_daily_load_minutes" class="field-input" value="${esc(prefs.max_daily_load_minutes || 360)}">
            </div>
            <div class="field">
              <label for="gr-focus">每日专注目标（分钟）</label>
              <input id="gr-focus" type="number" min="15" max="600" step="15" name="daily_focus_goal_minutes" class="field-input" value="${esc(prefs.daily_focus_goal_minutes || 90)}">
            </div>
          </div>
          <div class="rhythm-manifest-card">
            <h3>数据透明与知情权说明</h3>
            <ul>
              <li>${esc(manifest.storage_scope || '')}</li>
              <li>${esc(manifest.discovery_boundary || '')}</li>
              <li>${esc(manifest.cloud_inference || '')}</li>
              <li>${esc(manifest.override_control || '')}</li>
            </ul>
          </div>
          <div class="editor-footer">
            <button type="button" class="button secondary" data-rhythm="close-modal">关闭</button>
            <button type="submit" class="button">保存偏好与边界</button>
          </div>
        </form>
      `}
    </div>`;
  }

  function openModal(tab = 'review') {
    modalTab = tab;
    modalOpen = true;
    if (!modal.open) modal.showModal();
    renderModal();
    refresh(true);
  }

  function closeModal() {
    modalOpen = false;
    if (modal.open) modal.close();
  }

  async function readClipboardIntoInbox() {
    if (!navigator.clipboard?.readText) {
      setNotice('当前浏览器环境不支持直接读取剪贴板，请按 Ctrl+V 粘贴到输入框。');
      return;
    }
    try {
      const text = (await navigator.clipboard.readText()).trim();
      if (!text) {
        setNotice('剪贴板里目前没有文本内容，可先复制聊天通知或点下方场景试填。');
        return;
      }
      state.draft = text.slice(0, 10000);
      sessionStorage.setItem('lifepilot.draft', state.draft);
      render();
      document.getElementById('source-text')?.focus();
      setNotice('已读取剪贴板文字填入输入框，请核对后点击「提取候选任务」。');
    } catch {
      setNotice('浏览器拦截了剪贴板权限，请在地址栏允许读取或直接按 Ctrl+V 粘贴。');
    }
  }

  document.addEventListener('click', async event => {
    const btn = event.target.closest('[data-rhythm]');
    if (!btn) return;
    const act = btn.dataset.rhythm;

    if (act === 'open-modal') {
      openModal(btn.dataset.tab || 'review');
    } else if (act === 'close-modal') {
      closeModal();
    } else if (act === 'switch-tab') {
      modalTab = btn.dataset.tab || 'review';
      renderModal();
    } else if (act === 'mood') {
      const mood = btn.dataset.mood || 'auto';
      await api('/copilot/guardrails', 'PATCH', { user_mood_state: mood });
      await refresh(false);
    } else if (act === 'pause-2h') {
      await api('/copilot/guardrails/pause', 'POST', { minutes: 120, tz_name: timezone || 'Asia/Shanghai' });
      setNotice('已暂停 AI 主动建议 2 小时。');
      await refresh(false);
    } else if (act === 'pause-morning') {
      await api('/copilot/guardrails/pause', 'POST', { until_tomorrow_morning: true, tz_name: timezone || 'Asia/Shanghai' });
      setNotice('已开启免打扰至明早 08:00。');
      await refresh(false);
    } else if (act === 'resume') {
      await api('/copilot/guardrails/pause', 'POST', { resume: true, tz_name: timezone || 'Asia/Shanghai' });
      setNotice('已恢复适度状态与顺路建议。');
      await refresh(false);
    } else if (act === 'quick-toggle-local') {
      const cur = Boolean((pulseData || state.rhythmPulse)?.guardrails?.preferences?.local_only_privacy);
      await api('/copilot/guardrails', 'PATCH', { local_only_privacy: !cur });
      state.health = await api('/health').catch(() => state.health);
      setNotice(!cur ? '已开启纯本地隐私模式：数据不再发送至外部云端接口。' : '已切回云端协同模式。');
      await refresh(false);
    } else if (act === 'toggle-desktop-notify') {
      if (typeof Notification === 'undefined') {
        setNotice('当前浏览器不支持系统桌面通知。');
        return;
      }
      const curOn = Notification.permission === 'granted' && localStorage.getItem('lifepilot.desktopNotify') === '1';
      if (curOn) {
        localStorage.setItem('lifepilot.desktopNotify', '0');
        setNotice('已关闭适当时机桌面通知。');
        render();
        return;
      }
      const perm = await Notification.requestPermission();
      if (perm === 'granted') {
        localStorage.setItem('lifepilot.desktopNotify', '1');
        setNotice('已开启适当时机桌面通知（夜间免打扰时段自动静默）。');
      } else {
        setNotice('未授予浏览器通知权限，仅在页面内展示顺路提示。');
      }
      render();
    } else if (act === 'clipboard-discover') {
      const authorized = Boolean((pulseData || state.rhythmPulse)?.guardrails?.preferences?.authorized_discovery);
      if (!authorized) {
        askClipboardConsent = true;
        render();
        return;
      }
      await readClipboardIntoInbox();
    } else if (act === 'confirm-clipboard-auth') {
      askClipboardConsent = false;
      await api('/copilot/guardrails', 'PATCH', { authorized_discovery: true });
      await refresh(true);
      await readClipboardIntoInbox();
    } else if (act === 'cancel-clipboard-auth') {
      askClipboardConsent = false;
      render();
    } else if (act === 'fill-scenario') {
      const sample = LIFE_SCENARIO_SAMPLES.find(s => s.id === btn.dataset.scenario);
      if (!sample) return;
      state.draft = sample.text;
      state.pendingSource = null;
      sessionStorage.setItem('lifepilot.draft', state.draft);
      render();
      document.getElementById('source-text')?.focus();
      setNotice(`已填入「${sample.label}」消息示例，点击右下角提取候选任务即可体验。`);
    } else if (act === 'copy-code') {
      const code = btn.dataset.code || '';
      if (!code) return;
      try {
        await navigator.clipboard.writeText(code);
        setNotice(`取件码 ${code} 已复制到剪贴板。`);
      } catch {
        setNotice(`取件码：${code}`);
      }
    } else if (act === 'export-task-ics') {
      const tid = btn.dataset.taskId;
      if (!tid) return;
      try {
        const blob = await api(`/tasks/${tid}/calendar.ics?tz_name=${encodeURIComponent(timezone || 'Asia/Shanghai')}`, 'GET', undefined, undefined, true);
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = 'lifepilot-task.ics';
        document.body.appendChild(a);
        a.click();
        a.remove();
        URL.revokeObjectURL(url);
        setNotice('已导出 .ics 日历文件，可直接导入系统日历提醒。');
      } catch (err) {
        setNotice(err.message || '导出日历文件失败');
      }
    } else if (act === 'advice-act') {
      const sub = btn.dataset.act;
      if (sub === 'pause_until_morning') {
        await api('/copilot/guardrails/pause', 'POST', { until_tomorrow_morning: true, tz_name: timezone || 'Asia/Shanghai' });
        setNotice('已开启今晚免打扰至明早 08:00，早点休息。');
        await refresh(false);
      } else if (sub === 'pause_2h') {
        await api('/copilot/guardrails/pause', 'POST', { minutes: 120, tz_name: timezone || 'Asia/Shanghai' });
        setNotice('已暂停主动提醒 2 小时，安心休息一下。');
        await refresh(false);
      } else if (sub === 'open_disruption_lighten') {
        copilot?.openModal('disruption', { text: '今天安排太满了，把非紧急和低优先级的任务顺延到明天白天，今晚留出休息时间' });
      } else if (sub === 'micro_start') {
        const tid = btn.dataset.taskId || null;
        const title = btn.dataset.taskTitle || '10 分钟微启动';
        copilot?.startFocus({ taskId: tid, title, plannedMinutes: 10 });
      } else if (sub === 'open_tasks') {
        state.filter = 'pending';
        show('tasks');
      } else if (sub === 'open_focus') {
        copilot?.openModal('focus');
      }
    } else if (act === 'opp-act') {
      const sub = btn.dataset.act;
      const tid = btn.dataset.taskId || null;
      const code = btn.dataset.pickup || '';
      if (code) {
        try { await navigator.clipboard.writeText(code); } catch {}
      }
      if (sub === 'open_map') {
        state.mapDay = state.todayDay;
        if (mapPlanner) await mapPlanner.loadDay(state.mapDay, { focusTaskId: tid });
        show('map');
        if (code) setNotice(`已复制取件码 ${code}，可在左侧勾选顺路事项一键排最优路线。`);
      } else if (tid) {
        state.filter = 'pending';
        show('tasks');
        if (code) setNotice(`取件码 ${code} 已复制到剪贴板。`);
      }
    } else if (act === 'finding-fix') {
      const fix = btn.dataset.fix;
      closeModal();
      if (fix === 'open_plans') {
        show('plans');
      } else if (fix === 'enable_quiet_protection') {
        openModal('guardrails');
      } else if (fix === 'open_tasks_pending') {
        state.filter = 'pending';
        show('tasks');
      } else if (fix === 'open_focus') {
        copilot?.openModal('focus');
      }
    }
  });

  modal.addEventListener('submit', async event => {
    const form = event.target;
    if (form.id !== 'guardrails-form') return;
    event.preventDefault();
    const fd = new FormData(form);
    const body = {
      authorized_discovery: fd.get('authorized_discovery') === 'on',
      opportunistic_reminders: fd.get('opportunistic_reminders') === 'on',
      rhythm_rest_advice: fd.get('rhythm_rest_advice') === 'on',
      local_only_privacy: fd.get('local_only_privacy') === 'on',
      reminder_frequency: String(fd.get('reminder_frequency') || 'minimal'),
      target_sleep_time: String(fd.get('target_sleep_time') || '23:30'),
      quiet_hours_start: String(fd.get('quiet_hours_start') || '22:30'),
      quiet_hours_end: String(fd.get('quiet_hours_end') || '08:00'),
      max_daily_load_minutes: Math.max(60, Math.min(960, Number(fd.get('max_daily_load_minutes')) || 360)),
      daily_focus_goal_minutes: Math.max(15, Math.min(600, Number(fd.get('daily_focus_goal_minutes')) || 90))
    };
    try {
      await api('/copilot/guardrails', 'PATCH', body);
      state.health = await api('/health').catch(() => state.health);
      closeModal();
      setNotice('隐私与 AI 介入边界设置已生效。');
      await refresh(false);
    } catch (err) {
      setNotice(err.message || '保存设置失败');
    }
  });

  return {
    refresh,
    openModal,
    closeModal,
    renderTodayHub,
    renderInboxDiscoveryStrip,
    renderServiceActionBar,
    renderProfileGuardrailsCard
  };
}
