import os

import psycopg
import pytest
from fastapi.testclient import TestClient


@pytest.fixture()
def client(monkeypatch):
    url = os.environ['TEST_DATABASE_URL']
    assert psycopg.conninfo.conninfo_to_dict(url)['dbname'].endswith('_test')
    monkeypatch.setenv('DATABASE_URL', url)
    monkeypatch.setenv('API_TOKEN', 'test-token')
    for llm_var in ('LLM_API_KEY', 'LLM_BASE_URL', 'LLM_MODEL', 'LLM_VISION_MODEL', 'LLM_VISION_BASE_URL', 'LLM_VISION_API_KEY'):
        monkeypatch.delenv(llm_var, raising=False)
    from app.main import app
    with TestClient(app, headers={'X-API-Key': 'test-token'}) as client:
        with psycopg.connect(url) as conn:
            conn.execute('TRUNCATE plans, fixed_events, tasks, sources, workspace_account, focus_sessions, location_cache CASCADE')
        yield client
