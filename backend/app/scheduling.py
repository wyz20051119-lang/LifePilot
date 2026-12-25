"""时空约束与同地点顺路连办排程引擎，兼顾夜间作息避让、场馆开放时段与局部微调稳定性。"""
from __future__ import annotations

import re
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo

VENUE_HOURS: tuple[tuple[tuple[str, ...], str, tuple[int, int], tuple[int, int]], ...] = (
    (('菜鸟驿站', '快递驿站'), '快递驿站', (9, 0), (21, 0)),
    (('图书馆',), '图书馆', (8, 0), (22, 0)),
    (('教务处', '行政楼', '财务处', '学生处'), '行政办公', (8, 30), (17, 30)),
    (('校医院',), '校医院', (8, 0), (17, 30)),
    (('打印店',), '打印店', (8, 0), (21, 30)),
    (('食堂',), '食堂', (7, 0), (20, 30)),
    (('体育馆',), '体育馆', (8, 0), (21, 30)),
)

REST_END_HOUR = 8
REST_START_HOUR = 23


def time(value: str) -> datetime:
    return datetime.fromisoformat(value).astimezone(timezone.utc)


def venue_rule(location: str | None) -> tuple[str, tuple[int, int], tuple[int, int], str] | None:
    """根据地点文本匹配预置校园或生活场馆的开放时间规则。"""
    if not location:
        return None
    text = location.strip()
    if not text:
        return None
    for keywords, label, open_hm, close_hm in VENUE_HOURS:
        if any(keyword in text for keyword in keywords):
            hours = f'{open_hm[0]:02d}:{open_hm[1]:02d}–{close_hm[0]:02d}:{close_hm[1]:02d}'
            return label, open_hm, close_hm, hours
    return None


def normalize_zone(location: str | None) -> str | None:
    """提取任务所属空间分区名称，剥离具体楼层与房间号以便识别同区域顺路事项。"""
    if not location:
        return None
    text = location.strip()
    if not text:
        return None
    rule = venue_rule(text)
    if rule:
        return rule[0]
    cleaned = re.sub(r'([一二三四五六七八九十\d]+[楼层室号座])+$', '', text).strip()
    return (cleaned or text).lower()


def _iter_local_dates(start_utc: datetime, end_utc: datetime, local_tz):
    day = start_utc.astimezone(local_tz).date()
    last_day = end_utc.astimezone(local_tz).date()
    while day <= last_day:
        yield day
        day += timedelta(days=1)


def _quiet_intervals(start_utc: datetime, end_utc: datetime, local_tz) -> list[tuple[datetime, datetime]]:
    """计算排程区间内每天 `23:00` 至次日 `08:00` 的夜间静默休息时间段。"""
    intervals: list[tuple[datetime, datetime]] = []
    for day in _iter_local_dates(start_utc, end_utc, local_tz):
        morning_start = datetime(day.year, day.month, day.day, 0, 0, tzinfo=local_tz).astimezone(timezone.utc)
        morning_end = datetime(day.year, day.month, day.day, REST_END_HOUR, 0, tzinfo=local_tz).astimezone(timezone.utc)
        night_start = datetime(day.year, day.month, day.day, REST_START_HOUR, 0, tzinfo=local_tz).astimezone(timezone.utc)
        next_day = day + timedelta(days=1)
        night_end = datetime(next_day.year, next_day.month, next_day.day, 0, 0, tzinfo=local_tz).astimezone(timezone.utc)
        for left, right in ((morning_start, morning_end), (night_start, night_end)):
            clamped_left = max(left, start_utc)
            clamped_right = min(right, end_utc)
            if clamped_right > clamped_left:
                intervals.append((clamped_left, clamped_right))
    return intervals


def _daytime_minutes(start_utc: datetime, end_utc: datetime, quiet: list[tuple[datetime, datetime]]) -> float:
    total = max(0.0, (end_utc - start_utc).total_seconds() / 60.0)
    quiet_total = sum((right - left).total_seconds() / 60.0 for left, right in quiet)
    return max(0.0, total - quiet_total)


def _within_venue_hours(begin_utc: datetime, finish_utc: datetime, rule, local_tz) -> bool:
    """校验候选起止时刻是否处于场馆单日营业时段内。"""
    if rule is None:
        return True
    _, (open_h, open_m), (close_h, close_m), _ = rule
    b_local = begin_utc.astimezone(local_tz)
    f_local = finish_utc.astimezone(local_tz)
    if b_local.date() != f_local.date():
        # 跨自然日的时段直接判定为超出单日场馆开放窗口
        return False
    open_dt = datetime(b_local.year, b_local.month, b_local.day, open_h, open_m, tzinfo=local_tz)
    close_dt = datetime(b_local.year, b_local.month, b_local.day, close_h, close_m, tzinfo=local_tz)
    return b_local >= open_dt and f_local <= close_dt


def _venue_open_starts(start_utc: datetime, limit_utc: datetime, rule, local_tz) -> list[datetime]:
    if rule is None:
        return []
    _, (open_h, open_m), _, _ = rule
    starts: list[datetime] = []
    for day in _iter_local_dates(start_utc, limit_utc, local_tz):
        open_dt = datetime(day.year, day.month, day.day, open_h, open_m, tzinfo=local_tz).astimezone(timezone.utc)
        if start_utc <= open_dt <= limit_utc:
            starts.append(open_dt)
    return starts


def _simulate_schedule(
    ordered_tasks: list[dict],
    frozen_entries: list[tuple[dict, datetime, datetime]],
    fixed_buffered: list[tuple[datetime, datetime]],
    quiet_blocks: list[tuple[datetime, datetime]],
    start: datetime,
    end: datetime,
    buffer: timedelta,
    local_tz,
) -> tuple[list[dict], list[dict]]:
    """在固定日程、夜间休息、场馆时段与跨区移动缓冲约束下，按给定顺序贪心搜索最早可行时段。"""
    placed: list[tuple[datetime, datetime, str | None, dict]] = []
    unscheduled: list[dict] = []

    def fits(begin: datetime, finish: datetime, zone: str | None, rule) -> bool:
        if begin < start or finish > end:
            return False
        if not _within_venue_hours(begin, finish, rule, local_tz):
            return False
        if any(not (finish <= ql or begin >= qr) for ql, qr in quiet_blocks):
            return False
        if any(not (finish <= fl or begin >= fr) for fl, fr in fixed_buffered):
            return False
        for pb, pf, pz, _ in placed:
            if zone is not None and pz == zone:
                if not (finish <= pb or begin >= pf):
                    return False
            else:
                if not (finish + buffer <= pb or begin >= pf + buffer):
                    return False
        return True

    for task, begin, finish in frozen_entries:
        placed.append((begin, finish, normalize_zone(task.get('location')), task))

    for task in ordered_tasks:
        if task['duration_minutes'] is None:
            unscheduled.append(dict(task_id=task['id'], title=task['title'], reason='预计耗时待补充，未擅自估计'))
            continue
        length = timedelta(minutes=task['duration_minutes'])
        limit = min(end, time(task['deadline'])) if task['deadline'] else end
        if limit <= start:
            unscheduled.append(dict(task_id=task['id'], title=task['title'], reason='截止时间已早于可安排区间'))
            continue

        zone = normalize_zone(task.get('location'))
        rule = venue_rule(task.get('location'))

        # 枚举所有紧贴约束边界的候选起点；相邻任务位于同一空间分区时免除移动缓冲以顺路连办
        candidate_starts = {start}
        for _, fr in fixed_buffered:
            if start <= fr <= limit - length:
                candidate_starts.add(fr)
        for _, qr in quiet_blocks:
            if start <= qr <= limit - length:
                candidate_starts.add(qr)
        for _, pf, pz, _ in placed:
            next_start = pf if (zone is not None and pz == zone) else pf + buffer
            if start <= next_start <= limit - length:
                candidate_starts.add(next_start)
        for open_dt in _venue_open_starts(start, limit, rule, local_tz):
            if start <= open_dt <= limit - length:
                candidate_starts.add(open_dt)

        chosen_begin: datetime | None = None
        for begin in sorted(candidate_starts):
            finish = begin + length
            if finish > limit:
                break
            if fits(begin, finish, zone, rule):
                chosen_begin = begin
                break

        if chosen_begin is not None:
            placed.append((chosen_begin, chosen_begin + length, zone, task))
        else:
            if rule is not None:
                reason = f'超出{rule[0]}开放时段（{rule[3]}）或可用时段不足，无法同时满足耗时、截止时间和缓冲约束'
            else:
                reason = '可用时段不足，无法同时满足耗时、截止时间和缓冲约束'
            unscheduled.append(dict(task_id=task['id'], title=task['title'], reason=reason))

    placed.sort(key=lambda entry: (entry[0], entry[3]['id']))
    items: list[dict] = []
    for idx, (begin, finish, zone, task) in enumerate(placed):
        rule = venue_rule(task.get('location'))
        chained = False
        saved_min = 0
        if idx > 0 and zone is not None:
            prev_begin, prev_finish, prev_zone, _ = placed[idx - 1]
            if prev_zone == zone and buffer > timedelta():
                gap = begin - prev_finish
                has_intervening_event = any(
                    not (begin <= fl or prev_finish >= fr) for fl, fr in fixed_buffered
                )
                if timedelta() <= gap < buffer and not has_intervening_event:
                    chained = True
                    saved_min = int(round((buffer - gap).total_seconds() / 60.0))
        items.append(dict(
            task_id=task['id'],
            title=task['title'],
            location=task['location'],
            start_at=begin.isoformat(),
            end_at=finish.isoformat(),
            chained_with_previous=chained,
            buffer_saved_minutes=saved_min,
            venue_hours=rule[3] if rule else None,
        ))
    return items, unscheduled


def _zone_clustered_order(base_order: list[dict]) -> list[dict]:
    """以各分区最早截止的任务为锚点，将同分区的后续任务聚拢相邻排列以促成顺路连办。"""
    remaining = list(base_order)
    result: list[dict] = []
    while remaining:
        head = remaining.pop(0)
        result.append(head)
        zone = normalize_zone(head.get('location'))
        if zone is not None:
            same_zone = [task for task in remaining if normalize_zone(task.get('location')) == zone]
            if same_zone:
                remaining = [task for task in remaining if normalize_zone(task.get('location')) != zone]
                result.extend(same_zone)
    return result


def _score_schedule(items: list[dict], unscheduled: list[dict], tasks_by_id: dict[str, dict], old_items: dict[str, dict]) -> tuple:
    """生成候选排程多维评分元组：优先减少高优与带截止任务的漏排，再比拼排出数量、节省缓冲与原计划改动幅度。"""
    high_unscheduled = sum(1 for item in unscheduled if tasks_by_id[item['task_id']]['priority'] == 'high')
    deadline_unscheduled = sum(1 for item in unscheduled if tasks_by_id[item['task_id']].get('deadline'))
    saved_buffer = sum(item.get('buffer_saved_minutes', 0) for item in items)
    new_map = {item['task_id']: item for item in items}
    moved_count = 0
    shift_minutes = 0.0
    for tid, old in old_items.items():
        new = new_map.get(tid)
        if new and (old['start_at'], old['end_at']) != (new['start_at'], new['end_at']):
            moved_count += 1
            shift_minutes += abs((time(new['start_at']) - time(old['start_at'])).total_seconds()) / 60.0
    return (-high_unscheduled, -deadline_unscheduled, len(items), saved_buffer, -moved_count, -round(shift_minutes, 2))


def _resolve_local_tz(settings: dict, raw_start: datetime):
    """确定排程使用的本地时区：优先取显式时区名，其次取起始时间偏移量，纯 `UTC` 输入默认按 `Asia/Shanghai` 解释。"""
    tz_name = settings.get('timezone')
    if tz_name:
        return ZoneInfo(tz_name)
    offset = raw_start.utcoffset()
    if offset is not None and offset != timedelta():
        return raw_start.tzinfo
    # 旧版前端 `.toISOString()` 会发送不带本地偏移的 `Z` 结尾时间，默认回退到 `Asia/Shanghai`
    return ZoneInfo('Asia/Shanghai')


def build_plan(tasks, events, settings, base=None, now=None, preserve=True):
    """构建排程方案：开启保留模式时先冻结仍满足约束的既有安排，再对比多种启发式任务序列选出最优解。"""
    now = now or datetime.now(timezone.utc)
    rounded = now.replace(second=0, microsecond=0) + (timedelta(minutes=1) if now.second or now.microsecond else timedelta())
    raw_start = datetime.fromisoformat(settings['start_at'])
    local_tz = _resolve_local_tz(settings, raw_start)
    start = max(raw_start.astimezone(timezone.utc), rounded)
    end = time(settings['end_at'])
    buffer = timedelta(minutes=settings['buffer_minutes'])
    respect_rest_hours = settings.get('respect_rest_hours', True)

    fixed_buffered = [(time(event['start_at']) - buffer, time(event['end_at']) + buffer) for event in events]
    candidate_quiet = _quiet_intervals(start, end, local_tz) if respect_rest_hours else []
    rest_hours_applied = bool(candidate_quiet and _daytime_minutes(start, end, candidate_quiet) >= 60.0)
    quiet_blocks = candidate_quiet if rest_hours_applied else []

    pending = {task['id']: task for task in tasks if task['status'] != 'done'}
    tasks_by_id = dict(pending)
    old_items = {item['task_id']: item for item in (base or {}).get('items', [])}

    # 第一步：在 `preserve=True` 局部微调模式下优先冻结仍合法的原计划时段，尽可能减少时间线变动
    frozen: list[tuple[dict, datetime, datetime]] = []
    if preserve:
        frozen_zones: list[tuple[datetime, datetime, str | None]] = []
        for old in sorted(old_items.values(), key=lambda item: time(item['start_at'])):
            task = pending.get(old['task_id'])
            if not task or task['duration_minutes'] is None:
                continue
            begin, finish = time(old['start_at']), time(old['end_at'])
            zone = normalize_zone(task.get('location'))
            rule = venue_rule(task.get('location'))
            if finish - begin != timedelta(minutes=task['duration_minutes']):
                continue
            if task['deadline'] and finish > time(task['deadline']):
                continue
            if begin < start or finish > end:
                continue
            if not _within_venue_hours(begin, finish, rule, local_tz):
                continue
            if any(not (finish <= ql or begin >= qr) for ql, qr in quiet_blocks):
                continue
            if any(not (finish <= fl or begin >= fr) for fl, fr in fixed_buffered):
                continue
            conflict = False
            for pb, pf, pz in frozen_zones:
                if zone is not None and pz == zone:
                    if not (finish <= pb or begin >= pf):
                        conflict = True
                        break
                else:
                    if not (finish + buffer <= pb or begin >= pf + buffer):
                        conflict = True
                        break
            if not conflict:
                frozen.append((task, begin, finish))
                frozen_zones.append((begin, finish, zone))
                del pending[task['id']]

    priority_rank = {'high': 0, 'normal': 1, 'low': 2}
    remaining_list = list(pending.values())

    edf_order = sorted(
        remaining_list,
        key=lambda t: (time(t['deadline']) if t['deadline'] else end, 0 if t['deadline'] else 1, priority_rank[t['priority']], t['id']),
    )
    candidate_orders = [edf_order]
    clustered_edf = _zone_clustered_order(edf_order)
    if clustered_edf != edf_order:
        candidate_orders.append(clustered_edf)

    if not preserve:
        priority_order = sorted(
            remaining_list,
            key=lambda t: (priority_rank[t['priority']], time(t['deadline']) if t['deadline'] else end, 0 if t['deadline'] else 1, t['id']),
        )
        venue_tight_order = sorted(
            remaining_list,
            key=lambda t: (
                0 if venue_rule(t.get('location')) else 1,
                venue_rule(t.get('location'))[2] if venue_rule(t.get('location')) else (24, 0),
                time(t['deadline']) if t['deadline'] else end,
                0 if t['deadline'] else 1,
                priority_rank[t['priority']],
                t['id'],
            ),
        )
        for extra in (priority_order, _zone_clustered_order(priority_order), venue_tight_order):
            if extra not in candidate_orders:
                candidate_orders.append(extra)

    best_items: list[dict] = []
    best_unscheduled: list[dict] = []
    best_score: tuple | None = None

    for order in candidate_orders:
        cand_items, cand_unscheduled = _simulate_schedule(
            order, frozen, fixed_buffered, quiet_blocks, start, end, buffer, local_tz,
        )
        score = _score_schedule(cand_items, cand_unscheduled, tasks_by_id, old_items)
        if best_score is None or score > best_score:
            best_score = score
            best_items = cand_items
            best_unscheduled = cand_unscheduled

    items = best_items
    unscheduled = best_unscheduled
    new_items = {item['task_id']: item for item in items}
    reasons = {item['task_id']: item['reason'] for item in unscheduled}
    changes = []
    for task_id in sorted(old_items.keys() | new_items.keys()):
        old, new = old_items.get(task_id), new_items.get(task_id)
        kind = (
            'added' if old is None
            else 'removed' if new is None
            else 'unchanged' if (old['start_at'], old['end_at']) == (new['start_at'], new['end_at'])
            else 'moved'
        )
        if kind == 'added':
            if new and new.get('chained_with_previous'):
                reason = f"按截止时间与同地点顺路连办安排（节省 {new.get('buffer_saved_minutes', 0)} 分钟往返缓冲）"
            else:
                reason = '按截止时间、优先级、场馆时段与可用空档安排'
        elif kind == 'unchanged':
            reason = '未受变化影响，保留原安排'
        elif kind == 'moved':
            reason = (
                '原时段已过或与新日程、耗时、截止时间、场馆时段或缓冲约束冲突'
                if preserve else '全局重排优化（兼顾截止时间、优先级与同地点顺路连办）'
            )
        else:
            reason = reasons.get(task_id, '任务已完成或删除，不再安排')
        changes.append(dict(task_id=task_id, title=(new or old)['title'], kind=kind, before=old, after=new, reason=reason))

    saved_buffer_minutes = sum(item.get('buffer_saved_minutes', 0) for item in items)
    chained_pairs = sum(1 for item in items if item.get('chained_with_previous'))
    used_venues = sorted({
        f"{venue_rule(item['location'])[0]}({item['venue_hours']})"
        for item in items if item.get('venue_hours') and venue_rule(item['location'])
    })

    warnings = []
    if chained_pairs > 0:
        warnings.append(f'已启用同地点顺路连办（{chained_pairs} 组，预计节省 {saved_buffer_minutes} 分钟往返缓冲）。')
    if rest_hours_applied:
        warnings.append('已自动避开夜间作息时段（23:00–08:00）。')
    if used_venues:
        warnings.append(f"已结合场馆开放时段排程：{'、'.join(used_venues)}。")
    warnings.append('当前缓冲由你设置，暂未接入实时地图路况；跨区移动请预留充足余量。')
    if any(not task['location'] for task in tasks if task['id'] in new_items):
        warnings.append('部分任务缺少地点，请在执行前核对地点和移动时间。')
    if any(not task['deadline'] for task in tasks if task['id'] in new_items):
        warnings.append('部分任务未设置截止时间，仅依据所选区间安排，请核对实际期限。')
    if start > raw_start.astimezone(timezone.utc):
        warnings.append('所选区间已部分过去，方案只安排当前时刻之后的剩余时间。')

    metrics = dict(
        scheduled_count=len(items),
        unscheduled_count=len(unscheduled),
        moved_count=sum(change['kind'] == 'moved' for change in changes),
        shift_minutes=round(
            sum(
                abs((time(change['after']['start_at']) - time(change['before']['start_at'])).total_seconds()) / 60
                for change in changes if change['kind'] == 'moved'
            ),
            2,
        ),
        saved_buffer_minutes=saved_buffer_minutes,
        chained_pairs=chained_pairs,
    )
    return dict(
        **settings,
        effective_start_at=start.isoformat(),
        algorithm='smart-spatiotemporal-v2',
        metrics=metrics,
        items=items,
        unscheduled=unscheduled,
        changes=changes,
        fixed_events=events,
        warnings=warnings,
    )
