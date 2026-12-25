"""本地开发与测试入口，从仓库根目录的 `.env` 加载环境变量，避免凭据写入代码库。"""
import os
import sys
from pathlib import Path

from dotenv import load_dotenv

root = Path(__file__).resolve().parent.parent
load_dotenv(root / '.env')
sys.path.insert(0, str(root / 'backend'))

if __name__ == '__main__':
    # 传入 `test` 参数时直接运行后端测试套件，否则启动本地开发服务器
    if len(sys.argv) == 2 and sys.argv[1] == 'test':
        import pytest
        raise SystemExit(pytest.main([str(root / 'backend/tests'), '-q']))
    import uvicorn
    host = os.environ.get('HOST', '127.0.0.1')
    port = int(os.environ.get('PORT', '8000'))
    uvicorn.run('app.main:app', host=host, port=port)
