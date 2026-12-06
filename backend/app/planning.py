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
    conn.execute('SELECT pg_advisory_xact_lock(%s)', (PLANNING_LOCK,))


def snapshot(conn, settings):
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


def current(conn):
    return conn.execute("SELECT * FROM plans WHERE status='confirmed' ORDER BY created_at DESC,id DESC LIMIT 1").fetchone()


def propose(conn, settings, base=None):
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
        return result(conn.execute("UPDATE plans SET status='confirmed',data=%s WHERE id=%s RETURNING *", (Jsonb(data), plan_id)).fetchone())


@router.post('/plans/{plan_id}/reject')
def reject_plan(plan_id: UUID):
    with connect() as conn:
        lock(conn)
        row = get_plan(conn, plan_id)
        if row['status'] not in ('draft', 'rejected'):
            raise HTTPException(409, '只能取消尚未确认的方案')
        return result(conn.execute("UPDATE plans SET status='rejected' WHERE id=%s RETURNING *", (plan_id,)).fetchone())
