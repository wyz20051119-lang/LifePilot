"""2D Timetable Grid Reconstruction, School Bell Schedules, and ICS/CSV/WakeUp File Importers."""
from __future__ import annotations

import csv
import io
import json
import re
from datetime import date, datetime, time as dt_time, timedelta
from typing import Any
from zoneinfo import ZoneInfo

WEEKDAY_CN = ('周一', '周二', '周三', '周四', '周五', '周六', '周日')
WEEKDAY_MAP = {
    '一': 0, '二': 1, '三': 2, '四': 3, '五': 4, '六': 5, '日': 6, '天': 6,
    '1': 0, '2': 1, '3': 2, '4': 3, '5': 4, '6': 5, '7': 6,
    'mon': 0, 'tue': 1, 'wed': 2, 'thu': 3, 'fri': 4, 'sat': 5, 'sun': 6,
    'mo': 0, 'tu': 1, 'we': 2, 'th': 3, 'fr': 4, 'sa': 5, 'su': 6,
}

BELL_PRESETS: dict[str, dict[str, Any]] = {
    'standard_800': {
        'id': 'standard_800',
        'label': '标准高校作息（08:00 起）',
        'periods': [
            {'period': 1, 'start': '08:00', 'end': '08:45'},
            {'period': 2, 'start': '08:55', 'end': '09:40'},
            {'period': 3, 'start': '10:00', 'end': '10:45'},
            {'period': 4, 'start': '10:55', 'end': '11:40'},
            {'period': 5, 'start': '14:00', 'end': '14:45'},
            {'period': 6, 'start': '14:55', 'end': '15:40'},
            {'period': 7, 'start': '16:00', 'end': '16:45'},
            {'period': 8, 'start': '16:55', 'end': '17:40'},
            {'period': 9, 'start': '19:00', 'end': '19:45'},
            {'period': 10, 'start': '19:55', 'end': '20:40'},
            {'period': 11, 'start': '20:50', 'end': '21:35'},
            {'period': 12, 'start': '21:45', 'end': '22:30'},
        ],
    },
    'upc_820': {
        'id': 'upc_820',
        'label': '08:20 起（中国石油大学等工科高校）',
        'periods': [
            {'period': 1, 'start': '08:20', 'end': '09:05'},
            {'period': 2, 'start': '09:10', 'end': '09:55'},
            {'period': 3, 'start': '10:15', 'end': '11:00'},
            {'period': 4, 'start': '11:05', 'end': '11:50'},
            {'period': 5, 'start': '14:00', 'end': '14:45'},
            {'period': 6, 'start': '14:50', 'end': '15:35'},
            {'period': 7, 'start': '15:55', 'end': '16:40'},
            {'period': 8, 'start': '16:45', 'end': '17:30'},
            {'period': 9, 'start': '19:00', 'end': '19:45'},
            {'period': 10, 'start': '19:50', 'end': '20:35'},
            {'period': 11, 'start': '20:45', 'end': '21:30'},
            {'period': 12, 'start': '21:35', 'end': '22:15'},
        ],
    },
    'morning_830': {
        'id': 'morning_830',
        'label': '08:30 起（综合高校作息）',
        'periods': [
            {'period': 1, 'start': '08:30', 'end': '09:15'},
            {'period': 2, 'start': '09:20', 'end': '10:05'},
            {'period': 3, 'start': '10:25', 'end': '11:10'},
            {'period': 4, 'start': '11:15', 'end': '12:00'},
            {'period': 5, 'start': '14:00', 'end': '14:45'},
            {'period': 6, 'start': '14:50', 'end': '15:35'},
            {'period': 7, 'start': '15:55', 'end': '16:40'},
            {'period': 8, 'start': '16:45', 'end': '17:30'},
            {'period': 9, 'start': '19:00', 'end': '19:45'},
            {'period': 10, 'start': '19:50', 'end': '20:35'},
            {'period': 11, 'start': '20:45', 'end': '21:30'},
            {'period': 12, 'start': '21:35', 'end': '22:15'},
        ],
    },
}


def resolve_bell_schedule(
    preset_id: str | None = None,
    custom_periods: list[dict[str, Any]] | None = None,
) -> list[dict[str, Any]]:
    if custom_periods:
        cleaned: list[dict[str, Any]] = []
        for idx, item in enumerate(custom_periods, start=1):
            p = int(item.get('period') or idx)
            s = str(item.get('start') or '').strip()
            e = str(item.get('end') or '').strip()
            if re.match(r'^\d{1,2}:\d{2}$', s) and re.match(r'^\d{1,2}:\d{2}$', e):
                cleaned.append({'period': p, 'start': s.zfill(5), 'end': e.zfill(5)})
        if cleaned:
            cleaned.sort(key=lambda x: x['period'])
            return cleaned
    preset = BELL_PRESETS.get(preset_id or 'standard_800') or BELL_PRESETS['standard_800']
    return [dict(item) for item in preset['periods']]


def _parse_hm(hm: str) -> dt_time | None:
    m = re.match(r'^(\d{1,2})[:：](\d{2})$', hm.strip())
    if not m:
        return None
    h, mi = int(m.group(1)), int(m.group(2))
    if 0 <= h <= 23 and 0 <= mi <= 59:
        return dt_time(h, mi)
    return None


def periods_to_clock(start_p: int, end_p: int, schedule: list[dict[str, Any]]) -> tuple[dt_time, dt_time] | None:
    by_p = {int(item['period']): item for item in schedule}
    if not by_p:
        return None
    max_p = max(by_p)
    min_p = min(by_p)
    sp = max(min_p, min(max_p, start_p))
    ep = max(sp, min(max_p, end_p))
    s_item = by_p.get(sp)
    e_item = by_p.get(ep)
    if not s_item or not e_item:
        return None
    st = _parse_hm(s_item['start'])
    et = _parse_hm(e_item['end'])
    if st and et and et > st:
        return st, et
    return None


def week_matches(text: str, target_week: int | None) -> bool:
    """Check whether a course cell's week expression (e.g. 1-16周, 单周, 3-9周(双)) includes target_week."""
    if target_week is None or target_week <= 0 or not text:
        return True
    # Check explicit odd/even week marker
    has_odd = bool(re.search(r'(?:单周|\(单\)|（单）|单\))', text))
    has_even = bool(re.search(r'(?:双周|\(双\)|（双）|双\))', text))
    if has_odd and target_week % 2 == 0:
        return False
    if has_even and target_week % 2 == 1:
        return False

    week_exprs = re.findall(r'(\d{1,2}(?:\s*[-–—~]\s*\d{1,2})?(?:\s*[,，、]\s*\d{1,2}(?:\s*[-–—~]\s*\d{1,2})?)*)\s*周', text)
    if not week_exprs:
        return True
    allowed: set[int] = set()
    for expr in week_exprs:
        for part in re.split(r'[,，、]+', expr):
            part = part.strip()
            rng = re.match(r'^(\d{1,2})\s*[-–—~]\s*(\d{1,2})$', part)
            if rng:
                a, b = int(rng.group(1)), int(rng.group(2))
                for w in range(min(a, b), max(a, b) + 1):
                    allowed.add(w)
            elif part.isdigit():
                allowed.add(int(part))
    return (target_week in allowed) if allowed else True


def _detect_weekday_headers(boxes: list[dict], img_w: float, img_h: float) -> tuple[dict[int, float], float]:
    """Locate weekday columns (0..6 -> center x) and header bottom y."""
    top_limit = img_h * 0.28
    found: dict[int, tuple[float, float]] = {}  # weekday -> (cx, y_max)
    for b in boxes:
        if b['cy'] > top_limit:
            continue
        txt = b['text'].strip()
        m = re.search(r'(?:星期|周)([一二三四五六日天])', txt)
        wd: int | None = None
        if m:
            wd = WEEKDAY_MAP[m.group(1)]
        elif txt in ('一', '二', '三', '四', '五', '六', '日') and b['x_min'] > img_w * 0.12:
            wd = WEEKDAY_MAP[txt]
        else:
            low = txt.lower()
            for key in ('mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'):
                if low == key or low.startswith(key):
                    wd = WEEKDAY_MAP[key]
                    break
        if wd is not None and wd not in found:
            found[wd] = (b['cx'], b['y_max'])

    if len(found) < 3:
        return {}, 0.0

    header_bottom = max(v[1] for v in found.values())
    # Linearly interpolate missing weekday columns if at least 3 headers were detected
    sorted_wds = sorted(found.keys())
    col_x: dict[int, float] = {wd: found[wd][0] for wd in sorted_wds}
    diffs = [
        (col_x[sorted_wds[i + 1]] - col_x[sorted_wds[i]]) / (sorted_wds[i + 1] - sorted_wds[i])
        for i in range(len(sorted_wds) - 1)
        if sorted_wds[i + 1] > sorted_wds[i]
    ]
    if diffs:
        step = sorted(diffs)[len(diffs) // 2]
        ref_wd = sorted_wds[0]
        ref_x = col_x[ref_wd]
        max_wd = 6 if (max(sorted_wds) >= 5 or ref_x + step * 6 < img_w * 1.05) else 4
        for wd in range(0, max_wd + 1):
            if wd not in col_x:
                est = ref_x + (wd - ref_wd) * step
                if 0 < est < img_w:
                    col_x[wd] = est
    return col_x, header_bottom


def _detect_period_rows(
    boxes: list[dict],
    img_w: float,
    img_h: float,
    header_bottom: float,
    first_col_left: float,
    max_periods: int,
) -> dict[int, tuple[float, float]]:
    """Detect left-axis period rows (1..N -> (y_top, y_bottom))."""
    axis_limit_x = max(img_w * 0.14, first_col_left)
    anchors: dict[int, float] = {}
    for b in boxes:
        if b['cy'] <= header_bottom or b['cx'] > axis_limit_x:
            continue
        txt = b['text'].strip()
        m = re.match(r'^第?(\d{1,2})节?$', txt)
        if m:
            p = int(m.group(1))
            if 1 <= p <= max_periods and p not in anchors:
                anchors[p] = b['cy']

    body_top = header_bottom + 4.0
    body_bottom = max([b['y_max'] for b in boxes if b['y_min'] > header_bottom] or [img_h])
    if len(anchors) >= 3:
        sorted_ps = sorted(anchors.keys())
        diffs = [
            (anchors[sorted_ps[i + 1]] - anchors[sorted_ps[i]]) / (sorted_ps[i + 1] - sorted_ps[i])
            for i in range(len(sorted_ps) - 1)
            if sorted_ps[i + 1] > sorted_ps[i]
        ]
        row_h = sorted(diffs)[len(diffs) // 2] if diffs else max(24.0, (body_bottom - body_top) / max_periods)
        ref_p = sorted_ps[0]
        ref_y = anchors[ref_p]
        rows: dict[int, tuple[float, float]] = {}
        for p in range(1, max_periods + 1):
            cy = anchors.get(p, ref_y + (p - ref_p) * row_h)
            if cy - row_h * 0.6 <= body_bottom + row_h * 0.5:
                rows[p] = (cy - row_h * 0.5, cy + row_h * 0.5)
        return rows

    # Fallback: divide vertical body evenly into 10 periods
    n_rows = min(max_periods, 10)
    row_h = max(24.0, (body_bottom - body_top) / n_rows)
    return {p: (body_top + (p - 1) * row_h, body_top + p * row_h) for p in range(1, n_rows + 1)}


def _clean_course_title(lines: list[str]) -> str:
    kept: list[str] = []
    for ln in lines:
        s = ln.strip()
        if not s:
            continue
        # Drop pure week/period metadata lines from the main title if we already have a course name
        if kept and re.match(r'^[\[\(（]?\d{1,2}[-–—~,，\d\s]*周[\]\)）]?(?:单|双)?$', s):
            continue
        if kept and re.match(r'^第?\d{1,2}[-–—~]\d{1,2}节$', s):
            continue
        kept.append(s)
    title = ' '.join(kept)
    title = re.sub(r'\s+', ' ', title).strip(' -|·@')
    return title[:140]


def parse_timetable_grid(
    boxes: list[dict],
    img_size: tuple[int, int] | None,
    week_monday: date,
    tz: ZoneInfo,
    period_schedule: list[dict[str, Any]],
    target_week: int | None = None,
) -> tuple[list[dict[str, Any]], str]:
    """Reconstruct 2D timetable courses from OCR bounding boxes and return (events, structured_grid_text)."""
    if not boxes:
        return [], ''
    img_w = float(img_size[0]) if img_size else max(b['x_max'] for b in boxes)
    img_h = float(img_size[1]) if img_size else max(b['y_max'] for b in boxes)

    col_x, header_bottom = _detect_weekday_headers(boxes, img_w, img_h)
    if not col_x:
        return [], ''

    sorted_cols = sorted(col_x.items(), key=lambda kv: kv[1])
    col_step = (
        (sorted_cols[-1][1] - sorted_cols[0][1]) / max(1, len(sorted_cols) - 1)
        if len(sorted_cols) >= 2 else img_w / 7.0
    )
    first_col_left = max(0.0, sorted_cols[0][1] - col_step * 0.52)
    rows = _detect_period_rows(boxes, img_w, img_h, header_bottom, first_col_left, len(period_schedule))
    if not rows:
        return [], ''
    row_h = next(iter(rows.values()))[1] - next(iter(rows.values()))[0]

    # Assign body boxes to weekday columns
    by_col: dict[int, list[dict]] = {wd: [] for wd in col_x}
    for b in boxes:
        if b['cy'] <= header_bottom + 2.0 or b['cx'] < first_col_left:
            continue
        txt = b['text'].strip()
        # Skip pure clock times or period labels on left axis
        if re.match(r'^\d{1,2}[:：]\d{2}$', txt) or re.match(r'^第?\d{1,2}节?$', txt):
            continue
        nearest_wd = min(col_x.keys(), key=lambda wd: abs(b['cx'] - col_x[wd]))
        if abs(b['cx'] - col_x[nearest_wd]) <= col_step * 0.62:
            by_col[nearest_wd].append(b)

    events: list[dict[str, Any]] = []
    grid_lines: list[str] = []

    def y_to_period(y: float) -> int:
        return min(rows.keys(), key=lambda p: abs(y - (rows[p][0] + rows[p][1]) / 2.0))

    for wd in sorted(by_col.keys()):
        col_boxes = sorted(by_col[wd], key=lambda b: (b['y_min'], b['x_min']))
        if not col_boxes:
            continue

        # Cluster vertically adjacent lines belonging to the same course cell
        clusters: list[list[dict]] = []
        for b in col_boxes:
            if not clusters:
                clusters.append([b])
                continue
            prev = clusters[-1][-1]
            gap = b['y_min'] - prev['y_max']
            # Lines within the same course block have small vertical gap (< 0.55 * row_h)
            if gap <= max(16.0, row_h * 0.52):
                clusters[-1].append(b)
            else:
                clusters.append([b])

        for cluster in clusters:
            raw_lines = [c['text'] for c in cluster]
            joined = ' '.join(raw_lines)
            if len(joined.strip()) < 2:
                continue
            if not week_matches(joined, target_week):
                continue

            # Check explicit period expression inside cell first (e.g., "1-2节", "(3-4节)")
            explicit_p = re.search(r'(\d{1,2})\s*[-–—~]\s*(\d{1,2})\s*节', joined)
            if explicit_p:
                start_p, end_p = int(explicit_p.group(1)), int(explicit_p.group(2))
            else:
                top_y = min(c['y_min'] for c in cluster)
                bot_y = max(c['y_max'] for c in cluster)
                start_p = y_to_period(top_y + min(row_h * 0.25, (bot_y - top_y) * 0.3))
                end_p = y_to_period(bot_y - min(row_h * 0.2, (bot_y - top_y) * 0.2))
                # University courses are almost always at least 2 periods (1-2, 3-4, 5-6, 7-8, 9-10)
                if end_p <= start_p and start_p % 2 == 1 and (start_p + 1) in rows:
                    end_p = start_p + 1

            # Check explicit clock time inside cell
            tr = re.search(r'(\d{1,2})[:：](\d{2})\s*[-–—~到至]\s*(\d{1,2})[:：](\d{2})', joined)
            if tr:
                st = _parse_hm(f'{tr.group(1)}:{tr.group(2)}')
                et = _parse_hm(f'{tr.group(3)}:{tr.group(4)}')
                clock_pair = (st, et) if (st and et and et > st) else None
            else:
                clock_pair = periods_to_clock(start_p, end_p, period_schedule)
            if not clock_pair:
                continue

            day_date = week_monday + timedelta(days=wd)
            s_dt = datetime.combine(day_date, clock_pair[0], tzinfo=tz)
            e_dt = datetime.combine(day_date, clock_pair[1], tzinfo=tz)
            title = _clean_course_title(raw_lines)
            if not title:
                continue

            period_label = f'第{start_p}-{end_p}节' if end_p > start_p else f'第{start_p}节'
            grid_lines.append(
                f'[{WEEKDAY_CN[wd]} {period_label} {clock_pair[0].strftime("%H:%M")}-{clock_pair[1].strftime("%H:%M")}] {joined}'
            )
            events.append({
                'title': title,
                'start_at': s_dt.isoformat(),
                'end_at': e_dt.isoformat(),
                'weekday': wd,
                'period_label': period_label,
                'evidence': f'{WEEKDAY_CN[wd]} {period_label} · {joined}'[:160],
            })

    events.sort(key=lambda item: item['start_at'])
    return events, '\n'.join(grid_lines)


def parse_schedule_text_enhanced(
    text: str,
    week_monday: date,
    tz: ZoneInfo,
    period_schedule: list[dict[str, Any]],
    target_week: int | None = None,
) -> list[dict[str, Any]]:
    """Parse plain schedule text supporting both HH:MM-HH:MM and 第1-2节 expressions."""
    results: list[dict[str, Any]] = []
    lines = [ln.strip() for ln in re.split(r'[\r\n；;]+', text) if ln.strip()]
    current_day_offset = 0
    for line in lines:
        if not week_matches(line, target_week):
            continue
        wd = re.search(r'(?:星期|周)([一二三四五六日天])', line)
        if wd:
            current_day_offset = WEEKDAY_MAP[wd.group(1)]

        tr = re.search(r'(\d{1,2})[:：](\d{2})\s*[-–—~到至]\s*(\d{1,2})[:：](\d{2})', line)
        pr = re.search(r'第?(\d{1,2})\s*[-–—~到至]\s*(\d{1,2})\s*节', line)
        clock_pair: tuple[dt_time, dt_time] | None = None
        if tr:
            st = _parse_hm(f'{tr.group(1)}:{tr.group(2)}')
            et = _parse_hm(f'{tr.group(3)}:{tr.group(4)}')
            if st and et and et > st:
                clock_pair = (st, et)
        elif pr:
            clock_pair = periods_to_clock(int(pr.group(1)), int(pr.group(2)), period_schedule)
        if not clock_pair:
            continue

        day_date = week_monday + timedelta(days=current_day_offset)
        s_dt = datetime.combine(day_date, clock_pair[0], tzinfo=tz)
        e_dt = datetime.combine(day_date, clock_pair[1], tzinfo=tz)
        title = re.sub(r'(?:星期|周)[一二三四五六日天]', '', line)
        title = re.sub(r'\d{1,2}[:：]\d{2}\s*[-–—~到至]\s*\d{1,2}[:：]\d{2}', '', title)
        title = re.sub(r'第?\d{1,2}\s*[-–—~到至]\s*\d{1,2}\s*节', '', title)
        title = re.sub(r'(上午|下午|晚上|中午)', '', title).strip(' ：:，,|-[]【】')
        results.append({
            'title': (title or '固定日程')[:140],
            'start_at': s_dt.isoformat(),
            'end_at': e_dt.isoformat(),
            'evidence': line[:160],
        })
    return results


# ---------------------------------------------------------------------------
# ICS / CSV / WakeUp File Import Parsers (100% deterministic accuracy)
# ---------------------------------------------------------------------------

def _parse_ics_dt(raw_val: str, tzid: str | None, default_tz: ZoneInfo) -> datetime | None:
    val = raw_val.strip()
    target_tz = default_tz
    if tzid:
        try:
            target_tz = ZoneInfo(tzid.strip().strip('"'))
        except Exception:
            target_tz = default_tz
    if val.endswith('Z') and len(val) == 16:
        try:
            return datetime.strptime(val, '%Y%m%dT%H%M%SZ').replace(tzinfo=ZoneInfo('UTC')).astimezone(default_tz)
        except ValueError:
            return None
    if 'T' in val and len(val) >= 15:
        try:
            return datetime.strptime(val[:15], '%Y%m%dT%H%M%S').replace(tzinfo=target_tz).astimezone(default_tz)
        except ValueError:
            return None
    return None


def parse_ics_schedule(content: str, week_monday: date, tz: ZoneInfo) -> list[dict[str, Any]]:
    """Parse standard .ics (iCalendar) timetable exports including weekly RRULE expansion for target week."""
    unfolded = re.sub(r'\r?\n[ \t]', '', content)
    week_start_dt = datetime.combine(week_monday, dt_time(0, 0), tzinfo=tz)
    week_end_dt = week_start_dt + timedelta(days=7)
    events: list[dict[str, Any]] = []

    for block in re.findall(r'BEGIN:VEVENT([\s\S]*?)END:VEVENT', unfolded):
        props: dict[str, tuple[str, dict[str, str]]] = {}
        for line in re.split(r'\r?\n', block.strip()):
            if ':' not in line:
                continue
            head, val = line.split(':', 1)
            parts = head.split(';')
            name = parts[0].upper()
            params = {}
            for p in parts[1:]:
                if '=' in p:
                    k, v = p.split('=', 1)
                    params[k.upper()] = v
            props[name] = (val.strip(), params)

        if 'DTSTART' not in props or 'DTEND' not in props:
            continue
        s_dt = _parse_ics_dt(props['DTSTART'][0], props['DTSTART'][1].get('TZID'), tz)
        e_dt = _parse_ics_dt(props['DTEND'][0], props['DTEND'][1].get('TZID'), tz)
        if not s_dt or not e_dt or e_dt <= s_dt:
            continue

        summary = props.get('SUMMARY', ('固定日程', {}))[0].replace('\\n', ' ').replace('\\,', ',')
        location = props.get('LOCATION', ('', {}))[0].replace('\\n', ' ').replace('\\,', ',')
        title = f'{summary} {location}'.strip() if location and location not in summary else summary

        rrule_raw = props.get('RRULE', ('', {}))[0]
        if rrule_raw and 'FREQ=WEEKLY' in rrule_raw.upper():
            rules = dict(item.split('=', 1) for item in rrule_raw.upper().split(';') if '=' in item)
            interval = max(1, int(rules.get('INTERVAL', '1') or 1))
            until_dt = _parse_ics_dt(rules['UNTIL'], None, tz) if 'UNTIL' in rules else None
            count_limit = int(rules['COUNT']) if 'COUNT' in rules and rules['COUNT'].isdigit() else None
            dur = e_dt - s_dt
            occ_start = s_dt
            occ_idx = 0
            while occ_start < week_end_dt and occ_idx < 100:
                if until_dt and occ_start > until_dt:
                    break
                if count_limit is not None and occ_idx >= count_limit:
                    break
                if occ_start >= week_start_dt:
                    events.append({
                        'title': title[:140],
                        'start_at': occ_start.isoformat(),
                        'end_at': (occ_start + dur).isoformat(),
                        'evidence': f'ICS 重复课程 · {summary}'[:160],
                    })
                occ_start += timedelta(weeks=interval)
                occ_idx += 1
        elif s_dt < week_end_dt and e_dt > week_start_dt:
            events.append({
                'title': title[:140],
                'start_at': s_dt.isoformat(),
                'end_at': e_dt.isoformat(),
                'evidence': f'ICS 日程 · {summary}'[:160],
            })

    # If none fell into target week, project unique non-expired weekly templates onto target week
    events.sort(key=lambda x: x['start_at'])
    return events


def parse_csv_schedule(
    content: str,
    week_monday: date,
    tz: ZoneInfo,
    period_schedule: list[dict[str, Any]],
    target_week: int | None = None,
) -> list[dict[str, Any]]:
    """Parse WakeUp / university CSV timetable exports."""
    cleaned = content.lstrip('\ufeff')
    dialect = 'excel-tab' if '\t' in cleaned.splitlines()[0] else 'excel'
    reader = csv.DictReader(io.StringIO(cleaned), dialect=dialect)
    if not reader.fieldnames:
        return []

    def pick(row: dict[str, Any], *keys: str) -> str:
        for k in keys:
            for rk, rv in row.items():
                if rk and k in rk.strip().lower() and rv is not None and str(rv).strip():
                    return str(rv).strip()
        return ''

    events: list[dict[str, Any]] = []
    for row in reader:
        name = pick(row, '课程名称', '课程', '名称', 'title', 'name', 'subject')
        if not name:
            continue
        weeks_txt = pick(row, '周数', '周次', '单双周', 'weeks')
        if weeks_txt and not week_matches(f'{weeks_txt}周' if '周' not in weeks_txt else weeks_txt, target_week):
            continue
        day_raw = pick(row, '星期', '周几', 'day', 'weekday')
        wd: int | None = None
        for ch in (day_raw.lower(), re.sub(r'^(?:星期|周)', '', day_raw)):
            if ch in WEEKDAY_MAP:
                wd = WEEKDAY_MAP[ch]
                break
        if wd is None:
            continue

        start_t = _parse_hm(pick(row, '开始时间', 'start_time'))
        end_t = _parse_hm(pick(row, '结束时间', 'end_time'))
        if start_t and end_t and end_t > start_t:
            clock_pair = (start_t, end_t)
        else:
            sp_raw = pick(row, '开始节数', '开始节', '节次', 'start_node', 'start_period')
            ep_raw = pick(row, '结束节数', '结束节', 'end_node', 'end_period')
            m_rng = re.match(r'^(\d{1,2})\s*[-–—~]\s*(\d{1,2})', sp_raw)
            if m_rng:
                sp, ep = int(m_rng.group(1)), int(m_rng.group(2))
            elif sp_raw.isdigit():
                sp = int(sp_raw)
                ep = int(ep_raw) if ep_raw.isdigit() else sp + 1
            else:
                continue
            clock_pair = periods_to_clock(sp, ep, period_schedule)
        if not clock_pair:
            continue

        room = pick(row, '地点', '教室', 'location', 'room')
        teacher = pick(row, '老师', '教师', 'teacher')
        title = ' '.join(part for part in (name, room) if part)[:140]
        day_date = week_monday + timedelta(days=wd)
        s_dt = datetime.combine(day_date, clock_pair[0], tzinfo=tz)
        e_dt = datetime.combine(day_date, clock_pair[1], tzinfo=tz)
        events.append({
            'title': title,
            'start_at': s_dt.isoformat(),
            'end_at': e_dt.isoformat(),
            'evidence': f'CSV · {WEEKDAY_CN[wd]} {name} {room} {teacher}'.strip()[:160],
        })

    events.sort(key=lambda x: x['start_at'])
    return events


def parse_wakeup_schedule(
    content: str,
    week_monday: date,
    tz: ZoneInfo,
    period_schedule: list[dict[str, Any]],
    target_week: int | None = None,
) -> list[dict[str, Any]]:
    """Parse WakeUp (.wakeup_schedule) 5-line JSON export."""
    lines = [ln.strip() for ln in content.strip().splitlines() if ln.strip()]
    if len(lines) < 5:
        return []
    try:
        time_nodes = json.loads(lines[1])
        courses = json.loads(lines[3])
        details = json.loads(lines[4])
    except Exception:
        return []

    custom_sched: list[dict[str, Any]] = []
    if isinstance(time_nodes, list):
        for node in time_nodes:
            if isinstance(node, dict) and node.get('node') and node.get('startTime') and node.get('endTime'):
                custom_sched.append({
                    'period': int(node['node']),
                    'start': str(node['startTime']),
                    'end': str(node['endTime']),
                })
    sched = resolve_bell_schedule(custom_periods=custom_sched) if custom_sched else period_schedule
    course_by_id = {int(c['id']): c for c in courses if isinstance(c, dict) and 'id' in c}

    events: list[dict[str, Any]] = []
    for item in details:
        if not isinstance(item, dict):
            continue
        cid = item.get('id')
        course = course_by_id.get(int(cid)) if cid is not None else None
        if not course:
            continue
        sw = int(item.get('startWeek') or 1)
        ew = int(item.get('endWeek') or 30)
        wtype = int(item.get('type') or 0)  # 0=all, 1=odd, 2=even
        if target_week is not None:
            if not (sw <= target_week <= ew):
                continue
            if wtype == 1 and target_week % 2 == 0:
                continue
            if wtype == 2 and target_week % 2 == 1:
                continue
        wd = int(item.get('day') or 1) - 1
        if not (0 <= wd <= 6):
            continue
        sp = int(item.get('startNode') or 1)
        step = max(1, int(item.get('step') or 2))
        clock_pair = periods_to_clock(sp, sp + step - 1, sched)
        if not clock_pair:
            continue
        name = str(course.get('courseName') or '课程').strip()
        room = str(item.get('room') or '').strip()
        title = f'{name} {room}'.strip()[:140]
        day_date = week_monday + timedelta(days=wd)
        s_dt = datetime.combine(day_date, clock_pair[0], tzinfo=tz)
        e_dt = datetime.combine(day_date, clock_pair[1], tzinfo=tz)
        events.append({
            'title': title,
            'start_at': s_dt.isoformat(),
            'end_at': e_dt.isoformat(),
            'evidence': f'WakeUp · {WEEKDAY_CN[wd]} 第{sp}-{sp + step - 1}节 {title}'[:160],
        })

    events.sort(key=lambda x: x['start_at'])
    return events


def parse_schedule_file(
    filename: str,
    content: str,
    week_monday: date,
    tz: ZoneInfo,
    period_schedule: list[dict[str, Any]],
    target_week: int | None = None,
) -> tuple[list[dict[str, Any]], str]:
    low = (filename or '').lower()
    if low.endswith('.ics') or 'BEGIN:VCALENDAR' in content:
        return parse_ics_schedule(content, week_monday, tz), 'ics-import-v1'
    if low.endswith('.wakeup_schedule') or (content.lstrip().startswith('{') and len(content.strip().splitlines()) >= 5):
        evs = parse_wakeup_schedule(content, week_monday, tz, period_schedule, target_week)
        if evs:
            return evs, 'wakeup-import-v1'
    return parse_csv_schedule(content, week_monday, tz, period_schedule, target_week), 'csv-import-v1'
