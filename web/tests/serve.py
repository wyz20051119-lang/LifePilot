"""Browser tests use an isolated test database, never the user's workspace."""
import os
import secrets
import sys
from pathlib import Path

import psycopg
from psycopg import sql
import uvicorn
from dotenv import dotenv_values

root = Path(__file__).resolve().parents[2]
settings = dotenv_values(root / '.env')
url = os.environ.get('TEST_DATABASE_URL') or settings['TEST_DATABASE_URL']
assert psycopg.conninfo.conninfo_to_dict(url)['dbname'].endswith('_test')
os.environ['DATABASE_URL'] = url
os.environ['API_TOKEN'] = 'web-test-token'
for llm_var in ('LLM_API_KEY', 'LLM_BASE_URL', 'LLM_MODEL', 'LLM_VISION_MODEL', 'LLM_VISION_BASE_URL', 'LLM_VISION_API_KEY'):
    os.environ.pop(llm_var, None)
sys.path.insert(0, str(root / 'backend'))
from app.account import init_account_tables, password_hash

with psycopg.connect(url) as conn:
    for table in ('plans', 'fixed_events', 'tasks', 'sources'):
        if conn.execute('SELECT to_regclass(%s)', (table,)).fetchone()[0]:
            conn.execute(sql.SQL('TRUNCATE {} CASCADE').format(sql.Identifier(table)))
    init_account_tables(conn)
    conn.execute('TRUNCATE workspace_account CASCADE')
    salt = secrets.token_bytes(16)
    conn.execute('INSERT INTO workspace_account (username, display_name, salt, password_hash) VALUES (%s, %s, %s, %s)',
                 ('web-owner', '网页测试用户', salt, password_hash('web-test-password', salt)))
uvicorn.run('app.main:app', host='127.0.0.1', port=8001)
