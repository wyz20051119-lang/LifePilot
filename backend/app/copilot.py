"""智能副驾驶核心模块：突发变动重排、任务微步骤拆解、专注计时冲突检测、课表多级导入、每日复盘与实时天气评估。"""
from __future__ import annotations

import base64
import binascii
import json
import os
import re
import time as time_mod
from datetime import date, datetime, time as dt_time, timedelta, timezone
from pathlib import Path
from typing import Annotated, Any, Literal
from uuid import UUID, uuid4
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

import httpx
from fastapi import APIRouter, HTTPException
from psycopg.types.json import Jsonb
from pydantic import AwareDatetime, BaseModel, ConfigDict, Field, StringConstraints, field_validator, model_validator

from . import ocr
from .database import connect
from .llm_extractor import _env, _parse_json_payload, current_vision_model, is_llm_configured, is_vision_configured
from .planning import current as current_confirmed_plan, lock as planning_lock, propose as propose_plan
from .scheduling import time as parse_iso_utc
from .timetable import (
    BELL_PRESETS,
    parse_schedule_file,
    parse_schedule_text_enhanced,
    parse_timetable_grid,
    resolve_bell_schedule,
)

router = APIRouter()

CN_DIGITS = {'零': 0, '一': 1, '二': 2, '两': 2, '三': 3, '四': 4, '五': 5, '六': 6, '七': 7, '八': 8, '九': 9, '十': 10}
WEEKDAY_MAP = {'一': 0, '二': 1, '三': 2, '四': 3, '五': 4, '六': 5, '日': 6, '天': 6}
MAX_IMAGE_BYTES = 5 * 1024 * 1024


def _valid_tz(value: str) -> str:
    try:
        ZoneInfo(value)
    except (ZoneInfoNotFoundError, ValueError):
        raise ValueError('无效时区')
    return value


def _cn_to_int(raw: str) -> int | None:
    """将阿拉伯数字或百以内的中文数字字符串解析为整数。"""
    raw = raw.strip()
    if raw.isdigit():
        return int(raw)
    if raw in CN_DIGITS:
        return CN_DIGITS[raw]
    if raw.startswith('十') and len(raw) == 2 and raw[1] in CN_DIGITS:
        return 10 + CN_DIGITS[raw[1]]
    if len(raw) == 2 and raw[1] == '十' and raw[0] in CN_DIGITS:
        return CN_DIGITS[raw[0]] * 10
    if len(raw) == 3 and raw[1] == '十' and raw[0] in CN_DIGITS and raw[2] in CN_DIGITS:
        return CN_DIGITS[raw[0]] * 10 + CN_DIGITS[raw[2]]
    return None


_SHARED_HTTP_CLIENT: httpx.Client | None = None


def _get_http_client() -> httpx.Client:
    global _SHARED_HTTP_CLIENT
    if _SHARED_HTTP_CLIENT is None or _SHARED_HTTP_CLIENT.is_closed:
        _SHARED_HTTP_CLIENT = httpx.Client(timeout=30.0)
    return _SHARED_HTTP_CLIENT


def _call_chat_json(system_prompt: str, user_prompt: str, max_tokens: int = 1200) -> dict[str, Any] | None:
    """调用文本大模型并解析返回的 `JSON` 字典，未配置密钥或调用异常时返回 `None`。"""
    if not is_llm_configured():
        return None
    base_url = _env('LLM_BASE_URL').rstrip('/')
    endpoint = base_url if base_url.endswith('/chat/completions') else f'{base_url}/chat/completions'
    api_key = _env('LLM_API_KEY')
    model = _env('LLM_MODEL')
    timeout = float(_env('LLM_TIMEOUT_SECONDS') or '22')
    payload = {
        'model': model,
        'temperature': 0.15,
        'max_tokens': max_tokens,
        'messages': [
            {'role': 'system', 'content': system_prompt},
            {'role': 'user', 'content': user_prompt},
        ],
    }
    try:
        resp = _get_http_client().post(
            endpoint,
            headers={'Authorization': f'Bearer {api_key}', 'Content-Type': 'application/json'},
            json=payload,
            timeout=timeout,
        )
        resp.raise_for_status()
        data = resp.json()
        content = data['choices'][0]['message']['content']
        parsed = _parse_json_payload(content)
        return parsed if isinstance(parsed, dict) else None
    except Exception:
        return None


def _call_vision_json(
    system_prompt: str,
    user_text: str,
    image_data: str,
    image_mime: str,
    max_tokens: int = 2000,
) -> dict[str, Any] | None:
    """调用视觉大模型分析 `Base64` 图片并解析返回的 `JSON` 字典，未配置视觉模型时返回 `None`。"""
    if not is_vision_configured() or not image_data:
        return None
    base_url = (_env('LLM_VISION_BASE_URL') or _env('LLM_BASE_URL')).rstrip('/')
    endpoint = base_url if base_url.endswith('/chat/completions') else f'{base_url}/chat/completions'
    api_key = _env('LLM_VISION_API_KEY') or _env('LLM_API_KEY')
    model = current_vision_model()
    if not (base_url and api_key and model):
        return None
    timeout = float(_env('LLM_TIMEOUT_SECONDS') or '32')
    data_uri = f'data:{image_mime};base64,{image_data}'
    payload = {
        'model': model,
        'temperature': 0.1,
        'max_tokens': max_tokens,
        'messages': [
            {'role': 'system', 'content': system_prompt},
            {
                'role': 'user',
                'content': [
                    {'type': 'text', 'text': user_text},
                    {'type': 'image_url', 'image_url': {'url': data_uri}},
                ],
            },
        ],
    }
    try:
        resp = _get_http_client().post(
            endpoint,
            headers={'Authorization': f'Bearer {api_key}', 'Content-Type': 'application/json'},
            json=payload,
            timeout=timeout,
        )
        resp.raise_for_status()
        data = resp.json()
        content = data['choices'][0]['message']['content']
        parsed = _parse_json_payload(content)
        return parsed if isinstance(parsed, dict) else None
    except Exception:
        return None


# ---------------------------------------------------------------------------
# 1. 突发变动副驾驶：解析一句话临时变化并联动双策略重排
# ---------------------------------------------------------------------------

class DisruptionRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    text: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=2000)]
    timezone: str = 'Asia/Shanghai'
    window_start: AwareDatetime | None = None
    window_end: AwareDatetime | None = None
    buffer_minutes: int = Field(default=10, ge=0, le=120, strict=True)
    respect_rest_hours: bool = True
    apply_now: bool = False

    @field_validator('timezone')
    @classmethod
    def check_tz(cls, v):
        return _valid_tz(v)


def _extract_hour_min(period: str | None, hour_raw: str, min_raw: str | None) -> tuple[int, int] | None:
    hour = _cn_to_int(hour_raw)
    if hour is None:
        return None
    minute = 0
    if min_raw == '半':
        minute = 30
    elif min_raw:
        m = _cn_to_int(min_raw)
        if m is not None and 0 <= m < 60:
            minute = m
    if period in ('下午', '晚上', '今晚', '傍晚', '明晚') and 1 <= hour <= 11:
        hour += 12
    elif period == '中午' and 1 <= hour <= 5:
        hour += 12
    if not (0 <= hour <= 23):
        return None
    return hour, minute


def _parse_disruption_rules(
    text: str,
    now_local: datetime,
    pending_tasks: list[dict[str, Any]],
) -> dict[str, Any]:
    """用离线正则规则解析突发变动文本，提取提前结束排程、顺延既有待办和新增临时固定日程三类指令。"""
    proposed_events: list[dict[str, Any]] = []
    affected_tasks: list[dict[str, Any]] = []
    window_adjustment: dict[str, Any] | None = None

    clauses = [c.strip() for c in re.split(r'[，,。；;\n]+', text) if c.strip()]
    for clause in clauses:
        # 情形一：收缩当日可排程截止时刻（如“今晚九点后别排事”“8点以后休息”）
        cap_match = re.search(
            r'(今晚|今天晚上|晚上|今天|明天)?\s*([0-9一二两三四五六七八九十]{1,3})点(半|[0-9]{1,2}分?)?\s*(?:以?后|之后).{0,6}(?:别排|不排|休息|早睡|结束|停止)',
            clause,
        )
        if cap_match:
            day_word, h_raw, m_raw = cap_match.group(1), cap_match.group(2), cap_match.group(3)
            period = '晚上' if (day_word in ('今晚', '今天晚上', '晚上') or (_cn_to_int(h_raw) or 0) <= 11) else day_word
            hm = _extract_hour_min(period, h_raw, m_raw.rstrip('分') if m_raw else None)
            if hm:
                target_date = now_local.date() + timedelta(days=1 if day_word == '明天' else 0)
                end_dt = datetime.combine(target_date, dt_time(hm[0], hm[1]), tzinfo=now_local.tzinfo)
                if end_dt > now_local:
                    window_adjustment = {
                        'end_at': end_dt.isoformat(),
                        'reason': f'已按你的要求，将可排程截止时间收缩至 {hm[0]:02d}:{hm[1]:02d}',
                    }
                    continue

        # 情形二：按双字词重合匹配既有待办并顺延至明天或后天
        if any(k in clause for k in ('挪到', '推迟', '延期', '改到', '放明天', '明天再', '后天再', '暂缓')):
            days_shift = 2 if '后天' in clause else 1
            matched_any = False
            stop_bigrams = {'今天', '明天', '后天', '下午', '上午', '晚上', '顺便', '一下', '一个', '这个', '那个'}
            for t in pending_tasks:
                title = t.get('title', '')
                loc = t.get('location') or ''
                compact = re.sub(r'\s+', '', f'{title}{loc}')
                bigrams = [compact[i:i + 2] for i in range(max(0, len(compact) - 1)) if compact[i:i + 2] not in stop_bigrams]
                if any(bg in clause for bg in bigrams) or (title and title in clause):
                    new_day = now_local.date() + timedelta(days=days_shift)
                    new_dl = datetime.combine(new_day, dt_time(18, 0), tzinfo=now_local.tzinfo).isoformat()
                    affected_tasks.append({
                        'task_id': t['id'],
                        'title': title,
                        'action': 'postpone',
                        'new_deadline': new_dl,
                        'reason': f'根据“{clause}”，将该任务标记延期并将参考截止调整至 {new_day.strftime("%m/%d")} 18:00',
                    })
                    matched_any = True
            if matched_any:
                continue

        # 情形三：识别新增的临时固定时间段或单起点加时长的临时日程
        range_match = re.search(
            r'(明天|后天|今天)?\s*(上午|下午|晚上|今晚|中午)?\s*(\d{1,2})[:：](\d{2})\s*[-到至~]\s*(\d{1,2})[:：](\d{2})',
            clause,
        )
        if range_match:
            day_word, period, h1, m1, h2, m2 = range_match.groups()
            hm1 = _extract_hour_min(period, h1, m1)
            hm2 = _extract_hour_min(period, h2, m2)
            if hm1 and hm2:
                d_shift = 1 if day_word == '明天' else 2 if day_word == '后天' else 0
                base_date = now_local.date() + timedelta(days=d_shift)
                s_dt = datetime.combine(base_date, dt_time(*hm1), tzinfo=now_local.tzinfo)
                e_dt = datetime.combine(base_date, dt_time(*hm2), tzinfo=now_local.tzinfo)
                if e_dt > s_dt:
                    cleaned = re.sub(r'(明天|后天|今天|上午|下午|晚上|今晚|中午|\d{1,2}[:：]\d{2}|[-到至~]|临时|多了个|加个|有个|要|去)', '', clause).strip()
                    proposed_events.append({
                        'title': (cleaned or '临时固定安排')[:60],
                        'start_at': s_dt.isoformat(),
                        'end_at': e_dt.isoformat(),
                    })
                    continue

        single_time = re.search(
            r'(明天|后天|今天|今晚)?\s*(上午|下午|晚上|中午|傍晚)?\s*([0-9一二两三四五六七八九十]{1,3})(?:点|时|:)(\s*半|[0-9]{1,2}分?)?',
            clause,
        )
        if single_time:
            day_word, period, h_raw, m_raw = single_time.groups()
            eff_period = period or ('晚上' if day_word == '今晚' else None)
            hm = _extract_hour_min(eff_period, h_raw, m_raw.strip().rstrip('分') if m_raw else None)
            if hm:
                d_shift = 1 if day_word == '明天' else 2 if day_word == '后天' else 0
                base_date = now_local.date() + timedelta(days=d_shift)
                s_dt = datetime.combine(base_date, dt_time(*hm), tzinfo=now_local.tzinfo)
                dur_mins = 60
                dur_hr = re.search(r'([0-9一二两三四五半]+)\s*(?:个)?小时', clause)
                dur_m = re.search(r'(\d{1,3})\s*分钟', clause)
                if dur_m:
                    dur_mins = max(15, min(360, int(dur_m.group(1))))
                elif dur_hr:
                    raw_h = dur_hr.group(1)
                    if raw_h == '半':
                        dur_mins = 30
                    else:
                        h_val = _cn_to_int(raw_h.replace('半', '')) or 1
                        dur_mins = h_val * 60 + (30 if '半' in raw_h else 0)
                e_dt = s_dt + timedelta(minutes=dur_mins)
                title_guess = re.sub(
                    r'(明天|后天|今天|今晚|上午|下午|晚上|中午|傍晚|[0-9一二两三四五六七八九十]{1,3}[点时](?:半|\d{1,2}分?)?|临时|突然|被拉去|多了个?|加个?|有个?|开|大概|约|[0-9一二两三四五半]+(?:个)?小时|\d+分钟)',
                    '',
                    clause,
                ).strip(' ，,。的了')
                proposed_events.append({
                    'title': (title_guess or '临时插入日程')[:60],
                    'start_at': s_dt.isoformat(),
                    'end_at': e_dt.isoformat(),
                })

    parts = []
    if proposed_events:
        parts.append(f'新增 {len(proposed_events)} 项临时固定日程')
    if affected_tasks:
        parts.append(f'顺延 {len(affected_tasks)} 项待办任务')
    if window_adjustment:
        parts.append('收缩今日可排程截止时间')
    summary = '已识别你的临时变动：' + '、'.join(parts) + '。' if parts else '暂未识别出具体时间或任务变动，试试描述具体时间段（如“下午三点临时开会1小时”）或要延期的事项名称。'
    return {
        'summary': summary,
        'engine': 'rules-copilot-v1',
        'proposed_events': proposed_events,
        'affected_tasks': affected_tasks,
        'window_adjustment': window_adjustment,
    }


def _parse_disruption_with_llm(
    text: str,
    now_local: datetime,
    pending_tasks: list[dict[str, Any]],
) -> dict[str, Any]:
    """调用大模型解析突发变动意图，严格过滤不在现有待办列表中的 `task_id`，无有效结果时回退规则解析。"""
    task_brief = [
        {'id': t['id'], 'title': t.get('title', ''), 'location': t.get('location'), 'deadline': t.get('deadline')}
        for t in pending_tasks[:30]
    ]
    sys_prompt = (
        '你是「拾序 LifePilot」的突发状况重排助手。根据用户的一句话变化，输出严格 JSON 对象：\n'
        '{\n'
        '  "summary": "一句简洁中文总结",\n'
        '  "proposed_events": [{"title": "名称", "start_at": "ISO8601带时区", "end_at": "ISO8601带时区"}],\n'
        '  "affected_tasks": [{"task_id": "必须来自已有任务列表", "title": "原任务名", "action": "postpone", "new_deadline": "ISO8601带时区或null", "reason": "简短原因"}],\n'
        '  "window_adjustment": {"end_at": "ISO8601带时区", "reason": "说明"} 或 null\n'
        '}\n'
        '严禁编造不在列表中的 task_id；所有时间必须带当前时区偏移；不确定的留空数组或 null。'
    )
    user_prompt = json.dumps(
        {'now': now_local.isoformat(), 'user_disruption': text, 'existing_pending_tasks': task_brief},
        ensure_ascii=False,
    )
    parsed = _call_chat_json(sys_prompt, user_prompt)
    if not parsed:
        return _parse_disruption_rules(text, now_local, pending_tasks)

    valid_ids = {t['id']: t for t in pending_tasks}
    clean_events = []
    for ev in parsed.get('proposed_events') or []:
        if not isinstance(ev, dict):
            continue
        title = str(ev.get('title') or '').strip()[:200]
        s_raw, e_raw = ev.get('start_at'), ev.get('end_at')
        if not (title and isinstance(s_raw, str) and isinstance(e_raw, str)):
            continue
        try:
            s_dt = datetime.fromisoformat(s_raw)
            e_dt = datetime.fromisoformat(e_raw)
            if s_dt.tzinfo and e_dt.tzinfo and e_dt > s_dt:
                clean_events.append({'title': title, 'start_at': s_dt.isoformat(), 'end_at': e_dt.isoformat()})
        except ValueError:
            continue

    clean_tasks = []
    for item in parsed.get('affected_tasks') or []:
        if not isinstance(item, dict):
            continue
        tid = str(item.get('task_id') or '')
        if tid not in valid_ids:
            continue
        new_dl = item.get('new_deadline')
        if isinstance(new_dl, str):
            try:
                parsed_dl = datetime.fromisoformat(new_dl)
                new_dl = parsed_dl.isoformat() if parsed_dl.tzinfo else None
            except ValueError:
                new_dl = None
        else:
            new_dl = None
        clean_tasks.append({
            'task_id': tid,
            'title': valid_ids[tid].get('title', ''),
            'action': 'postpone',
            'new_deadline': new_dl,
            'reason': str(item.get('reason') or '按突发变动顺延')[:120],
        })

    win_adj = None
    raw_win = parsed.get('window_adjustment')
    if isinstance(raw_win, dict) and isinstance(raw_win.get('end_at'), str):
        try:
            w_end = datetime.fromisoformat(raw_win['end_at'])
            if w_end.tzinfo and w_end > now_local:
                win_adj = {'end_at': w_end.isoformat(), 'reason': str(raw_win.get('reason') or '已调整今日排程截止')[:120]}
        except ValueError:
            pass

    if not clean_events and not clean_tasks and not win_adj:
        return _parse_disruption_rules(text, now_local, pending_tasks)

    return {
        'summary': str(parsed.get('summary') or '已解析临时变动并生成调整预览。')[:240],
        'engine': 'llm-copilot-v1',
        'proposed_events': clean_events,
        'affected_tasks': clean_tasks,
        'window_adjustment': win_adj,
    }


@router.post('/copilot/disruption')
def handle_disruption(body: DisruptionRequest):
    """处理突发变动请求：`apply_now=False` 时仅返回变动预览，为 `True` 时写入临时日程、延期任务并生成新排程方案。"""
    tz = ZoneInfo(body.timezone)
    now_local = datetime.now(tz)
    with connect() as conn:
        pending_rows = conn.execute("SELECT id, data FROM tasks WHERE data->>'status' != 'done' ORDER BY created_at DESC").fetchall()
        pending_tasks = [dict(id=str(r['id']), **r['data']) for r in pending_rows]

    plan_preview = _parse_disruption_with_llm(body.text, now_local, pending_tasks)
    if not body.apply_now:
        return {**plan_preview, 'applied': False, 'proposal': None}

    with connect() as conn:
        planning_lock(conn)
        applied_events = []
        skipped_events = []
        for ev in plan_preview['proposed_events']:
            s_dt = datetime.fromisoformat(ev['start_at'])
            e_dt = datetime.fromisoformat(ev['end_at'])
            clash = conn.execute(
                'SELECT id, title FROM fixed_events WHERE start_at < %s AND end_at > %s LIMIT 1',
                (e_dt, s_dt),
            ).fetchone()
            if clash:
                skipped_events.append({**ev, 'reason': f'与已有日程「{clash["title"]}」冲突，已跳过'})
                continue
            saved = conn.execute(
                'INSERT INTO fixed_events(id, title, start_at, end_at) VALUES(%s, %s, %s, %s) RETURNING *',
                (uuid4(), ev['title'], s_dt, e_dt),
            ).fetchone()
            applied_events.append({
                'id': str(saved['id']),
                'title': saved['title'],
                'start_at': saved['start_at'].isoformat(),
                'end_at': saved['end_at'].isoformat(),
            })

        updated_task_ids = []
        for item in plan_preview['affected_tasks']:
            patch: dict[str, Any] = {'status': 'postponed'}
            if item.get('new_deadline'):
                patch['deadline'] = item['new_deadline']
            row = conn.execute(
                'UPDATE tasks SET data = data || %s WHERE id = %s RETURNING id',
                (Jsonb(patch), item['task_id']),
            ).fetchone()
            if row:
                updated_task_ids.append(str(row['id']))

        # 计算重排时间窗口：优先采用用户指定或突发收缩后的截止时刻，若旧窗口已过期则重置为当前至次日 22:00
        active = current_confirmed_plan(conn)
        default_start = now_local.replace(second=0, microsecond=0)
        default_end = datetime.combine(now_local.date() + timedelta(days=1), dt_time(22, 0), tzinfo=tz)
        win_start = body.window_start or (datetime.fromisoformat(active['data']['settings']['start_at']) if active else default_start)
        win_end = body.window_end or (datetime.fromisoformat(active['data']['settings']['end_at']) if active else default_end)
        if plan_preview['window_adjustment'] and plan_preview['window_adjustment'].get('end_at'):
            adj_end = datetime.fromisoformat(plan_preview['window_adjustment']['end_at'])
            if adj_end > now_local:
                win_end = adj_end
        if win_end <= now_local:
            win_start = default_start
            win_end = default_end
        if win_start >= win_end:
            win_start = min(default_start, win_end - timedelta(hours=2))

        settings = {
            'start_at': win_start.isoformat(),
            'end_at': win_end.isoformat(),
            'buffer_minutes': body.buffer_minutes,
            'respect_rest_hours': body.respect_rest_hours,
            'timezone': body.timezone,
        }
        proposal = propose_plan(conn, settings, base=active)

    return {
        **plan_preview,
        'applied': True,
        'applied_events': applied_events,
        'skipped_events': skipped_events,
        'updated_task_ids': updated_task_ids,
        'proposal': proposal,
    }


# ---------------------------------------------------------------------------
# 2. 任务微步骤拆解与子清单管理
# ---------------------------------------------------------------------------

class SubtaskItem(BaseModel):
    model_config = ConfigDict(extra='forbid')
    id: str = Field(min_length=1, max_length=64)
    title: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=160)]
    minutes: int = Field(default=15, ge=5, le=240)
    done: bool = False


class SubtasksUpdate(BaseModel):
    model_config = ConfigDict(extra='forbid')
    subtasks: list[SubtaskItem] = Field(max_length=12)


def _offline_breakdown(title: str, total_minutes: int | None, notes: str) -> list[dict[str, Any]]:
    """按任务所属场景（汇报、写作、复习、跑腿、通用）和预计总耗时，按比例拆分为 5 分钟整数倍的可执行子步骤。"""
    budget = total_minutes or 45
    t = f'{title} {notes}'.lower()
    if any(k in t for k in ('ppt', '答辩', '汇报', '演讲', '展示')):
        raw = [('梳理核心大纲与亮点页面结构', 0.25), ('整理关键数据、截图与演示素材', 0.35), ('精修版式与过渡动效', 0.25), ('完整计时演练一遍并查漏补缺', 0.15)]
    elif any(k in t for k in ('报告', '论文', '作业', '实验', '文档', '总结')):
        raw = [('明确提交要求并列出章节提纲', 0.20), ('完成核心内容撰写与图表/代码整理', 0.50), ('通读校对格式、引用与错别字', 0.20), ('导出最终版本并确认提交成功', 0.10)]
    elif any(k in t for k in ('复习', '考试', '背', '刷题', '预习')):
        raw = [('快速通览重点目录标记薄弱章节', 0.20), ('精读核心概念与公式推导', 0.40), ('集中练习典型例题/真题', 0.30), ('整理错题要点用于考前速览', 0.10)]
    elif any(k in t for k in ('快递', '取件', '还书', '采购', '买', '办理', '银行', '医院')):
        raw = [('确认所需证件、取件码或物品清单', 0.20), ('确认场馆开放时段并规划顺路路线', 0.20), ('前往现场办理并核对无遗漏', 0.60)]
    else:
        raw = [('明确目标结果与所需材料', 0.20), ('拆出最关键的第一步并集中推进', 0.50), ('检查结果细节并收尾归档', 0.30)]

    steps = []
    for idx, (label, frac) in enumerate(raw):
        mins = max(5, int(round((budget * frac) / 5.0) * 5))
        steps.append({'id': f'step-{idx + 1}-{uuid4().hex[:6]}', 'title': label, 'minutes': mins, 'done': False})
    return steps


@router.post('/tasks/{task_id}/breakdown')
def breakdown_task(task_id: UUID, save: bool = True):
    """将指定任务拆解为 3 至 5 个低阻力微步骤，优先调用大模型生成，失败或未配置时采用离线场景模板。"""
    with connect() as conn:
        row = conn.execute('SELECT * FROM tasks WHERE id=%s', (task_id,)).fetchone()
        if row is None:
            raise HTTPException(404, '任务不存在')
        data = row['data']

    title = data.get('title', '')
    notes = data.get('notes', '')
    evidence = data.get('evidence', '')
    duration = data.get('duration_minutes')

    engine = 'rules-breakdown-v1'
    subtasks: list[dict[str, Any]] | None = None
    if is_llm_configured():
        sys_prompt = (
            '你是个人效率拆解专家。将用户的一条任务拆解为 3 到 5 个具体、低阻力、立刻能动手的微步骤，返回严格 JSON：\n'
            '{"subtasks": [{"title": "动词开头的具体步骤", "minutes": 15}]}\n'
            '每个步骤 minutes 为 5 的倍数（5-120），总耗时尽量贴近任务预计耗时。'
        )
        user_prompt = json.dumps(
            {'title': title, 'duration_minutes': duration, 'notes': notes, 'evidence': evidence},
            ensure_ascii=False,
        )
        parsed = _call_chat_json(sys_prompt, user_prompt, max_tokens=700)
        if parsed and isinstance(parsed.get('subtasks'), list):
            cleaned = []
            for idx, item in enumerate(parsed['subtasks'][:6]):
                if not isinstance(item, dict):
                    continue
                st_title = str(item.get('title') or '').strip()[:160]
                if not st_title:
                    continue
                mins = item.get('minutes')
                mins_val = max(5, min(240, int(mins))) if isinstance(mins, (int, float)) else 15
                cleaned.append({'id': f'step-{idx + 1}-{uuid4().hex[:6]}', 'title': st_title, 'minutes': mins_val, 'done': False})
            if len(cleaned) >= 2:
                subtasks = cleaned
                engine = 'llm-breakdown-v1'

    if not subtasks:
        subtasks = _offline_breakdown(title, duration, notes)

    if save:
        with connect() as conn:
            conn.execute('UPDATE tasks SET data = data || %s WHERE id = %s', (Jsonb({'subtasks': subtasks}), task_id))

    return {'task_id': str(task_id), 'engine': engine, 'subtasks': subtasks}


class SubtaskToggleInput(BaseModel):
    model_config = ConfigDict(extra='forbid')
    done: bool


@router.patch('/tasks/{task_id}/subtasks/{subtask_id}')
def toggle_subtask(task_id: UUID, subtask_id: str, body: SubtaskToggleInput):
    with connect() as conn:
        row = conn.execute('SELECT id, data FROM tasks WHERE id = %s', (task_id,)).fetchone()
        if row is None:
            raise HTTPException(404, '任务不存在')
        subtasks = list(row['data'].get('subtasks') or [])
        found = False
        for st in subtasks:
            if str(st.get('id')) == subtask_id:
                st['done'] = body.done
                found = True
                break
        if not found:
            raise HTTPException(404, '微步骤不存在')
        updated = conn.execute(
            'UPDATE tasks SET data = data || %s WHERE id = %s RETURNING id, data',
            (Jsonb({'subtasks': subtasks}), task_id),
        ).fetchone()
    return {
        'id': str(updated['id']),
        **{'notes': '', 'tags': [], 'completed_at': None, 'subtasks': [], 'actual_minutes': None, **updated['data']},
    }


@router.put('/tasks/{task_id}/subtasks')
def save_subtasks(task_id: UUID, body: SubtasksUpdate):
    payload = [item.model_dump() for item in body.subtasks]
    with connect() as conn:
        row = conn.execute('UPDATE tasks SET data = data || %s WHERE id = %s RETURNING id, data', (Jsonb({'subtasks': payload}), task_id)).fetchone()
        if row is None:
            raise HTTPException(404, '任务不存在')
    return {'task_id': str(task_id), 'subtasks': payload}


# ---------------------------------------------------------------------------
# 3. 专注计时记录与超时顺延冲突检测
# ---------------------------------------------------------------------------

class FocusSessionInput(BaseModel):
    model_config = ConfigDict(extra='forbid')
    task_id: UUID | None = None
    title: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=200)]
    planned_minutes: int = Field(ge=1, le=480)
    actual_minutes: int = Field(ge=1, le=480)
    outcome: Literal['completed', 'extended', 'stopped'] = 'completed'
    mark_task_done: bool = False
    extend_minutes: int = Field(default=0, ge=0, le=120)


@router.post('/focus/sessions', status_code=201)
def record_focus_session(body: FocusSessionInput):
    """记录一次专注计时会话并累加关联任务实测耗时；若用户选择延长专注，检查延长窗口是否挤压后续日程或已排任务。"""
    now = datetime.now(timezone.utc)
    started = now - timedelta(minutes=body.actual_minutes)
    conflict_warning = None
    conflicting_title = None

    with connect() as conn:
        if body.task_id:
            task_row = conn.execute('SELECT id, data FROM tasks WHERE id=%s', (body.task_id,)).fetchone()
            if task_row:
                patch: dict[str, Any] = {'actual_minutes': (task_row['data'].get('actual_minutes') or 0) + body.actual_minutes}
                if body.mark_task_done:
                    patch['status'] = 'done'
                    patch['completed_at'] = now.isoformat()
                conn.execute('UPDATE tasks SET data = data || %s WHERE id=%s', (Jsonb(patch), body.task_id))

        saved = conn.execute(
            '''INSERT INTO focus_sessions(id, task_id, title, planned_minutes, actual_minutes, outcome, started_at, ended_at)
               VALUES(%s, %s, %s, %s, %s, %s, %s, %s) RETURNING *''',
            (uuid4(), body.task_id, body.title, body.planned_minutes, body.actual_minutes, body.outcome, started, now),
        ).fetchone()

        if body.extend_minutes > 0:
            horizon = now + timedelta(minutes=body.extend_minutes)
            ev = conn.execute(
                'SELECT title, start_at FROM fixed_events WHERE start_at >= %s AND start_at < %s ORDER BY start_at LIMIT 1',
                (now - timedelta(minutes=5), horizon),
            ).fetchone()
            if ev:
                conflicting_title = ev['title']
                conflict_warning = f'顺延 {body.extend_minutes} 分钟将与即将开始的固定日程「{ev["title"]}」重叠，建议去计划页一键微调后续安排。'
            else:
                active = current_confirmed_plan(conn)
                if active:
                    for item in active['data'].get('items') or []:
                        if str(item.get('task_id')) == str(body.task_id):
                            continue
                        st = parse_iso_utc(item['start_at'])
                        if now - timedelta(minutes=5) <= st < horizon:
                            conflicting_title = item.get('title')
                            conflict_warning = f'顺延 {body.extend_minutes} 分钟会挤压下一项已排任务「{conflicting_title}」，建议顺势微调今日计划。'
                            break

    return {
        'id': str(saved['id']),
        'task_id': str(saved['task_id']) if saved['task_id'] else None,
        'title': saved['title'],
        'planned_minutes': saved['planned_minutes'],
        'actual_minutes': saved['actual_minutes'],
        'outcome': saved['outcome'],
        'conflict_warning': conflict_warning,
        'conflicting_title': conflicting_title,
    }


@router.get('/focus/sessions')
def list_focus_sessions():
    with connect() as conn:
        rows = conn.execute('SELECT * FROM focus_sessions ORDER BY ended_at DESC LIMIT 50').fetchall()
        return [
            {
                'id': str(r['id']),
                'task_id': str(r['task_id']) if r['task_id'] else None,
                'title': r['title'],
                'planned_minutes': r['planned_minutes'],
                'actual_minutes': r['actual_minutes'],
                'outcome': r['outcome'],
                'started_at': r['started_at'].isoformat(),
                'ended_at': r['ended_at'].isoformat(),
            }
            for r in rows
        ]


# ---------------------------------------------------------------------------
# 4. 课表与会议表截图及文件批量识别导入接口
# ---------------------------------------------------------------------------

class PeriodSlotInput(BaseModel):
    model_config = ConfigDict(extra='forbid')
    period: int = Field(ge=1, le=20)
    start: Annotated[str, StringConstraints(strip_whitespace=True, min_length=4, max_length=5)]
    end: Annotated[str, StringConstraints(strip_whitespace=True, min_length=4, max_length=5)]


class ScheduleImportRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    text: str = Field(default='', max_length=10000)
    image_data: str | None = None
    image_mime: Literal['image/jpeg', 'image/png', 'image/webp'] | None = None
    timezone: str = 'Asia/Shanghai'
    week_start: str | None = None  # 目标周周一日期（格式 `YYYY-MM-DD`）
    bell_preset: str | None = None
    custom_periods: list[PeriodSlotInput] | None = None
    target_week: int | None = Field(default=None, ge=1, le=30)
    enhance_image: bool = True

    @field_validator('timezone')
    @classmethod
    def check_tz(cls, v):
        return _valid_tz(v)

    @model_validator(mode='after')
    def check_payload(self):
        if (self.image_data is None) != (self.image_mime is None):
            raise ValueError('上传截图时需同时提供图片数据与图片类型')
        if self.image_data is not None:
            compact = ''.join(self.image_data.split())
            try:
                decoded = base64.b64decode(compact, validate=True)
            except (binascii.Error, ValueError):
                raise ValueError('截图数据不是有效的 Base64 编码')
            if not 1 <= len(decoded) <= MAX_IMAGE_BYTES:
                raise ValueError('截图大小须在 1 字节至 5MB 之间')
            self.image_data = compact
        elif not self.text.strip():
            raise ValueError('请提供课表/日程文字或上传课表截图')
        return self


class ScheduleFileImportRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    filename: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=200)]
    content: Annotated[str, StringConstraints(min_length=1, max_length=2000000)]
    timezone: str = 'Asia/Shanghai'
    week_start: str | None = None
    bell_preset: str | None = None
    custom_periods: list[PeriodSlotInput] | None = None
    target_week: int | None = Field(default=None, ge=1, le=30)

    @field_validator('timezone')
    @classmethod
    def check_tz(cls, v):
        return _valid_tz(v)


class BatchEventItem(BaseModel):
    model_config = ConfigDict(extra='forbid')
    title: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=200)]
    start_at: AwareDatetime
    end_at: AwareDatetime

    @model_validator(mode='after')
    def valid_range(self):
        if self.end_at <= self.start_at:
            raise ValueError('结束时间必须晚于开始时间')
        return self


class BatchEventsRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    events: list[BatchEventItem] = Field(min_length=1, max_length=40)


def _monday_of(target: date) -> date:
    return target - timedelta(days=target.weekday())


def _parse_schedule_text_rules(text: str, week_monday: date, tz: ZoneInfo) -> list[dict[str, Any]]:
    results: list[dict[str, Any]] = []
    lines = [ln.strip() for ln in re.split(r'[\r\n；;]+', text) if ln.strip()]
    current_day_offset = 0
    for line in lines:
        wd = re.search(r'(?:星期|周)([一二三四五六日天])', line)
        if wd:
            current_day_offset = WEEKDAY_MAP[wd.group(1)]
        tr = re.search(r'(\d{1,2})[:：](\d{2})\s*[-–—~到至]\s*(\d{1,2})[:：](\d{2})', line)
        if not tr:
            continue
        h1, m1, h2, m2 = (int(x) for x in tr.groups())
        if not (0 <= h1 <= 23 and 0 <= m1 <= 59 and 0 <= h2 <= 23 and 0 <= m2 <= 59):
            continue
        day_date = week_monday + timedelta(days=current_day_offset)
        s_dt = datetime.combine(day_date, dt_time(h1, m1), tzinfo=tz)
        e_dt = datetime.combine(day_date, dt_time(h2, m2), tzinfo=tz)
        if e_dt <= s_dt:
            continue
        title = re.sub(r'(?:星期|周)[一二三四五六日天]', '', line)
        title = re.sub(r'\d{1,2}[:：]\d{2}\s*[-–—~到至]\s*\d{1,2}[:：]\d{2}', '', title)
        title = re.sub(r'(上午|下午|晚上|中午)', '', title).strip(' ：:，,|-')
        results.append({
            'title': (title or '固定日程')[:120],
            'start_at': s_dt.isoformat(),
            'end_at': e_dt.isoformat(),
            'evidence': line[:160],
        })
    return results


def _attach_conflicts(extracted: list[dict[str, Any]]) -> None:
    """逐条查询提取出的候选日程是否与已保存的固定日程存在时间重叠，并写入冲突日程名称。"""
    with connect() as conn:
        for ev in extracted:
            s_dt = datetime.fromisoformat(ev['start_at'])
            e_dt = datetime.fromisoformat(ev['end_at'])
            clash = conn.execute(
                'SELECT title FROM fixed_events WHERE start_at < %s AND end_at > %s LIMIT 1',
                (e_dt, s_dt),
            ).fetchone()
            ev['conflict_with'] = clash['title'] if clash else None


def _normalize_llm_events(parsed: dict[str, Any] | None) -> list[dict[str, Any]]:
    out: list[dict[str, Any]] = []
    if not parsed or not isinstance(parsed.get('events'), list):
        return out
    for ev in parsed['events'][:40]:
        if not isinstance(ev, dict):
            continue
        t = str(ev.get('title') or '').strip()[:160]
        s_raw, e_raw = ev.get('start_at'), ev.get('end_at')
        if not (t and isinstance(s_raw, str) and isinstance(e_raw, str)):
            continue
        try:
            s_dt = datetime.fromisoformat(s_raw)
            e_dt = datetime.fromisoformat(e_raw)
            if s_dt.tzinfo and e_dt.tzinfo and e_dt > s_dt:
                out.append({
                    'title': t,
                    'start_at': s_dt.isoformat(),
                    'end_at': e_dt.isoformat(),
                    'evidence': str(ev.get('evidence') or t)[:160],
                })
        except ValueError:
            continue
    return out


@router.get('/calendar/bell-presets')
def list_bell_presets():
    return {
        'presets': list(BELL_PRESETS.values()),
        'vision_enabled': is_vision_configured(),
        'ocr_engine': ocr.available_ocr_engine(),
    }


@router.post('/calendar/import-file')
def import_schedule_file(body: ScheduleFileImportRequest):
    """解析上传的 `.ics`、`.csv`、`.wakeup_schedule` 或 `.html` 课表文件，并标注与现有固定日程的时间冲突。"""
    tz = ZoneInfo(body.timezone)
    today_local = datetime.now(tz).date()
    week_monday = date.fromisoformat(body.week_start) if body.week_start else _monday_of(today_local)
    custom_list = [p.model_dump() for p in body.custom_periods] if body.custom_periods else None
    period_schedule = resolve_bell_schedule(body.bell_preset, custom_list)

    extracted, engine = parse_schedule_file(
        body.filename,
        body.content,
        week_monday,
        tz,
        period_schedule,
        target_week=body.target_week,
    )
    _attach_conflicts(extracted)
    return {
        'engine': engine,
        'ocr_text': None,
        'ocr_engine': None,
        'events': extracted,
        'notice': (
            f'从文件「{body.filename}」精准解析出 {len(extracted)} 条课程/日程，可直接核对编辑后导入。'
            if extracted else f'未在「{body.filename}」中匹配到目标周次的课程，请检查周次筛选或文件格式（支持 .ics / .csv / .wakeup_schedule）。'
        ),
    }


@router.post('/calendar/import-image')
def import_schedule_image(body: ScheduleImportRequest):
    """四级课表截图与文本导入管线：依次尝试视觉大模型、二维 `OCR` 网格重构、网格辅助文本大模型及规则解析。"""
    tz = ZoneInfo(body.timezone)
    today_local = datetime.now(tz).date()
    week_monday = date.fromisoformat(body.week_start) if body.week_start else _monday_of(today_local)
    custom_list = [p.model_dump() for p in body.custom_periods] if body.custom_periods else None
    period_schedule = resolve_bell_schedule(body.bell_preset, custom_list)

    extracted: list[dict[str, Any]] = []
    engine = 'rules-schedule-v1'
    ocr_text = None
    ocr_engine = None
    grid_summary = ''
    grid_events: list[dict[str, Any]] = []

    # 第一级：已配置多模态视觉大模型时，直接端到端识别课表图片中的星期列与节次行
    if body.image_data and is_vision_configured():
        vision_sys = (
            '你是高校二维课表视觉解析专家。请直接观察课表图片中的「表头星期列」与「左侧节次/时间行」，'
            '结合给定的作息节次表 period_schedule 与 week_monday（周一=+0天…周日=+6天），提取所有课程并输出严格 JSON：\n'
            '{"events": [{"title": "课程名 教室", "start_at": "ISO8601带时区", "end_at": "ISO8601带时区", "evidence": "周几 第X-Y节 原文"}]}\n'
            '如果提供了 target_week，请过滤掉单双周或周次范围不包含 target_week 的课程；严禁虚构图中没有的课程。'
        )
        vision_user = json.dumps(
            {
                'week_monday': week_monday.isoformat(),
                'timezone': body.timezone,
                'target_week': body.target_week,
                'period_schedule': period_schedule,
                'extra_text': body.text.strip(),
            },
            ensure_ascii=False,
        )
        parsed = _call_vision_json(vision_sys, vision_user, body.image_data, body.image_mime, max_tokens=2200)
        extracted = _normalize_llm_events(parsed)
        if extracted:
            engine = 'vision-schedule-v1'

    # 第二级：执行图像预处理增强并通过带位置坐标的 `OCR` 重构二维课表网格
    combined_text = body.text.strip()
    if body.image_data and not extracted:
        boxes, img_size, ocr_text, ocr_engine = ocr.extract_boxes_from_image(
            body.image_data,
            body.image_mime,
            enhance_timetable=body.enhance_image,
        )
        if boxes:
            grid_events, grid_summary = parse_timetable_grid(
                boxes,
                img_size,
                week_monday,
                tz,
                period_schedule,
                target_week=body.target_week,
            )
        if ocr_text:
            combined_text = f'{combined_text}\n{ocr_text}'.strip() if combined_text else ocr_text

    if not extracted and not combined_text and not grid_events:
        return {
            'engine': f'ocr-empty-{ocr_engine or "none"}',
            'ocr_text': ocr_text,
            'ocr_engine': ocr_engine,
            'events': [],
            'notice': '未从图片中识别到清晰文字，请换一张更清晰的课表截图、直接导入 .ics/.csv 文件，或粘贴课表文字。',
        }

    # 第三级：将二维网格还原出的结构化单元格文本输入文本大模型做语义规整
    if not extracted and is_llm_configured():
        sys_prompt = (
            '你是课表与固定日程结构化助手。请结合给定的作息节次表 period_schedule 与 week_monday（周一=+0天…周日=+6天），'
            '从二维网格还原结果或 OCR 文字中提取所有固定课程/日程，返回严格 JSON：\n'
            '{"events": [{"title": "课程/会议名(含教室)", "start_at": "ISO8601带时区", "end_at": "ISO8601带时区", "evidence": "对应原文"}]}\n'
            '只提取有明确星期与时间/节次的固定日程，严禁虚构。'
        )
        user_prompt = json.dumps(
            {
                'week_monday': week_monday.isoformat(),
                'timezone': body.timezone,
                'target_week': body.target_week,
                'period_schedule': period_schedule,
                'grid_cells': grid_summary,
                'raw_text': combined_text,
            },
            ensure_ascii=False,
        )
        parsed = _call_chat_json(sys_prompt, user_prompt, max_tokens=1800)
        extracted = _normalize_llm_events(parsed)
        if extracted:
            engine = 'llm-grid-ocr-v2' if grid_summary else ('llm-schedule-ocr-v1' if ocr_text else 'llm-schedule-v1')

    # 第四级：回退采用确定性二维网格结果或兼容节次与时刻区间的增强文本规则解析
    if not extracted and grid_events:
        extracted = grid_events
        engine = f'grid-2d-{ocr_engine or "ocr"}-v2'
    if not extracted and combined_text:
        extracted = parse_schedule_text_enhanced(
            combined_text,
            week_monday,
            tz,
            period_schedule,
            target_week=body.target_week,
        )
        engine = 'rules-schedule-ocr-v2' if ocr_text else 'rules-schedule-v2'

    _attach_conflicts(extracted)
    return {
        'engine': engine,
        'ocr_text': grid_summary or ocr_text,
        'ocr_engine': ocr_engine,
        'events': extracted,
        'notice': (
            f'共识别出 {len(extracted)} 条课程/日程（引擎：{engine}），下方可直接逐条修改、增删后一键导入。'
            if extracted else '暂未匹配到明确的课程网格或时间段；可尝试切换学校作息表、直接导入 .ics/.csv 文件，或在下方手动添加。'
        ),
    }


@router.post('/calendar/events/batch', status_code=201)
def create_events_batch(body: BatchEventsRequest):
    """批量写入核对后的固定日程，自动跳过与现有日程重叠的条目并返回成功与跳过清单。"""
    created = []
    skipped = []
    with connect() as conn:
        planning_lock(conn)
        for item in body.events:
            clash = conn.execute(
                'SELECT title FROM fixed_events WHERE start_at < %s AND end_at > %s LIMIT 1',
                (item.end_at, item.start_at),
            ).fetchone()
            if clash:
                skipped.append({'title': item.title, 'reason': f'与已有日程「{clash["title"]}」时间重叠'})
                continue
            row = conn.execute(
                'INSERT INTO fixed_events(id, title, start_at, end_at) VALUES(%s, %s, %s, %s) RETURNING *',
                (uuid4(), item.title, item.start_at, item.end_at),
            ).fetchone()
            created.append({
                'id': str(row['id']),
                'title': row['title'],
                'start_at': row['start_at'].isoformat(),
                'end_at': row['end_at'].isoformat(),
            })
    return {'created': created, 'skipped': skipped}


# ---------------------------------------------------------------------------
# 5. 每日晨间简报、近 7 天执行复盘与耗时预估偏差自校准
# ---------------------------------------------------------------------------

@router.get('/insights/daily')
def daily_insights(tz_name: str = 'Asia/Shanghai'):
    """汇总今日固定日程、最长连续空闲窗口、同地点顺路待办簇，以及近 7 天专注实测耗时与预估耗时的偏差校准建议。"""
    tz_name = _valid_tz(tz_name)
    tz = ZoneInfo(tz_name)
    now_local = datetime.now(tz)
    now_utc = now_local.astimezone(timezone.utc)
    today = now_local.date()
    day_start = datetime.combine(today, dt_time(8, 0), tzinfo=tz)
    day_end = datetime.combine(today, dt_time(22, 30), tzinfo=tz)
    week_ago = now_utc - timedelta(days=7)

    with connect() as conn:
        all_tasks = [dict(id=str(r['id']), **r['data']) for r in conn.execute('SELECT id, data FROM tasks ORDER BY created_at DESC')]
        today_events = list(conn.execute(
            'SELECT * FROM fixed_events WHERE start_at < %s AND end_at > %s ORDER BY start_at',
            (day_end, day_start),
        ))
        active_plan = current_confirmed_plan(conn)
        focus_rows = list(conn.execute('SELECT * FROM focus_sessions WHERE ended_at >= %s ORDER BY ended_at DESC', (week_ago,)))

    pending = [t for t in all_tasks if t.get('status') != 'done']
    overdue = [
        t for t in pending
        if t.get('deadline') and parse_iso_utc(t['deadline']) < now_utc
    ]
    completed_7d = sum(
        1 for t in all_tasks
        if t.get('status') == 'done' and t.get('completed_at') and parse_iso_utc(t['completed_at']) >= week_ago
    )

    # 扫描今日剩余白天区间（`08:00` 至 `22:30`），找出最长的一段无固定日程打断的连续空闲时间
    cursor = max(now_local.replace(second=0, microsecond=0), day_start)
    busy_intervals = []
    for ev in today_events:
        s = max(ev['start_at'].astimezone(tz), cursor)
        e = min(ev['end_at'].astimezone(tz), day_end)
        if e > s:
            busy_intervals.append((s, e))
    busy_intervals.sort()
    longest_gap = (0, None, None)
    probe = cursor
    for s, e in busy_intervals:
        if s > probe:
            mins = int((s - probe).total_seconds() // 60)
            if mins > longest_gap[0]:
                longest_gap = (mins, probe, s)
        probe = max(probe, e)
    if day_end > probe:
        mins = int((day_end - probe).total_seconds() // 60)
        if mins > longest_gap[0]:
            longest_gap = (mins, probe, day_end)

    longest_slot_text = (
        f'{longest_gap[1].strftime("%H:%M")}–{longest_gap[2].strftime("%H:%M")}（约 {longest_gap[0]} 分钟）'
        if longest_gap[0] >= 25 and longest_gap[1] and longest_gap[2]
        else None
    )

    # 按高优先级优先、截止时间升序选出当前最值得专注推进的首要待办
    sorted_pending = sorted(
        pending,
        key=lambda t: (
            0 if t.get('priority') == 'high' else 1,
            parse_iso_utc(t['deadline']) if t.get('deadline') else datetime.max.replace(tzinfo=timezone.utc),
        ),
    )
    top_task = sorted_pending[0] if sorted_pending else None

    # 按地点聚合至少包含 2 项待办的同地点顺路任务簇
    loc_groups: dict[str, list[str]] = {}
    for t in pending:
        loc = (t.get('location') or '').strip()
        if loc:
            loc_groups.setdefault(loc, []).append(t.get('title', ''))
    errand_clusters = [
        {'location': loc, 'count': len(titles), 'titles': titles[:4]}
        for loc, titles in loc_groups.items()
        if len(titles) >= 2
    ]

    # 拼接时段问候语、首要推进建议以及同地点连办或逾期重排提醒
    hour = now_local.hour
    greeting = '早安' if hour < 11 else '午安' if hour < 14 else '下午好' if hour < 18 else '晚上好'
    advice_parts = []
    if top_task and longest_slot_text:
        advice_parts.append(f'今天 {longest_slot_text} 有一段完整空闲，最适合优先推进「{top_task["title"]}」。')
    elif top_task:
        advice_parts.append(f'当前最值得优先处理的是「{top_task["title"]}」，可以先拆成 15 分钟的小步骤启动。')
    else:
        advice_parts.append('今天暂时没有积压待办，可以安心享受空白，或随口记下灵光一现的小事。')
    if errand_clusters:
        c = errand_clusters[0]
        advice_parts.append(f'「{c["location"]}」有 {c["count"]} 件待办可顺路连办，排程时会自动省去往返缓冲。')
    elif overdue:
        advice_parts.append(f'有 {len(overdue)} 项已过参考截止，建议用「一句话调整」把它们重新安放到合适时段。')

    # 从当前已确认计划的统计指标中读取同地点连办节省的缓冲分钟数
    saved_buffer = 0
    if active_plan:
        saved_buffer = int((active_plan['data'].get('metrics') or {}).get('saved_buffer_minutes') or 0)

    # 对比近 7 天专注会话的计划分钟数与实际分钟数均值，计算耗时预估偏差比例
    total_focus_mins = sum(r['actual_minutes'] for r in focus_rows)
    if focus_rows:
        avg_planned = round(sum(r['planned_minutes'] for r in focus_rows) / len(focus_rows), 1)
        avg_actual = round(total_focus_mins / len(focus_rows), 1)
        ratio = round(avg_actual / max(avg_planned, 1.0), 2)
        delta_pct = int(round((ratio - 1.0) * 100))
        if delta_pct >= 12:
            cal_text = f'近 7 天 {len(focus_rows)} 次专注实测平均比预估多用 {delta_pct}%（均 {avg_actual:.0f} 分钟 vs 预估 {avg_planned:.0f} 分钟），下次排程建议多留约 10–15 分钟缓冲。'
        elif delta_pct <= -12:
            cal_text = f'近 7 天 {len(focus_rows)} 次专注执行非常高效，平均比预估快 {abs(delta_pct)}%，你的时间节奏掌控得很好。'
        else:
            cal_text = f'近 7 天 {len(focus_rows)} 次专注实测与预估偏差在 {abs(delta_pct)}% 以内，你的耗时估算非常精准！'
        calibration = {
            'has_data': True,
            'ratio': ratio,
            'delta_percent': delta_pct,
            'avg_planned': avg_planned,
            'avg_actual': avg_actual,
            'suggestion': cal_text,
        }
    else:
        calibration = {
            'has_data': False,
            'ratio': 1.0,
            'delta_percent': 0,
            'avg_planned': 0,
            'avg_actual': 0,
            'suggestion': '开启一次「专注计时」后，拾序将根据你的真实耗时自动校准估算偏差。',
        }

    return {
        'daily_brief': {
            'date': today.isoformat(),
            'headline': f'{greeting}，今天共有 {len(today_events)} 项固定日程、{len(pending)} 件待办',
            'advice': ' '.join(advice_parts),
            'longest_free_slot': longest_slot_text,
            'top_focus_task': {'id': top_task['id'], 'title': top_task['title']} if top_task else None,
            'errand_clusters': errand_clusters,
            'today_event_count': len(today_events),
            'pending_count': len(pending),
            'overdue_count': len(overdue),
        },
        'weekly_review': {
            'completed_7d': completed_7d,
            'pending_count': len(pending),
            'overdue_count': len(overdue),
            'saved_buffer_minutes': saved_buffer,
            'focus_sessions_count': len(focus_rows),
            'total_focus_minutes': total_focus_mins,
            'calibration': calibration,
        },
    }


@router.get('/copilot/next-action')
def recommend_next_action(tz_name: str = 'Asia/Shanghai'):
    """情境感知下一步行动推荐：结合距下一场固定日程的空档时长、任务耗时匹配度、截止紧迫度与优先级综合打分。"""
    tz_name = _valid_tz(tz_name)
    tz = ZoneInfo(tz_name)
    now_local = datetime.now(tz)
    now_utc = now_local.astimezone(timezone.utc)
    today_end = datetime.combine(now_local.date(), dt_time(23, 59), tzinfo=tz)

    with connect() as conn:
        tasks = [dict(id=str(r['id']), **r['data']) for r in conn.execute('SELECT id, data FROM tasks ORDER BY created_at DESC')]
        upcoming_events = list(conn.execute(
            'SELECT title, start_at, end_at FROM fixed_events WHERE end_at > %s AND start_at <= %s ORDER BY start_at LIMIT 5',
            (now_utc, today_end),
        ))

    pending = [t for t in tasks if t.get('status') != 'done']
    next_event = None
    free_minutes = 180
    free_window_label = '接下来 3 小时内无固定日程，适合深度推进核心任务'

    for ev in upcoming_events:
        ev_start = ev['start_at'].astimezone(tz)
        ev_end = ev['end_at'].astimezone(tz)
        if ev_start <= now_local < ev_end:
            rem = max(1, int((ev_end - now_local).total_seconds() // 60))
            next_event = {'title': ev['title'], 'start_at': ev_start.isoformat(), 'end_at': ev_end.isoformat(), 'in_progress': True}
            free_minutes = 15
            free_window_label = f'当前正在进行「{ev["title"]}」（约 {rem} 分钟后结束），仅适合穿插微任务'
            break
        if ev_start > now_local:
            gap = max(1, int((ev_start - now_local).total_seconds() // 60))
            next_event = {'title': ev['title'], 'start_at': ev_start.isoformat(), 'end_at': ev_end.isoformat(), 'in_progress': False}
            free_minutes = gap
            if gap < 90:
                free_window_label = f'距离「{ev["title"]}」（{ev_start.strftime("%H:%M")}）还有 {gap} 分钟空档'
            else:
                free_window_label = f'距离「{ev["title"]}」（{ev_start.strftime("%H:%M")}）有 {gap // 60} 小时 {gap % 60} 分钟完整空档'
            break

    scored: list[tuple[float, dict[str, Any]]] = []
    for t in pending:
        score = 50.0
        reasons: list[str] = []
        dur = int(t.get('duration_minutes') or 25)
        if t.get('priority') == 'high':
            score += 24.0
            reasons.append('高优先级')

        dl_raw = t.get('deadline')
        if dl_raw:
            try:
                dl = parse_iso_utc(dl_raw)
                hours_left = (dl - now_utc).total_seconds() / 3600.0
                if hours_left < 0:
                    score += 42.0
                    reasons.append('已过参考截止，建议尽快清零')
                elif hours_left <= 6:
                    score += 36.0
                    reasons.append(f'仅剩 {max(1, int(hours_left))} 小时截止')
                elif hours_left <= 24:
                    score += 22.0
                    reasons.append('24 小时内截止')
                elif hours_left <= 72:
                    score += 10.0
            except ValueError:
                pass

        if dur <= free_minutes:
            score += 20.0
            if free_minutes <= 45 and dur <= free_minutes:
                score += 12.0
                reasons.append(f'预计 {dur} 分钟，刚好塞进当前 {free_minutes} 分钟空档')
            else:
                reasons.append(f'预计 {dur} 分钟，当前空档充裕')
        else:
            score -= 10.0
            reasons.append(f'预计 {dur} 分钟，可先用 25 分钟开启第一步')

        if t.get('location'):
            reasons.append(f'地点：{t["location"]}')

        scored.append((score, {
            'task_id': t['id'],
            'title': t.get('title') or '未命名任务',
            'duration_minutes': dur,
            'recommended_focus_minutes': min(dur, max(15, min(free_minutes, 45))),
            'location': t.get('location'),
            'priority': t.get('priority') or 'normal',
            'deadline': dl_raw,
            'score': round(score, 1),
            'reason': ' · '.join(reasons[:3]) or '综合优先级最高',
        }))

    scored.sort(key=lambda pair: (-pair[0], pair[1]['duration_minutes']))
    primary = scored[0][1] if scored else None
    alternatives = [item for _, item in scored[1:3]]

    return {
        'free_minutes': free_minutes,
        'free_window_label': free_window_label,
        'next_event': next_event,
        'pending_count': len(pending),
        'primary': primary,
        'alternatives': alternatives,
    }


class WeatherCheckRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    city: str = Field(default='青岛市', max_length=60)
    weather: str = Field(min_length=1, max_length=40)
    temperature: str | int | float | None = Field(default=None)
    windpower: str | int | float | None = Field(default=None)
    tz_name: str = 'Asia/Shanghai'


OUTDOOR_HINTS = (
    '驿站', '快递', '菜鸟', '超市', '商场', '操场', '球场', '体育场',
    '东门', '西门', '南门', '北门', '校外', '校门', '取件', '拿快递',
    '采购', '买菜', '公园', '步行', '骑行', '银行', '医院', '药店', '打印店',
)
INDOOR_HINTS = ('宿舍', '寝室', '线上', '网课', '电脑', '房间', '自习室', '室内')
ADVERSE_WEATHER_RE = re.compile(r'雨|雪|雷|暴|冰雹|沙尘|霾|雾')


@router.post('/copilot/weather-check')
def check_weather_impact(body: WeatherCheckRequest):
    """评估实时天气现象与风力等级对室外跑腿待办的影响，恶劣天气下生成一键顺延重排提示词。"""
    _valid_tz(body.tz_name)
    w = body.weather.strip()
    is_adverse = bool(ADVERSE_WEATHER_RE.search(w))
    wind_num = 0
    if body.windpower is not None:
        m = re.search(r'(\d+)', str(body.windpower))
        if m:
            wind_num = int(m.group(1))
    if wind_num >= 6:
        is_adverse = True

    with connect() as conn:
        tasks = [dict(id=str(r['id']), **r['data']) for r in conn.execute('SELECT id, data FROM tasks ORDER BY created_at DESC')]

    pending = [t for t in tasks if t.get('status') != 'done']
    affected = []
    for t in pending:
        blob = f"{t.get('title') or ''} {t.get('location') or ''} {t.get('notes') or ''}"
        if any(k in blob for k in INDOOR_HINTS):
            continue
        if any(k in blob for k in OUTDOOR_HINTS) or (t.get('location') and len(t['location'].strip()) >= 2):
            affected.append({
                'task_id': t['id'],
                'title': t.get('title') or '',
                'location': t.get('location'),
                'deadline': t.get('deadline'),
            })

    temp_str = f' {body.temperature}°C' if body.temperature else ''
    if is_adverse and affected:
        severity = 'adverse'
        names = '、'.join(a['title'] for a in affected[:3])
        advice = f'{body.city}当前{w}{temp_str}，检测到 {len(affected)} 项室外/外出待办（{names}）受天气影响，建议优先处理室内任务或一键顺延室外跑腿。'
        disruption_prompt = f'现在{body.city}天气变为{w}，把室外外出任务（{names}）顺延到今天晚些时候或明天，优先安排室内任务'
    elif is_adverse:
        severity = 'caution'
        advice = f'{body.city}当前{w}{temp_str}，出行请注意防雨防风，当前暂无明显受影响的室外跑腿任务。'
        disruption_prompt = None
    else:
        severity = 'clear'
        advice = f'{body.city}当前{w}{temp_str}，天气适宜外出与顺路跑腿。'
        disruption_prompt = None

    return {
        'city': body.city,
        'weather': w,
        'temperature': body.temperature,
        'is_adverse': is_adverse,
        'severity': severity,
        'affected_count': len(affected),
        'affected_tasks': affected[:8],
        'advice': advice,
        'disruption_prompt': disruption_prompt,
    }


# ---------------------------------------------------------------------------
# 6. 免密钥 `Open-Meteo` 实时天气查询与免费大模型及 `OCR` 服务商配置接口
# ---------------------------------------------------------------------------

_WMO_WEATHER_CN: dict[int, str] = {
    0: '晴', 1: '晴间多云', 2: '多云', 3: '阴',
    45: '雾', 48: '雾凇',
    51: '毛毛雨', 53: '小雨', 55: '中雨', 56: '冻毛毛雨', 57: '冻雨',
    61: '小雨', 63: '中雨', 65: '大雨', 66: '冻雨', 67: '强冻雨',
    71: '小雪', 73: '中雪', 75: '大雪', 77: '米雪',
    80: '阵雨', 81: '强阵雨', 82: '暴雨',
    85: '阵雪', 86: '强阵雪',
    95: '雷阵雨', 96: '雷阵雨伴冰雹', 99: '强雷暴伴冰雹',
}
_WEATHER_CACHE: dict[str, tuple[float, dict[str, Any]]] = {}

FREE_AI_PROVIDERS: dict[str, dict[str, Any]] = {
    'deepseek': {
        'id': 'deepseek',
        'name': 'DeepSeek 官方（deepseek-chat · 国内直连 · 强推理与工具调用）',
        'kind': 'llm_text',
        'base_url': 'https://api.deepseek.com',
        'chat_model': 'deepseek-chat',
        'vision_model': '',
        'apply_url': 'https://platform.deepseek.com/api_keys',
        'free_quota': '新号赠送体验金/超低价，驱动全站小序 AI 对话 + RapidOCR 2D 网格联合识课表',
    },
    'zhipu_free': {
        'id': 'zhipu_free',
        'name': '智谱 BigModel（GLM-4V-Flash + GLM-4-Flash 永久免费 · 国内直连）',
        'kind': 'llm_vision',
        'base_url': 'https://open.bigmodel.cn/api/paas/v4',
        'chat_model': 'glm-4-flash',
        'vision_model': 'glm-4v-flash',
        'apply_url': 'https://open.bigmodel.cn/usercenter/apikeys',
        'free_quota': '永久免费（视觉识课表 + 全站小序 AI 对话均免费）',
    },
    'siliconflow_free': {
        'id': 'siliconflow_free',
        'name': '硅基流动 SiliconFlow（Qwen2.5-VL-7B 免费 · 国内直连）',
        'kind': 'llm_vision',
        'base_url': 'https://api.siliconflow.cn/v1',
        'chat_model': 'Qwen/Qwen2.5-7B-Instruct',
        'vision_model': 'Qwen/Qwen2.5-VL-7B-Instruct',
        'apply_url': 'https://cloud.siliconflow.cn/account/ak',
        'free_quota': '开源小模型免费调用（通义千问 2.5 视觉擅长中文课表识别）',
    },
    'gemini_free': {
        'id': 'gemini_free',
        'name': 'Google Gemini AI Studio（gemini-2.5-flash 免费额度）',
        'kind': 'llm_vision',
        'base_url': 'https://generativelanguage.googleapis.com/v1beta/openai',
        'chat_model': 'gemini-2.5-flash',
        'vision_model': 'gemini-2.5-flash',
        'apply_url': 'https://aistudio.google.com/apikey',
        'free_quota': '每日免费额度充裕（需本机网络可访问 Google）',
    },
    'baidu_ocr_free': {
        'id': 'baidu_ocr_free',
        'name': '百度智能云高精度含位置版 OCR（每月免费 1,000 次 · 国内直连）',
        'kind': 'baidu_ocr',
        'apply_url': 'https://console.bce.baidu.com/ai/#/ai/ocr/overview/index',
        'free_quota': '通用文字识别（高精度含位置版）每月免费额度，直接增强 2D 课表网格重构',
    },
}


def fetch_open_meteo_live(lat: float = 35.943, lng: float = 120.175, city: str = '青岛市') -> dict[str, Any]:
    """调用免密钥 `Open-Meteo` 接口查询实时气温、风速、降水与 `WMO` 天气状况，相同坐标网格缓存 15 分钟。"""
    cache_key = f'{lat:.2f},{lng:.2f}'
    now_ts = time_mod.time()
    cached = _WEATHER_CACHE.get(cache_key)
    if cached and now_ts - cached[0] < 900:
        return dict(cached[1], city=city, cached=True)

    url = 'https://api.open-meteo.com/v1/forecast'
    params = {
        'latitude': round(lat, 4),
        'longitude': round(lng, 4),
        'current': 'temperature_2m,weather_code,wind_speed_10m,precipitation',
        'timezone': 'Asia/Shanghai',
    }
    resp = _get_http_client().get(url, params=params, timeout=8.0)
    resp.raise_for_status()
    cur = (resp.json() or {}).get('current') or {}
    code = int(cur.get('weather_code', 0))
    weather_cn = _WMO_WEATHER_CN.get(code, '多云')
    temp_val = cur.get('temperature_2m')
    wind_kmh = float(cur.get('wind_speed_10m') or 0.0)
    # 按每小时公里风速近似折算蒲福风力等级
    wind_level = '6级' if wind_kmh >= 39 else '4级' if wind_kmh >= 20 else '2级'
    result = {
        'provider': 'open-meteo-free',
        'city': city,
        'latitude': round(lat, 4),
        'longitude': round(lng, 4),
        'weather': weather_cn,
        'weather_code': code,
        'temperature': f'{temp_val:.1f}' if isinstance(temp_val, (int, float)) else None,
        'wind_speed_kmh': round(wind_kmh, 1),
        'windpower': wind_level,
        'precipitation_mm': float(cur.get('precipitation') or 0.0),
        'cached': False,
    }
    _WEATHER_CACHE[cache_key] = (now_ts, result)
    return result


@router.get('/copilot/weather-live')
def live_weather_and_impact(lat: float = 35.943, lng: float = 120.175, city: str = '青岛市', tz_name: str = 'Asia/Shanghai'):
    """查询目标经纬度实时天气，并同步返回当前室外待办任务的受影响评估结果。"""
    _valid_tz(tz_name)
    try:
        live = fetch_open_meteo_live(lat=lat, lng=lng, city=city)
    except Exception as exc:
        raise HTTPException(502, f'免费实时天气服务暂不可达：{exc}')
    impact = check_weather_impact(WeatherCheckRequest(
        city=city,
        weather=live['weather'],
        temperature=live['temperature'],
        windpower=live['windpower'],
        tz_name=tz_name,
    ))
    return {'live': live, 'impact': impact}


class ConfigureFreeProviderRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    provider_id: Literal['deepseek', 'zhipu_free', 'siliconflow_free', 'gemini_free', 'baidu_ocr_free']
    api_key: Annotated[str, StringConstraints(strip_whitespace=True, min_length=6, max_length=300)]
    secret_key: Annotated[str, StringConstraints(strip_whitespace=True, max_length=300)] | None = None
    persist_env: bool = True
    verify: bool = True


def _upsert_dotenv(updates: dict[str, str]) -> None:
    """在仓库根目录 `.env` 文件中原地更新已有键或追加新键值，保留原有的注释行与顺序。"""
    env_path = Path(__file__).resolve().parents[2] / '.env'
    lines = env_path.read_text(encoding='utf-8').splitlines() if env_path.exists() else []
    remaining = dict(updates)
    new_lines: list[str] = []
    for ln in lines:
        stripped = ln.strip()
        if not stripped or stripped.startswith('#') or '=' not in ln:
            new_lines.append(ln)
            continue
        k = ln.split('=', 1)[0].strip()
        if k in remaining:
            new_lines.append(f'{k}={remaining.pop(k)}')
        else:
            new_lines.append(ln)
    for k, v in remaining.items():
        new_lines.append(f'{k}={v}')
    env_path.write_text('\n'.join(new_lines) + '\n', encoding='utf-8')


@router.get('/copilot/free-providers')
def list_free_providers():
    return {
        'providers': list(FREE_AI_PROVIDERS.values()),
        'status': {
            'llm_configured': is_llm_configured(),
            'vision_configured': is_vision_configured(),
            'vision_model': current_vision_model(),
            'baidu_ocr_configured': ocr.is_baidu_ocr_configured(),
            'active_ocr_engine': ocr.available_ocr_engine(),
        },
    }


@router.post('/copilot/configure-provider')
def configure_free_provider(body: ConfigureFreeProviderRequest):
    """在线验证所选大模型或百度 `OCR` 密钥连通性，验证通过后更新当前进程环境变量并可选写入 `.env`。"""
    preset = FREE_AI_PROVIDERS[body.provider_id]
    updates: dict[str, str] = {}

    if preset['kind'] == 'baidu_ocr':
        if not body.secret_key:
            raise HTTPException(422, '百度智能云 OCR 需要同时填写 API Key 与 Secret Key')
        if body.verify:
            token = ocr._get_baidu_access_token(body.api_key, body.secret_key)
            if not token:
                raise HTTPException(400, '百度 OCR 密钥验证失败，请核对 API Key 与 Secret Key')
        updates['BAIDU_OCR_API_KEY'] = body.api_key
        updates['BAIDU_OCR_SECRET_KEY'] = body.secret_key
    else:
        base_url = preset['base_url']
        chat_model = preset['chat_model']
        vision_model = preset['vision_model']
        if body.verify:
            endpoint = f"{base_url.rstrip('/')}/chat/completions"
            try:
                resp = _get_http_client().post(
                    endpoint,
                    headers={'Authorization': f'Bearer {body.api_key}', 'Content-Type': 'application/json'},
                    json={
                        'model': chat_model,
                        'max_tokens': 16,
                        'messages': [{'role': 'user', 'content': '回复OK'}],
                    },
                    timeout=12.0,
                )
                resp.raise_for_status()
            except Exception as exc:
                raise HTTPException(400, f'免费大模型连通性验证未通过，请检查 API Key 或网络：{exc}')
        updates['LLM_API_KEY'] = body.api_key
        updates['LLM_BASE_URL'] = base_url
        updates['LLM_MODEL'] = chat_model
        if vision_model:
            updates['LLM_VISION_MODEL'] = vision_model
            updates['LLM_VISION_BASE_URL'] = base_url
            updates['LLM_VISION_API_KEY'] = body.api_key
        else:
            # 切换为纯文本模型（如 `DeepSeek`）时清除旧视觉模型配置，使课表导入自动启用二维 `OCR` 网格加文本大模型管线
            os.environ.pop('LLM_VISION_MODEL', None)
            updates['LLM_VISION_MODEL'] = ''

    for k, v in updates.items():
        os.environ[k] = v
    if body.persist_env:
        try:
            _upsert_dotenv(updates)
        except OSError:
            pass

    return {
        'ok': True,
        'provider_id': body.provider_id,
        'provider_name': preset['name'],
        'vision_configured': is_vision_configured(),
        'vision_model': current_vision_model(),
        'active_ocr_engine': ocr.available_ocr_engine(),
    }
