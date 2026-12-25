"""`FastAPI` 应用主入口：数据库表与索引初始化、安全响应头中间件、信息来源抽取核对与任务管理接口。"""
import base64
import binascii
import os
from pathlib import Path
from contextlib import asynccontextmanager
from datetime import datetime, timezone
from typing import Annotated, Literal
from uuid import UUID, uuid4
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

import psycopg
from fastapi import APIRouter, Depends, FastAPI, Header, HTTPException, Response
from fastapi.exception_handlers import request_validation_exception_handler
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.gzip import GZipMiddleware
from fastapi.responses import JSONResponse
from fastapi.staticfiles import StaticFiles
from psycopg.types.json import Jsonb
from pydantic import AwareDatetime, BaseModel, ConfigDict, Field, StringConstraints, field_validator, model_validator

from .llm_extractor import active_extractor_name, current_llm_model, extract_source_with_ocr, is_llm_configured, is_vision_configured
from .ocr import available_ocr_engine, is_ocr_available
from .database import connect
from .account import authorize, init_account_tables, router as account_router
from .assistant import router as assistant_router
from .copilot import router as copilot_router
from .map_planning import init_map_tables, router as map_router
from .planning import init_plan_change_tables, router as planning_router
from .review import review_candidate, revision
from .rhythm import infer_service_action, init_rhythm_tables, is_local_only_privacy_enabled, router as rhythm_router

Text = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=10000)]
OptionalText = Annotated[str, StringConstraints(strip_whitespace=True, max_length=10000)]
Title = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=200)]
Place = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=200)]
MAX_IMAGE_BYTES = 5 * 1024 * 1024


@asynccontextmanager
async def lifespan(app):
    """应用启动生命周期：校验 `API_TOKEN` 最小长度，初始化工作空间核心数据表、兼容扩展列与常用查询索引。"""
    if len(os.environ.get('API_TOKEN', '')) < 6:
        raise RuntimeError('Set API_TOKEN to a token of at least 6 characters')
    with connect() as conn:
        init_account_tables(conn)
        init_map_tables(conn)
        init_rhythm_tables(conn)
        conn.execute('''CREATE TABLE IF NOT EXISTS sources (
            id UUID PRIMARY KEY, text TEXT NOT NULL, timezone TEXT NOT NULL,
            created_at TIMESTAMPTZ NOT NULL DEFAULT now(), candidates JSONB,
            image_data TEXT, image_mime TEXT, extractor TEXT,
            ocr_text TEXT, ocr_engine TEXT)''')
        conn.execute('ALTER TABLE sources ADD COLUMN IF NOT EXISTS image_data TEXT')
        conn.execute('ALTER TABLE sources ADD COLUMN IF NOT EXISTS image_mime TEXT')
        conn.execute('ALTER TABLE sources ADD COLUMN IF NOT EXISTS extractor TEXT')
        conn.execute('ALTER TABLE sources ADD COLUMN IF NOT EXISTS ocr_text TEXT')
        conn.execute('ALTER TABLE sources ADD COLUMN IF NOT EXISTS ocr_engine TEXT')
        conn.execute('''CREATE TABLE IF NOT EXISTS tasks (
            id UUID PRIMARY KEY, source_id UUID NOT NULL REFERENCES sources(id) ON DELETE CASCADE,
            candidate_index INTEGER NOT NULL, data JSONB NOT NULL,
            created_at TIMESTAMPTZ NOT NULL DEFAULT now(), UNIQUE(source_id, candidate_index))''')
        conn.execute('''CREATE TABLE IF NOT EXISTS fixed_events (
            id UUID PRIMARY KEY, title TEXT NOT NULL, start_at TIMESTAMPTZ NOT NULL,
            end_at TIMESTAMPTZ NOT NULL, CHECK(end_at > start_at))''')
        conn.execute('''CREATE TABLE IF NOT EXISTS plans (
            id UUID PRIMARY KEY, status TEXT NOT NULL, data JSONB NOT NULL,
            created_at TIMESTAMPTZ NOT NULL DEFAULT now())''')
        init_plan_change_tables(conn)
        conn.execute('''CREATE TABLE IF NOT EXISTS task_updates (
            id UUID PRIMARY KEY, task_id UUID NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
            source_id UUID NOT NULL REFERENCES sources(id) ON DELETE CASCADE,
            candidate_index INTEGER NOT NULL, changes JSONB NOT NULL, request_revision TEXT NOT NULL,
            before_data JSONB NOT NULL, after_data JSONB NOT NULL,
            created_at TIMESTAMPTZ NOT NULL DEFAULT now(), UNIQUE(source_id,candidate_index))''')
        conn.execute('''CREATE TABLE IF NOT EXISTS focus_sessions (
            id UUID PRIMARY KEY, task_id UUID REFERENCES tasks(id) ON DELETE SET NULL,
            title TEXT NOT NULL, planned_minutes INTEGER NOT NULL, actual_minutes INTEGER NOT NULL,
            outcome TEXT NOT NULL, started_at TIMESTAMPTZ NOT NULL,
            ended_at TIMESTAMPTZ NOT NULL DEFAULT now())''')
        # 为高频任务排序、固定日程区间重叠检测、方案状态检索与变更历史查询建立复合索引
        conn.execute('CREATE INDEX IF NOT EXISTS idx_tasks_created_at ON tasks(created_at DESC, id)')
        conn.execute('CREATE INDEX IF NOT EXISTS idx_fixed_events_range ON fixed_events(start_at, end_at)')
        conn.execute('CREATE INDEX IF NOT EXISTS idx_plans_status_created ON plans(status, created_at DESC, id DESC)')
        conn.execute('CREATE INDEX IF NOT EXISTS idx_task_updates_task ON task_updates(task_id, created_at DESC)')
        conn.execute('CREATE INDEX IF NOT EXISTS idx_focus_sessions_ended ON focus_sessions(ended_at DESC)')
        conn.execute('CREATE INDEX IF NOT EXISTS idx_plan_changes_created ON plan_changes(created_at DESC)')
    yield


app = FastAPI(title='拾序 LifePilot', version='0.4.0', lifespan=lifespan)
app.add_middleware(GZipMiddleware, minimum_size=500)
workspace_router = APIRouter(dependencies=[Depends(authorize)])


@app.middleware('http')
async def browser_security_headers(request, call_next):
    """注入浏览器防嗅探头、放行高德地图域名的 `CSP` 策略以及静态与动态响应的缓存控制头。"""
    response = await call_next(request)
    response.headers['X-Content-Type-Options'] = 'nosniff'
    response.headers['Referrer-Policy'] = 'strict-origin-when-cross-origin'
    if not request.url.path.startswith(('/docs', '/redoc')):
        response.headers['Content-Security-Policy'] = (
            "default-src 'self'; "
            "script-src 'self' 'unsafe-inline' 'unsafe-eval' blob: https://webapi.amap.com https://*.amap.com https://*.autonavi.com; "
            "style-src 'self' 'unsafe-inline' https://webapi.amap.com https://*.amap.com https://*.autonavi.com; "
            "img-src 'self' data: blob: https://*.amap.com https://*.autonavi.com; "
            "connect-src 'self' blob: data: https://webapi.amap.com https://restapi.amap.com https://vdata.amap.com https://*.amap.com https://*.autonavi.com; "
            "worker-src 'self' blob:; "
            "child-src 'self' blob:; "
            "font-src 'self' data: https://*.amap.com https://*.autonavi.com; "
            "base-uri 'none'; frame-ancestors 'none'; form-action 'self'"
        )
    is_static = request.url.path.endswith(('.js', '.css', '.png', '.svg', '.ico', '.woff2'))
    response.headers['Cache-Control'] = 'no-cache' if is_static else 'no-store'
    return response


@app.exception_handler(psycopg.Error)
async def database_error(request, exc):
    return JSONResponse(status_code=503, content={'detail': '数据库暂不可用，请稍后重试'})


@app.exception_handler(RequestValidationError)
async def input_error(request, exc):
    if request.url.path.startswith('/account/'):
        return JSONResponse(status_code=422, content={'detail': '请检查填写的账号、密码或资料格式。'})
    return await request_validation_exception_handler(request, exc)


class SourceInput(BaseModel):
    """信息收集箱提交请求体：校验时区名称、`Base64` 截图编码合法性及 5 兆字节体积上限。"""
    model_config = ConfigDict(extra='forbid')
    text: OptionalText = ''
    timezone: str = 'Asia/Shanghai'
    image_data: str | None = None
    image_mime: Literal['image/jpeg', 'image/png', 'image/webp'] | None = None

    @field_validator('timezone')
    @classmethod
    def known_timezone(cls, value):
        try:
            ZoneInfo(value)
        except (ZoneInfoNotFoundError, ValueError):
            raise ValueError('无效时区')
        return value

    @model_validator(mode='after')
    def validate_content(self):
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
            if not self.text:
                self.text = '[截图待识别]'
        elif not self.text:
            raise ValueError('请提供来源文字或上传一张截图')
        return self


class TaskFields(BaseModel):
    model_config = ConfigDict(extra='forbid')
    title: Title
    deadline: AwareDatetime | None = None
    location: Place | None = None
    duration_minutes: int | None = Field(default=None, ge=1, le=1440, strict=True)
    priority: Literal['low', 'normal', 'high'] = 'normal'
    notes: str = Field(default='', max_length=4000)
    tags: list[Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=20)]] = Field(default_factory=list, max_length=5)

    @field_validator('tags')
    @classmethod
    def unique_tags(cls, value):
        return list(dict.fromkeys(value))


class ManualTaskInput(TaskFields):
    timezone: str = 'Asia/Shanghai'

    @field_validator('timezone')
    @classmethod
    def known_timezone(cls, value):
        return SourceInput.known_timezone(value)


class TaskPatch(TaskFields):
    title: Title | None = None
    status: Literal['todo', 'done', 'postponed'] | None = None

    @field_validator('title', 'status', 'priority', mode='before')
    @classmethod
    def no_null_required_fields(cls, value):
        if value is None:
            raise ValueError('该字段不能为 null')
        return value


class SourceTaskUpdate(BaseModel):
    model_config = ConfigDict(extra='forbid')
    task_id: UUID
    expected_revision: str = Field(pattern=r'^[a-f0-9]{64}$')
    fields: TaskPatch

    @field_validator('fields')
    @classmethod
    def has_changes(cls, value):
        if not value.model_fields_set:
            raise ValueError('请至少勾选一个更新字段')
        return value


def get_source(conn, source_id, lock=False):
    result = conn.execute('SELECT * FROM sources WHERE id=%s' + (' FOR UPDATE' if lock else ''), (source_id,)).fetchone()
    if result is None:
        raise HTTPException(404, '来源不存在')
    return result


def task_result(row):
    return dict(id=row['id'], source_id=row['source_id'], created_at=row['created_at'], revision=revision(row['data']),
                service_action=infer_service_action(row['data']),
                **{'notes': '', 'tags': [], 'completed_at': None, 'subtasks': [], 'actual_minutes': None, **row['data']})


def completion_changes(before, changes):
    """任务切换为已完成时自动补齐完成时间戳，改回待办或延期时清空完成时间。"""
    if 'status' not in changes:
        return changes
    completed = before.get('completed_at') if before.get('status') == 'done' else datetime.now(timezone.utc).isoformat()
    return {**changes, 'completed_at': completed if changes['status'] == 'done' else None}


def source_result(row, include_image=True):
    data = dict(row)
    has_image = bool(data.get('image_data')) if 'image_data' in data else bool(data.get('has_image'))
    if not include_image:
        data.pop('image_data', None)
    data['has_image'] = has_image
    return data


@workspace_router.get('/health')
def health():
    """检查数据库连通性，并返回当前启用的抽取引擎、大模型、视觉识别与 `OCR` 可用状态。"""
    with connect() as conn:
        conn.execute('SELECT 1')
    ocr_engine = available_ocr_engine()
    vision_ok = is_vision_configured()
    return {
        'status': 'ok',
        'extractor': active_extractor_name(),
        'llm_configured': is_llm_configured(),
        'llm_model': current_llm_model(),
        'vision_enabled': vision_ok,
        'ocr_available': ocr_engine is not None,
        'ocr_engine': ocr_engine,
        'image_recognition_enabled': vision_ok or (ocr_engine is not None),
        'local_only_privacy': is_local_only_privacy_enabled(),
        'database': 'postgresql',
    }


@workspace_router.post('/sources', status_code=201)
def create_source(body: SourceInput, idempotency_key: UUID | None = Header(default=None)):
    """创建文本或截图信息来源，支持按 `Idempotency-Key` 幂等重放，并阻止同一幂等键绑定不同内容。"""
    with connect() as conn:
        source_id = idempotency_key or uuid4()
        row = conn.execute('''INSERT INTO sources(id,text,timezone,image_data,image_mime) VALUES(%s,%s,%s,%s,%s)
            ON CONFLICT(id) DO NOTHING RETURNING *''', (source_id, body.text, body.timezone, body.image_data, body.image_mime)).fetchone()
        if row is None:
            row = get_source(conn, source_id)
            if (row['text'] != body.text or row['timezone'] != body.timezone
                    or row.get('image_data') != body.image_data or row.get('image_mime') != body.image_mime):
                raise HTTPException(409, '同一请求标识不能用于不同的来源内容')
        return source_result(row, include_image=False)


@workspace_router.get('/sources/{source_id}')
def read_source(source_id: UUID):
    with connect() as conn:
        return source_result(get_source(conn, source_id), include_image=True)


@workspace_router.get('/sources')
def list_sources():
    with connect() as conn:
        rows = conn.execute('''SELECT id,text,timezone,created_at,candidates,image_mime,extractor,
            (image_data IS NOT NULL) AS has_image FROM sources ORDER BY created_at DESC,id''')
        return [source_result(row, include_image=False) for row in rows]


@workspace_router.post('/sources/{source_id}/extract')
def extract_source(source_id: UUID):
    """对信息来源加行锁后执行首次候选抽取；若部分候选已确认或已更新任务，则同步回最新字段并附上关联核对问题。"""
    with connect() as conn:
        source = get_source(conn, source_id, lock=True)
        if source['candidates'] is None:
            candidates, extractor_used, ocr_text, ocr_engine = extract_source_with_ocr(
                source['text'],
                source['created_at'],
                source['timezone'],
                source.get('image_data'),
                source.get('image_mime'),
            )
            source['candidates'] = candidates
            source['extractor'] = extractor_used
            source['ocr_text'] = ocr_text
            source['ocr_engine'] = ocr_engine
            conn.execute('UPDATE sources SET candidates=%s, extractor=%s, ocr_text=%s, ocr_engine=%s WHERE id=%s',
                         (Jsonb(source['candidates']), extractor_used, ocr_text, ocr_engine, source_id))
        confirmed = []
        rows = list(conn.execute('SELECT candidate_index,data FROM tasks WHERE source_id=%s ORDER BY candidate_index', (source_id,)))
        rows += list(conn.execute('SELECT u.candidate_index,t.data FROM task_updates u JOIN tasks t ON t.id=u.task_id WHERE u.source_id=%s', (source_id,)))
        for row in rows:
            confirmed.append(row['candidate_index'])
            candidate = source['candidates'][row['candidate_index']]
            candidate.update({key: row['data'].get(key, [] if key == 'tags' else '' if key == 'notes' else None) for key in ('title', 'deadline', 'location', 'duration_minutes', 'priority', 'tags', 'notes')})
            candidate['uncertainties'] = [label for label, name in [('截止时间待确认', 'deadline'), ('地点待确认', 'location'), ('预计耗时待确认', 'duration_minutes')] if candidate[name] is None]
        others = [dict(id=str(row['id']), **row['data']) for row in conn.execute('SELECT id,data FROM tasks WHERE source_id!=%s ORDER BY id', (source_id,))]
        for candidate in source['candidates']:
            candidate['review'] = review_candidate(candidate, others)
            candidate['service_action'] = infer_service_action(candidate)
        result_data = source_result(source, include_image=True)
        result_data['extractor'] = source.get('extractor') or 'rules-v1'
        result_data['confirmed_indices'] = confirmed
        return result_data


@workspace_router.post('/sources/{source_id}/candidates/{index}/confirm', status_code=201)
def confirm(source_id: UUID, index: int, body: TaskFields):
    """将指定索引的候选事项确认为正式任务，拒绝把已用于更新旧任务的候选项重复创建为新任务。"""
    with connect() as conn:
        source = get_source(conn, source_id, lock=True)
        if source['candidates'] is None:
            raise HTTPException(409, '请先提取候选任务')
        if not 0 <= index < len(source['candidates']):
            raise HTTPException(404, '候选任务不存在')
        linked = conn.execute('SELECT t.* FROM task_updates u JOIN tasks t ON t.id=u.task_id WHERE u.source_id=%s AND u.candidate_index=%s', (source_id, index)).fetchone()
        if linked:
            raise HTTPException(409, '该候选已被用于更新已有任务，不能同时创建新任务；请刷新查看实际保存内容')
        data = dict(**body.model_dump(mode='json'), status='todo',
                    evidence=source['candidates'][index]['evidence'],
                    original_time_expression=source['candidates'][index]['original_time_expression'])
        row = conn.execute('''INSERT INTO tasks(id,source_id,candidate_index,data) VALUES(%s,%s,%s,%s)
            ON CONFLICT(source_id,candidate_index) DO UPDATE SET id=tasks.id RETURNING *''',
                           (uuid4(), source_id, index, Jsonb(data))).fetchone()
        return task_result(row)


@workspace_router.post('/sources/{source_id}/candidates/{index}/update-task')
def update_from_source(source_id: UUID, index: int, body: SourceTaskUpdate):
    """以新来源候选项作为变更依据更新既有任务：校验 `SHA-256` 版本摘要防并发覆盖，并记录变更前后快照。"""
    with connect() as conn:
        source = get_source(conn, source_id, lock=True)
        if source['candidates'] is None:
            raise HTTPException(409, '请先提取候选任务')
        if not 0 <= index < len(source['candidates']):
            raise HTTPException(404, '候选任务不存在')
        changes = body.fields.model_dump(mode='json', exclude_unset=True)
        existing = conn.execute('SELECT * FROM task_updates WHERE source_id=%s AND candidate_index=%s', (source_id, index)).fetchone()
        if existing:
            if existing['task_id'] != body.task_id or existing['changes'] != changes or existing['request_revision'] != body.expected_revision:
                raise HTTPException(409, '该候选已经用于另一项更新，请刷新后查看')
            target = conn.execute('SELECT * FROM tasks WHERE id=%s FOR UPDATE', (body.task_id,)).fetchone()
            if target is None:
                raise HTTPException(404, '要更新的任务已删除')
            return task_result(target)
        if conn.execute('SELECT id FROM tasks WHERE source_id=%s AND candidate_index=%s', (source_id, index)).fetchone():
            raise HTTPException(409, '该候选已经创建为新任务，不能同时更新另一项任务')
        task = conn.execute('SELECT * FROM tasks WHERE id=%s FOR UPDATE', (body.task_id,)).fetchone()
        if task is None:
            raise HTTPException(404, '要更新的任务不存在')
        if task['source_id'] == source_id:
            raise HTTPException(409, '请使用另一条新消息作为变更依据')
        if revision(task['data']) != body.expected_revision:
            raise HTTPException(409, '任务已变化，请刷新后重新选择要更新的任务并核对差异')
        after = {**task['data'], **completion_changes(task['data'], changes)}
        conn.execute('''INSERT INTO task_updates(id,task_id,source_id,candidate_index,changes,request_revision,before_data,after_data)
                        VALUES(%s,%s,%s,%s,%s,%s,%s,%s)''', (uuid4(), body.task_id, source_id, index, Jsonb(changes), body.expected_revision, Jsonb(task['data']), Jsonb(after)))
        saved = conn.execute('UPDATE tasks SET data=%s WHERE id=%s RETURNING *', (Jsonb(after), body.task_id)).fetchone()
        return task_result(saved)


@workspace_router.get('/tasks/{task_id}/updates')
def task_updates(task_id: UUID):
    with connect() as conn:
        if not conn.execute('SELECT id FROM tasks WHERE id=%s', (task_id,)).fetchone():
            raise HTTPException(404, '任务不存在')
        return list(conn.execute('''SELECT u.*,s.text AS source_text,s.timezone AS source_timezone,
            s.candidates->u.candidate_index->>'evidence' AS evidence
            FROM task_updates u JOIN sources s ON s.id=u.source_id
            WHERE u.task_id=%s ORDER BY u.created_at DESC,u.id''', (task_id,)))


@workspace_router.get('/tasks')
def list_tasks():
    with connect() as conn:
        return [task_result(row) for row in conn.execute('SELECT * FROM tasks ORDER BY created_at DESC,id')]


@workspace_router.post('/tasks', status_code=201)
def create_manual_task(body: ManualTaskInput, idempotency_key: UUID | None = Header(default=None)):
    """手动直接新增待办任务，同时自动写入一条单候选来源记录，保持全站任务溯源结构统一。"""
    fields = body.model_dump(mode='json', exclude={'timezone'})
    source_id = idempotency_key or uuid4()
    with connect() as conn:
        candidate = dict(**fields, evidence=body.title, original_time_expression=None, confidence=None,
                         uncertainties=[], manual_fields=fields)
        inserted = conn.execute('INSERT INTO sources(id,text,timezone,candidates) VALUES(%s,%s,%s,%s) ON CONFLICT(id) DO NOTHING RETURNING id',
                                (source_id, body.title, body.timezone, Jsonb([candidate]))).fetchone()
        source = get_source(conn, source_id, lock=True)
        if source['timezone'] != body.timezone or not source['candidates'] or source['candidates'][0].get('manual_fields') != fields:
            raise HTTPException(409, '该新增请求已用于其他内容，请刷新核对上次保存结果')
        if inserted is None:
            previous = conn.execute('SELECT * FROM tasks WHERE source_id=%s AND candidate_index=0 FOR UPDATE', (source_id,)).fetchone()
            if previous is None:
                raise HTTPException(409, '上次新增的任务已删除，请重新打开新增窗口')
            return task_result(previous)
        data = dict(**fields, status='todo', evidence=body.title, original_time_expression=None, completed_at=None)
        row = conn.execute('''INSERT INTO tasks(id,source_id,candidate_index,data) VALUES(%s,%s,0,%s)
            ON CONFLICT(source_id,candidate_index) DO UPDATE SET id=tasks.id RETURNING *''', (uuid4(), source_id, Jsonb(data))).fetchone()
        return task_result(row)


@workspace_router.patch('/tasks/{task_id}')
def update_task(task_id: UUID, body: TaskPatch):
    with connect() as conn:
        current = conn.execute('SELECT * FROM tasks WHERE id=%s FOR UPDATE', (task_id,)).fetchone()
        if current is None:
            raise HTTPException(404, '任务不存在')
        changes = completion_changes(current['data'], body.model_dump(mode='json', exclude_unset=True))
        row = conn.execute('UPDATE tasks SET data=data || %s WHERE id=%s RETURNING *',
                           (Jsonb(changes), task_id)).fetchone()
        if row is None:
            raise HTTPException(404, '任务不存在')
        return task_result(row)


@workspace_router.delete('/tasks/{task_id}', status_code=204)
def delete_task(task_id: UUID):
    with connect() as conn:
        if conn.execute('DELETE FROM tasks WHERE id=%s', (task_id,)).rowcount == 0:
            raise HTTPException(404, '任务不存在')
    return Response(status_code=204)


@workspace_router.delete('/sources/{source_id}', status_code=204)
def delete_source(source_id: UUID):
    with connect() as conn:
        if conn.execute('DELETE FROM sources WHERE id=%s', (source_id,)).rowcount == 0:
            raise HTTPException(404, '来源不存在')
    return Response(status_code=204)


# 前端静态页面本身不含敏感凭据；上方注册的工作空间业务路由均通过 `authorize` 依赖执行鉴权
app.include_router(account_router)
app.include_router(workspace_router)
app.include_router(planning_router, dependencies=[Depends(authorize)])
app.include_router(copilot_router, dependencies=[Depends(authorize)])
app.include_router(rhythm_router, dependencies=[Depends(authorize)])
app.include_router(assistant_router, dependencies=[Depends(authorize)])
app.include_router(map_router, dependencies=[Depends(authorize)])
app.mount('/', StaticFiles(directory=Path(__file__).resolve().parents[2] / 'web' / 'public', html=True), name='web')
