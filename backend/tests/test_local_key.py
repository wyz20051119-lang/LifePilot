import pytest
from fastapi.testclient import TestClient


def test_local_six_character_key_starts_and_authenticates(client, monkeypatch):
    from app.main import app
    monkeypatch.setenv('API_TOKEN', '123456')
    with TestClient(app, headers={'X-API-Key': '123456'}) as session:
        assert session.get('/health').status_code == 200
        assert session.get('/tasks', headers={'X-API-Key': 'test-token'}).status_code == 401
    monkeypatch.setenv('API_TOKEN', '')
    with pytest.raises(RuntimeError):
        with TestClient(app):
            pass
