from datetime import datetime
from uuid import uuid4

WINDOW = {'start_at': '2044-11-07T00:00:00+08:00', 'end_at': '2044-11-14T00:00:00+08:00'}


def test_quick_create_is_atomic_idempotent_and_retains_manual_source(client):
    key = str(uuid4())
    body = {'title': '周末整理材料', 'notes': '带原件\n核对清单', 'tags': ['生活', '材料', '生活'], 'duration_minutes': 30}
    response = client.post('/tasks', json=body, headers={'Idempotency-Key': key})
    assert response.status_code == 201, response.text
    task = response.json()
    assert task['notes'] == body['notes']
    assert task['tags'] == ['生活', '材料']
    assert task['evidence'] == body['title']
    assert client.get(f"/sources/{task['source_id']}").json()['text'] == body['title']
    client.patch(f"/tasks/{task['id']}", json={'title': '后来修改的名称'})
    assert client.post('/tasks', json=body, headers={'Idempotency-Key': key}).json()['title'] == '后来修改的名称'
    assert client.post('/tasks', json={**body, 'title': '不同请求'}, headers={'Idempotency-Key': key}).status_code == 409
    assert len(client.get('/tasks').json()) == 1
    assert len(client.get('/sources').json()) == 1
    client.delete(f"/tasks/{task['id']}")
    assert client.post('/tasks', json=body, headers={'Idempotency-Key': key}).status_code == 409


def test_task_metadata_validation_and_completion_time(client):
    for invalid in [{'notes': 'x' * 4001}, {'tags': ['x'] * 6}, {'tags': ['x' * 21]}, {'tags': [None]}]:
        assert client.post('/tasks', json={'title': '无效', **invalid}).status_code == 422
    assert client.get('/sources').json() == []
    task = client.post('/tasks', json={'title': '任务', 'tags': ['  学习  ']}).json()
    assert task['tags'] == ['学习']
    assert task['completed_at'] is None
    done = client.patch(f"/tasks/{task['id']}", json={'status': 'done'}).json()
    assert datetime.fromisoformat(done['completed_at']).tzinfo is not None
    assert client.patch(f"/tasks/{task['id']}", json={'status': 'done'}).json()['completed_at'] == done['completed_at']
    assert client.patch(f"/tasks/{task['id']}", json={'status': 'todo'}).json()['completed_at'] is None


def test_calendar_export_is_authenticated_escaped_and_excludes_unconfirmed(client):
    title = '图书馆,会议;材料\\核对\n第二行' + '长标题' * 20
    event = client.post('/calendar/events', json={'title': title, 'start_at': '2044-11-08T09:00:00+08:00', 'end_at': '2044-11-08T10:00:00+08:00'}).json()
    task = client.post('/tasks', json={'title': '去还书', 'duration_minutes': 30}).json()
    proposal = client.post('/plans/generate', json={**WINDOW, 'buffer_minutes': 10}).json()
    before = client.get('/calendar/export', params=WINDOW)
    assert before.status_code == 200, before.text
    assert before.text.count('BEGIN:VEVENT') == 1
    assert client.post(f"/plans/{proposal['id']}/confirm").status_code == 200
    response = client.get('/calendar/export', params=WINDOW)
    assert response.status_code == 200
    assert response.headers['content-type'].startswith('text/calendar')
    assert response.text.count('BEGIN:VEVENT') == 2
    unfolded = response.text.replace('\r\n ', '')
    assert '图书馆\\,会议\\;材料\\\\核对\\n第二行' in unfolded
    assert 'DTSTART:20441108T010000Z' in unfolded
    assert event['id'] in unfolded and task['id'] in unfolded
    assert all(len(line.encode('utf-8')) <= 75 for line in response.text.split('\r\n'))
    assert client.get('/calendar/export', params=WINDOW, headers={'X-API-Key': ''}).status_code == 401
    client.patch(f"/tasks/{task['id']}", json={'duration_minutes': 50})
    assert client.get('/calendar/export', params=WINDOW).status_code == 409


def test_event_create_retries_do_not_duplicate_or_overwrite(client):
    key = str(uuid4())
    body = {'title': '课程', 'start_at': '2044-11-08T09:00:00+08:00', 'end_at': '2044-11-08T10:00:00+08:00'}
    response = client.post('/calendar/events', json=body, headers={'Idempotency-Key': key})
    assert response.status_code == 201
    assert client.post('/calendar/events', json=body, headers={'Idempotency-Key': key}).json()['id'] == response.json()['id']
    assert client.post('/calendar/events', json={**body, 'title': '另一条'}, headers={'Idempotency-Key': key}).status_code == 409
    assert len(client.get('/calendar/events').json()) == 1
