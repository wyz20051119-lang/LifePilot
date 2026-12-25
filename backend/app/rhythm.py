"""个人生活节奏回顾、设备与状态感知建议、四类琐事服务连接及 `AI` 隐私介入边界控制。"""
from __future__ import annotations

import re
from datetime import datetime, time as dt_time, timedelta, timezone
from typing import Annotated, Any, Literal
from uuid import UUID
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from fastapi import APIRouter, Depends, HTTPException, Response
from psycopg.types.json import Jsonb
from pydantic import BaseModel, ConfigDict, Field, StringConstraints

from .account import authorize
from .database import connect
from .icalendar import calendar_text

router = APIRouter(dependencies=[Depends(authorize)], tags=['rhythm'])

DEFAULT_GUARDRAILS: dict[str, Any] = {
    'authorized_discovery': False,
    'opportunistic_reminders': True,
    'rhythm_rest_advice': True,
    'local_only_privacy': False,
    'reminder_frequency': 'minimal',
    'quiet_hours_start': '22:30',
    'quiet_hours_end': '08:00',
    'daily_focus_goal_minutes': 90,
    'max_daily_load_minutes': 360,
    'target_sleep_time': '23:30',
    'paused_until': None,
    'user_mood_state': 'auto',
}

CAMPUS_ZONE_GROUPS: tuple[tuple[str, tuple[str, ...]], ...] = (
    ('北门生活圈', ('北门', '菜鸟驿站', '快递', '驿站', '打印店', '超市')),
    ('图书馆与教学区', ('图书馆', '教学楼', '自习室', '讲堂', '教务')),
    ('行政与医疗服务区', ('行政楼', '校医院', '财务处', '学生处', '银行')),
    ('实验与运动区', ('实验室', '体育馆', '操场', '球场')),
    ('南门与宿舍区', ('南门', '宿舍', '寝室', '食堂', '快递柜')),
)

PICKUP_CODE_RE = re.compile(
    r'(?:取件码|提取码|取货码|凭码)[：:\s]*([A-Za-z0-9][A-Za-z0-9\-]{2,19})'
    r'|(?<![A-Za-z0-9])(\d{1,3}-\d{1,3}-\d{3,6})(?![A-Za-z0-9])'
)
AMOUNT_RE = re.compile(r'(?:¥|￥|人民币)\s*(\d+(?:\.\d{1,2})?)|(\d+(?:\.\d{1,2})?)\s*元')
MATERIAL_KEYWORDS = ('身份证', '学生证', '校园卡', '成绩单', '报名表', '申请表', '照片', '复印件', '病历', '空腹', '充电器')


def init_rhythm_tables(conn) -> None:
    """初始化单行约束的 `AI` 隐私与介入边界配置表。"""
    conn.execute('''CREATE TABLE IF NOT EXISTS ai_guardrails (
        id SMALLINT PRIMARY KEY DEFAULT 1 CHECK (id = 1),
        data JSONB NOT NULL,
        updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
    )''')


def _valid_tz(tz_name: str) -> ZoneInfo:
    try:
        return ZoneInfo(tz_name)
    except (ZoneInfoNotFoundError, ValueError):
        raise HTTPException(422, '无效时区')


def _parse_iso_utc(raw: str | None) -> datetime | None:
    if not raw or not isinstance(raw, str):
        return None
    try:
        dt = datetime.fromisoformat(raw.replace('Z', '+00:00'))
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return dt.astimezone(timezone.utc)
    except ValueError:
        return None


def _parse_hhmm(value: str, fallback: tuple[int, int]) -> dt_time:
    m = re.fullmatch(r'(\d{1,2}):(\d{2})', (value or '').strip())
    if not m:
        return dt_time(*fallback)
    h, mn = int(m[1]), int(m[2])
    if not (0 <= h <= 23 and 0 <= mn <= 59):
        return dt_time(*fallback)
    return dt_time(h, mn)


def _in_quiet_hours(now_local: datetime, start_str: str, end_str: str) -> bool:
    start_t = _parse_hhmm(start_str, (22, 30))
    end_t = _parse_hhmm(end_str, (8, 0))
    cur_t = now_local.timetz().replace(tzinfo=None)
    if start_t <= end_t:
        return start_t <= cur_t < end_t
    return cur_t >= start_t or cur_t < end_t


def load_guardrails(conn=None) -> dict[str, Any]:
    """读取当前 `AI` 隐私与介入边界设置；表尚未初始化或无记录时合并返回默认配置。"""
    def _read(c) -> dict[str, Any]:
        try:
            row = c.execute('SELECT data FROM ai_guardrails WHERE id = 1').fetchone()
        except Exception:
            return dict(DEFAULT_GUARDRAILS)
        if not row or not isinstance(row.get('data'), dict):
            return dict(DEFAULT_GUARDRAILS)
        return {**DEFAULT_GUARDRAILS, **row['data']}

    if conn is not None:
        return _read(conn)
    try:
        with connect() as c:
            return _read(c)
    except Exception:
        return dict(DEFAULT_GUARDRAILS)


def is_local_only_privacy_enabled() -> bool:
    """检查用户是否开启了纯本地隐私模式；开启后禁止向外部云端模型或第三方接口发送文本与图片。"""
    cfg = load_guardrails()
    return bool(cfg.get('local_only_privacy'))


def infer_service_action(task_data: dict[str, Any]) -> dict[str, Any] | None:
    """识别快递领取、缴费续费、物品归还与预约办理四类高频生活事务，生成一步直达的服务连接动作。"""
    title = str(task_data.get('title') or '').strip()
    location = str(task_data.get('location') or '').strip()
    notes = str(task_data.get('notes') or '').strip()
    evidence = str(task_data.get('evidence') or '').strip()
    tags = task_data.get('tags') or []
    blob = f'{title} {location} {notes} {evidence} {" ".join(str(t) for t in tags)}'
    if not blob.strip():
        return None

    # 1. 快递领取场景：提取取件码、驿站地点与营业时段提示
    if re.search(r'快递|驿站|菜鸟|丰巢|包裹|取件|拿件|寄件', blob):
        code_match = PICKUP_CODE_RE.search(blob)
        pickup_code = (code_match[1] or code_match[2]) if code_match else None
        target_loc = location or ('菜鸟驿站' if '菜鸟' in blob else '快递驿站')
        return {
            'kind': 'parcel',
            'category_label': '快递领取',
            'primary_label': f'复制取件码 {pickup_code}' if pickup_code else '定位驿站顺路取',
            'pickup_code': pickup_code,
            'amount': None,
            'materials': [],
            'map_query': target_loc,
            'venue_hint': '驿站通常 20:30 停止取件，建议下课或回宿舍顺路合并领取',
            'calendar_exportable': Boolean_dl(task_data),
        }

    # 2. 缴费续费场景：提取账单金额与续费类别，减少逾期断网断电风险
    if re.search(r'水费|电费|水电|网费|校园网|宽带|话费|流量|充值|缴费|续费|账单|会员|物业费|房租|团费|学费', blob):
        amt_match = AMOUNT_RE.search(blob)
        amount = (amt_match[1] or amt_match[2]) if amt_match else None
        bill_type = (
            '电费' if '电费' in blob else
            '水电费' if '水电' in blob or '水费' in blob else
            '校园网/宽带' if '网' in blob or '宽带' in blob else
            '话费流量' if '话费' in blob or '流量' in blob else
            '会员订阅' if '会员' in blob else
            '生活缴费'
        )
        return {
            'kind': 'bill',
            'category_label': '缴费续费',
            'primary_label': f'核对账单（¥{amount}）并标记已缴' if amount else f'办理{bill_type}并标记完成',
            'pickup_code': None,
            'amount': f'¥{amount}' if amount else None,
            'materials': [],
            'map_query': location or None,
            'venue_hint': f'{bill_type}建议在截止前完成支付，避免欠费停机或断电',
            'calendar_exportable': Boolean_dl(task_data),
        }

    # 3. 物品归还场景：提取归还场馆与闭馆/计费提示
    if re.search(r'还书|归还|退还|借阅到期|充电宝|借用|器材归还|钥匙归还', blob):
        target_loc = location or ('图书馆' if '书' in blob or '馆' in blob else '')
        return {
            'kind': 'return',
            'category_label': '物品归还',
            'primary_label': f'导航去{target_loc}归还' if target_loc else '核对归还地点',
            'pickup_code': None,
            'amount': None,
            'materials': [],
            'map_query': target_loc or None,
            'venue_hint': '图书馆 22:00 闭馆，建议与教学区日程顺路一并归还' if '图' in target_loc or '书' in blob else '归还前请清点配件完好，避免超时计费',
            'calendar_exportable': Boolean_dl(task_data),
        }

    # 4. 预约办理场景：提取携带材料清单与系统日历连接动作
    if re.search(r'预约|挂号|体检|复查|办证|签证|盖章|证明|报销|政务|银行|面试|机位', blob):
        materials = [kw for kw in MATERIAL_KEYWORDS if kw in blob]
        return {
            'kind': 'appointment',
            'category_label': '预约办理',
            'primary_label': '写入系统日历 (.ics)',
            'pickup_code': None,
            'amount': None,
            'materials': materials,
            'map_query': location or ('校医院' if re.search(r'体检|挂号|复查|医院', blob) else None),
            'venue_hint': f'出发前请核对携带：{"、".join(materials)}' if materials else '建议提前 10 分钟到达办理点签到',
            'calendar_exportable': True,
        }

    return None


def Boolean_dl(task_data: dict[str, Any]) -> bool:
    return bool(task_data.get('deadline'))


def _zone_for_location(location: str) -> str:
    loc = (location or '').strip()
    if not loc:
        return ''
    for zone_name, keywords in CAMPUS_ZONE_GROUPS:
        if any(k in loc for k in keywords):
            return zone_name
    return loc


def _guardrails_status(cfg: dict[str, Any], now_local: datetime) -> dict[str, Any]:
    now_utc = now_local.astimezone(timezone.utc)
    paused_dt = _parse_iso_utc(cfg.get('paused_until'))
    is_paused = bool(paused_dt and paused_dt > now_utc)
    remaining_mins = max(1, int((paused_dt - now_utc).total_seconds() // 60)) if is_paused and paused_dt else 0
    in_quiet = _in_quiet_hours(now_local, cfg.get('quiet_hours_start', '22:30'), cfg.get('quiet_hours_end', '08:00'))
    local_only = bool(cfg.get('local_only_privacy'))

    return {
        'preferences': cfg,
        'is_paused': is_paused,
        'paused_remaining_minutes': remaining_mins,
        'in_quiet_hours': in_quiet,
        'proactive_allowed': (not is_paused) and (not in_quiet) and cfg.get('reminder_frequency') != 'off',
        'privacy_manifest': {
            'storage_scope': '所有待办、日程、课表与偏好仅保存在当前工作空间数据库中，不会后台扫描其他应用。',
            'discovery_boundary': '已开启剪贴板授权发现（仅在你点击读取按钮时执行）' if cfg.get('authorized_discovery') else '剪贴板快捷发现默认关闭，需由你主动授权开启',
            'cloud_inference': '纯本地隐私模式已开启：不向任何外部云端大模型或第三方接口发送数据' if local_only else '按需调用已配置的大模型辅助解析；可随时切换为纯本地隐私模式',
            'override_control': '所有提取结果与排程调整均需你确认后才生效，可随时暂停 AI 主动建议。',
        },
    }


class GuardrailsPatch(BaseModel):
    model_config = ConfigDict(extra='forbid')
    authorized_discovery: bool | None = None
    opportunistic_reminders: bool | None = None
    rhythm_rest_advice: bool | None = None
    local_only_privacy: bool | None = None
    reminder_frequency: Literal['off', 'minimal', 'balanced'] | None = None
    quiet_hours_start: Annotated[str, StringConstraints(pattern=r'^\d{2}:\d{2}$')] | None = None
    quiet_hours_end: Annotated[str, StringConstraints(pattern=r'^\d{2}:\d{2}$')] | None = None
    daily_focus_goal_minutes: int | None = Field(default=None, ge=15, le=600)
    max_daily_load_minutes: int | None = Field(default=None, ge=60, le=960)
    target_sleep_time: Annotated[str, StringConstraints(pattern=r'^\d{2}:\d{2}$')] | None = None
    user_mood_state: Literal['auto', 'energetic', 'normal', 'sleep_deprived', 'overwhelmed', 'procrastinating'] | None = None


class PauseInterventionRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    minutes: int | None = Field(default=None, ge=15, le=1440)
    until_tomorrow_morning: bool = False
    resume: bool = False
    tz_name: str = 'Asia/Shanghai'


class RhythmPulseRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    tz_name: str = 'Asia/Shanghai'
    battery_level: float | None = Field(default=None, ge=0.0, le=1.0)
    battery_charging: bool | None = None
    network_online: bool = True
    continuous_screen_minutes: int = Field(default=0, ge=0, le=1440)
    mood_override: Literal['auto', 'energetic', 'normal', 'sleep_deprived', 'overwhelmed', 'procrastinating'] | None = None


@router.get('/copilot/guardrails')
def get_guardrails(tz_name: str = 'Asia/Shanghai'):
    """查询当前 `AI` 隐私与介入边界设置、暂停剩余时长及数据透明声明。"""
    tz = _valid_tz(tz_name)
    now_local = datetime.now(tz)
    with connect() as conn:
        cfg = load_guardrails(conn)
    return _guardrails_status(cfg, now_local)


@router.patch('/copilot/guardrails')
def update_guardrails(body: GuardrailsPatch, tz_name: str = 'Asia/Shanghai'):
    """按用户选择更新 `AI` 功能开关、提醒频率上限、免打扰时段与个人作息目标。"""
    tz = _valid_tz(tz_name)
    now_local = datetime.now(tz)
    patch = body.model_dump(exclude_unset=True)
    with connect() as conn:
        current = load_guardrails(conn)
        updated = {**current, **patch}
        conn.execute(
            '''INSERT INTO ai_guardrails (id, data, updated_at)
               VALUES (1, %s, now())
               ON CONFLICT (id) DO UPDATE SET data = EXCLUDED.data, updated_at = now()''',
            (Jsonb(updated),),
        )
    return _guardrails_status(updated, now_local)


@router.post('/copilot/guardrails/pause')
def pause_or_resume_ai(body: PauseInterventionRequest):
    """一键暂停或立即恢复 `AI` 主动提醒与状态介入建议。"""
    tz = _valid_tz(body.tz_name)
    now_local = datetime.now(tz)
    if body.resume:
        paused_until = None
    elif body.until_tomorrow_morning:
        tomorrow_8 = datetime.combine(now_local.date() + timedelta(days=1), dt_time(8, 0), tzinfo=tz)
        paused_until = tomorrow_8.astimezone(timezone.utc).isoformat()
    else:
        mins = body.minutes or 120
        paused_until = (now_local + timedelta(minutes=mins)).astimezone(timezone.utc).isoformat()

    with connect() as conn:
        current = load_guardrails(conn)
        updated = {**current, 'paused_until': paused_until}
        conn.execute(
            '''INSERT INTO ai_guardrails (id, data, updated_at)
               VALUES (1, %s, now())
               ON CONFLICT (id) DO UPDATE SET data = EXCLUDED.data, updated_at = now()''',
            (Jsonb(updated),),
        )
    return _guardrails_status(updated, now_local)


def _compute_rhythm_pulse(req: RhythmPulseRequest) -> dict[str, Any]:
    tz = _valid_tz(req.tz_name)
    now_local = datetime.now(tz)
    now_utc = now_local.astimezone(timezone.utc)
    today = now_local.date()
    today_start = datetime.combine(today, dt_time(0, 0), tzinfo=tz)
    today_end = today_start + timedelta(days=1)
    week_start = today_start - timedelta(days=6)

    with connect() as conn:
        cfg = load_guardrails(conn)
        all_tasks = [
            dict(id=str(r['id']), created_at=r['created_at'], **r['data'])
            for r in conn.execute('SELECT id, created_at, data FROM tasks ORDER BY created_at DESC')
        ]
        week_events = list(conn.execute(
            'SELECT id, title, start_at, end_at FROM fixed_events WHERE start_at < %s AND end_at > %s ORDER BY start_at',
            (today_end, week_start),
        ))
        confirmed_row = conn.execute(
            "SELECT data FROM plans WHERE status = 'confirmed' ORDER BY created_at DESC, id DESC LIMIT 1"
        ).fetchone()
        focus_rows = list(conn.execute(
            'SELECT planned_minutes, actual_minutes, started_at, ended_at FROM focus_sessions WHERE ended_at >= %s ORDER BY ended_at DESC',
            (week_start.astimezone(timezone.utc),),
        ))

    if req.mood_override and req.mood_override != 'auto':
        active_mood = req.mood_override
    else:
        active_mood = cfg.get('user_mood_state') or 'auto'

    status_info = _guardrails_status(cfg, now_local)
    confirmed_items = (confirmed_row['data'].get('items') or []) if confirmed_row else []

    pending = [t for t in all_tasks if t.get('status') != 'done']
    postponed = [t for t in pending if t.get('status') == 'postponed']
    overdue = [t for t in pending if (dl := _parse_iso_utc(t.get('deadline'))) and dl < now_utc]

    # 计算今日固定日程负荷、已排任务负荷与接下来空档窗口
    today_events = [ev for ev in week_events if ev['start_at'] < today_end and ev['end_at'] > today_start]
    fixed_minutes_today = sum(
        max(0, int((min(ev['end_at'], today_end) - max(ev['start_at'], today_start)).total_seconds() // 60))
        for ev in today_events
    )
    planned_task_minutes_today = 0
    for item in confirmed_items:
        s = _parse_iso_utc(item.get('start_at'))
        e = _parse_iso_utc(item.get('end_at'))
        if s and e and s < today_end.astimezone(timezone.utc) and e > today_start.astimezone(timezone.utc):
            tid = item.get('task_id')
            if any(t['id'] == tid and t.get('status') != 'done' for t in pending):
                planned_task_minutes_today += max(
                    0,
                    int((min(e, today_end.astimezone(timezone.utc)) - max(s, today_start.astimezone(timezone.utc))).total_seconds() // 60),
                )
    total_today_load = fixed_minutes_today + planned_task_minutes_today
    max_load = int(cfg.get('max_daily_load_minutes') or 360)

    # 计算距离下一场固定日程的空档分钟数
    free_window_mins = 180
    next_event_title = None
    next_event_time = None
    for ev in today_events:
        ev_s = ev['start_at'].astimezone(tz)
        ev_e = ev['end_at'].astimezone(tz)
        if ev_s <= now_local < ev_e:
            free_window_mins = 0
            next_event_title = ev['title']
            next_event_time = f'进行中，{ev_e.strftime("%H:%M")} 结束'
            break
        if ev_s > now_local:
            free_window_mins = max(1, int((ev_s - now_local).total_seconds() // 60))
            next_event_title = ev['title']
            next_event_time = ev_s.strftime('%H:%M')
            break

    # 1. 顺路集中办与适当时机提醒（仅在开启 `opportunistic_reminders` 且未被暂停时主动生成）
    zone_map: dict[str, list[dict[str, Any]]] = {}
    actionable_services: list[dict[str, Any]] = []
    for t in pending:
        svc = infer_service_action(t)
        if svc:
            actionable_services.append({
                'task_id': t['id'],
                'title': t.get('title') or '',
                'location': t.get('location') or svc.get('map_query') or '',
                'deadline': t.get('deadline'),
                'service': svc,
            })
        loc = (t.get('location') or (svc.get('map_query') if svc else '') or '').strip()
        if loc:
            zone = _zone_for_location(loc)
            zone_map.setdefault(zone, []).append(t)

    clusters = [
        {
            'zone': zone,
            'count': len(items),
            'task_ids': [x['id'] for x in items[:5]],
            'titles': [x.get('title') or '' for x in items[:4]],
            'estimated_minutes': sum(int(x.get('duration_minutes') or 15) for x in items),
            'saved_trip_minutes': max(10, (len(items) - 1) * 12),
        }
        for zone, items in zone_map.items()
        if len(items) >= 2
    ]
    clusters.sort(key=lambda c: (-c['count'], c['estimated_minutes']))

    opportunistic_card: dict[str, Any] | None = None
    if cfg.get('opportunistic_reminders') and status_info['proactive_allowed']:
        if clusters:
            top_c = clusters[0]
            fits_now = free_window_mins >= min(30, top_c['estimated_minutes'])
            timing_label = (
                f'当前有 {free_window_mins} 分钟空档，刚好顺路一趟办完'
                if fits_now and next_event_title else
                '当前时段空闲充裕，适合顺路集中处理'
                if fits_now else
                f'建议在「{next_event_title}」结束后顺路集中办理'
            )
            opportunistic_card = {
                'kind': 'errand_batch',
                'headline': f'顺路集中办：{top_c["zone"]}有 {top_c["count"]} 件事可一趟搞定',
                'summary': f'包含「{"」「".join(top_c["titles"][:3])}」，{timing_label}，预计省去约 {top_c["saved_trip_minutes"]} 分钟往返路程。',
                'action_type': 'open_map',
                'action_label': '去地图排顺路路线',
                'task_ids': top_c['task_ids'],
                'explain': {
                    'why': f'检测到 {top_c["count"]} 项未完成事务位于同一生活片区（{top_c["zone"]}），结合当前日程空档触发适当时机提醒。',
                    'data_used': ['未完成任务地点', '今日固定日程空档', f'提醒频率：{cfg.get("reminder_frequency")}'],
                    'control_hint': '不想收到顺路提醒时，可随时暂停 2 小时或在边界设置中关闭「顺路与适当时机提醒」。',
                },
            }
        elif actionable_services:
            first_s = actionable_services[0]
            svc = first_s['service']
            opportunistic_card = {
                'kind': f'service_{svc["kind"]}',
                'headline': f'{svc["category_label"]}提醒：{first_s["title"]}',
                'summary': svc.get('venue_hint') or '已为你提取关键信息，可一键连接对应服务完成处理。',
                'action_type': 'open_task',
                'action_label': svc['primary_label'],
                'task_ids': [first_s['task_id']],
                'service': svc,
                'explain': {
                    'why': f'识别到该待办属于「{svc["category_label"]}」场景，且当前处于非免打扰活跃空档。',
                    'data_used': ['任务文本关键要素', '场馆常规开放规律', '免打扰时段设置'],
                    'control_hint': '所有服务动作均需你点击后执行，系统不会自动代缴或外发消息。',
                },
            }

    # 2. 状态感知、设备信号与适度休息/减负建议
    sleep_t = _parse_hhmm(cfg.get('target_sleep_time', '23:30'), (23, 30))
    cur_t = now_local.timetz().replace(tzinfo=None)
    near_or_past_sleep = (cur_t >= sleep_t) or (cur_t < dt_time(5, 30))
    low_battery_outdoor = (
        req.battery_level is not None
        and req.battery_level <= 0.22
        and req.battery_charging is False
        and any(s['service']['kind'] in ('parcel', 'return', 'appointment') for s in actionable_services)
    )

    device_signals: list[str] = []
    if req.battery_level is not None:
        pct = int(round(req.battery_level * 100))
        device_signals.append(f'电量 {pct}%{"（充电中）" if req.battery_charging else ""}')
    if not req.network_online:
        device_signals.append('当前处于离线网络，已自动使用本地规则引擎')
    if req.continuous_screen_minutes >= 20:
        device_signals.append(f'连续在屏 {req.continuous_screen_minutes} 分钟')
    device_signals.append(f'本地时间 {now_local.strftime("%H:%M")}')

    rhythm_advice_card: dict[str, Any] | None = None
    if cfg.get('rhythm_rest_advice') and (not status_info['is_paused']):
        if active_mood == 'sleep_deprived' or near_or_past_sleep:
            reason_src = '你标记了「睡眠不足」' if active_mood == 'sleep_deprived' else f'当前已接近或超过目标入睡时间（{cfg.get("target_sleep_time")}）'
            rhythm_advice_card = {
                'state_tag': '睡眠与精力保护',
                'tone': 'lavender',
                'headline': '今晚少排一点，留足睡眠恢复精力',
                'suggestion': f'{reason_src}。建议只保留 1 件 15 分钟内能收尾的急事，其余非紧急待办顺延到明天白天，并开启夜间免打扰。',
                'action_type': 'pause_until_morning',
                'action_label': '开启今晚免打扰至明早 08:00',
                'secondary_action': 'open_disruption_lighten',
                'secondary_label': '一键顺延今晚非紧急任务',
                'explain': {
                    'why': f'{reason_src}，继续高负荷排程容易加重次日拖延与疲劳。',
                    'data_used': ['目标入睡时间设置', '用户当前状态选择', '本地时钟时段'],
                    'control_hint': '可在顶部状态栏切换回「状态正常」，或在边界设置修改目标入睡时间。',
                },
            }
        elif low_battery_outdoor:
            pct = int(round((req.battery_level or 0.2) * 100))
            rhythm_advice_card = {
                'state_tag': '终端电量提醒',
                'tone': 'yellow',
                'headline': f'当前设备电量仅 {pct}%，外出办事建议先记下取件码或补电',
                'suggestion': '检测到你还有外出取件/办理类待办且设备未充电，建议先一键复制取件码或充 10 分钟电再出门，避免扫码关机。',
                'action_type': 'open_tasks',
                'action_label': '查看外出待办与取件码',
                'explain': {
                    'why': f'终端电量（{pct}%，未充电）较低，且待办列表中存在需要手机出示凭证的线下事务。',
                    'data_used': ['浏览器终端电池状态（仅本地瞬时读取，不落库）', '外出类待办列表'],
                    'control_hint': '可在边界设置中关闭「状态感知与休息建议」停止读取终端状态。',
                },
            }
        elif req.continuous_screen_minutes >= 50:
            rhythm_advice_card = {
                'state_tag': '连续专注留白',
                'tone': 'mint',
                'headline': f'已连续投入 {req.continuous_screen_minutes} 分钟，起身休息 10 分钟吧',
                'suggestion': '长时间连续盯屏会让后续效率明显下降，建议喝口水、远眺放松，不必把每个空档都塞满。',
                'action_type': 'pause_2h',
                'action_label': '休息一下（暂停提醒 2 小时）',
                'explain': {
                    'why': f'检测到当前会话连续活跃达 {req.continuous_screen_minutes} 分钟，达到阶段性留白阈值（50 分钟）。',
                    'data_used': ['当前会话在屏活跃时长'],
                    'control_hint': '点击暂停后，未来 2 小时内不会再弹出任何主动建议。',
                },
            }
        elif active_mood == 'overwhelmed' or total_today_load > max_load:
            over_by = max(0, total_today_load - max_load)
            rhythm_advice_card = {
                'state_tag': '防止安排过满',
                'tone': 'peach',
                'headline': f'今天日程已排 {total_today_load} 分钟，建议留出呼吸余地',
                'suggestion': (
                    f'今日固定日程（{fixed_minutes_today} 分钟）加待办排程已超出你设定的舒适上限 {over_by} 分钟。'
                    if over_by > 0 else
                    '你标记了「忙碌过满」，不必强求今天全部清零。'
                ) + '建议把低优先级事项挪到明天，每段任务之间保留 15 分钟缓冲。',
                'action_type': 'open_disruption_lighten',
                'action_label': '用一句话减负重排',
                'explain': {
                    'why': f'当日总负荷 {total_today_load} 分钟，对比个人单日舒适上限 {max_load} 分钟触发过载保护。',
                    'data_used': ['今日固定日程时长', '已确认计划时长', f'单日负荷上限（{max_load} 分钟）'],
                    'control_hint': '你可以在边界设置中自由上调或下调单日舒适负荷上限。',
                },
            }
        elif active_mood == 'procrastinating' or len(postponed) >= 2 or len(overdue) >= 2:
            stuck = (postponed + overdue + pending)[0] if (postponed or overdue or pending) else None
            rhythm_advice_card = {
                'state_tag': '温和破除拖延',
                'tone': 'sky',
                'headline': '不想动也没关系，先试一个无压力的 10 分钟小步',
                'suggestion': (
                    f'「{stuck["title"]}」不用一口气做完，先拆出第一个 10 分钟微步骤开个头，做完随时可以停下休息。'
                    if stuck else
                    '挑一件最顺手的小事只做 10 分钟，找回掌控感就好。'
                ),
                'action_type': 'micro_start',
                'action_label': f'只做 10 分钟：{stuck["title"][:12]}' if stuck else '开启 10 分钟微专注',
                'target_task_id': stuck['id'] if stuck else None,
                'target_task_title': stuck.get('title') if stuck else '10 分钟微启动',
                'explain': {
                    'why': '识别到延期/逾期积压或「有点拖延」状态，采用降低启动门槛的微步骤策略代替催促提醒。',
                    'data_used': [f'延期任务数（{len(postponed)}）', f'逾期任务数（{len(overdue)}）', '用户状态标签'],
                    'control_hint': '不希望看到破冰建议时，可一键暂停或切回静默模式。',
                },
            }
        else:
            focus_today = sum(
                int(r['actual_minutes'])
                for r in focus_rows
                if r['ended_at'].astimezone(tz).date() == today
            )
            goal = int(cfg.get('daily_focus_goal_minutes') or 90)
            rem_goal = max(0, goal - focus_today)
            rhythm_advice_card = {
                'state_tag': '节奏平稳',
                'tone': 'mint',
                'headline': (
                    f'今日节奏适中（已排 {total_today_load} / {max_load} 分钟），距专注目标还差 {rem_goal} 分钟'
                    if rem_goal > 0 else
                    f'已达成今日 {goal} 分钟专注目标，记得给自己留出放松时间'
                ),
                'suggestion': (
                    f'接下来在 {next_event_time}「{next_event_title}」前还有 {free_window_mins} 分钟空档，可按自己步调推进 1 件事或适当休息。'
                    if next_event_title and free_window_mins > 0 else
                    '当前没有紧迫冲突，按你舒服的节奏推进即可。'
                ),
                'action_type': 'open_focus',
                'action_label': '开启一段适度专注',
                'explain': {
                    'why': '综合今日日程密度、专注目标进度与设备时段，当前负荷处于舒适区间内。',
                    'data_used': ['今日固定日程', f'每日专注目标（{goal} 分钟）', '近 24 小时专注记录'],
                    'control_hint': '点击右上角「节奏与边界」可随时修改每日目标与提醒边界。',
                },
            }

    # 3. 回顾一段时间（近 7 天）的生活节奏，发现值得调整的问题
    daily_bars: list[dict[str, Any]] = []
    overload_days = 0
    late_night_sessions = 0
    for offset in range(6, -1, -1):
        d = today - timedelta(days=offset)
        d_start = datetime.combine(d, dt_time(0, 0), tzinfo=tz)
        d_end = d_start + timedelta(days=1)
        ev_mins = sum(
            max(0, int((min(ev['end_at'], d_end) - max(ev['start_at'], d_start)).total_seconds() // 60))
            for ev in week_events
            if ev['start_at'] < d_end and ev['end_at'] > d_start
        )
        foc_mins = 0
        for r in focus_rows:
            ended_local = r['ended_at'].astimezone(tz)
            if ended_local.date() == d:
                foc_mins += int(r['actual_minutes'])
                if ended_local.timetz().replace(tzinfo=None) >= sleep_t or ended_local.hour < 5:
                    late_night_sessions += 1
        day_sum = ev_mins + foc_mins
        if day_sum > max_load:
            overload_days += 1
        daily_bars.append({
            'date': d.isoformat(),
            'weekday': ('周一', '周二', '周三', '周四', '周五', '周六', '周日')[d.weekday()],
            'fixed_minutes': ev_mins,
            'focus_minutes': foc_mins,
            'total_minutes': day_sum,
            'overloaded': day_sum > max_load,
        })

    findings: list[dict[str, Any]] = []
    if overload_days >= 2:
        findings.append({
            'issue': f'近 7 天有 {overload_days} 天日程与专注负荷超过 {max_load} 分钟上限',
            'advice': '连续满载容易引发次日疲惫，建议在「生活计划」将任务间缓冲调到 15 分钟以上，每天保留至少 1 小时空白段。',
            'fix_action': 'open_plans',
            'fix_label': '去调整排程缓冲',
        })
    if late_night_sessions >= 1:
        findings.append({
            'issue': f'近 7 天有 {late_night_sessions} 次在目标入睡时间（{cfg.get("target_sleep_time")}）后仍在专注处理事务',
            'advice': '夜间赶工容易压缩睡眠；建议开启排程「避开夜间休息」并把高耗脑任务前置到白天整块空档。',
            'fix_action': 'enable_quiet_protection',
            'fix_label': '核对夜间免打扰边界',
        })
    no_duration_pending = [t for t in pending if not t.get('duration_minutes')]
    if len(postponed) >= 1 or len(overdue) >= 1 or len(no_duration_pending) >= 2:
        findings.append({
            'issue': f'当前有 {len(postponed)} 项延期、{len(overdue)} 项逾期，其中 {len(no_duration_pending)} 项未填预计耗时',
            'advice': '单件任务跨度太大或没填预计耗时最容易引起拖延；建议补上 15–45 分钟预估耗时或拆成 3 个微步骤。',
            'fix_action': 'open_tasks_pending',
            'fix_label': '去整理积压待办',
        })
    if focus_rows:
        avg_plan = sum(r['planned_minutes'] for r in focus_rows) / len(focus_rows)
        avg_act = sum(r['actual_minutes'] for r in focus_rows) / len(focus_rows)
        diff_pct = int(round((avg_act / max(avg_plan, 1.0) - 1.0) * 100))
        if abs(diff_pct) >= 15:
            findings.append({
                'issue': f'近 7 天实测专注耗时平均比预估{"超出" if diff_pct > 0 else "节省"} {abs(diff_pct)}%（实测 {avg_act:.0f} 分钟 / 预估 {avg_plan:.0f} 分钟）',
                'advice': '预估偏紧会让后续日程连环顺延，建议新建同类任务时按实测均值预留时间。' if diff_pct > 0 else '你的实际执行效率高于预期，保持当前节奏即可，无需给自己额外加压。',
                'fix_action': 'open_focus',
                'fix_label': '查看专注统计',
            })
    if not findings:
        findings.append({
            'issue': '近 7 天作息与日程密度整体均衡，未出现明显过载或熬夜赶工',
            'advice': '继续保持「先收集确认、再顺路集中办、留出睡眠边界」的节奏即可。',
            'fix_action': 'open_plans',
            'fix_label': '查看本周计划',
        })

    saved_buffer = int(((confirmed_row['data'].get('metrics') or {}).get('saved_buffer_minutes') or 0)) if confirmed_row else 0
    completed_7d = sum(
        1 for t in all_tasks
        if t.get('status') == 'done' and (c_at := _parse_iso_utc(t.get('completed_at'))) and c_at >= week_start.astimezone(timezone.utc)
    )

    return {
        'guardrails': status_info,
        'active_mood': active_mood,
        'device_signals': device_signals,
        'today_load': {
            'fixed_minutes': fixed_minutes_today,
            'planned_task_minutes': planned_task_minutes_today,
            'total_minutes': total_today_load,
            'max_minutes': max_load,
            'free_window_minutes': free_window_mins,
            'next_event_title': next_event_title,
            'next_event_time': next_event_time,
        },
        'opportunistic_reminder': opportunistic_card,
        'errand_clusters': clusters,
        'actionable_services': actionable_services[:6],
        'rhythm_advice': rhythm_advice_card,
        'period_review': {
            'window_days': 7,
            'completed_7d': completed_7d,
            'focus_sessions_7d': len(focus_rows),
            'total_focus_minutes_7d': sum(int(r['actual_minutes']) for r in focus_rows),
            'saved_buffer_minutes': saved_buffer,
            'overload_days': overload_days,
            'late_night_sessions': late_night_sessions,
            'daily_bars': daily_bars,
            'findings': findings,
        },
    }


@router.get('/copilot/rhythm-pulse')
def get_rhythm_pulse(tz_name: str = 'Asia/Shanghai'):
    """获取结合个人目标、日程空档、顺路事务簇与近 7 天生活节奏回顾的综合状态评估。"""
    return _compute_rhythm_pulse(RhythmPulseRequest(tz_name=tz_name))


@router.post('/copilot/rhythm-pulse')
def post_rhythm_pulse(body: RhythmPulseRequest):
    """结合前端或移动终端上报的瞬时设备状态（电量、网络、连续在屏时长）与心情状态，生成可解释的节奏建议。"""
    return _compute_rhythm_pulse(body)


@router.get('/tasks/{task_id}/calendar.ics')
def export_single_task_ics(task_id: UUID, tz_name: str = 'Asia/Shanghai'):
    """将单条预约办理或带截止时间的任务导出为 `.ics` 日历文件，一键连接系统原生日历提醒。"""
    tz = _valid_tz(tz_name)
    with connect() as conn:
        row = conn.execute('SELECT id, data FROM tasks WHERE id = %s', (task_id,)).fetchone()
    if not row:
        raise HTTPException(404, '任务不存在')
    data = row['data']
    dur = max(15, min(240, int(data.get('duration_minutes') or 30)))
    dl = _parse_iso_utc(data.get('deadline'))
    if dl:
        end_dt = dl.astimezone(tz)
        start_dt = end_dt - timedelta(minutes=dur)
    else:
        now_local = datetime.now(tz).replace(second=0, microsecond=0)
        start_dt = now_local + timedelta(hours=1)
        end_dt = start_dt + timedelta(minutes=dur)
    ics_text = calendar_text([{
        'uid': f'task-{task_id}',
        'title': str(data.get('title') or '拾序待办'),
        'start_at': start_dt.isoformat(),
        'end_at': end_dt.isoformat(),
        'location': data.get('location') or '',
    }])
    return Response(
        ics_text.encode('utf-8'),
        media_type='text/calendar; charset=utf-8',
        headers={'Content-Disposition': 'attachment; filename="lifepilot-task.ics"'},
    )
