"""Tests for the 5 AI Copilot & Daily Intelligence innovations."""
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo


def test_disruption_copilot_preview_and_apply(client):
    tz = ZoneInfo('Asia/Shanghai')
    now_local = datetime.now(tz)
    tomorrow = (now_local + timedelta(days=1)).replace(hour=18, minute=0, second=0, microsecond=0)

    r1 = client.post('/tasks', json={
        'title': '去菜鸟驿站取快递',
        'location': '菜鸟驿站',
        'duration_minutes': 20,
        'deadline': tomorrow.isoformat(),
    })
    assert r1.status_code == 201
    task_id = r1.json()['id']

    r2 = client.post('/tasks', json={
        'title': '整理软件创新大赛答辩PPT',
        'duration_minutes': 60,
        'priority': 'high',
        'deadline': (tomorrow + timedelta(days=1)).isoformat(),
    })
    assert r2.status_code == 201

    preview = client.post('/copilot/disruption', json={
        'text': '明天下午三点临时多了个组会开一小时，顺便把取快递挪到后天',
        'timezone': 'Asia/Shanghai',
        'apply_now': False,
    })
    assert preview.status_code == 200
    body = preview.json()
    assert body['applied'] is False
    assert len(body['proposed_events']) == 1
    assert '组会' in body['proposed_events'][0]['title']
    assert any(item['task_id'] == task_id for item in body['affected_tasks'])

    applied = client.post('/copilot/disruption', json={
        'text': '明天下午三点临时多了个组会开一小时，顺便把取快递挪到后天',
        'timezone': 'Asia/Shanghai',
        'apply_now': True,
    })
    assert applied.status_code == 200
    res = applied.json()
    assert res['applied'] is True
    assert len(res['applied_events']) == 1
    assert task_id in res['updated_task_ids']
    assert res['proposal'] is not None
    assert res['proposal']['status'] == 'draft'

    tasks = {t['id']: t for t in client.get('/tasks').json()}
    assert tasks[task_id]['status'] == 'postponed'


def test_task_breakdown_and_subtasks_persistence(client):
    created = client.post('/tasks', json={
        'title': '完成软件创新大赛答辩PPT',
        'duration_minutes': 90,
        'priority': 'high',
    })
    assert created.status_code == 201
    tid = created.json()['id']

    bd = client.post(f'/tasks/{tid}/breakdown')
    assert bd.status_code == 200
    subtasks = bd.json()['subtasks']
    assert 3 <= len(subtasks) <= 5
    assert all(s['done'] is False and s['minutes'] >= 5 for s in subtasks)

    subtasks[0]['done'] = True
    saved = client.put(f'/tasks/{tid}/subtasks', json={'subtasks': subtasks})
    assert saved.status_code == 200
    assert saved.json()['subtasks'][0]['done'] is True

    fetched = next(t for t in client.get('/tasks').json() if t['id'] == tid)
    assert len(fetched['subtasks']) == len(subtasks)
    assert fetched['subtasks'][0]['done'] is True


def test_focus_session_overtime_conflict_and_calibration(client):
    now_utc = datetime.now(timezone.utc)
    ev = client.post('/calendar/events', json={
        'title': '导师周会',
        'start_at': (now_utc + timedelta(minutes=10)).isoformat(),
        'end_at': (now_utc + timedelta(minutes=70)).isoformat(),
    })
    assert ev.status_code == 201

    t = client.post('/tasks', json={'title': '写实验报告', 'duration_minutes': 30}).json()
    ext = client.post('/focus/sessions', json={
        'task_id': t['id'],
        'title': t['title'],
        'planned_minutes': 30,
        'actual_minutes': 42,
        'outcome': 'extended',
        'mark_task_done': False,
        'extend_minutes': 15,
    })
    assert ext.status_code == 201
    ext_data = ext.json()
    assert ext_data['conflict_warning'] is not None
    assert '导师周会' in ext_data['conflict_warning']

    insights = client.get('/insights/daily').json()
    cal = insights['weekly_review']['calibration']
    assert cal['has_data'] is True
    assert cal['delta_percent'] == 40
    assert insights['weekly_review']['focus_sessions_count'] == 1
    assert insights['weekly_review']['total_focus_minutes'] == 42


def test_schedule_import_text_and_batch_events(client):
    sample = (
        '周一 08:00-09:40 高等数学 教三201\n'
        '周三 14:00-15:40 操作系统实验 机房B\n'
        '周五 10:00-11:30 软件工程项目例会'
    )
    imp = client.post('/calendar/import-image', json={
        'text': sample,
        'timezone': 'Asia/Shanghai',
        'week_start': '2026-12-07',
    })
    assert imp.status_code == 200
    events = imp.json()['events']
    assert len(events) == 3
    assert '高等数学' in events[0]['title']
    assert events[0]['conflict_with'] is None

    batch = client.post('/calendar/events/batch', json={
        'events': [
            {'title': e['title'], 'start_at': e['start_at'], 'end_at': e['end_at']}
            for e in events
        ]
    })
    assert batch.status_code == 201
    assert len(batch.json()['created']) == 3
    assert len(batch.json()['skipped']) == 0

    batch_dup = client.post('/calendar/events/batch', json={
        'events': [
            {'title': events[0]['title'], 'start_at': events[0]['start_at'], 'end_at': events[0]['end_at']}
        ]
    })
    assert batch_dup.status_code == 201
    assert len(batch_dup.json()['created']) == 0
    assert len(batch_dup.json()['skipped']) == 1


def test_daily_insights_errand_cluster_detection(client):
    client.post('/tasks', json={'title': '还数据结构教材', 'location': '图书馆', 'duration_minutes': 15})
    client.post('/tasks', json={'title': '借人工智能导论', 'location': '图书馆', 'duration_minutes': 20})

    insights = client.get('/insights/daily')
    assert insights.status_code == 200
    brief = insights.json()['daily_brief']
    assert any(c['location'] == '图书馆' and c['count'] == 2 for c in brief['errand_clusters'])
    assert '顺路' in brief['advice']
