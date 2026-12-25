"""固定日程管理、排程方案生成与双策略确认（保留原安排与全局重排）及 `.ics` 日历导出接口。"""
import hashlib
import json
from datetime import datetime, timedelta, timezone
from uuid import UUID, uuid4

from fastapi import APIRouter, Header, HTTPException, Response
from psycopg.types.json import Jsonb
from pydantic import AwareDatetime, BaseModel, ConfigDict, Field, StringConstraints, ValidationError, field_validator, model_validator
from typing import Annotated, Literal

from zoneinfo import ZoneInfo, ZoneInfoNotFoundError
from .database import connect
from .scheduling import build_plan, time
from .icalendar import calendar_text

router = APIRouter()
PLANNING_LOCK = 717240


class ConfirmChoice(BaseModel):
    model_config = ConfigDict(extra='forbid')
    option: Literal['stable', 'rebuild'] = 'stable'


class Window(BaseModel):
    model_config = ConfigDict(extra='forbid')
    start_at: AwareDatetime
    end_at: AwareDatetime
    buffer_minutes: int = Field(default=10, ge=0, le=120, strict=True)
    respect_rest_hours: bool = True
    timezone: str | None = None

    @field_validator('timezone')
    @classmethod
    def valid_timezone(cls, value):
        if value is None:
            return None
        try:
            ZoneInfo(value)
        except (ZoneInfoNotFoundError, ValueError):
            raise ValueError('无效时区')
        return value

    @model_validator(mode='after')
    def valid_range(self):
        if not timedelta() < self.end_at - self.start_at <= timedelta(days=7):
            raise ValueError('时间区间须大于零且不超过7天')
        return self


class EventInput(BaseModel):
    model_config = ConfigDict(extra='forbid')
    title: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=200)]
    start_at: AwareDatetime
    end_at: AwareDatetime

    @model_validator(mode='after')
    def valid_range(self):
        if self.end_at <= self.start_at:
            raise ValueError('结束时间必须晚于开始时间')
        return self


class EventPatch(BaseModel):
    model_config = ConfigDict(extra='forbid')
    title: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=200)] | None = None
    start_at: AwareDatetime | None = None
    end_at: AwareDatetime | None = None

    @field_validator('title', 'start_at', 'end_at', mode='before')
    @classmethod
    def required_fields(cls, value):
        if value is None:
            raise ValueError('日程字段不可为空')
        return value


def lock(conn):
    """获取当前事务级 `PostgreSQL` 咨询锁，串行化固定日程修改与排程状态切换。"""
    conn.execute('SELECT pg_advisory_xact_lock(%s)', (PLANNING_LOCK,))


def snapshot(conn, settings):
    """加共享锁读取待排任务与区间内固定日程并计算 `SHA-256` 摘要，用于校验方案是否因数据变更而过期。"""
    conn.execute('LOCK TABLE tasks, fixed_events IN SHARE MODE')
    tasks = [dict(id=str(row['id']), **row['data']) for row in conn.execute('SELECT id,data FROM tasks ORDER BY id')]
    buffer = timedelta(minutes=settings['buffer_minutes'])
    events = [dict(id=str(row['id']), title=row['title'], start_at=row['start_at'].isoformat(), end_at=row['end_at'].isoformat())
              for row in conn.execute('SELECT * FROM fixed_events WHERE start_at < %s AND end_at > %s ORDER BY start_at,id', (time(settings['end_at']) + buffer, time(settings['start_at']) - buffer))]
    digest = hashlib.sha256(json.dumps([tasks, events], sort_keys=True, ensure_ascii=False).encode()).hexdigest()
    return tasks, events, digest


def result(row, stale=False):
    return dict(id=str(row['id']), status=row['status'], created_at=row['created_at'], is_stale=stale, **row['data'])


def get_plan(conn, plan_id):
    row = conn.execute('SELECT * FROM plans WHERE id=%s', (plan_id,)).fetchone()
    if row is None:
        raise HTTPException(404, '计划不存在')
    return row


def init_plan_change_tables(conn):
    conn.execute('''CREATE TABLE IF NOT EXISTS plan_changes (
        id UUID PRIMARY KEY,
        plan_id UUID REFERENCES plans(id) ON DELETE CASCADE,
        trigger TEXT NOT NULL,
        reason TEXT NOT NULL,
        affected_tasks JSONB NOT NULL DEFAULT '[]'::jsonb,
        preserved_count INTEGER NOT NULL DEFAULT 0,
        moved_count INTEGER NOT NULL DEFAULT 0,
        added_count INTEGER NOT NULL DEFAULT 0,
        removed_count INTEGER NOT NULL DEFAULT 0,
        confirmed_by_user BOOLEAN NOT NULL DEFAULT TRUE,
        created_at TIMESTAMPTZ NOT NULL DEFAULT now()
    )''')


def record_plan_change(conn, plan_id, trigger: str, reason: str, before_items: list[dict], after_items: list[dict], confirmed: bool = True):
    """比对变更前后的排程条目，统计保留、移动、新增与移除的任务明细并写入 `plan_changes` 历史表。"""
    init_plan_change_tables(conn)
    before_by_id = {str(it.get('task_id')): it for it in (before_items or []) if it.get('task_id')}
    after_by_id = {str(it.get('task_id')): it for it in (after_items or []) if it.get('task_id')}

    preserved = 0
    moved = 0
    added = 0
    removed = 0
    affected: list[dict] = []

    for tid, after_it in after_by_id.items():
        before_it = before_by_id.get(tid)
        if before_it is None:
            added += 1
            affected.append({
                'task_id': tid,
                'title': after_it.get('title') or '',
                'change': 'added',
                'before_start': None,
                'after_start': after_it.get('start_at'),
                'after_end': after_it.get('end_at'),
            })
        elif before_it.get('start_at') == after_it.get('start_at') and before_it.get('end_at') == after_it.get('end_at'):
            preserved += 1
        else:
            moved += 1
            affected.append({
                'task_id': tid,
                'title': after_it.get('title') or before_it.get('title') or '',
                'change': 'moved',
                'before_start': before_it.get('start_at'),
                'before_end': before_it.get('end_at'),
                'after_start': after_it.get('start_at'),
                'after_end': after_it.get('end_at'),
            })

    for tid, before_it in before_by_id.items():
        if tid not in after_by_id:
            removed += 1
            affected.append({
                'task_id': tid,
                'title': before_it.get('title') or '',
                'change': 'removed',
                'before_start': before_it.get('start_at'),
                'before_end': before_it.get('end_at'),
                'after_start': None,
            })

    conn.execute(
        '''INSERT INTO plan_changes(id, plan_id, trigger, reason, affected_tasks, preserved_count, moved_count, added_count, removed_count, confirmed_by_user)
           VALUES(%s, %s, %s, %s, %s, %s, %s, %s, %s, %s)''',
        (uuid4(), plan_id, trigger, reason, Jsonb(affected[:30]), preserved, moved, added, removed, confirmed),
    )


def current(conn):
    return conn.execute("SELECT * FROM plans WHERE status='confirmed' ORDER BY created_at DESC,id DESC LIMIT 1").fetchone()


def propose(conn, settings, base=None):
    """生成新的草稿排程方案；若存在已确认基准方案且全局重排结果有差异，则同时保存稳妥微调与全局重排两套备选。"""
    if time(settings['end_at']) <= datetime.now(timezone.utc):
        raise HTTPException(422, '安排区间已经结束，请选择新的时间范围')
    tasks, events, digest = snapshot(conn, settings)
    active = current(conn)
    now = datetime.now(timezone.utc)
    data = build_plan(tasks, events, settings, base['data'] if base else None, now=now)
    alternatives = []
    if base:
        rebuilt = build_plan(tasks, events, settings, base['data'], now=now, preserve=False)
        if data['items'] != rebuilt['items'] or data['unscheduled'] != rebuilt['unscheduled']:
            alternatives = [dict(key='stable', label='保留原安排', **data), dict(key='rebuild', label='重新安排', **rebuilt)]
    data.update(input_digest=digest, base_plan_id=str(active['id']) if active else None,
                selected_option='stable', alternatives=alternatives)
    conn.execute("UPDATE plans SET status='superseded' WHERE status='draft'")
    row = conn.execute('INSERT INTO plans(id,status,data) VALUES(%s,%s,%s) RETURNING *', (uuid4(), 'draft', Jsonb(data))).fetchone()
    return result(row)


@router.get('/calendar/events')
def list_events():
    with connect() as conn:
        return list(conn.execute('SELECT * FROM fixed_events ORDER BY start_at,id'))


def save_event(body, event_id=None, create_id=None):
    """新增或修改固定日程，支持按 `Idempotency-Key` 幂等重放，并阻止与既有固定日程时段重叠的写入。"""
    with connect() as conn:
        lock(conn)
        if create_id:
            previous = conn.execute('SELECT * FROM fixed_events WHERE id=%s', (create_id,)).fetchone()
            if previous:
                if any(previous[key] != value for key, value in body.model_dump().items()):
                    raise HTTPException(409, '该新增日程请求已保存其他内容，请刷新后核对')
                return previous
        if event_id:
            existing = conn.execute('SELECT title,start_at,end_at FROM fixed_events WHERE id=%s', (event_id,)).fetchone()
            if existing is None:
                raise HTTPException(404, '固定日程不存在')
            try:
                body = EventInput.model_validate({**existing, **body.model_dump(exclude_unset=True)})
            except ValidationError:
                raise HTTPException(422, '日程结束时间必须晚于开始时间，请核对最新日程后修改')
        conflict = conn.execute('SELECT id FROM fixed_events WHERE start_at < %s AND end_at > %s AND id != %s',
                                (body.end_at, body.start_at, event_id or UUID(int=0))).fetchone()
        if conflict:
            raise HTTPException(409, '固定日程相互重叠，请先调整时间')
        if event_id:
            return conn.execute('UPDATE fixed_events SET title=%s,start_at=%s,end_at=%s WHERE id=%s RETURNING *', (body.title, body.start_at, body.end_at, event_id)).fetchone()
        return conn.execute('INSERT INTO fixed_events(id,title,start_at,end_at) VALUES(%s,%s,%s,%s) RETURNING *', (create_id or uuid4(), body.title, body.start_at, body.end_at)).fetchone()


@router.post('/calendar/events', status_code=201)
def create_event(body: EventInput, idempotency_key: UUID | None = Header(default=None)):
    return save_event(body, create_id=idempotency_key)


@router.get('/calendar/export')
def export_calendar(start_at: AwareDatetime, end_at: AwareDatetime):
    """将指定区间（最长 31 天）内的固定日程与最新未过期的已确认计划合并导出为 `.ics` 日历文件。"""
    if not timedelta() < end_at - start_at <= timedelta(days=31):
        raise HTTPException(422, '导出时间范围须大于零且不超过31天')
    with connect() as conn:
        lock(conn)
        active = current(conn)
        events = [dict(uid=f"event-{row['id']}", title=row['title'], start_at=row['start_at'].isoformat(), end_at=row['end_at'].isoformat())
                  for row in conn.execute('SELECT * FROM fixed_events WHERE start_at < %s AND end_at > %s ORDER BY start_at', (end_at, start_at))]
        if active and time(active['data']['start_at']) < end_at and time(active['data']['end_at']) > start_at:
            if snapshot(conn, active['data'])[2] != active['data']['input_digest']:
                raise HTTPException(409, '当前计划已过期，请局部调整并确认后再导出')
            events += [dict(uid=f"task-{item['task_id']}", **item) for item in active['data']['items']
                       if time(item['start_at']) < end_at and time(item['end_at']) > start_at]
        return Response(calendar_text(events), media_type='text/calendar', headers={'Content-Disposition': 'attachment; filename="LifePilot.ics"'})


@router.patch('/calendar/events/{event_id}')
def update_event(event_id: UUID, body: EventPatch):
    return save_event(body, event_id)


@router.delete('/calendar/events/{event_id}', status_code=204)
def delete_event(event_id: UUID):
    with connect() as conn:
        lock(conn)
        if conn.execute('DELETE FROM fixed_events WHERE id=%s', (event_id,)).rowcount == 0:
            raise HTTPException(404, '固定日程不存在')
    return Response(status_code=204)


@router.post('/plans/generate', status_code=201)
def generate(body: Window):
    with connect() as conn:
        lock(conn)
        return propose(conn, body.model_dump(mode='json'))


@router.get('/plans/state')
def plan_state():
    with connect() as conn:
        lock(conn)
        plans = {}
        for name, status in [('confirmed', 'confirmed'), ('proposal', 'draft')]:
            row = conn.execute('SELECT * FROM plans WHERE status=%s ORDER BY created_at DESC,id DESC LIMIT 1', (status,)).fetchone()
            plans[name] = result(row, snapshot(conn, row['data'])[2] != row['data']['input_digest']) if row else None
        return plans


@router.get('/plans/changes')
def list_plan_changes(limit: int = 20):
    safe_limit = max(1, min(limit, 50))
    with connect() as conn:
        init_plan_change_tables(conn)
        rows = conn.execute(
            'SELECT * FROM plan_changes ORDER BY created_at DESC LIMIT %s',
            (safe_limit,),
        ).fetchall()
    return [
        {
            'id': str(r['id']),
            'plan_id': str(r['plan_id']) if r['plan_id'] else None,
            'trigger': r['trigger'],
            'reason': r['reason'],
            'affected_tasks': r['affected_tasks'] or [],
            'preserved_count': r['preserved_count'],
            'moved_count': r['moved_count'],
            'added_count': r['added_count'],
            'removed_count': r['removed_count'],
            'confirmed_by_user': bool(r['confirmed_by_user']),
            'created_at': r['created_at'].isoformat(),
        }
        for r in rows
    ]


@router.get('/plans/{plan_id}')
def read_plan(plan_id: UUID):
    with connect() as conn:
        row = get_plan(conn, plan_id)
        return result(row, snapshot(conn, row['data'])[2] != row['data']['input_digest'])


@router.post('/plans/{plan_id}/replan', status_code=201)
def replan(plan_id: UUID):
    with connect() as conn:
        lock(conn)
        base = get_plan(conn, plan_id)
        if base['status'] != 'confirmed':
            raise HTTPException(409, '只能调整当前已确认计划，请刷新后重试')
        settings = {key: base['data'][key] for key in ('start_at', 'end_at', 'buffer_minutes', 'respect_rest_hours', 'timezone') if key in base['data']}
        return propose(conn, settings, base)


@router.post('/plans/{plan_id}/confirm')
def confirm_plan(plan_id: UUID, body: ConfirmChoice | None = None):
    """确认草稿排程方案：核对基准计划版本、数据快照摘要及起始时间有效性后设为生效，并记录变更审计。"""
    with connect() as conn:
        lock(conn)
        row = get_plan(conn, plan_id)
        option = body.option if body else row['data'].get('selected_option', 'stable')
        if row['status'] == 'confirmed':
            if option != row['data'].get('selected_option', 'stable'):
                raise HTTPException(409, '该计划已按另一种方案确认，请刷新后查看')
            return result(row)
        selected = next((item for item in row['data'].get('alternatives', []) if item['key'] == option), None)
        if option != 'stable' and selected is None:
            raise HTTPException(422, '该方案没有此安排策略，请刷新后重新选择')
        data = {**row['data'], **(selected or {}), 'selected_option': option}
        active = current(conn)
        active_id = str(active['id']) if active else None
        if row['status'] != 'draft' or row['data']['base_plan_id'] != active_id:
            raise HTTPException(409, '已有新版本计划，请刷新后重新生成方案')
        if snapshot(conn, row['data'])[2] != row['data']['input_digest']:
            raise HTTPException(409, '任务或日程已变化，请重新生成或局部调整')
        now = datetime.now(timezone.utc)
        if time(data['end_at']) <= now or any(time(item['start_at']) < now for item in data['items']):
            raise HTTPException(409, '方案开始时间已过，请重新生成方案')
        conn.execute("UPDATE plans SET status='superseded' WHERE status IN ('confirmed','draft') AND id!=%s", (plan_id,))
        saved_row = conn.execute("UPDATE plans SET status='confirmed',data=%s WHERE id=%s RETURNING *", (Jsonb(data), plan_id)).fetchone()
        before_items = (active['data'].get('items') or []) if active else []
        after_items = data.get('items') or []
        trigger = 'replan_confirm' if active else 'initial_confirm'
        strategy_label = '保留原安排（局部微调）' if option == 'stable' else '重新全局编排'
        reason_text = data.get('summary') or data.get('explanation') or f'用户确认计划方案（{strategy_label}）'
        record_plan_change(conn, plan_id, trigger, reason_text, before_items, after_items, confirmed=True)
        return result(saved_row)


@router.post('/plans/{plan_id}/reject')
def reject_plan(plan_id: UUID):
    with connect() as conn:
        lock(conn)
        row = get_plan(conn, plan_id)
        if row['status'] not in ('draft', 'rejected'):
            raise HTTPException(409, '只能取消尚未确认的方案')
        return result(conn.execute("UPDATE plans SET status='rejected' WHERE id=%s RETURNING *", (plan_id,)).fetchone())
