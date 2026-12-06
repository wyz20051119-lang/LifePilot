import os
from datetime import datetime

import psycopg
import pytest
from fastapi.testclient import TestClient


def source(client, text='明天下午五点前去图书馆还书。'):
    response = client.post('/sources', json={'text': text, 'timezone': 'Asia/Shanghai'})
    assert response.status_code == 201, response.text
    return response.json()


def test_confirmed_task_persists_with_edits_and_evidence(client):
    original = source(client)
    result = client.post(f"/sources/{original['id']}/extract").json()
    candidate = result['candidates'][0]
    assert candidate['title'] == '归还图书'
    assert candidate['location'] == '图书馆'
    assert candidate['duration_minutes'] is None
    assert candidate['confidence'] is None
    assert candidate['evidence'] == '明天下午五点前去图书馆还书'
    assert client.get('/tasks').json() == []
    payload = {k: candidate[k] for k in ['title', 'deadline', 'location', 'duration_minutes', 'priority']}
    payload.update(title='归还借阅的两本书', duration_minutes=15)
    path = f"/sources/{original['id']}/candidates/0/confirm"
    response = client.post(path, json=payload)
    assert response.status_code == 201, response.text
    task = response.json()
    assert task['title'] == '归还借阅的两本书'
    assert task['duration_minutes'] == 15
    assert task['evidence'] == candidate['evidence']
    assert client.post(path, json=payload).json()['id'] == task['id']
    reopened_source = client.post(f"/sources/{original['id']}/extract").json()
    assert reopened_source['confirmed_indices'] == [0]
    assert reopened_source['candidates'][0]['title'] == '归还借阅的两本书'
    assert reopened_source['candidates'][0]['duration_minutes'] == 15
    with TestClient(client.app, headers={'X-API-Key': 'test-token'}) as reopened:
        assert reopened.get('/tasks').json()[0]['id'] == task['id']
    assert client.patch(f"/tasks/{task['id']}", json={'status': 'done'}).json()['status'] == 'done'
    assert client.delete(f"/sources/{original['id']}").status_code == 204
    assert client.get('/tasks').json() == []
    assert client.get(f"/sources/{original['id']}").status_code == 404


def test_ambiguous_fields_are_not_invented(client):
    original = source(client, '周五之前取快递；有空买牛奶')
    result = client.post(f"/sources/{original['id']}/extract").json()
    assert len(result['candidates']) == 2
    for task in result['candidates']:
        assert task['deadline'] is None
        assert task['duration_minutes'] is None
        assert task['location'] is None
        assert task['uncertainties']
    assert result['extractor'] == 'rules-v1'


def test_relative_date_uses_source_time_not_reextract_time(client):
    original = source(client)
    with psycopg.connect(os.environ['TEST_DATABASE_URL']) as conn:
        conn.execute("UPDATE sources SET created_at = '2026-11-08T23:30:00+08:00' WHERE id = %s", (original['id'],))
    first = client.post(f"/sources/{original['id']}/extract").json()
    assert datetime.fromisoformat(first['candidates'][0]['deadline']) == datetime.fromisoformat('2026-11-09T17:00:00+08:00')
    assert client.post(f"/sources/{original['id']}/extract").json()['candidates'] == first['candidates']


@pytest.mark.parametrize('text', ['', '   ', 'x' * 10001])
def test_invalid_source_rejected(client, text):
    assert client.post('/sources', json={'text': text}).status_code == 422


def test_invalid_timezone_and_unauthorized_requests_rejected(client):
    assert client.post('/sources', json={'text': '还书', 'timezone': 'bad/zone'}).status_code == 422
    assert client.get('/tasks', headers={'X-API-Key': 'wrong'}).status_code == 401


def test_candidate_must_exist_before_confirmation(client):
    original = source(client)
    payload = {'title': '还书'}
    path = f"/sources/{original['id']}/candidates/0/confirm"
    assert client.post(path, json=payload).status_code == 409
    client.post(f"/sources/{original['id']}/extract")
    assert client.post(path, json={'title': ' '}).status_code == 422
    assert client.post(path, json={'title': '还书', 'deadline': '2026-11-09T17:00:00'}).status_code == 422
    assert client.post(path.replace('/0/', '/99/'), json=payload).status_code == 404


@pytest.mark.parametrize('text', ['明天还书', '下午五点还书', '2026-02-30下午五点前还书', '明天上午十三点前还书', '明天下午五点后还书', '明天下午五点去还书', '明天晚上十二点前还书', '明天下午五点一刻前还书', '大后天下午五点前还书', '明天上午十点前后去还书'])
def test_incomplete_or_invalid_datetime_is_not_guessed(client, text):
    original = source(client, text)
    task = client.post(f"/sources/{original['id']}/extract").json()['candidates'][0]
    assert task['deadline'] is None


def test_tasks_can_be_edited_and_deleted(client):
    original = source(client)
    client.post(f"/sources/{original['id']}/extract")
    task = client.post(f"/sources/{original['id']}/candidates/0/confirm", json={'title': '还书'}).json()
    assert client.patch(f"/tasks/{task['id']}", json={'title': '还两本书', 'status': 'postponed'}).json()['title'] == '还两本书'
    assert client.delete(f"/tasks/{task['id']}").status_code == 204
    assert client.get('/tasks').json() == []


def test_inbox_keeps_unconfirmed_sources(client):
    original = source(client)
    assert client.get('/sources').json()[0]['id'] == original['id']
    assert client.get('/tasks').json() == []


def test_web_assets_are_public_but_data_and_secrets_are_protected(client):
    page = client.get('/', headers={'X-API-Key': ''})
    assert page.status_code == 200
    assert 'text/html' in page.headers['content-type']
    assert "script-src 'self'" in page.headers['content-security-policy']
    assert client.get('/app.js', headers={'X-API-Key': ''}).status_code == 200
    assert client.get('/tasks', headers={'X-API-Key': ''}).status_code == 401
    for path in ['/.env', '/backend/app/main.py', '/%2e%2e/.env']:
        assert client.get(path).status_code == 404


def test_source_creation_retry_is_idempotent_and_rejects_changed_content(client):
    key = 'c27f36da-0010-4b9e-97ed-c1b1266e1552'
    headers = {'Idempotency-Key': key}
    body = {'text': '明天还书'}
    first = client.post('/sources', json=body, headers=headers)
    second = client.post('/sources', json=body, headers=headers)
    assert first.status_code == second.status_code == 201
    assert first.json()['id'] == second.json()['id'] == key
    assert len(client.get('/sources').json()) == 1
    assert client.post('/sources', json={'text': '别的事情'}, headers=headers).status_code == 409
    assert client.get(f'/sources/{key}').json()['text'] == '明天还书'
