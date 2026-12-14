from __future__ import annotations

from datetime import datetime, timedelta, timezone


def test_next_action_advisor_matches_free_window_and_urgency(client):
    now = datetime.now(timezone.utc)
    # Create an upcoming fixed event in 35 minutes (tight 35-min free window)
    ev_start = (now + timedelta(minutes=35)).isoformat()
    ev_end = (now + timedelta(minutes=125)).isoformat()
    assert client.post('/calendar/events', json={'title': '高等数学', 'start_at': ev_start, 'end_at': ev_end}).status_code == 201

    # Short urgent task (15 min, high priority, fits inside 35-min window!)
    t_short = client.post('/tasks', json={
        'title': '去菜鸟驿站拿快递',
        'location': '菜鸟驿站',
        'duration_minutes': 15,
        'priority': 'high',
        'deadline': (now + timedelta(hours=3)).isoformat(),
        'timezone': 'Asia/Shanghai',
    }).json()
    # Long low-urgency task (120 min, does NOT fit before class)
    client.post('/tasks', json={
        'title': '写期末长篇论文',
        'duration_minutes': 120,
        'priority': 'normal',
        'deadline': (now + timedelta(days=5)).isoformat(),
        'timezone': 'Asia/Shanghai',
    })

    res = client.get('/copilot/next-action', params={'tz_name': 'Asia/Shanghai'})
    assert res.status_code == 200
    data = res.json()
    assert data['primary']['task_id'] == t_short['id']
    assert data['primary']['recommended_focus_minutes'] <= 35
    assert '高等数学' in data['free_window_label']
    assert len(data['alternatives']) == 1


def test_assistant_summary_prompt_does_not_create_garbage_task(client):
    res = client.post('/assistant/chat', json={
        'message': '帮我总结一下今天最紧要的待办和安排建议',
        'timezone': 'Asia/Shanghai',
    })
    assert res.status_code == 200
    data = res.json()
    assert data['workspace_mutated'] is False
    # Verify NO garbage task was created
    tasks = client.get('/tasks').json()
    assert tasks == []


def test_assistant_map_and_next_action_local_intents(client):
    res_map = client.post('/assistant/chat', json={
        'message': '帮我打开地图规划查看顺路路线',
        'timezone': 'Asia/Shanghai',
    })
    assert res_map.status_code == 200
    assert any(cmd.get('type') == 'navigate' and cmd.get('page') == 'map' for cmd in res_map.json()['client_commands'])

    res_adv = client.post('/assistant/chat', json={
        'message': '我现在最该做什么？',
        'timezone': 'Asia/Shanghai',
    })
    assert res_adv.status_code == 200
    assert res_adv.json()['reply']


def test_weather_check_detects_outdoor_tasks_in_rain(client):
    client.post('/tasks', json={'title': '去菜鸟驿站拿快递', 'location': '北门菜鸟驿站', 'timezone': 'Asia/Shanghai'})
    client.post('/tasks', json={'title': '在宿舍写实验报告', 'location': '宿舍', 'timezone': 'Asia/Shanghai'})

    rain = client.post('/copilot/weather-check', json={
        'city': '青岛市',
        'weather': '中雨',
        'temperature': '11',
        'windpower': '5级',
    })
    assert rain.status_code == 200
    rdata = rain.json()
    assert rdata['is_adverse'] is True
    assert rdata['severity'] == 'adverse'
    assert rdata['affected_count'] == 1
    assert rdata['affected_tasks'][0]['title'] == '去菜鸟驿站拿快递'
    assert rdata['disruption_prompt']

    sunny = client.post('/copilot/weather-check', json={
        'city': '青岛市',
        'weather': '晴',
        'temperature': '18',
    })
    assert sunny.status_code == 200
    assert sunny.json()['is_adverse'] is False
    assert sunny.json()['severity'] == 'clear'


def test_plan_changes_records_confirm_and_map_sync(client):
    tomorrow = (datetime.now(timezone.utc) + timedelta(days=1)).date().isoformat()
    t1 = client.post('/tasks', json={
        'title': '去图书馆还书',
        'location': '图书馆',
        'duration_minutes': 20,
        'deadline': f'{tomorrow}T18:00:00+08:00',
        'timezone': 'Asia/Shanghai',
    }).json()

    gen = client.post('/plans/generate', json={
        'start_at': f'{tomorrow}T09:00:00+08:00',
        'end_at': f'{tomorrow}T21:00:00+08:00',
        'buffer_minutes': 10,
        'respect_rest_hours': True,
        'timezone': 'Asia/Shanghai',
    })
    assert gen.status_code == 201
    plan_id = gen.json()['id']
    assert client.post(f'/plans/{plan_id}/confirm', json={'option': 'stable'}).status_code == 200

    # Also sync via map route optimizer
    sync = client.post('/map/apply-route-plan', json={
        'day': tomorrow,
        'timezone': 'Asia/Shanghai',
        'mode': 'walking',
        'summary': '高德顺路重排',
        'items': [{
            'task_id': t1['id'],
            'title': t1['title'],
            'location': '图书馆',
            'start_at': f'{tomorrow}T14:00:00+08:00',
            'end_at': f'{tomorrow}T14:20:00+08:00',
        }],
    })
    assert sync.status_code == 200

    changes_res = client.get('/plans/changes')
    assert changes_res.status_code == 200
    changes = changes_res.json()
    assert len(changes) >= 2
    triggers = [c['trigger'] for c in changes]
    assert 'map_route_sync' in triggers
    assert 'initial_confirm' in triggers
