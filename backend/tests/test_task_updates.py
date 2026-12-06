def source(client, text):
    item = client.post('/sources', json={'text': text}).json()
    result = client.post(f"/sources/{item['id']}/extract")
    assert result.status_code == 200
    return result.json()


def original(client):
    item = source(client, '明天下午五点前去图书馆还书')
    task = client.post(f"/sources/{item['id']}/candidates/0/confirm", json={
        'title': '归还图书', 'duration_minutes': 30, 'deadline': '2040-11-08T17:00:00+08:00', 'location': '图书馆',
    }).json()
    return item, task


def update_body(task):
    return {'task_id': task['id'], 'expected_revision': task['revision'], 'fields': {'deadline': '2040-11-08T12:00:00+08:00'}}


def test_review_prioritizes_duration_time_and_related_task(client):
    _, task = original(client)
    incoming = source(client, '还书改到周五下午')
    review = incoming['candidates'][0]['review']
    assert {q['field'] for q in review['questions']} == {'resolution', 'duration_minutes', 'deadline'}
    assert review['related_tasks'][0]['id'] == task['id']
    assert 'reason' in review['related_tasks'][0]
    assert client.get('/tasks').json()[0]['deadline'] == task['deadline']


def test_source_updates_only_selected_fields_and_records_evidence(client):
    first, task = original(client)
    incoming = source(client, '还书时间改为2040-11-08下午十二点前')
    path = f"/sources/{incoming['id']}/candidates/0/update-task"
    body = update_body(task)
    response = client.post(path, json=body)
    assert response.status_code == 200, response.text
    saved = response.json()
    assert saved['id'] == task['id']
    assert saved['duration_minutes'] == 30
    assert saved['location'] == '图书馆'
    assert saved['evidence'] == task['evidence']
    assert saved['source_id'] == first['id']
    assert saved['deadline'] == body['fields']['deadline']
    assert client.post(path, json=body).json()['id'] == task['id']
    history = client.get(f"/tasks/{task['id']}/updates").json()
    assert len(history) == 1
    assert history[0]['source_text'] == incoming['text']
    assert history[0]['before_data']['deadline'] == task['deadline']
    assert history[0]['after_data']['deadline'] == saved['deadline']
    reopened = client.post(f"/sources/{incoming['id']}/extract").json()
    assert reopened['confirmed_indices'] == [0]
    assert reopened['candidates'][0]['evidence'] == incoming['candidates'][0]['evidence']
    assert client.post(f"/sources/{incoming['id']}/candidates/0/confirm", json={'title': '不应重复创建'}).status_code == 409
    assert len(client.get('/tasks').json()) == 1


def test_stale_update_and_empty_patch_do_not_change_task(client):
    _, task = original(client)
    incoming = source(client, '还书时间更新')
    path = f"/sources/{incoming['id']}/candidates/0/update-task"
    body = update_body(task)
    client.patch(f"/tasks/{task['id']}", json={'location': '另一端的新地点'})
    assert client.post(path, json=body).status_code == 409
    assert client.post(path, json={**body, 'fields': {}}).status_code == 422
    assert client.get(f"/tasks/{task['id']}/updates").json() == []


def test_created_candidate_cannot_also_update_other_task(client):
    _, task = original(client)
    incoming = source(client, '另一件还书事项')
    client.post(f"/sources/{incoming['id']}/candidates/0/confirm", json={'title': '独立事项'})
    assert client.post(f"/sources/{incoming['id']}/candidates/0/update-task", json=update_body(task)).status_code == 409
    assert len(client.get('/tasks').json()) == 2


def test_deleting_update_source_removes_history_not_current_task(client):
    first, task = original(client)
    incoming = source(client, '还书时间更新')
    body = update_body(task)
    assert client.post(f"/sources/{incoming['id']}/candidates/0/update-task", json=body).status_code == 200
    assert client.delete(f"/sources/{incoming['id']}").status_code == 204
    assert client.get(f"/tasks/{task['id']}/updates").json() == []
    assert client.get('/tasks').json()[0]['deadline'] == body['fields']['deadline']
    assert client.delete(f"/sources/{first['id']}").status_code == 204
    assert client.get('/tasks').json() == []


def test_changed_retry_and_unknown_targets_are_rejected(client):
    from uuid import uuid4
    _, task = original(client)
    incoming = source(client, '还书改期')
    path = f"/sources/{incoming['id']}/candidates/0/update-task"
    body = update_body(task)
    assert client.post(path, json={**body, 'task_id': str(uuid4())}).status_code == 404
    assert client.post(path, json=body).status_code == 200
    assert client.post(path, json={**body, 'fields': {'location': '不应写入'}}).status_code == 409
    assert len(client.get(f"/tasks/{task['id']}/updates").json()) == 1


def test_concurrent_source_update_is_applied_once(client):
    from concurrent.futures import ThreadPoolExecutor
    _, task = original(client)
    incoming = source(client, '还书时间变更')
    path = f"/sources/{incoming['id']}/candidates/0/update-task"
    with ThreadPoolExecutor(max_workers=3) as pool:
        results = list(pool.map(lambda _: client.post(path, json=update_body(task)), range(3)))
    assert all(response.status_code == 200 for response in results)
    assert len(client.get(f"/tasks/{task['id']}/updates").json()) == 1
    assert len(client.get('/tasks').json()) == 1
