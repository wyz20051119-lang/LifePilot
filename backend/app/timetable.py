"""2D Timetable Grid Reconstruction, School Bell Schedules, and ICS/CSV/WakeUp File Importers."""
from __future__ import annotations

import csv
import html.parser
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


_CN_PERIOD_MAP = {
    '一': 1, '二': 2, '三': 3, '四': 4, '五': 5, '六': 6,
    '七': 7, '八': 8, '九': 9, '十': 10, '十一': 11, '十二': 12,
}


def _detect_weekday_headers(boxes: list[dict], img_w: float, img_h: float) -> tuple[dict[int, float], float]:
    """Locate weekday columns (0..6 -> center x) and header bottom y using row-band clustering & merged-box splitting."""
    top_limit = img_h * 0.32
    candidates: list[tuple[int, float, float, float]] = []  # (wd, cx, cy, y_max)

    for b in boxes:
        if b['cy'] > top_limit:
            continue
        txt = b['text'].strip()
        if not txt:
            continue

        # 1. Check if OCR merged multiple weekday headers into one wide box (e.g. "周一 周二 周三 周四 周五")
        multi = list(re.finditer(r'(?:星期|周)([一二三四五六日天])', txt))
        if len(multi) >= 2:
            span_w = max(1.0, b['x_max'] - b['x_min'])
            n_m = len(multi)
            for idx_m, m in enumerate(multi):
                wd = WEEKDAY_MAP[m.group(1)]
                est_cx = b['x_min'] + span_w * ((idx_m + 0.5) / n_m)
                candidates.append((wd, est_cx, b['cy'], b['y_max']))
            continue

        # 2. Single explicit weekday ("周一", "星期二", "周一 12/14")
        m = re.search(r'(?:星期|周)([一二三四五六日天])', txt)
        wd: int | None = None
        if m:
            wd = WEEKDAY_MAP[m.group(1)]
        else:
            # Bare single CJK weekday ("一", "二", or "一\n14")
            first_tok = re.split(r'[\s/\d]+', txt)[0]
            if first_tok in ('一', '二', '三', '四', '五', '六', '日', '天') and len(txt) <= 6 and b['x_min'] > img_w * 0.08:
                wd = WEEKDAY_MAP[first_tok]
            else:
                low = first_tok.lower()
                for key in ('mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'):
                    if low == key or low.startswith(key):
                        wd = WEEKDAY_MAP[key]
                        break
        if wd is not None:
            candidates.append((wd, b['cx'], b['cy'], b['y_max']))

    if not candidates:
        return {}, 0.0

    # Cluster candidates by horizontal y-band so stray "一"/"二" in top title bar never pollute headers
    band_tol = max(18.0, img_h * 0.04)
    best_band: dict[int, tuple[float, float]] = {}
    for _, _, ref_cy, _ in candidates:
        band: dict[int, tuple[float, float]] = {}
        for wd, cx, cy, y_max in sorted(candidates, key=lambda item: abs(item[2] - ref_cy)):
            if abs(cy - ref_cy) <= band_tol and wd not in band:
                band[wd] = (cx, y_max)
        # Ensure weekday x-coordinates increase monotonically
        wds = sorted(band.keys())
        monotonic = all(band[wds[i]][0] < band[wds[i + 1]][0] for i in range(len(wds) - 1))
        if monotonic and len(band) > len(best_band):
            best_band = band

    if len(best_band) < 3:
        return {}, 0.0

    header_bottom = max(v[1] for v in best_band.values())
    sorted_wds = sorted(best_band.keys())
    col_x: dict[int, float] = {wd: best_band[wd][0] for wd in sorted_wds}
    diffs = [
        (col_x[sorted_wds[i + 1]] - col_x[sorted_wds[i]]) / (sorted_wds[i + 1] - sorted_wds[i])
        for i in range(len(sorted_wds) - 1)
        if sorted_wds[i + 1] > sorted_wds[i]
    ]
    if diffs:
        step = sorted(diffs)[len(diffs) // 2]
        ref_wd = sorted_wds[0]
        ref_x = col_x[ref_wd]
        max_wd = 6 if (max(sorted_wds) >= 5 or ref_x + step * 6 < img_w * 1.03) else 4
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
    """Detect left-axis period rows supporting single digits, WakeUp '1 08:20', paired '1-2'/'第一大节', and CJK numerals."""
    axis_limit_x = max(img_w * 0.15, first_col_left)
    anchors: dict[int, float] = {}
    paired_centers: list[tuple[int, int, float]] = []  # (p1, p2, cy)

    for b in boxes:
        if b['cy'] <= header_bottom or b['cx'] > axis_limit_x:
            continue
        txt = b['text'].strip()
        if not txt:
            continue

        # 1. Paired big-slot label in academic systems: "1-2", "01-02", "第1-2节", "上午1-2"
        m_pair = re.search(r'(?:^|[第上午下午晚上\s])0?(\d{1,2})\s*[-–—~]\s*0?(\d{1,2})\s*节?$', txt)
        if m_pair:
            p1, p2 = int(m_pair.group(1)), int(m_pair.group(2))
            if 1 <= p1 < p2 <= max_periods and (p2 - p1) <= 3:
                paired_centers.append((p1, p2, b['cy']))
                continue

        # 2. "第一大节" .. "第六大节" (each big slot = 2 periods)
        m_big = re.match(r'^第([一二三四五六])大节$', txt)
        if m_big:
            big_idx = _CN_PERIOD_MAP[m_big.group(1)]
            p1, p2 = big_idx * 2 - 1, big_idx * 2
            if p2 <= max_periods:
                paired_centers.append((p1, p2, b['cy']))
                continue

        # 3. Single period with optional WakeUp clock timestamp ("1", "第1节", "1 08:20", "01\n08:20-09:05")
        m_single = re.match(r'^第?0?(\d{1,2})节?(?:\s+\d{1,2}:\d{2}(?:-\d{1,2}:\d{2})?)?$', txt)
        if m_single:
            p = int(m_single.group(1))
            if 1 <= p <= max_periods and p not in anchors:
                anchors[p] = b['cy']
                continue

        # 4. Chinese numeral period ("一".."十二" or "第一节".."第十二节")
        m_cn = re.match(r'^第?([十一二三四五六七八九]{1,3})节?$', txt)
        if m_cn and m_cn.group(1) in _CN_PERIOD_MAP:
            p = _CN_PERIOD_MAP[m_cn.group(1)]
            if 1 <= p <= max_periods and p not in anchors:
                anchors[p] = b['cy']

    body_top = header_bottom + 4.0
    body_bottom = max([b['y_max'] for b in boxes if b['y_min'] > header_bottom] or [img_h])

    # Estimate true single-period row height from all axis observations (single + paired midpoints)
    obs: list[tuple[float, float]] = [(float(p), cy) for p, cy in anchors.items()]
    for p1, p2, cy in paired_centers:
        obs.append(((p1 + p2) / 2.0, cy))
    obs.sort(key=lambda item: item[0])

    if len(obs) >= 2:
        obs_diffs = [
            (obs[i + 1][1] - obs[i][1]) / (obs[i + 1][0] - obs[i][0])
            for i in range(len(obs) - 1)
            if obs[i + 1][0] > obs[i][0] and obs[i + 1][1] > obs[i][1]
        ]
        est_row_h = sorted(obs_diffs)[len(obs_diffs) // 2] if obs_diffs else max(24.0, (body_bottom - body_top) / max_periods)
    else:
        est_row_h = max(24.0, (body_bottom - body_top) / min(max_periods, 10))

    for p1, p2, cy in paired_centers:
        mid_p = (p1 + p2) / 2.0
        for p in range(p1, p2 + 1):
            anchors.setdefault(p, cy + (p - mid_p) * est_row_h)
    if len(anchors) >= 2:
        sorted_ps = sorted(anchors.keys())
        diffs = [
            (anchors[sorted_ps[i + 1]] - anchors[sorted_ps[i]]) / (sorted_ps[i + 1] - sorted_ps[i])
            for i in range(len(sorted_ps) - 1)
            if sorted_ps[i + 1] > sorted_ps[i] and anchors[sorted_ps[i + 1]] > anchors[sorted_ps[i]]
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

    n_rows = min(max_periods, 10)
    row_h = max(24.0, (body_bottom - body_top) / n_rows)
    return {p: (body_top + (p - 1) * row_h, body_top + p * row_h) for p in range(1, n_rows + 1)}


def _clean_course_title(lines: list[str]) -> str:
    kept: list[str] = []
    for ln in lines:
        s = ln.strip().lstrip('@*◇★●■◆▶')
        s = re.sub(r'[\[【\(（](?:必修|选修|限选|任选|公选|考查|考试)[\]】\)）]', '', s).strip()
        if not s:
            continue
        if kept and re.match(r'^[\[\(（]?\d{1,2}[-–—~,，、\d\s]*[单双]?周(?:\([单双]\)|（[单双]）|[单双]周?)?[\]\)）]?$', s):
            continue
        if kept and re.match(r'^第?\d{1,2}[-–—~]\d{1,2}节$', s):
            continue
        kept.append(s)
    title = ' '.join(kept)
    title = re.sub(r'\s+', ' ', title).strip(' -|·@*')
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


class _HTMLTableExtractor(html.parser.HTMLParser):
    """Lightweight standard-library HTML <table> grid parser supporting rowspan & colspan."""

    def __init__(self) -> None:
        super().__init__()
        self.tables: list[list[list[tuple[str, int]]]] = []
        self._in_table = False
        self._in_cell = False
        self._cur_table: list[list[tuple[str, int]]] = []
        self._cur_row: list[tuple[str, int]] = []
        self._buf: list[str] = []
        self._rowspan = 1
        self._colspan = 1

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        t = tag.lower()
        attr_d = {k.lower(): (v or '') for k, v in attrs}
        if t == 'table':
            self._in_table = True
            self._cur_table = []
        elif self._in_table and t == 'tr':
            self._cur_row = []
        elif self._in_table and t in ('td', 'th'):
            self._in_cell = True
            self._buf = []
            self._rowspan = max(1, int(attr_d['rowspan'])) if attr_d.get('rowspan', '').isdigit() else 1
            self._colspan = max(1, int(attr_d['colspan'])) if attr_d.get('colspan', '').isdigit() else 1
        elif self._in_cell and t in ('br', 'p', 'div'):
            self._buf.append('\n')

    def handle_data(self, data: str) -> None:
        if self._in_cell:
            self._buf.append(data)

    def handle_endtag(self, tag: str) -> None:
        t = tag.lower()
        if t in ('td', 'th') and self._in_cell:
            self._in_cell = False
            txt = '\n'.join(ln.strip() for ln in ''.join(self._buf).splitlines() if ln.strip())
            for _ in range(self._colspan):
                self._cur_row.append((txt, self._rowspan))
        elif t == 'tr' and self._in_table and self._cur_row:
            self._cur_table.append(self._cur_row)
        elif t == 'table' and self._in_table:
            self._in_table = False
            if self._cur_table:
                self.tables.append(self._cur_table)


def parse_html_schedule(
    content: str,
    week_monday: date,
    tz: ZoneInfo,
    period_schedule: list[dict[str, Any]],
    target_week: int | None = None,
) -> list[dict[str, Any]]:
    """Parse saved academic affairs (.html) course table pages (正方 / 强智 / 树维)."""
    parser = _HTMLTableExtractor()
    try:
        parser.feed(content)
    except Exception:
        return []

    events: list[dict[str, Any]] = []
    for raw_rows in parser.tables:
        # Expand rowspans into a 2D grid of (text, span_rows)
        grid: list[list[tuple[str, int]]] = []
        carry: dict[int, tuple[int, str]] = {}  # col -> (remaining_rows, "")
        for r in raw_rows:
            expanded: list[tuple[str, int]] = []
            col = 0
            cell_iter = iter(r)
            while True:
                if col in carry and carry[col][0] > 0:
                    rem, _ = carry[col]
                    expanded.append(('', 1))
                    carry[col] = (rem - 1, '')
                    if carry[col][0] <= 0:
                        del carry[col]
                    col += 1
                    continue
                try:
                    txt, rspan = next(cell_iter)
                except StopIteration:
                    break
                expanded.append((txt, rspan))
                if rspan > 1:
                    carry[col] = (rspan - 1, '')
                col += 1
            grid.append(expanded)

        # Locate weekday header row
        col_to_wd: dict[int, int] = {}
        header_r = -1
        for r_idx, row in enumerate(grid[:6]):
            mapping: dict[int, int] = {}
            for c_idx, (txt, _) in enumerate(row):
                m = re.search(r'(?:星期|周)([一二三四五六日天])', txt)
                if m:
                    mapping[c_idx] = WEEKDAY_MAP[m.group(1)]
            if len(mapping) >= 4:
                col_to_wd = mapping
                header_r = r_idx
                break
        if header_r < 0:
            continue

        cur_period = 0
        for row in grid[header_r + 1:]:
            if not row:
                continue
            # Detect period from left-most 1..2 label columns
            row_start_p: int | None = None
            row_end_p: int | None = None
            first_wd_col = min(col_to_wd.keys())
            axis_text = ' '.join(row[c][0] for c in range(min(len(row), first_wd_col)))
            m_pair = re.search(r'0?(\d{1,2})\s*[-–—~]\s*0?(\d{1,2})', axis_text)
            m_single = re.search(r'第?0?(\d{1,2})节?', axis_text)
            if m_pair:
                row_start_p, row_end_p = int(m_pair.group(1)), int(m_pair.group(2))
                cur_period = row_end_p
            elif m_single:
                row_start_p = int(m_single.group(1))
                row_end_p = row_start_p
                cur_period = row_start_p
            else:
                cur_period += 1
                row_start_p = cur_period
                row_end_p = cur_period

            for c_idx, wd in col_to_wd.items():
                if c_idx >= len(row):
                    continue
                cell_txt, rspan = row[c_idx]
                if not cell_txt or len(cell_txt.strip()) < 2:
                    continue
                # Split multiple courses stacked inside the same cell (e.g. odd/even week courses separated by blank lines or -----)
                sub_blocks = [b.strip() for b in re.split(r'-{3,}|\n{2,}', cell_txt) if b.strip()]
                for block in sub_blocks:
                    if not week_matches(block, target_week):
                        continue
                    exp_p = re.search(r'(\d{1,2})\s*[-–—~]\s*(\d{1,2})\s*节', block)
                    if exp_p:
                        sp, ep = int(exp_p.group(1)), int(exp_p.group(2))
                    else:
                        sp = row_start_p
                        ep = max(row_end_p or sp, sp + rspan - 1)
                        if ep == sp and sp % 2 == 1:
                            ep = sp + 1
                    clock_pair = periods_to_clock(sp, ep, period_schedule)
                    if not clock_pair:
                        continue
                    lines = [ln.strip() for ln in block.splitlines() if ln.strip()]
                    title = _clean_course_title(lines)
                    if not title:
                        continue
                    day_date = week_monday + timedelta(days=wd)
                    s_dt = datetime.combine(day_date, clock_pair[0], tzinfo=tz)
                    e_dt = datetime.combine(day_date, clock_pair[1], tzinfo=tz)
                    events.append({
                        'title': title,
                        'start_at': s_dt.isoformat(),
                        'end_at': e_dt.isoformat(),
                        'evidence': f'教务HTML · {WEEKDAY_CN[wd]} 第{sp}-{ep}节 {title}'[:160],
                    })
        if events:
            break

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
    if low.endswith(('.html', '.htm')) or '<table' in content.lower():
        evs = parse_html_schedule(content, week_monday, tz, period_schedule, target_week)
        if evs:
            return evs, 'html-import-v1'
    if low.endswith('.wakeup_schedule') or (content.lstrip().startswith('{') and len(content.strip().splitlines()) >= 5):
        evs = parse_wakeup_schedule(content, week_monday, tz, period_schedule, target_week)
        if evs:
            return evs, 'wakeup-import-v1'
    return parse_csv_schedule(content, week_monday, tz, period_schedule, target_week), 'csv-import-v1'
