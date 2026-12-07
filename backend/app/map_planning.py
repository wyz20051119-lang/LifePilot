"""Baidu Map planning config, daily ordered stops aggregation, and geocode caching."""
from __future__ import annotations

import os
from datetime import date as date_type, datetime, timedelta, timezone
from typing import Annotated
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from fastapi import APIRouter, HTTPException, Query
from pydantic import BaseModel, ConfigDict, Field, StringConstraints

from .database import connect
from .planning import current as current_plan
from .scheduling import normalize_zone, time, venue_rule

router = APIRouter(prefix='/map', tags=['map'])

TRAVEL_MODES = [
    {'id': 'walking', 'label': '步行', 'hint': '适合校园内与短距离办事'},
    {'id': 'riding', 'label': '骑行', 'hint': '适合校园跨区与周边街区'},
    {'id': 'transit', 'label': '公交地铁', 'hint': '适合城市跨区与长距离通勤'},
    {'id': 'driving', 'label': '驾车', 'hint': '适合跨城或打车出行'},
]


def init_map_tables(conn) -> None:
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
