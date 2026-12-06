from datetime import datetime


WINDOW = {'start_at': '2040-11-08T09:00:00+08:00', 'end_at': '2040-11-08T18:00:00+08:00', 'buffer_minutes': 10}


def task(client, title='还书', duration=30, deadline='2040-11-08T12:00:00+08:00'):
    source = client.post('/sources', json={'text': title}).json()
    client.post(f"/sources/{source['id']}/extract")
    result = client.post(f"/sources/{source['id']}/candidates/0/confirm", json={
        'title': title, 'duration_minutes': duration, 'deadline': deadline,
    })
    assert result.status_code == 201
    return result.json()


def event(client, start='2040-11-08T09:00:00+08:00', end='2040-11-08T10:00:00+08:00'):
    response = client.post('/calendar/events', json={'title': '固定课程', 'start_at': start, 'end_at': end})
    assert response.status_code == 201, response.text
    return response.json()


def generate(client):
    response = client.post('/plans/generate', json=WINDOW)
    assert response.status_code == 201, response.text
    return response.json()


def test_schedule_obeys_fixed_events_deadlines_and_buffer(client):
    first = task(client)
    second = task(client, '取快递', 20, '2040-11-08T17:00:00+08:00')
    event(client)
    proposal = generate(client)
    assert proposal['status'] == 'draft'
    assert [item['task_id'] for item in proposal['items']] == [first['id'], second['id']]
    assert datetime.fromisoformat(proposal['items'][0]['start_at']) == datetime.fromisoformat('2040-11-08T10:10:00+08:00')
    assert datetime.fromisoformat(proposal['items'][1]['start_at']) == datetime.fromisoformat('2040-11-08T10:50:00+08:00')
    assert client.get('/plans/state').json()['confirmed'] is None
    confirmed = client.post(f"/plans/{proposal['id']}/confirm")
    assert confirmed.status_code == 200, confirmed.text
    assert client.post(f"/plans/{proposal['id']}/confirm").json()['id'] == proposal['id']
    assert client.get('/plans/state').json()['confirmed']['id'] == proposal['id']


def test_missing_duration_and_infeasible_deadline_are_explained(client):
    missing = task(client, '没有耗时的任务', None)
    impossible = task(client, '已超过截止时间', 30, '2040-11-08T08:00:00+08:00')
    done = task(client, '已完成的任务')
    client.patch(f"/tasks/{done['id']}", json={'status': 'done'})
    proposal = generate(client)
    assert proposal['items'] == []
    reasons = {item['task_id']: item['reason'] for item in proposal['unscheduled']}
    assert '耗时' in reasons[missing['id']]
    assert '截止' in reasons[impossible['id']]
    assert done['id'] not in reasons


def test_missing_deadline_is_not_invented(client):
    item = task(client, deadline=None)
    proposal = generate(client)
    assert proposal['items'][0]['task_id'] == item['id']
    assert any('未设置截止' in warning for warning in proposal['warnings'])
    assert client.get('/tasks').json()[0]['deadline'] is None


def test_replan_offers_stability_and_rebuild_with_measured_tradeoffs(client):
    old = task(client, '原安排', 30, '2040-11-08T10:00:00+08:00')
    window = {**WINDOW, 'end_at': '2040-11-08T10:00:00+08:00'}
    before = client.post('/plans/generate', json=window).json()
    client.post(f"/plans/{before['id']}/confirm")
    urgent = task(client, '新增紧急事项', 20, '2040-11-08T09:20:00+08:00')
    proposed = client.post(f"/plans/{before['id']}/replan").json()
    options = {item['key']: item for item in proposed['alternatives']}
    assert options['stable']['metrics']['scheduled_count'] == 1
    assert options['stable']['metrics']['moved_count'] == 0
    assert options['rebuild']['metrics']['scheduled_count'] == 2
    assert options['rebuild']['metrics']['moved_count'] == 1
    assert options['rebuild']['metrics']['shift_minutes'] == 30
    confirmed = client.post(f"/plans/{proposed['id']}/confirm", json={'option': 'rebuild'})
    assert confirmed.status_code == 200, confirmed.text
    assert confirmed.json()['selected_option'] == 'rebuild'
    assert {i['task_id'] for i in confirmed.json()['items']} == {old['id'], urgent['id']}
    assert client.post(f"/plans/{proposed['id']}/confirm", json={'option': 'rebuild'}).status_code == 200
    assert client.post(f"/plans/{proposed['id']}/confirm", json={'option': 'stable'}).status_code == 409


def test_invalid_or_stale_alternative_is_not_confirmed(client):
    item = task(client)
    proposed = generate(client)
    assert client.post(f"/plans/{proposed['id']}/confirm", json={'option': 'invented'}).status_code == 422
    client.patch(f"/tasks/{item['id']}", json={'duration_minutes': 80})
    assert client.post(f"/plans/{proposed['id']}/confirm", json={'option': 'stable'}).status_code == 409


def test_replan_preserves_unaffected_items_and_requires_confirmation(client):
    urgent = task(client, '还书', 30, '2040-11-08T12:00:00+08:00')
    stable = task(client, '取快递', 20, '2040-11-08T17:00:00+08:00')
    original = generate(client)
    client.post(f"/plans/{original['id']}/confirm")
    event(client, '2040-11-08T09:00:00+08:00', '2040-11-08T09:20:00+08:00')
    response = client.post(f"/plans/{original['id']}/replan")
    assert response.status_code == 201, response.text
    proposal = response.json()
    before = {item['task_id']: item for item in original['items']}
    after = {item['task_id']: item for item in proposal['items']}
    assert after[stable['id']]['start_at'] == before[stable['id']]['start_at']
    assert after[stable['id']]['end_at'] == before[stable['id']]['end_at']
    assert datetime.fromisoformat(after[urgent['id']]['start_at']) == datetime.fromisoformat('2040-11-08T10:10:00+08:00')
    assert any(change['task_id'] == urgent['id'] and change['kind'] == 'moved' for change in proposal['changes'])
    state = client.get('/plans/state').json()
    assert state['confirmed']['id'] == original['id']
    assert state['confirmed']['is_stale'] is True
    assert client.post(f"/plans/{proposal['id']}/reject").status_code == 200
    assert client.get('/plans/state').json()['confirmed']['id'] == original['id']


def test_stale_proposal_cannot_overwrite_confirmed_plan(client):
    item = task(client)
    proposal = generate(client)
    client.patch(f"/tasks/{item['id']}", json={'duration_minutes': 90})
    assert client.post(f"/plans/{proposal['id']}/confirm").status_code == 409
    assert client.get('/plans/state').json()['confirmed'] is None


def test_fixed_event_validation_and_deletion(client):
    item = event(client)
    assert client.post('/calendar/events', json={'title': '冲突', 'start_at': '2040-11-08T09:30:00+08:00', 'end_at': '2040-11-08T10:30:00+08:00'}).status_code == 409
    assert client.post('/calendar/events', json={'title': '无效', 'start_at': WINDOW['end_at'], 'end_at': WINDOW['start_at']}).status_code == 422
    assert client.delete(f"/calendar/events/{item['id']}").status_code == 204
    assert client.get('/calendar/events').json() == []


def test_event_patch_preserves_other_client_changes(client):
    item = event(client)
    path = f"/calendar/events/{item['id']}"
    assert client.patch(path, json={'start_at': '2040-11-08T15:00:00+08:00', 'end_at': '2040-11-08T16:00:00+08:00'}).status_code == 200
    renamed = client.patch(path, json={'title': '只改名称'})
    assert renamed.status_code == 200
    assert datetime.fromisoformat(renamed.json()['start_at']) == datetime.fromisoformat('2040-11-08T15:00:00+08:00')
    assert client.patch(path, json={'end_at': '2040-11-08T14:00:00+08:00'}).status_code == 422
    assert client.patch(path, json={'title': None}).status_code == 422


def test_window_is_bounded_and_auth_is_required(client):
    assert client.post('/plans/generate', json={**WINDOW, 'end_at': WINDOW['start_at']}).status_code == 422
    assert client.post('/plans/generate', json={**WINDOW, 'end_at': '2041-11-08T18:00:00+08:00'}).status_code == 422
    assert client.get('/plans/state', headers={'X-API-Key': ''}).status_code == 401


def test_events_just_outside_window_still_reserve_buffer(client):
    first = task(client, duration=10)
    event(client, '2040-11-08T08:00:00+08:00', '2040-11-08T08:55:00+08:00')
    proposal = generate(client)
    assert datetime.fromisoformat(proposal['items'][0]['start_at']) == datetime.fromisoformat('2040-11-08T09:05:00+08:00')
    late = event(client, '2040-11-08T18:05:00+08:00', '2040-11-08T19:00:00+08:00')
    assert client.post(f"/plans/{proposal['id']}/confirm").status_code == 409
    assert first['id'] in [item['task_id'] for item in proposal['items']]


def test_empty_proposal_cannot_be_confirmed_after_window_expires(client, monkeypatch):
    import app.planning as planning
    proposal = generate(client)
    class Later(datetime):
        @classmethod
        def now(cls, tz=None):
            return datetime.fromisoformat('2040-11-09T00:00:00+00:00')
    monkeypatch.setattr(planning, 'datetime', Later)
    assert client.post(f"/plans/{proposal['id']}/confirm").status_code == 409
    assert client.get('/plans/state').json()['confirmed'] is None
