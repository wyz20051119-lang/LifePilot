"""高德地图配置下发、每日待办途经点聚合、地理编码缓存与多任务顺路路线优化接口。"""
from __future__ import annotations

import itertools
import math
import os
import re
from datetime import date as date_type, datetime, time as dt_time, timedelta, timezone
from typing import Annotated, Literal
from uuid import uuid4
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from fastapi import APIRouter, HTTPException, Query
from psycopg.types.json import Jsonb
from pydantic import BaseModel, ConfigDict, Field, StringConstraints

from .database import connect
from .planning import current as current_plan, record_plan_change
from .scheduling import normalize_zone, time, venue_rule

router = APIRouter(prefix='/map', tags=['map'])

TRAVEL_MODES = [
    {'id': 'walking', 'label': '步行', 'hint': '适合校园内与短距离办事'},
    {'id': 'riding', 'label': '骑行', 'hint': '适合校园跨区与周边街区'},
    {'id': 'transit', 'label': '公交地铁', 'hint': '适合城市跨区与长距离通勤'},
    {'id': 'driving', 'label': '驾车', 'hint': '适合跨城或打车出行'},
]

MODE_SPEED_MPS = {
    'walking': 1.25,
    'riding': 3.8,
    'transit': 5.5,
    'driving': 9.0,
}
ROAD_DETOUR_FACTOR = 1.25


def init_map_tables(conn) -> None:
    """初始化地点查询词到经纬度坐标的持久化缓存表。"""
    conn.execute('''CREATE TABLE IF NOT EXISTS location_cache (
        query TEXT PRIMARY KEY,
        lng DOUBLE PRECISION NOT NULL,
        lat DOUBLE PRECISION NOT NULL,
        address TEXT,
        updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
    )''')


class GeocodeCacheInput(BaseModel):
    model_config = ConfigDict(extra='forbid')
    query: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=250)]
    lng: float = Field(ge=-180.0, le=180.0)
    lat: float = Field(ge=-90.0, le=90.0)
    address: Annotated[str, StringConstraints(strip_whitespace=True, max_length=300)] | None = None


def _parse_tz(tz_name: str) -> ZoneInfo:
    try:
        return ZoneInfo(tz_name)
    except (ZoneInfoNotFoundError, ValueError):
        raise HTTPException(422, '无效时区')


def _parse_day(day_str: str | None, local_tz: ZoneInfo) -> date_type:
    if not day_str:
        return datetime.now(local_tz).date()
    try:
        return date_type.fromisoformat(day_str)
    except ValueError:
        raise HTTPException(422, '日期格式应为 YYYY-MM-DD')


def _cache_map(conn, queries: set[str]) -> dict[str, dict]:
    if not queries:
        return {}
    rows = conn.execute(
        'SELECT query, lng, lat, address FROM location_cache WHERE query = ANY(%s)',
        (list(queries),),
    ).fetchall()
    return {
        row['query']: {'lng': row['lng'], 'lat': row['lat'], 'address': row['address']}
        for row in rows
    }


@router.get('/config')
def map_config():
    key = os.environ.get('AMAP_KEY', '').strip()
    security_js_code = os.environ.get('AMAP_SECURITY_JS_CODE', '').strip()
    default_city = os.environ.get('AMAP_DEFAULT_CITY', '').strip()
    return {
        'provider': 'amap',
        'configured': bool(key),
        'key': key,
        'security_js_code': security_js_code,
        'default_city': default_city,
        'modes': TRAVEL_MODES,
    }


@router.get('/day-stops')
def map_day_stops(
    day: str | None = Query(default=None),
    tz: str = Query(default='Asia/Shanghai'),
    city_prefix: str = Query(default=''),
):
    """聚合指定日期已排入计划的站点、当日截止未排事项及其他带地点待办，并关联已缓存的经纬度。"""
    local_tz = _parse_tz(tz)
    target_day = _parse_day(day, local_tz)
    day_start = datetime(target_day.year, target_day.month, target_day.day, 0, 0, tzinfo=local_tz).astimezone(timezone.utc)
    day_end = (datetime(target_day.year, target_day.month, target_day.day, 0, 0, tzinfo=local_tz) + timedelta(days=1)).astimezone(timezone.utc)
    prefix = city_prefix.strip()

    with connect() as conn:
        init_map_tables(conn)
        task_rows = conn.execute('SELECT id, data FROM tasks ORDER BY created_at DESC, id').fetchall()
        tasks_by_id = {str(row['id']): dict(id=str(row['id']), **row['data']) for row in task_rows}
        plan_row = current_plan(conn)

        stops: list[dict] = []
        included_task_ids: set[str] = set()

        if plan_row:
            plan_items = list(plan_row['data'].get('items') or [])
            plan_items.sort(key=lambda item: item.get('start_at') or '')
            for item in plan_items:
                start_raw = item.get('start_at')
                end_raw = item.get('end_at')
                if not start_raw or not end_raw:
                    continue
                if not (time(start_raw) < day_end and time(end_raw) > day_start):
                    continue
                tid = str(item.get('task_id') or '')
                task = tasks_by_id.get(tid)
                if task is None:
                    continue
                location = (task.get('location') or item.get('location') or '').strip() or None
                rule = venue_rule(location)
                included_task_ids.add(tid)
                stops.append({
                    'task_id': tid,
                    'title': task.get('title') or item.get('title') or '',
                    'location': location,
                    'start_at': start_raw,
                    'end_at': end_raw,
                    'deadline': task.get('deadline'),
                    'duration_minutes': task.get('duration_minutes'),
                    'status': task.get('status') or 'todo',
                    'priority': task.get('priority') or 'normal',
                    'source_type': 'planned',
                    'zone': normalize_zone(location),
                    'venue_hours': rule[3] if rule else item.get('venue_hours'),
                    'chained_with_previous': bool(item.get('chained_with_previous')),
                })

        day_unscheduled: list[dict] = []
        other_located: list[dict] = []
        for tid, task in tasks_by_id.items():
            if tid in included_task_ids:
                continue
            location = (task.get('location') or '').strip() or None
            deadline_raw = task.get('deadline')
            is_target_day = False
            if deadline_raw:
                try:
                    dl_local = time(deadline_raw).astimezone(local_tz).date()
                    is_target_day = dl_local == target_day
                except ValueError:
                    is_target_day = False
            rule = venue_rule(location)
            entry = {
                'task_id': tid,
                'title': task.get('title') or '',
                'location': location,
                'start_at': None,
                'end_at': None,
                'deadline': deadline_raw,
                'duration_minutes': task.get('duration_minutes'),
                'status': task.get('status') or 'todo',
                'priority': task.get('priority') or 'normal',
                'source_type': 'deadline' if is_target_day else 'backlog',
                'zone': normalize_zone(location),
                'venue_hours': rule[3] if rule else None,
                'chained_with_previous': False,
            }
            if is_target_day and location:
                day_unscheduled.append(entry)
            elif location and task.get('status') != 'done':
                other_located.append(entry)

        day_unscheduled.sort(key=lambda item: item.get('deadline') or '9999-12-31')
        other_located.sort(key=lambda item: item.get('deadline') or '9999-12-31')
        ordered = stops + day_unscheduled

        queries: set[str] = set()
        for entry in ordered + other_located:
            loc = entry.get('location')
            if loc:
                queries.add(loc)
                if prefix:
                    queries.add(f'{prefix} {loc}')
        cached = _cache_map(conn, queries)

        for entry in ordered + other_located:
            loc = entry.get('location')
            coord = None
            if loc:
                coord = cached.get(f'{prefix} {loc}') if prefix else None
                if coord is None:
                    coord = cached.get(loc)
            entry['cached_coord'] = coord

    return {
        'day': target_day.isoformat(),
        'timezone': tz,
        'stops': ordered,
        'other_located_tasks': other_located,
    }


@router.put('/geocode-cache')
def save_geocode_cache(body: GeocodeCacheInput):
    """写入或更新地点名称对应的经纬度与标准地址缓存，减少前端重复发起地理编码请求。"""
    with connect() as conn:
        init_map_tables(conn)
        conn.execute(
            '''INSERT INTO location_cache(query, lng, lat, address, updated_at)
               VALUES (%s, %s, %s, %s, now())
               ON CONFLICT (query) DO UPDATE
               SET lng = EXCLUDED.lng, lat = EXCLUDED.lat, address = EXCLUDED.address, updated_at = now()''',
            (body.query, body.lng, body.lat, body.address),
        )
    return {'query': body.query, 'lng': body.lng, 'lat': body.lat, 'address': body.address}


class RouteOriginInput(BaseModel):
    model_config = ConfigDict(extra='forbid')
    lng: float = Field(ge=-180.0, le=180.0)
    lat: float = Field(ge=-90.0, le=90.0)
    label: str | None = Field(default='当前位置', max_length=120)


class RouteStopInput(BaseModel):
    model_config = ConfigDict(extra='forbid')
    task_id: str = Field(min_length=1, max_length=120)
    title: str = Field(min_length=1, max_length=200)
    location: str | None = Field(default=None, max_length=250)
    lng: float = Field(ge=-180.0, le=180.0)
    lat: float = Field(ge=-90.0, le=90.0)
    duration_minutes: int | None = Field(default=30, ge=5, le=480)
    deadline: str | None = None
    priority: str = 'normal'
    venue_hours: str | None = None


class OptimizeRouteRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    origin: RouteOriginInput | None = None
    stops: list[RouteStopInput] = Field(min_length=1, max_length=25)
    mode: Literal['walking', 'riding', 'transit', 'driving'] = 'walking'
    start_time: str | None = None
    timezone: str = 'Asia/Shanghai'


class ApplyRoutePlanItem(BaseModel):
    model_config = ConfigDict(extra='forbid')
    task_id: str = Field(min_length=1, max_length=120)
    title: str = Field(min_length=1, max_length=200)
    location: str | None = Field(default=None, max_length=250)
    start_at: str
    end_at: str


class ApplyRoutePlanRequest(BaseModel):
    model_config = ConfigDict(extra='forbid')
    day: str
    timezone: str = 'Asia/Shanghai'
    mode: Literal['walking', 'riding', 'transit', 'driving'] = 'walking'
    items: list[ApplyRoutePlanItem] = Field(min_length=1, max_length=30)
    summary: str | None = None


def _haversine_m(lng1: float, lat1: float, lng2: float, lat2: float) -> float:
    """使用 `Haversine` 公式计算两组经纬度之间的球面直线距离（米）。"""
    r = 6371000.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lng2 - lng1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(min(1.0, math.sqrt(a)))


def _leg_metrics(p1: tuple[float, float], p2: tuple[float, float], speed_mps: float) -> tuple[float, int]:
    """按直线距离乘绕行系数估算实际路程与通行秒数；直线距离小于 30 米时视为同处连办，耗时记为 0。"""
    straight = _haversine_m(p1[0], p1[1], p2[0], p2[1])
    if straight < 30.0:
        return 0.0, 0
    road_m = straight * ROAD_DETOUR_FACTOR
    return road_m, max(30, int(round(road_m / speed_mps)))


def _parse_venue_close(venue_hours: str | None, base_day: date_type, local_tz: ZoneInfo) -> tuple[datetime | None, datetime | None]:
    if not venue_hours:
        return None, None
    m = re.search(r'(\d{1,2}):(\d{2})\s*[-–—~]\s*(\d{1,2}):(\d{2})', venue_hours)
    if not m:
        return None, None
    h1, m1, h2, m2 = (int(x) for x in m.groups())
    if not (0 <= h1 <= 23 and 0 <= m1 <= 59 and 0 <= h2 <= 23 and 0 <= m2 <= 59):
        return None, None
    return (
        datetime.combine(base_day, dt_time(h1, m1), tzinfo=local_tz),
        datetime.combine(base_day, dt_time(h2, m2), tzinfo=local_tz),
    )


def _evaluate_sequence(
    seq: list[int],
    stops: list[RouteStopInput],
    origin_pt: tuple[float, float] | None,
    dist_mat: list[list[float]],
    dur_mat: list[list[int]],
    origin_dist: list[float],
    origin_dur: list[int],
    deadlines: list[datetime | None],
    venue_windows: list[tuple[datetime | None, datetime | None]],
    start_dt: datetime,
) -> tuple[float, float, int, list[dict]]:
    """计算候选访问序列的综合代价分值：累加通行耗时，并对早于开门等待、超出截止时间、晚于闭馆及高优靠后施加惩罚。"""
    cursor = start_dt
    total_dist = 0.0
    total_travel_s = 0
    penalty = 0.0
    details: list[dict] = []
    prev_idx: int | None = None

    for pos, idx in enumerate(seq):
        if prev_idx is None:
            leg_m = origin_dist[idx] if origin_pt is not None else 0.0
            leg_s = origin_dur[idx] if origin_pt is not None else 0
        else:
            leg_m = dist_mat[prev_idx][idx]
            leg_s = dur_mat[prev_idx][idx]

        total_dist += leg_m
        total_travel_s += leg_s
        eta_start = cursor + timedelta(seconds=leg_s)

        v_open, v_close = venue_windows[idx]
        if v_open and eta_start < v_open:
            wait_s = int((v_open - eta_start).total_seconds())
            penalty += wait_s * 0.35
            eta_start = v_open

        dur_mins = stops[idx].duration_minutes or 30
        eta_end = eta_start + timedelta(minutes=dur_mins)

        dl = deadlines[idx]
        deadline_ok = True
        if dl is not None and eta_end > dl:
            deadline_ok = False
            late_s = (eta_end - dl).total_seconds()
            penalty += 3600.0 + late_s * 25.0

        if v_close and eta_start > v_close:
            penalty += 1800.0 + (eta_start - v_close).total_seconds() * 5.0

        if stops[idx].priority == 'high':
            penalty += pos * 90.0

        details.append({
            'task_id': stops[idx].task_id,
            'title': stops[idx].title,
            'location': stops[idx].location,
            'lng': stops[idx].lng,
            'lat': stops[idx].lat,
            'travel_from_prev_m': round(leg_m),
            'travel_from_prev_s': leg_s,
            'eta_start': eta_start.isoformat(),
            'eta_end': eta_end.isoformat(),
            'deadline_ok': deadline_ok,
        })
        cursor = eta_end
        prev_idx = idx

    score = float(total_travel_s) + penalty
    return score, total_dist, total_travel_s, details


@router.post('/optimize-route')
def optimize_route(body: OptimizeRouteRequest):
    """计算多任务最优顺路顺序：7 站以内穷举全排列求精确最优解，超过 7 站结合贪心初解与局部邻域搜索求解。"""
    local_tz = _parse_tz(body.timezone)
    if body.start_time:
        try:
            start_dt = datetime.fromisoformat(body.start_time)
            if start_dt.tzinfo is None:
                start_dt = start_dt.replace(tzinfo=local_tz)
            else:
                start_dt = start_dt.astimezone(local_tz)
        except ValueError:
            raise HTTPException(422, '无效出发时间')
    else:
        start_dt = datetime.now(local_tz).replace(second=0, microsecond=0)

    stops = body.stops
    n = len(stops)
    speed = MODE_SPEED_MPS[body.mode]
    pts = [(s.lng, s.lat) for s in stops]
    origin_pt = (body.origin.lng, body.origin.lat) if body.origin else None

    dist_mat = [[0.0] * n for _ in range(n)]
    dur_mat = [[0] * n for _ in range(n)]
    for i in range(n):
        for j in range(n):
            if i != j:
                dm, ds = _leg_metrics(pts[i], pts[j], speed)
                dist_mat[i][j] = dm
                dur_mat[i][j] = ds

    origin_dist = [0.0] * n
    origin_dur = [0] * n
    if origin_pt is not None:
        for i in range(n):
            dm, ds = _leg_metrics(origin_pt, pts[i], speed)
            origin_dist[i] = dm
            origin_dur[i] = ds

    deadlines: list[datetime | None] = []
    venue_windows: list[tuple[datetime | None, datetime | None]] = []
    for s in stops:
        dl_dt = None
        if s.deadline:
            try:
                dl_dt = time(s.deadline).astimezone(local_tz)
            except ValueError:
                dl_dt = None
        deadlines.append(dl_dt)
        venue_windows.append(_parse_venue_close(s.venue_hours, start_dt.date(), local_tz))

    def eval_seq(seq: list[int]):
        return _evaluate_sequence(
            seq, stops, origin_pt, dist_mat, dur_mat, origin_dist, origin_dur, deadlines, venue_windows, start_dt
        )

    orig_seq = list(range(n))
    orig_score, orig_dist, orig_dur, orig_details = eval_seq(orig_seq)

    best_seq = orig_seq
    best_res = (orig_score, orig_dist, orig_dur, orig_details)

    if n <= 7:
        for perm in itertools.permutations(range(n)):
            cand = list(perm)
            res = eval_seq(cand)
            if res[0] < best_res[0] - 1e-6:
                best_seq = cand
                best_res = res
    else:
        # 多起点贪心构造初解（兼顾最近通行耗时、高优先级与截止紧迫度），再交替执行局部邻域优化
        seeds = [orig_seq]
        remaining = set(range(n))
        greedy: list[int] = []
        while remaining:
            cur_last = greedy[-1] if greedy else None
            best_next = min(
                remaining,
                key=lambda idx: (
                    (dur_mat[cur_last][idx] if cur_last is not None else origin_dur[idx])
                    + (0 if stops[idx].priority == 'high' else 180)
                    + (0 if deadlines[idx] is None else max(0.0, (deadlines[idx] - start_dt).total_seconds()) * 0.05)
                ),
            )
            greedy.append(best_next)
            remaining.remove(best_next)
        seeds.append(greedy)

        for seed in seeds:
            cur = list(seed)
            cur_res = eval_seq(cur)
            improved = True
            while improved:
                improved = False
                # `2-opt` 子路径反转，消除路线交叉绕行
                for i in range(n - 1):
                    for j in range(i + 1, n):
                        cand = cur[:i] + cur[i:j + 1][::-1] + cur[j + 1:]
                        res = eval_seq(cand)
                        if res[0] < cur_res[0] - 1e-6:
                            cur, cur_res = cand, res
                            improved = True
                # `Or-opt` 单站点抽离重插，微调受截止时间或场馆时段限制的站点次序
                for i in range(n):
                    node = cur[i]
                    without = cur[:i] + cur[i + 1:]
                    for j in range(n):
                        if j == i:
                            continue
                        cand = without[:j] + [node] + without[j:]
                        res = eval_seq(cand)
                        if res[0] < cur_res[0] - 1e-6:
                            cur, cur_res = cand, res
                            improved = True
            if cur_res[0] < best_res[0] - 1e-6:
                best_seq = cur
                best_res = cur_res

    _, opt_dist, opt_dur, opt_details = best_res
    saved_dist = max(0, round(orig_dist - opt_dist))
    saved_dur = max(0, int(orig_dur - opt_dur))
    changed = best_seq != orig_seq
    all_ddl_ok = all(d['deadline_ok'] for d in opt_details)

    if changed and saved_dur >= 60:
        summary = f'已重排 {n} 个任务顺序：预计少走 {saved_dist} 米，节省约 {max(1, round(saved_dur / 60))} 分钟通勤'
    elif changed:
        summary = f'已结合截止时间与顺路原则优化 {n} 个任务顺序（总计约 {round(opt_dist)} 米）'
    else:
        summary = f'当前顺序已是综合效率最优路线（共 {n} 站，约 {round(opt_dist)} 米）'
    if not all_ddl_ok:
        summary += '；部分任务临近或超出截止时间，请优先处理标红项'

    return {
        'mode': body.mode,
        'start_time': start_dt.isoformat(),
        'origin': body.origin.model_dump() if body.origin else None,
        'changed': changed,
        'ordered_task_ids': [stops[i].task_id for i in best_seq],
        'stops': opt_details,
        'original_distance_m': round(orig_dist),
        'original_duration_s': int(orig_dur),
        'optimized_distance_m': round(opt_dist),
        'optimized_duration_s': int(opt_dur),
        'saved_distance_m': saved_dist,
        'saved_duration_s': saved_dur,
        'summary': summary,
    }


@router.post('/apply-route-plan')
def apply_route_plan(body: ApplyRoutePlanRequest):
    """将顺路路线优化后的各站起止时间同步写入当日已确认排程方案，并记录路线同步变更明细。"""
    local_tz = _parse_tz(body.timezone)
    target_day = _parse_day(body.day, local_tz)
    day_start = datetime(target_day.year, target_day.month, target_day.day, 0, 0, tzinfo=local_tz).astimezone(timezone.utc)
    day_end = (datetime(target_day.year, target_day.month, target_day.day, 0, 0, tzinfo=local_tz) + timedelta(days=1)).astimezone(timezone.utc)

    new_items: list[dict] = []
    for idx, item in enumerate(body.items):
        s_dt = time(item.start_at)
        e_dt = time(item.end_at)
        if e_dt <= s_dt:
            raise HTTPException(422, f'任务「{item.title}」的结束时间必须晚于开始时间')
        new_items.append({
            'task_id': item.task_id,
            'title': item.title,
            'location': item.location,
            'start_at': s_dt.isoformat(),
            'end_at': e_dt.isoformat(),
            'chained_with_previous': idx > 0,
            'route_optimized': True,
        })

    with connect() as conn:
        active = current_plan(conn)
        if active:
            data = dict(active['data'])
            before_items = list(data.get('items') or [])
            kept_items = [
                it for it in before_items
                if not (it.get('start_at') and it.get('end_at') and time(it['start_at']) < day_end and time(it['end_at']) > day_start)
            ]
            merged = sorted(kept_items + new_items, key=lambda x: x.get('start_at') or '')
            data['items'] = merged
            reason_text = body.summary or f'已按高德地图最优顺路顺序同步 {len(new_items)} 项任务'
            data['explanation'] = reason_text
            conn.execute('UPDATE plans SET data = %s WHERE id = %s', (Jsonb(data), active['id']))
            plan_id = str(active['id'])
            record_plan_change(conn, active['id'], 'map_route_sync', reason_text, before_items, merged, confirmed=True)
        else:
            plan_id = str(uuid4())
            reason_text = body.summary or f'已按高德地图最优顺路顺序创建 {len(new_items)} 项任务计划'
            data = {
                'settings': {
                    'start_at': day_start.isoformat(),
                    'end_at': day_end.isoformat(),
                    'buffer_minutes': 10,
                    'respect_rest_hours': True,
                    'timezone': body.timezone,
                },
                'items': new_items,
                'unscheduled': [],
                'explanation': reason_text,
            }
            conn.execute(
                "INSERT INTO plans(id, status, data) VALUES (%s, 'confirmed', %s)",
                (plan_id, Jsonb(data)),
            )
            record_plan_change(conn, plan_id, 'map_route_sync', reason_text, [], new_items, confirmed=True)

    return {'ok': True, 'plan_id': plan_id, 'count': len(new_items), 'day': target_day.isoformat()}
