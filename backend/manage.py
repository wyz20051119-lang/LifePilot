"""Local development entry point; credentials stay in the ignored root .env."""
import os
import sys
from pathlib import Path

from dotenv import load_dotenv

root = Path(__file__).resolve().parent.parent
load_dotenv(root / '.env')
sys.path.insert(0, str(root / 'backend'))

if __name__ == '__main__':
    if len(sys.argv) == 2 and sys.argv[1] == 'test':
        import pytest
        raise SystemExit(pytest.main([str(root / 'backend/tests'), '-q']))
    import uvicorn
    host = os.environ.get('HOST', '127.0.0.1')
    port = int(os.environ.get('PORT', '8000'))
    uvicorn.run('app.main:app', host=host, port=port)
