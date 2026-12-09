from datetime import datetime, timedelta, timezone


def test_map_config_configured_and_unconfigured(client, monkeypatch):
    monkeypatch.delenv('AMAP_KEY', raising=False)
    monkeypatch.delenv('AMAP_SECURITY_JS_CODE', raising=False)
    monkeypatch.delenv('AMAP_DEFAULT_CITY', raising=False)
    res = client.get('/map/config')
    assert res.status_code == 200
    body = res.json()
    assert body['provider'] == 'amap'
    assert body['configured'] is False
    assert body['key'] == ''
    assert body['security_js_code'] == ''
    assert [m['id'] for m in body['modes']] == ['walking', 'riding', 'transit', 'driving']

    monkeypatch.setenv('AMAP_KEY', 'demo-amap-key')
    monkeypatch.setenv('AMAP_SECURITY_JS_CODE', 'demo-amap-secret')
    monkeypatch.setenv('AMAP_DEFAULT_CITY', '北京')
    res2 = client.get('/map/config')
    assert res2.status_code == 200
    body2 = res2.json()
    assert body2['configured'] is True
    assert body2['key'] == 'demo-amap-key'
    assert body2['security_js_code'] == 'demo-amap-secret'
    assert body2['default_city'] == '北京'


def test_map_geocode_cache_and_day_stops(client):
    # Create two tasks with locations for tomorrow
    tomorrow = (datetime.now(timezone.utc) + timedelta(days=1)).date().isoformat()
    t1 = client.post('/tasks', json={
        'title': '去图书馆还书',
        'location': '图书馆',
        'deadline': f'{tomorrow}T16:00:00+08:00',
        'duration_minutes': 20,
        'priority': 'high',
        'timezone': 'Asia/Shanghai',
    })
    assert t1.status_code == 201
    t2 = client.post('/tasks', json={
        'title': '去菜鸟驿站拿快递',
        'location': '菜鸟驿站',
        'deadline': f'{tomorrow}T18:00:00+08:00',
        'duration_minutes': 15,
        'priority': 'normal',
        'timezone': 'Asia/Shanghai',
    })
    assert t2.status_code == 201

    # Save geocode cache
    bad = client.put('/map/geocode-cache', json={'query': '图书馆', 'lng': 200.0, 'lat': 39.9})
    assert bad.status_code == 422

    saved = client.put('/map/geocode-cache', json={
        'query': '北京 图书馆',
        'lng': 116.3109,
        'lat': 39.9928,
        'address': '北京市海淀区图书馆',
    })
    assert saved.status_code == 200

    # Query day stops with city_prefix
    stops_res = client.get('/map/day-stops', params={'day': tomorrow, 'tz': 'Asia/Shanghai', 'city_prefix': '北京'})
    assert stops_res.status_code == 200
    data = stops_res.json()
    assert data['day'] == tomorrow
    assert len(data['stops']) == 2
    assert data['stops'][0]['title'] == '去图书馆还书'
    assert data['stops'][0]['venue_hours'] == '08:00–22:00'
    assert data['stops'][0]['cached_coord']['lng'] == 116.3109
    assert data['stops'][1]['title'] == '去菜鸟驿站拿快递'
    assert data['stops'][1]['cached_coord'] is None

    # Generate & confirm plan for tomorrow and verify planned stops appear with start_at
    plan_res = client.post('/plans/generate', json={
        'start_at': f'{tomorrow}T09:00:00+08:00',
        'end_at': f'{tomorrow}T21:00:00+08:00',
        'buffer_minutes': 10,
        'respect_rest_hours': True,
        'timezone': 'Asia/Shanghai',
    })
    assert plan_res.status_code == 201
    plan_id = plan_res.json()['id']
    assert client.post(f'/plans/{plan_id}/confirm', json={'option': 'stable'}).status_code == 200

    planned_res = client.get('/map/day-stops', params={'day': tomorrow, 'tz': 'Asia/Shanghai', 'city_prefix': '北京'})
    assert planned_res.status_code == 200
    planned_stops = planned_res.json()['stops']
    assert len(planned_stops) == 2
    assert all(stop['source_type'] == 'planned' and stop['start_at'] for stop in planned_stops)


def test_map_optimize_route_saves_distance_and_respects_deadlines(client):
    # Origin at (120.170, 35.940); A is far (120.195), B is near (120.172), C is middle (120.180)
    # Without tight deadline, optimal walking order from origin is B -> C -> A
    res = client.post('/map/optimize-route', json={
        'origin': {'lng': 120.170, 'lat': 35.940, 'label': '宿舍16号楼'},
        'mode': 'walking',
        'start_time': '2026-12-09T14:00:00+08:00',
        'timezone': 'Asia/Shanghai',
        'stops': [
            {'task_id': 'A', 'title': '远点实验室', 'lng': 120.195, 'lat': 35.940, 'duration_minutes': 20},
            {'task_id': 'B', 'title': '近点驿站', 'lng': 120.172, 'lat': 35.940, 'duration_minutes': 15},
            {'task_id': 'C', 'title': '中点图书馆', 'lng': 120.180, 'lat': 35.940, 'duration_minutes': 20},
        ],
    })
    assert res.status_code == 200
    data = res.json()
    assert data['ordered_task_ids'] == ['B', 'C', 'A']
    assert data['changed'] is True
    assert data['saved_distance_m'] > 0
    assert data['saved_duration_s'] > 0

    # If far point A has a tight deadline at 15:00, optimizer must visit A first so it is not late
    res_ddl = client.post('/map/optimize-route', json={
        'origin': {'lng': 120.170, 'lat': 35.940, 'label': '宿舍16号楼'},
        'mode': 'walking',
        'start_time': '2026-12-09T14:00:00+08:00',
        'timezone': 'Asia/Shanghai',
        'stops': [
            {'task_id': 'B', 'title': '近点驿站', 'lng': 120.172, 'lat': 35.940, 'duration_minutes': 30},
            {'task_id': 'A', 'title': '紧急实验签到', 'lng': 120.195, 'lat': 35.940, 'duration_minutes': 20, 'deadline': '2026-12-09T15:05:00+08:00'},
        ],
    })
    assert res_ddl.status_code == 200
    ddl_data = res_ddl.json()
    assert ddl_data['ordered_task_ids'][0] == 'A'
    assert ddl_data['stops'][0]['deadline_ok'] is True


def test_map_apply_route_plan_syncs_confirmed_plan(client):
    tomorrow = (datetime.now(timezone.utc) + timedelta(days=1)).date().isoformat()
    t1 = client.post('/tasks', json={'title': '驿站取件', 'location': '菜鸟驿站', 'timezone': 'Asia/Shanghai'}).json()
    t2 = client.post('/tasks', json={'title': '图书馆自习', 'location': '图书馆', 'timezone': 'Asia/Shanghai'}).json()

    res = client.post('/map/apply-route-plan', json={
        'day': tomorrow,
        'timezone': 'Asia/Shanghai',
        'mode': 'walking',
        'summary': '已优化2项任务顺路顺序',
        'items': [
            {
                'task_id': t1['id'],
                'title': t1['title'],
                'location': '菜鸟驿站',
                'start_at': f'{tomorrow}T14:00:00+08:00',
                'end_at': f'{tomorrow}T14:20:00+08:00',
            },
            {
                'task_id': t2['id'],
                'title': t2['title'],
                'location': '图书馆',
                'start_at': f'{tomorrow}T14:25:00+08:00',
                'end_at': f'{tomorrow}T15:25:00+08:00',
            },
        ],
    })
    assert res.status_code == 200
    body = res.json()
    assert body['ok'] is True
    assert body['count'] == 2

    stops_res = client.get('/map/day-stops', params={'day': tomorrow, 'tz': 'Asia/Shanghai'})
    assert stops_res.status_code == 200
    stops = stops_res.json()['stops']
    assert [s['task_id'] for s in stops] == [t1['id'], t2['id']]
    assert all(s['source_type'] == 'planned' for s in stops)
