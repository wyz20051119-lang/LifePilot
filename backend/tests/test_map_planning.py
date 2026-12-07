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
