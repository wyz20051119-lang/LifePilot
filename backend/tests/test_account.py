from fastapi.testclient import TestClient

from app.main import app


def test_owner_setup_login_profile_and_password_change(client):
    details = {'username': 'local-owner', 'password': 'original-password'}
    with TestClient(app) as browser, TestClient(app) as other:
        assert browser.get('/account/session').json() == {'initialized': False, 'profile': None}
        assert browser.get('/tasks').status_code == 401
        assert browser.post('/account/setup', json={**details, 'setup_key': 'wrong-key'}).status_code == 401
        first = browser.post('/account/setup', json={**details, 'setup_key': 'test-token'})
        assert first.status_code == 201
        assert 'httponly' in first.headers['set-cookie'].lower()
        assert 'samesite=strict' in first.headers['set-cookie'].lower()
        assert browser.post('/account/setup', json={**details, 'setup_key': 'test-token'}).status_code == 409
        assert browser.get('/tasks').status_code == 200
        assert browser.get('/calendar/events').status_code == 200
        for _ in range(8):
            assert other.post('/account/password', json={'current_password': 'wrong', 'new_password': 'replace-password'}).status_code == 401
        assert other.post('/account/login', json=details).status_code == 200

        profile = {'display_name': '我的拾序', 'email': 'owner@example.test', 'bio': '把日程整理清楚。'}
        rejected = browser.patch('/account/profile', json=profile, headers={'Origin': 'http://different.test'})
        assert rejected.status_code == 403
        saved = browser.patch('/account/profile', json=profile)
        assert saved.json() == {'username': 'local-owner', **profile}
        assert other.get('/account/session').json()['profile'] == saved.json()
        assert browser.patch('/account/profile', json={'display_name': '本机账号'}).json()['email'] == profile['email']

        change = {'current_password': details['password'], 'new_password': 'changed-password'}
        assert browser.post('/account/password', json={**change, 'current_password': 'incorrect'}).status_code == 400
        assert browser.post('/account/password', json=change).status_code == 204
        assert other.get('/tasks').status_code == 401
        assert browser.get('/tasks').status_code == 200
        assert other.post('/account/login', json=details).status_code == 401
        assert other.post('/account/login', json={**details, 'password': change['new_password']}).status_code == 200

        old_cookie = browser.cookies.get('lifepilot_session')
        assert browser.post('/account/logout').status_code == 204
        assert browser.get('/tasks', headers={'Cookie': f'lifepilot_session={old_cookie}'}).status_code == 401
        assert browser.get('/account/session').json() == {'initialized': True, 'profile': None}
        assert client.get('/tasks').status_code == 200


def test_mobile_client_cookie_flow_without_browser_origin_header(client):
    creds = {'username': 'mobile-user', 'password': 'mobile-password-123'}
    with TestClient(app) as mobile:
        setup_res = mobile.post('/account/setup', json={**creds, 'setup_key': 'test-token'})
        assert setup_res.status_code == 201
        session_cookie = mobile.cookies.get('lifepilot_session')
        assert session_cookie

    # Simulate standalone Android client storing and sending Cookie without Origin header
    with TestClient(app) as standalone:
        headers = {'Cookie': f'lifepilot_session={session_cookie}'}
        sess = standalone.get('/account/session', headers=headers)
        assert sess.status_code == 200
        assert sess.json()['profile']['username'] == 'mobile-user'

        created = standalone.post('/tasks', json={'title': '手机端独立登录新建任务', 'duration_minutes': 20}, headers=headers)
        assert created.status_code == 201
        assert len(standalone.get('/tasks', headers=headers).json()) == 1

        logout_res = standalone.post('/account/logout', headers=headers)
        assert logout_res.status_code == 204
        assert standalone.get('/tasks', headers=headers).status_code == 401
