from __future__ import annotations

import io
import json
from datetime import date
from zoneinfo import ZoneInfo

from PIL import Image

from app.ocr import preprocess_image_bytes
from app.timetable import (
    BELL_PRESETS,
    parse_timetable_grid,
    resolve_bell_schedule,
    week_matches,
)


def _box(text: str, x1: float, y1: float, x2: float, y2: float) -> dict:
    return {
        'text': text,
        'x_min': x1,
        'y_min': y1,
        'x_max': x2,
        'y_max': y2,
        'cx': (x1 + x2) / 2.0,
        'cy': (y1 + y2) / 2.0,
        'w': x2 - x1,
        'h': y2 - y1,
        'score': 0.98,
    }


def test_bell_presets_endpoint(client):
    res = client.get('/calendar/bell-presets')
    assert res.status_code == 200
    data = res.json()
    assert 'presets' in data
    keys = {p['id'] for p in data['presets']}
    assert {'standard_800', 'upc_820', 'morning_830'}.issubset(keys)


def test_week_matches_single_double_and_ranges():
    assert week_matches('高等数学 (1-16周)', 5) is True
    assert week_matches('高等数学 (1-8周)', 10) is False
    assert week_matches('大学物理 (1-16单周)', 3) is True
    assert week_matches('大学物理 (1-16单周)', 4) is False
    assert week_matches('实验课 (2-14双周)', 6) is True
    assert week_matches('实验课 (2-14双周)', 5) is False
    assert week_matches('研讨课 (3,5,7周)', 5) is True
    assert week_matches('研讨课 (3,5,7周)', 6) is False


def test_parse_timetable_grid_reconstructs_2d_cells():
    # Synthetic 1000x800 timetable image:
    # Left period axis around x=40; Mon..Fri headers around y=40
    boxes = [
        _box('周一', 180, 20, 260, 60),
        _box('周二', 340, 20, 420, 60),
        _box('周三', 500, 20, 580, 60),
        _box('周四', 660, 20, 740, 60),
        _box('周五', 820, 20, 900, 60),
        # Left period axis (periods 1..6)
        _box('1', 20, 100, 60, 140),
        _box('2', 20, 180, 60, 220),
        _box('3', 20, 260, 60, 300),
        _box('4', 20, 340, 60, 380),
        _box('5', 20, 460, 60, 500),
        _box('6', 20, 540, 60, 580),
        # Monday periods 1-2: two lines inside same cell
        _box('高等数学', 165, 110, 275, 150),
        _box('南教101 (1-16周)', 165, 158, 275, 205),
        # Wednesday periods 5-6: single-week course
        _box('大学物理实验', 485, 470, 595, 510),
        _box('基础实验楼204 (1-16单周)', 485, 518, 595, 565),
    ]
    schedule = resolve_bell_schedule('upc_820')
    tz = ZoneInfo('Asia/Shanghai')
    events_odd, summary = parse_timetable_grid(
        boxes,
        (1000, 800),
        date(2026, 12, 7),
        tz,
        schedule,
        target_week=5,
    )
    assert len(events_odd) == 2
    assert '高等数学' in events_odd[0]['title']
    assert events_odd[0]['start_at'].startswith('2026-12-07T08:20')
    assert events_odd[0]['end_at'].startswith('2026-12-07T09:55')
    assert '大学物理实验' in events_odd[1]['title']
    assert events_odd[1]['start_at'].startswith('2026-12-09T14:00')
    assert len(summary.splitlines()) == 2

    # Even week should filter out the odd-week physics lab
    events_even, _ = parse_timetable_grid(
        boxes,
        (1000, 800),
        date(2026, 12, 7),
        tz,
        schedule,
        target_week=6,
    )
    assert len(events_even) == 1
    assert '高等数学' in events_even[0]['title']


def test_import_image_text_with_upc_bell_preset(client):
    res = client.post(
        '/calendar/import-image',
        json={
            'week_start': '2026-12-07',
            'text': '周一 第1-2节 高等数学 南教101\n周三 第5-6节 软件工程 实验楼302',
            'bell_preset': 'upc_820',
        },
    )
    assert res.status_code == 200
    data = res.json()
    assert len(data['events']) == 2
    assert data['events'][0]['start_at'].startswith('2026-12-07T08:20')
    assert data['events'][0]['end_at'].startswith('2026-12-07T09:55')
    assert data['events'][1]['start_at'].startswith('2026-12-09T14:00')
    assert data['events'][1]['end_at'].startswith('2026-12-09T15:35')


def test_import_file_ics_with_weekly_rrule(client):
    ics_content = '\r\n'.join([
        'BEGIN:VCALENDAR',
        'VERSION:2.0',
        'BEGIN:VEVENT',
        'SUMMARY:线性代数',
        'LOCATION:南堂201',
        'DTSTART:20261102T082000',
        'DTEND:20261102T095500',
        'RRULE:FREQ=WEEKLY;COUNT=16',
        'END:VEVENT',
        'END:VCALENDAR',
    ])
    res = client.post(
        '/calendar/import-file',
        json={
            'week_start': '2026-12-07',
            'filename': 'courses.ics',
            'content': ics_content,
        },
    )
    assert res.status_code == 200
    data = res.json()
    assert 'ics' in data['engine']
    assert len(data['events']) == 1
    assert '线性代数' in data['events'][0]['title']
    assert '南堂201' in data['events'][0]['title']
    assert data['events'][0]['start_at'].startswith('2026-12-07T08:20')


def test_import_file_csv_and_wakeup(client):
    csv_content = '星期,节次,课程名称,教室,周次\n周一,1-2节,高等数学,南教101,1-16周\n周四,3-4节,大学英语,西环202,2-16双周\n'
    res_csv = client.post(
        '/calendar/import-file',
        json={
            'week_start': '2026-12-07',
            'filename': 'schedule.csv',
            'content': csv_content,
            'bell_preset': 'upc_820',
            'target_week': 5,
        },
    )
    assert res_csv.status_code == 200
    csv_data = res_csv.json()
    assert 'csv' in csv_data['engine']
    assert len(csv_data['events']) == 1
    assert '高等数学' in csv_data['events'][0]['title']
    assert csv_data['events'][0]['start_at'].startswith('2026-12-07T08:20')

    # WakeUp schedule 5-line JSON format
    wakeup_lines = [
        json.dumps({'courseLen': 45}),
        json.dumps([
            {'node': 1, 'startTime': '08:20', 'endTime': '09:05'},
            {'node': 2, 'startTime': '09:10', 'endTime': '09:55'},
        ]),
        json.dumps({'tableName': '2026秋'}),
        json.dumps([{'id': 1, 'courseName': '计算机网络'}]),
        json.dumps([{'id': 1, 'day': 2, 'startNode': 1, 'step': 2, 'room': '计通楼305', 'startWeek': 1, 'endWeek': 16, 'type': 0}]),
    ]
    res_wakeup = client.post(
        '/calendar/import-file',
        json={
            'week_start': '2026-12-07',
            'filename': 'my.wakeup_schedule',
            'content': '\n'.join(wakeup_lines),
            'target_week': 5,
        },
    )
    assert res_wakeup.status_code == 200
    wk_data = res_wakeup.json()
    assert 'wakeup' in wk_data['engine']
    assert len(wk_data['events']) == 1
    assert '计算机网络' in wk_data['events'][0]['title']
    assert '计通楼305' in wk_data['events'][0]['title']
    assert wk_data['events'][0]['start_at'].startswith('2026-12-08T08:20')
    assert wk_data['events'][0]['end_at'].startswith('2026-12-08T09:55')


def test_preprocess_image_bytes_upscales_small_timetable():
    img = Image.new('RGB', (650, 420), color=(255, 255, 255))
    buf = io.BytesIO()
    img.save(buf, format='PNG')
    enhanced_bytes, size = preprocess_image_bytes(buf.getvalue(), enhance_timetable=True)
    assert size[0] >= 1500
    assert len(enhanced_bytes) > 0


def test_parse_timetable_grid_merged_headers_and_paired_big_periods():
    """Verify merged weekday header box + academic '1-2'/'第三大节' left axis + '@教室 [必修]' cleaning."""
    boxes = [
        # Stray "一" in top title bar that must NOT pollute weekday headers
        _box('第十二周 一览表', 120, 8, 340, 32),
        # Merged single OCR box for all 5 weekday headers
        _box('周一 周二 周三 周四 周五', 150, 48, 900, 84),
        # Paired big-slot axis ("1-2") and Chinese big-slot ("第三大节" -> 5-6)
        _box('1-2', 20, 110, 90, 230),
        _box('3-4', 20, 245, 90, 365),
        _box('第三大节', 15, 390, 95, 510),
        # Monday 1-2 with WakeUp '@' room prefix and '[必修]' tag
        _box('[必修]高等数学A', 160, 120, 285, 160),
        _box('@南教101', 160, 168, 285, 205),
        _box('1-16周', 160, 208, 285, 228),
        # Thursday 5-6 ("第三大节")
        _box('计算机网络', 610, 405, 735, 445),
        _box('@计通楼305', 610, 452, 735, 492),
    ]
    schedule = resolve_bell_schedule('upc_820')
    tz = ZoneInfo('Asia/Shanghai')
    events, _ = parse_timetable_grid(boxes, (1000, 700), date(2026, 12, 21), tz, schedule, target_week=12)
    assert len(events) == 2
    assert events[0]['title'] == '高等数学A 南教101'
    assert events[0]['start_at'].startswith('2026-12-21T08:20')
    assert events[0]['end_at'].startswith('2026-12-21T09:55')
    assert events[1]['title'] == '计算机网络 计通楼305'
    assert events[1]['start_at'].startswith('2026-12-24T14:00')
    assert events[1]['end_at'].startswith('2026-12-24T15:35')


def test_parse_html_academic_schedule_table():
    from app.timetable import parse_schedule_file

    html_doc = '''
    <html><body><table>
      <tr><th>节次</th><th>星期一</th><th>星期二</th><th>星期三</th><th>星期四</th><th>星期五</th></tr>
      <tr><td>01-02</td><td rowspan="1">大学物理<br/>1-16周<br/>@南堂202</td><td></td><td>软件工程<br/>2-16双周<br/>实验楼301</td><td></td><td></td></tr>
    </table></body></html>
    '''
    schedule = resolve_bell_schedule('upc_820')
    tz = ZoneInfo('Asia/Shanghai')
    evs, engine = parse_schedule_file('jiaowu.html', html_doc, date(2026, 12, 21), tz, schedule, target_week=12)
    assert engine == 'html-import-v1'
    assert len(evs) == 2
    assert evs[0]['title'] == '大学物理 南堂202'
    assert evs[0]['start_at'].startswith('2026-12-21T08:20')
    assert evs[1]['title'] == '软件工程 实验楼301'
    assert evs[1]['start_at'].startswith('2026-12-23T08:20')
