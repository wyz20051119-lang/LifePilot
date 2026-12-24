"""Full-workspace DeepSeek Tool-Calling AI Assistant ("拾序 · 小序领航员").

Architectural Inspiration (MIT / Apache-2.0):
- CopilotKit (https://github.com/CopilotKit/CopilotKit): three-layer workspace context,
  executable app actions, client-side UI commands, and inline action receipt pills.
- DeepSeek OpenAI-Compatible Function Calling Agent Loop: multi-round `tools` + `role: "tool"`
  execution reusing the workspace's configured `LLM_API_KEY` / `LLM_BASE_URL` / `LLM_MODEL`.
"""
from __future__ import annotations

import json
import re
from datetime import date, datetime, time as dt_time, timedelta, timezone
from typing import Annotated, Any, Literal
from uuid import UUID, uuid4
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

import httpx
from fastapi import APIRouter
from psycopg.types.json import Jsonb
from pydantic import BaseModel, ConfigDict, Field, StringConstraints, field_validator

from .copilot import _offline_breakdown, daily_insights
from .database import connect
from .llm_extractor import _env, current_llm_model, is_llm_configured
from .planning import current as current_confirmed_plan, lock as planning_lock, propose as propose_plan
from .scheduling import time as parse_iso_utc

router = APIRouter()

WEEKDAY_NAMES = ('星期一', '星期二', '星期三', '星期四', '星期五', '星期六', '星期日')


class AssistantMessage(BaseModel):
    model_config = ConfigDict(extra='forbid')
    role: Literal['user', 'assistant']
    content: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=4000)]


class AssistantChatRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    message: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=4000)]
    history: list[AssistantMessage] = Field(default_factory=list, max_length=16)
    timezone: str = 'Asia/Shanghai'
    current_page: str = 'today'
    today_day: str | None = None

    @field_validator('timezone')
    @classmethod
    def _check_tz(cls, value: str) -> str:
        try:
            ZoneInfo(value)
        except (ZoneInfoNotFoundError, ValueError):
            raise ValueError('无效时区')
        return value


TOOLS_SCHEMA: list[dict[str, Any]] = [
    {
        'type': 'function',
        'function': {
            'name': 'create_task',
            'description': '在拾序工作空间创建一条新任务（自动落库并保留原文溯源）。当用户想记待办、新建任务、安排要做的事时调用。',
            'parameters': {
                'type': 'object',
                'properties': {
                    'title': {'type': 'string', 'description': '简洁清晰的任务名称，1~100字'},
                    'deadline_iso': {'type': 'string', 'description': '可选，带时区的 ISO 8601 截止时间，如 2026-12-07T18:00:00+08:00'},
                    'location': {'type': 'string', 'description': '可选，地点名称，如 图书馆 / 菜鸟驿站 / 教学楼'},
                    'duration_minutes': {'type': 'integer', 'description': '可选，预计耗时（分钟，5~480）'},
                    'priority': {'type': 'string', 'enum': ['low', 'normal', 'high'], 'description': '优先级，默认 normal'},
                    'tags': {'type': 'array', 'items': {'type': 'string'}, 'description': '可选，最多 5 个短标签'},
                    'notes': {'type': 'string', 'description': '可选，备注细节'},
                },
                'required': ['title'],
            },
        },
    },
    {
        'type': 'function',
        'function': {
            'name': 'set_task_status',
            'description': '修改已有任务的完成状态（标记完成 done / 恢复待办 todo / 标记延期 postponed）。',
            'parameters': {
                'type': 'object',
                'properties': {
                    'task_ref': {'type': 'string', 'description': '任务的 UUID 或任务标题关键词'},
                    'status': {'type': 'string', 'enum': ['done', 'todo', 'postponed']},
                },
                'required': ['task_ref', 'status'],
            },
        },
    },
    {
        'type': 'function',
        'function': {
            'name': 'update_task',
            'description': '修改已有任务的名称、截止时间、地点、预计耗时、优先级、标签或备注。',
            'parameters': {
                'type': 'object',
                'properties': {
                    'task_ref': {'type': 'string', 'description': '任务的 UUID 或任务标题关键词'},
                    'title': {'type': 'string'},
                    'deadline_iso': {'type': 'string', 'description': '带时区 ISO 时间；传空字符串表示清除截止时间'},
                    'location': {'type': 'string'},
                    'duration_minutes': {'type': 'integer'},
                    'priority': {'type': 'string', 'enum': ['low', 'normal', 'high']},
                    'tags': {'type': 'array', 'items': {'type': 'string'}},
                    'notes': {'type': 'string'},
                },
                'required': ['task_ref'],
            },
        },
    },
    {
        'type': 'function',
        'function': {
            'name': 'delete_task',
            'description': '删除一条指定的任务。仅在用户明确要求删除某项任务时调用。',
            'parameters': {
                'type': 'object',
                'properties': {
                    'task_ref': {'type': 'string', 'description': '任务的 UUID 或任务标题关键词'},
                },
                'required': ['task_ref'],
            },
        },
    },
    {
        'type': 'function',
        'function': {
            'name': 'create_fixed_event',
            'description': '向周日历添加一条不可移动的固定日程（课程、会议、约定、考试等）。',
            'parameters': {
                'type': 'object',
                'properties': {
                    'title': {'type': 'string', 'description': '日程名称'},
                    'start_iso': {'type': 'string', 'description': '带时区 ISO 开始时间，如 2026-12-08T09:00:00+08:00'},
                    'end_iso': {'type': 'string', 'description': '带时区 ISO 结束时间，必须晚于开始时间'},
                },
                'required': ['title', 'start_iso', 'end_iso'],
            },
        },
    },
    {
        'type': 'function',
        'function': {
            'name': 'generate_schedule_plan',
            'description': '调用拾序时空顺路排程引擎生成双策略（稳妥微调/全面重排）安排方案，可自动确认生效。',
            'parameters': {
                'type': 'object',
                'properties': {
                    'day': {'type': 'string', 'description': '可选，目标日期 YYYY-MM-DD，默认为今天'},
                    'start_hour': {'type': 'integer', 'description': '开始小时 6~22，默认 9'},
                    'end_hour': {'type': 'integer', 'description': '结束小时 10~23，默认 22'},
                    'buffer_minutes': {'type': 'integer', 'description': '跨地点缓冲分钟数 0~60，默认 10'},
                    'auto_confirm': {'type': 'boolean', 'description': '是否直接确认生效到今日时间线，默认 false（生成待核对方案）'},
                },
            },
        },
    },
    {
        'type': 'function',
        'function': {
            'name': 'breakdown_task',
            'description': '把一条大任务拆解为 3~5 个低阻力微步骤清单并保存到任务详情中。',
            'parameters': {
                'type': 'object',
                'properties': {
                    'task_ref': {'type': 'string', 'description': '任务的 UUID 或任务标题关键词'},
                },
                'required': ['task_ref'],
            },
        },
    },
    {
        'type': 'function',
        'function': {
            'name': 'start_focus_timer',
            'description': '立即在界面拉起沉浸番茄专注计时器（灵动岛计时）。',
            'parameters': {
                'type': 'object',
                'properties': {
                    'task_ref': {'type': 'string', 'description': '可选，要专注的任务 UUID 或标题关键词'},
                    'title': {'type': 'string', 'description': '可选，自定义专注主题名称'},
                    'minutes': {'type': 'integer', 'description': '专注时长（分钟，5~120），默认 25'},
                },
            },
        },
    },
    {
        'type': 'function',
        'function': {
            'name': 'open_workspace_view',
            'description': '帮用户打开指定页面或 AI 工具弹窗（如周日历、信息收集箱、生活计划、每日复盘、突发重排、语音助手、拍课表、快速新增）。',
            'parameters': {
                'type': 'object',
                'properties': {
                    'target': {
                        'type': 'string',
                        'enum': ['today', 'inbox', 'tasks', 'calendar', 'plans', 'profile', 'insights', 'disruption', 'voice', 'timetable', 'quick_add'],
                    },
                },
                'required': ['target'],
            },
        },
    },
    {
        'type': 'function',
        'function': {
            'name': 'get_daily_insights',
            'description': '查询今日与本周的完成率、专注时长与延期风险数据，用于给用户做复盘或状态汇报。',
            'parameters': {'type': 'object', 'properties': {}},
        },
    },
]


def _fmt_local(iso_val: str | None, tz: ZoneInfo) -> str | None:
    if not iso_val:
        return None
    try:
        dt = datetime.fromisoformat(str(iso_val).replace('Z', '+00:00')).astimezone(tz)
        return dt.strftime('%Y-%m-%d %H:%M')
    except Exception:
        return str(iso_val)


def _find_task(conn, ref: str):
    cleaned = (ref or '').strip()
    if not cleaned:
        return None
    try:
        uid = UUID(cleaned)
        row = conn.execute('SELECT * FROM tasks WHERE id=%s', (uid,)).fetchone()
        if row:
            return row
    except ValueError:
        pass
    rows = conn.execute('SELECT * FROM tasks ORDER BY created_at DESC').fetchall()
    lower = cleaned.lower()
    for r in rows:
        if (r['data'].get('title') or '').strip().lower() == lower:
            return r
    for r in rows:
        if lower in (r['data'].get('title') or '').strip().lower():
            return r
    return None


def _build_workspace_snapshot(conn, tz: ZoneInfo, today_day: str | None) -> str:
    now_local = datetime.now(tz)
    target_day = today_day or now_local.date().isoformat()
    tasks = conn.execute('SELECT id, data, created_at FROM tasks ORDER BY created_at DESC LIMIT 35').fetchall()
    events = conn.execute(
        'SELECT id, title, start_at, end_at FROM fixed_events WHERE end_at >= %s ORDER BY start_at ASC LIMIT 20',
        (now_local.astimezone(timezone.utc) - timedelta(days=1),),
    ).fetchall()
    confirmed = current_confirmed_plan(conn)

    pending_lines = []
    done_today = 0
    overdue_count = 0
    for row in tasks:
        d = row['data']
        status = d.get('status', 'todo')
        if status == 'done':
            comp = _fmt_local(d.get('completed_at'), tz) or ''
            if comp.startswith(target_day):
                done_today += 1
            continue
        dl_local = _fmt_local(d.get('deadline'), tz)
        is_overdue = False
        if d.get('deadline'):
            try:
                if datetime.fromisoformat(d['deadline'].replace('Z', '+00:00')) < datetime.now(timezone.utc):
                    is_overdue = True
                    overdue_count += 1
            except Exception:
                pass
        tags = ','.join(d.get('tags') or [])
        loc = d.get('location')
        dur = d.get('duration_minutes')
        pending_lines.append(
            f"- [{row['id']}] {d.get('title')} | 状态:{status} | 优先级:{d.get('priority','normal')}"
            f"{' | 已逾期' if is_overdue else ''}"
            f"{f' | 截止:{dl_local}' if dl_local else ''}"
            f"{f' | 地点:{loc}' if loc else ''}"
            f"{f' | 耗时:{dur}分' if dur else ''}"
            f"{f' | 标签:{tags}' if tags else ''}"
        )

    event_lines = [
        f"- [{ev['id']}] {ev['title']} ({ev['start_at'].astimezone(tz).strftime('%m-%d %H:%M')}~{ev['end_at'].astimezone(tz).strftime('%H:%M')})"
        for ev in events
    ]

    plan_summary = '暂无已确认排程'
    if confirmed:
        items = confirmed['data'].get('items') or []
        plan_summary = f"已有已确认方案（含 {len(items)} 项安排）"

    return (
        f"当前本地时间：{now_local.strftime('%Y-%m-%d %H:%M')} {WEEKDAY_NAMES[now_local.weekday()]}（时区 {tz.key}，当前查看日期 {target_day}）\n"
        f"工作空间统计：待办 {len(pending_lines)} 件，今日已完成 {done_today} 件，逾期 {overdue_count} 件；{plan_summary}\n"
        f"待办任务清单：\n" + ('\n'.join(pending_lines[:22]) if pending_lines else '（暂无待办任务）') + "\n"
        f"近期固定日程：\n" + ('\n'.join(event_lines[:15]) if event_lines else '（暂无固定日程）')
    )


def _execute_tool(
    name: str,
    args: dict[str, Any],
    tz: ZoneInfo,
    today_day: str | None,
    actions_executed: list[dict[str, Any]],
    client_commands: list[dict[str, Any]],
) -> tuple[dict[str, Any], bool]:
    mutated = False
    try:
        if name == 'create_task':
            title = str(args.get('title') or '').strip()[:200]
            if not title:
                return {'ok': False, 'error': '缺少任务名称'}, False
            deadline_iso = args.get('deadline_iso')
            if deadline_iso:
                dt = datetime.fromisoformat(str(deadline_iso).replace('Z', '+00:00'))
                if dt.tzinfo is None:
                    dt = dt.replace(tzinfo=tz)
                deadline_iso = dt.astimezone(timezone.utc).isoformat()
            else:
                deadline_iso = None
            location = str(args.get('location') or '').strip()[:200] or None
            dur_raw = args.get('duration_minutes')
            duration_minutes = max(1, min(1440, int(dur_raw))) if dur_raw is not None else None
            priority = args.get('priority') if args.get('priority') in ('low', 'normal', 'high') else 'normal'
            tags = [str(t).strip()[:20] for t in (args.get('tags') or []) if str(t).strip()][:5]
            notes = str(args.get('notes') or '').strip()[:4000]
            fields = {
                'title': title,
                'deadline': deadline_iso,
                'location': location,
                'duration_minutes': duration_minutes,
                'priority': priority,
                'tags': tags,
                'notes': notes,
            }
            source_id = uuid4()
            task_id = uuid4()
            with connect() as conn:
                candidate = dict(**fields, evidence=title, original_time_expression=None, confidence=1.0, uncertainties=[], manual_fields=fields)
                conn.execute(
                    'INSERT INTO sources(id,text,timezone,candidates,extractor) VALUES(%s,%s,%s,%s,%s)',
                    (source_id, f'[小序AI创建] {title}', tz.key, Jsonb([candidate]), 'deepseek-assistant-v1'),
                )
                data = dict(**fields, status='todo', evidence=title, original_time_expression=None, completed_at=None)
                conn.execute(
                    'INSERT INTO tasks(id,source_id,candidate_index,data) VALUES(%s,%s,0,%s)',
                    (task_id, source_id, Jsonb(data)),
                )
            mutated = True
            actions_executed.append({'tool': name, 'status': 'ok', 'label': f'已创建任务：{title}', 'target_id': str(task_id), 'target_type': 'task'})
            return {'ok': True, 'task_id': str(task_id), 'title': title, 'deadline': _fmt_local(deadline_iso, tz), 'location': location, 'duration_minutes': duration_minutes, 'priority': priority}, mutated

        if name == 'set_task_status':
            status = args.get('status')
            if status not in ('done', 'todo', 'postponed'):
                return {'ok': False, 'error': '无效状态'}, False
            with connect() as conn:
                row = _find_task(conn, str(args.get('task_ref') or ''))
                if not row:
                    return {'ok': False, 'error': '未找到匹配任务'}, False
                changes: dict[str, Any] = {'status': status}
                if status == 'done':
                    changes['completed_at'] = datetime.now(timezone.utc).isoformat()
                else:
                    changes['completed_at'] = None
                conn.execute('UPDATE tasks SET data=data || %s WHERE id=%s', (Jsonb(changes), row['id']))
                title = row['data'].get('title', '')
            mutated = True
            zh = {'done': '已完成', 'todo': '已恢复待办', 'postponed': '已延期'}[status]
            actions_executed.append({'tool': name, 'status': 'ok', 'label': f'{zh}：{title}', 'target_id': str(row['id']), 'target_type': 'task'})
            return {'ok': True, 'task_id': str(row['id']), 'title': title, 'status': status}, mutated

        if name == 'update_task':
            with connect() as conn:
                row = _find_task(conn, str(args.get('task_ref') or ''))
                if not row:
                    return {'ok': False, 'error': '未找到匹配任务'}, False
                patch: dict[str, Any] = {}
                if args.get('title'):
                    patch['title'] = str(args['title']).strip()[:200]
                if 'deadline_iso' in args:
                    raw_dl = args['deadline_iso']
                    if not raw_dl:
                        patch['deadline'] = None
                    else:
                        dt = datetime.fromisoformat(str(raw_dl).replace('Z', '+00:00'))
                        if dt.tzinfo is None:
                            dt = dt.replace(tzinfo=tz)
                        patch['deadline'] = dt.astimezone(timezone.utc).isoformat()
                if 'location' in args:
                    patch['location'] = str(args['location'] or '').strip()[:200] or None
                if 'duration_minutes' in args and args['duration_minutes'] is not None:
                    patch['duration_minutes'] = max(1, min(1440, int(args['duration_minutes'])))
                if args.get('priority') in ('low', 'normal', 'high'):
                    patch['priority'] = args['priority']
                if isinstance(args.get('tags'), list):
                    patch['tags'] = [str(t).strip()[:20] for t in args['tags'] if str(t).strip()][:5]
                if 'notes' in args and args['notes'] is not None:
                    patch['notes'] = str(args['notes']).strip()[:4000]
                if not patch:
                    return {'ok': False, 'error': '未提供修改字段'}, False
                conn.execute('UPDATE tasks SET data=data || %s WHERE id=%s', (Jsonb(patch), row['id']))
                title = patch.get('title') or row['data'].get('title', '')
            mutated = True
            actions_executed.append({'tool': name, 'status': 'ok', 'label': f'已更新任务：{title}', 'target_id': str(row['id']), 'target_type': 'task'})
            return {'ok': True, 'task_id': str(row['id']), 'title': title, 'updated': list(patch.keys())}, mutated

        if name == 'delete_task':
            with connect() as conn:
                row = _find_task(conn, str(args.get('task_ref') or ''))
                if not row:
                    return {'ok': False, 'error': '未找到匹配任务'}, False
                title = row['data'].get('title', '')
                conn.execute('DELETE FROM tasks WHERE id=%s', (row['id'],))
            mutated = True
            actions_executed.append({'tool': name, 'status': 'ok', 'label': f'已删除任务：{title}', 'target_id': str(row['id']), 'target_type': 'task'})
            return {'ok': True, 'deleted_title': title}, mutated

        if name == 'create_fixed_event':
            title = str(args.get('title') or '').strip()[:200]
            start_dt = datetime.fromisoformat(str(args.get('start_iso') or '').replace('Z', '+00:00'))
            end_dt = datetime.fromisoformat(str(args.get('end_iso') or '').replace('Z', '+00:00'))
            if start_dt.tzinfo is None:
                start_dt = start_dt.replace(tzinfo=tz)
            if end_dt.tzinfo is None:
                end_dt = end_dt.replace(tzinfo=tz)
            if not title or end_dt <= start_dt:
                return {'ok': False, 'error': '日程名称或时间范围无效'}, False
            start_utc = start_dt.astimezone(timezone.utc)
            end_utc = end_dt.astimezone(timezone.utc)
            event_id = uuid4()
            with connect() as conn:
                planning_lock(conn)
                overlap = conn.execute(
                    'SELECT title FROM fixed_events WHERE start_at < %s AND end_at > %s LIMIT 1',
                    (end_utc, start_utc),
                ).fetchone()
                if overlap:
                    return {'ok': False, 'error': f"与现有固定日程「{overlap['title']}」时间冲突"}, False
                conn.execute(
                    'INSERT INTO fixed_events(id,title,start_at,end_at) VALUES(%s,%s,%s,%s)',
                    (event_id, title, start_utc, end_utc),
                )
            mutated = True
            actions_executed.append({'tool': name, 'status': 'ok', 'label': f"已写入日程：{title}（{start_dt.astimezone(tz).strftime('%H:%M')}~{end_dt.astimezone(tz).strftime('%H:%M')}）", 'target_id': str(event_id), 'target_type': 'event'})
            return {'ok': True, 'event_id': str(event_id), 'title': title}, mutated

        if name == 'generate_schedule_plan':
            day_str = str(args.get('day') or today_day or datetime.now(tz).date().isoformat())
            target_d = date.fromisoformat(day_str)
            start_h = max(6, min(22, int(args.get('start_hour') or 9)))
            end_h = max(start_h + 1, min(23, int(args.get('end_hour') or 22)))
            buffer_m = max(0, min(60, int(args.get('buffer_minutes') if args.get('buffer_minutes') is not None else 10)))
            auto_confirm = bool(args.get('auto_confirm', False))
            win_start = datetime.combine(target_d, dt_time(start_h, 0), tzinfo=tz).astimezone(timezone.utc)
            win_end = datetime.combine(target_d, dt_time(end_h, 0), tzinfo=tz).astimezone(timezone.utc)
            with connect() as conn:
                planning_lock(conn)
                base = current_confirmed_plan(conn)
                proposal = propose_plan(
                    conn,
                    {
                        'start_at': win_start.isoformat(),
                        'end_at': win_end.isoformat(),
                        'buffer_minutes': buffer_m,
                        'respect_rest_hours': True,
                        'timezone': tz.key,
                    },
                    base,
                )
                scheduled_cnt = len(proposal['items'])
                unscheduled_cnt = len(proposal['unscheduled'])
                if auto_confirm:
                    conn.execute("UPDATE plans SET status='superseded' WHERE status='confirmed'")
                    conn.execute("UPDATE plans SET status='confirmed' WHERE id=%s", (proposal['id'],))
            mutated = True
            if auto_confirm:
                actions_executed.append({'tool': name, 'status': 'ok', 'label': f'已确认今日排程：安排 {scheduled_cnt} 项', 'target_id': proposal['id'], 'target_type': 'plan'})
            else:
                actions_executed.append({'tool': name, 'status': 'ok', 'label': f'已生成排程方案：安排 {scheduled_cnt} 项（待核对）', 'target_id': proposal['id'], 'target_type': 'plan'})
                client_commands.append({'type': 'navigate', 'page': 'plans'})
            return {'ok': True, 'plan_id': proposal['id'], 'scheduled_count': scheduled_cnt, 'unscheduled_count': unscheduled_cnt, 'confirmed': auto_confirm}, mutated

        if name == 'breakdown_task':
            with connect() as conn:
                row = _find_task(conn, str(args.get('task_ref') or ''))
                if not row:
                    return {'ok': False, 'error': '未找到匹配任务'}, False
                data = row['data']
                steps = _offline_breakdown(data.get('title', '任务'), data.get('duration_minutes'), data.get('notes', '') or '')
                conn.execute('UPDATE tasks SET data=data || %s WHERE id=%s', (Jsonb({'subtasks': steps}), row['id']))
                title = data.get('title', '')
            mutated = True
            actions_executed.append({'tool': name, 'status': 'ok', 'label': f'已拆解 {len(steps)} 个微步骤：{title}', 'target_id': str(row['id']), 'target_type': 'task'})
            return {'ok': True, 'title': title, 'subtasks': [s['title'] for s in steps]}, mutated

        if name == 'start_focus_timer':
            task_id = None
            title = str(args.get('title') or '').strip()
            minutes = max(5, min(120, int(args.get('minutes') or 25)))
            if args.get('task_ref'):
                with connect() as conn:
                    row = _find_task(conn, str(args['task_ref']))
                    if row:
                        task_id = str(row['id'])
                        title = title or row['data'].get('title', '沉浸专注')
                        if not args.get('minutes') and row['data'].get('duration_minutes'):
                            minutes = max(5, min(120, int(row['data']['duration_minutes'])))
            title = title or '沉浸专注'
            client_commands.append({'type': 'start_focus', 'task_id': task_id, 'title': title, 'planned_minutes': minutes})
            actions_executed.append({'tool': name, 'status': 'ok', 'label': f'启动专注：{title}（{minutes} 分钟）', 'target_id': task_id or '', 'target_type': 'focus'})
            return {'ok': True, 'title': title, 'minutes': minutes}, False

        if name == 'open_workspace_view':
            target = str(args.get('target') or 'today')
            label_map = {
                'today': '今日总览', 'inbox': '信息收集箱', 'tasks': '我的任务',
                'calendar': '周日历', 'plans': '生活计划', 'map': '地图规划', 'profile': '个人中心',
                'insights': '每日复盘', 'disruption': '突发重排工作台',
                'voice': '语音助手', 'timetable': '拍课表导入', 'quick_add': '快速新增任务',
            }
            if target in ('insights', 'disruption', 'voice', 'timetable', 'quick_add'):
                client_commands.append({'type': 'open_tool', 'tool': target})
            else:
                client_commands.append({'type': 'navigate', 'page': target})
            actions_executed.append({'tool': name, 'status': 'ok', 'label': f'打开{label_map.get(target, target)}', 'target_id': target, 'target_type': 'view'})
            return {'ok': True, 'opened': target}, False

        if name == 'get_daily_insights':
            summary = daily_insights(tz.key)
            actions_executed.append({'tool': name, 'status': 'ok', 'label': '已汇总今日复盘数据', 'target_id': 'insights', 'target_type': 'insights'})
            return {'ok': True, 'insights': summary}, False

        return {'ok': False, 'error': f'未知工具：{name}'}, False
    except Exception as exc:
        return {'ok': False, 'error': str(exc)}, mutated


_ASSISTANT_HTTP_CLIENT: httpx.Client | None = None


def _call_deepseek_with_tools(messages: list[dict[str, Any]]) -> dict[str, Any] | None:
    global _ASSISTANT_HTTP_CLIENT
    if not is_llm_configured():
        return None
    base_url = _env('LLM_BASE_URL').rstrip('/')
    endpoint = base_url if base_url.endswith('/chat/completions') else f'{base_url}/chat/completions'
    api_key = _env('LLM_API_KEY')
    model = _env('LLM_MODEL')
    timeout = float(_env('LLM_TIMEOUT_SECONDS') or '25')
    payload = {
        'model': model,
        'temperature': 0.35,
        'max_tokens': 1100,
        'messages': messages,
        'tools': TOOLS_SCHEMA,
        'tool_choice': 'auto',
    }
    try:
        if _ASSISTANT_HTTP_CLIENT is None or _ASSISTANT_HTTP_CLIENT.is_closed:
            _ASSISTANT_HTTP_CLIENT = httpx.Client(timeout=30.0)
        resp = _ASSISTANT_HTTP_CLIENT.post(
            endpoint,
            headers={'Authorization': f'Bearer {api_key}', 'Content-Type': 'application/json'},
            json=payload,
            timeout=timeout,
        )
        resp.raise_for_status()
        return resp.json()
    except Exception:
        return None


def _local_fallback_reply(
    user_msg: str,
    tz: ZoneInfo,
    today_day: str | None,
    actions_executed: list[dict[str, Any]],
    client_commands: list[dict[str, Any]],
) -> tuple[str, bool]:
    from .copilot import recommend_next_action
    from .parser import extract as extract_candidates

    text = user_msg.strip()
    mutated = False

    # 1. Smart Next-Action Advisor ("我现在最该做什么")
    if any(k in text for k in ('最该做', '下一步', '现在做什么', '先做什么', '推荐任务', '决策')):
        rec = recommend_next_action(tz.key)
        primary = rec.get('primary')
        if primary:
            return (
                f"{rec['free_window_label']}。\n"
                f"最推荐立刻推进：**{primary['title']}**（{primary['reason']}）。\n"
                f"你可以直接对我说「开启 {primary['recommended_focus_minutes']} 分钟专注」马上开干！"
            ), False
        return f"{rec['free_window_label']}，目前没有积压待办，可以安心休息或记一条新想法～", False

    # 2. Map / Route navigation
    if any(k in text for k in ('地图', '路线', '顺路导航', '定位')):
        _execute_tool('open_workspace_view', {'target': 'map'}, tz, today_day, actions_executed, client_commands)
        return '马上带你打开「地图规划」，可以直接查看当前定位并一键计算多任务最高效率顺路路线！', False

    # 3. Disruption / reschedule
    if any(k in text for k in ('突发', '临时有事', '改期', '推迟', '延后')):
        _execute_tool('open_workspace_view', {'target': 'disruption'}, tz, today_day, actions_executed, client_commands)
        return '已为你打开「突发变动重排」工作台，直接说一声哪里变动了就能自动生成双策略重排方案！', False

    # 4. Daily Summary / Review / Insights (MUST check BEFORE create-task keywords!)
    if any(k in text for k in ('总结', '复盘', '统计', '汇报', '重点', '安排建议')):
        res, _ = _execute_tool('get_daily_insights', {}, tz, today_day, actions_executed, client_commands)
        ins = res.get('insights') or {}
        brief = ins.get('daily_brief') or {}
        weekly = ins.get('weekly_review') or {}
        headline = brief.get('headline') or f"当前共有 {weekly.get('pending_count', 0)} 项待办"
        advice = brief.get('advice') or ''
        return (
            f"{headline}。\n"
            f"近 7 天已完成 **{weekly.get('completed_7d', 0)}** 项任务、累计专注 **{weekly.get('total_focus_minutes', 0)}** 分钟。\n"
            f"{advice}"
        ).strip(), False

    # 5. Focus timer
    if any(k in text for k in ('专注', '番茄', '计时')):
        m = re.search(r'(\d+)\s*分钟', text)
        mins = int(m.group(1)) if m else 25
        _execute_tool('start_focus_timer', {'minutes': mins}, tz, today_day, actions_executed, client_commands)
        return f'好嘞！已经为你拉起 {mins} 分钟沉浸专注计时，先把手机放远一点，冲！', False

    # 6. Generate daily schedule plan
    if any(k in text for k in ('排程', '规划', '安排今天', '生成计划', '时间线')):
        res, mutated = _execute_tool('generate_schedule_plan', {'auto_confirm': False}, tz, today_day, actions_executed, client_commands)
        return f"已经帮你生成一份时空顺路排程方案（安排 {res.get('scheduled_count', 0)} 项），带你去「生活计划」核对一下！", mutated

    # 7. Calendar / Timetable
    if any(k in text for k in ('日历', '课表')):
        target = 'timetable' if any(k in text for k in ('拍', '导入', '识别')) else 'calendar'
        _execute_tool('open_workspace_view', {'target': target}, tz, today_day, actions_executed, client_commands)
        return '已为你打开课表导入工作台（支持 2D OCR 与 .ics / .csv / WakeUp 文件精准导入）！' if target == 'timetable' else '马上带你去看周日历安排！', False

    # 8. Smart natural-language task creation (uses parser.py to extract deadline/location/duration/priority!)
    if any(k in text for k in ('新建', '添加任务', '记一条', '帮我记', '创建任务', '新增')):
        cleaned = re.sub(r'^(帮我|请)?(新建|添加|记一条|记住|创建|新增)(一条|一个)?(任务|待办)?[：:，,\s]*', '', text).strip()
        if cleaned:
            parsed_cands = extract_candidates(cleaned, datetime.now(tz), tz.key)
            cand = parsed_cands[0] if parsed_cands else {}
            args: dict[str, Any] = {'title': cand.get('title') or cleaned}
            if cand.get('deadline'):
                args['deadline'] = cand['deadline']
            if cand.get('location'):
                args['location'] = cand['location']
            if cand.get('duration_minutes'):
                args['duration_minutes'] = cand['duration_minutes']
            if cand.get('priority'):
                args['priority'] = cand['priority']
            if cand.get('tags'):
                args['tags'] = cand['tags']
            _, mutated = _execute_tool('create_task', args, tz, today_day, actions_executed, client_commands)
            meta = ' · '.join(p for p in [
                f"地点：{args['location']}" if args.get('location') else '',
                f"预计 {args['duration_minutes']} 分钟" if args.get('duration_minutes') else '',
            ] if p)
            return f"已智能解析并记下任务「{args['title']}」{f'（{meta}）' if meta else ''}！随时可以让我顺便帮你排进今天的时间线。", mutated

    return '收到！当前已连接到拾序智能工作台。你可以直接对我说「我现在最该做什么」「帮我记一条明晚18点去南教交报告」「打开地图规划」或「开启 25 分钟专注」。', False


@router.post('/assistant/chat')
def assistant_chat(body: AssistantChatRequest):
    tz = ZoneInfo(body.timezone)
    actions_executed: list[dict[str, Any]] = []
    client_commands: list[dict[str, Any]] = []
    workspace_mutated = False

    with connect() as conn:
        snapshot = _build_workspace_snapshot(conn, tz, body.today_day)

    system_prompt = (
        '你是「拾序 LifePilot」的专属元气领航 AI——「小序」（由 DeepSeek 驱动）。\n'
        '你的定位：直接驻留在用户总览页的全站智能管家，既懂时间管理又能通过工具直接操作整个应用。\n'
        '风格要求：简洁、清晰、温和带一点元气幽默，用中文回复，控制在 2~5 句话或短条目内，不要堆砌冗长客套。\n'
        '工具调用原则：\n'
        '1. 用户明确要创建/修改/完成/删除任务、添加日程、生成排程、拆解步骤、启动专注或跳转页面时，主动调用对应工具完成，不要只给口头建议。\n'
        '2. 推断时间时严格以“当前本地时间”为基准，构造带时区偏移（如 +08:00）的 ISO 8601 字符串。\n'
        '3. 用户只是询问建议或复盘今天状态时，结合下方实时工作空间数据给出精准、有行动力的建议。\n'
        '4. 绝不编造不存在的任务 ID 或日程；如涉及删除且找不到明确目标，先向用户确认。\n\n'
        f'【实时工作空间上下文】\n{snapshot}'
    )

    messages: list[dict[str, Any]] = [{'role': 'system', 'content': system_prompt}]
    for item in body.history[-10:]:
        messages.append({'role': item.role, 'content': item.content})
    messages.append({'role': 'user', 'content': body.message})

    reply_text = ''
    engine = 'local-rules-v1'
    used_model = current_llm_model() or 'rules-fallback'

    if is_llm_configured():
        for _round in range(3):
            raw = _call_deepseek_with_tools(messages)
            if not raw or not raw.get('choices'):
                break
            engine = 'deepseek-tools-v1'
            msg = raw['choices'][0].get('message') or {}
            tool_calls = msg.get('tool_calls') or []
            assistant_turn: dict[str, Any] = {'role': 'assistant', 'content': msg.get('content') or ''}
            if msg.get('reasoning_content') is not None:
                assistant_turn['reasoning_content'] = msg['reasoning_content']
            if tool_calls:
                assistant_turn['tool_calls'] = tool_calls
                messages.append(assistant_turn)
                for tc in tool_calls[:5]:
                    fn = tc.get('function') or {}
                    fn_name = fn.get('name') or ''
                    try:
                        fn_args = json.loads(fn.get('arguments') or '{}')
                        if not isinstance(fn_args, dict):
                            fn_args = {}
                    except json.JSONDecodeError:
                        fn_args = {}
                    tool_result, mutated = _execute_tool(
                        fn_name, fn_args, tz, body.today_day, actions_executed, client_commands
                    )
                    if mutated:
                        workspace_mutated = True
                    messages.append({
                        'role': 'tool',
                        'tool_call_id': tc.get('id') or f'call_{uuid4().hex[:8]}',
                        'content': json.dumps(tool_result, ensure_ascii=False),
                    })
                continue
            reply_text = (msg.get('content') or '').strip()
            break

    if not reply_text:
        if actions_executed:
            reply_text = '搞定！已经帮你执行：' + '；'.join(a['label'] for a in actions_executed) + '。'
        else:
            reply_text, mutated = _local_fallback_reply(
                body.message, tz, body.today_day, actions_executed, client_commands
            )
            if mutated:
                workspace_mutated = True

    suggestions = (
        ['顺便规划今天的时间线', '把最急的任务拉去专注 25 分钟', '帮我看看今天复盘数据']
        if not actions_executed
        else ['再帮我排一下今天日程', '开启 25 分钟沉浸专注', '查看全部待办任务']
    )

    return {
        'reply': reply_text,
        'engine': engine,
        'model': used_model,
        'actions_executed': actions_executed,
        'client_commands': client_commands,
        'suggestions': suggestions,
        'workspace_mutated': workspace_mutated,
    }
