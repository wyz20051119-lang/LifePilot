"""本机单用户工作空间账号认证、会话 `Cookie` 管理与接口鉴权依赖。"""
import hashlib
import hmac
import os
import re
import secrets
from collections import deque
from contextlib import contextmanager
from threading import Lock
from time import monotonic
from typing import Annotated

from fastapi import APIRouter, Header, HTTPException, Request, Response
from pydantic import BaseModel, ConfigDict, StringConstraints, field_validator

from .database import connect


router = APIRouter(prefix='/account', tags=['account'])
COOKIE = 'lifepilot_session'
PROFILE_FIELDS = ('username', 'display_name', 'email', 'bio')
Username = Annotated[str, StringConstraints(strip_whitespace=True, to_lower=True, pattern=r'^[A-Za-z0-9][A-Za-z0-9_.-]{2,31}$')]
Password = Annotated[str, StringConstraints(min_length=1, max_length=128)]
NewPassword = Annotated[str, StringConstraints(min_length=12, max_length=128)]
DisplayName = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=40)]


class Login(BaseModel):
    model_config = ConfigDict(extra='forbid')
    username: Username
    password: Password


class Setup(Login):
    """首次初始化本机账号请求体，需提供原环境变量访问密钥完成身份确认。"""
    password: NewPassword
    setup_key: Annotated[str, StringConstraints(min_length=1, max_length=512)]


class ProfileUpdate(BaseModel):
    model_config = ConfigDict(extra='forbid')
    display_name: DisplayName | None = None
    email: Annotated[str, StringConstraints(strip_whitespace=True, max_length=254)] | None = None
    bio: Annotated[str, StringConstraints(strip_whitespace=True, max_length=160)] | None = None

    @field_validator('email')
    @classmethod
    def valid_email(cls, value):
        if value and not re.fullmatch(r'[^@\s]+@[^@\s.]+(?:\.[^@\s.]+)+', value):
            raise ValueError('请输入有效邮箱')
        return value


class PasswordChange(BaseModel):
    model_config = ConfigDict(extra='forbid')
    current_password: Password
    new_password: NewPassword


def init_account_tables(conn):
    """初始化单行约束的本机账号表（固定 `id = 1`）与会话令牌哈希表。"""
    conn.execute('''CREATE TABLE IF NOT EXISTS workspace_account (
        id SMALLINT PRIMARY KEY DEFAULT 1 CHECK (id = 1), username TEXT NOT NULL,
        display_name TEXT NOT NULL, email TEXT NOT NULL DEFAULT '', bio TEXT NOT NULL DEFAULT '',
        salt BYTEA NOT NULL, password_hash BYTEA NOT NULL)''')
    conn.execute('''CREATE TABLE IF NOT EXISTS workspace_sessions (
        token_hash BYTEA PRIMARY KEY, expires_at TIMESTAMPTZ NOT NULL,
        account_id SMALLINT NOT NULL DEFAULT 1 REFERENCES workspace_account(id) ON DELETE CASCADE)''')


def password_hash(password, salt):
    """使用 `scrypt` 算法派生 32 字节密码哈希，提高离线暴力破解成本。"""
    return hashlib.scrypt(password.encode(), salt=salt, n=2**15, r=8, p=3, maxmem=64 * 1024**2, dklen=32)


_credential_lock = Lock()
_failures = {name: deque() for name in ('setup', 'login', 'password')}


@contextmanager
def credential_attempt(kind):
    """串行化凭据哈希校验并统计近 60 秒失败次数，连续失败达 8 次时返回 `429` 限流。"""
    # 本机服务面向单用户单工作进程设计，通过非阻塞锁限制并发 `scrypt` 计算与密码猜解
    if not _credential_lock.acquire(blocking=False):
        raise HTTPException(429, '正在验证另一项操作，请稍后再试。')
    failures = _failures[kind]
    try:
        now = monotonic()
        while failures and now - failures[0] >= 60:
            failures.popleft()
        if len(failures) >= 8:
            raise HTTPException(429, '尝试次数过多，请一分钟后再试。')
        try:
            yield
        except HTTPException as error:
            if error.status_code == (400 if kind == 'password' else 401):
                failures.append(now)
            raise
        else:
            failures.clear()
    finally:
        _credential_lock.release()


def same_origin(request):
    """校验浏览器写请求的 `Origin` 头与当前服务地址同源，阻止跨站请求伪造。"""
    origin = request.headers.get('origin')
    expected = f'{request.url.scheme}://{request.url.netloc}'
    if origin is not None and origin != expected:
        raise HTTPException(403, '请在拾序页面内操作。')


def token_hash(token):
    return hashlib.sha256(token.encode()).digest()


def session_hash(request):
    token = request.cookies.get(COOKIE, '')
    return token_hash(token) if 1 <= len(token) <= 128 else None


def session_account(conn, request):
    """根据请求 `Cookie` 中的会话令牌摘要查询未过期的账号记录。"""
    digest = session_hash(request)
    if digest is None:
        return None
    return conn.execute('''SELECT a.* FROM workspace_sessions s JOIN workspace_account a ON a.id = s.account_id
        WHERE s.token_hash = %s AND s.expires_at > now()''', (digest,)).fetchone()


def require_account(conn, request):
    account = session_account(conn, request)
    if account is None:
        raise HTTPException(401, '登录已失效，请重新登录。')
    return account


def valid_api_key(value):
    expected = os.environ.get('API_TOKEN', '')
    return bool(expected) and hmac.compare_digest(value.encode(), expected.encode())


def authorize(request: Request, x_api_key: str = Header(default='')):
    """工作空间统一鉴权：优先按常量时间校验 `X-API-Key`，未携带密钥时校验同源头与浏览器登录会话。"""
    if x_api_key:
        if not valid_api_key(x_api_key):
            raise HTTPException(401, '访问密钥不正确，请检查客户端配置')
        return
    if request.method not in ('GET', 'HEAD', 'OPTIONS'):
        same_origin(request)
    if session_hash(request) is None:
        raise HTTPException(401, '请登录后继续。')
    with connect() as conn:
        require_account(conn, request)


def profile(account):
    return {key: account[key] for key in PROFILE_FIELDS}


def start_session(conn, request, response):
    """清理过期会话记录，写入有效期 1 天的新令牌摘要并设置 `HttpOnly` 同站 `Cookie`。"""
    token = secrets.token_urlsafe(32)
    conn.execute('DELETE FROM workspace_sessions WHERE expires_at <= now()')
    conn.execute("INSERT INTO workspace_sessions (token_hash, expires_at) VALUES (%s, now() + interval '1 day')", (token_hash(token),))
    response.set_cookie(COOKIE, token, httponly=True, secure=request.url.scheme == 'https', samesite='strict')


@router.get('/session')
def session(request: Request):
    with connect() as conn:
        account = session_account(conn, request)
        initialized = account is not None or conn.execute('SELECT 1 FROM workspace_account').fetchone() is not None
    return {'initialized': initialized, 'profile': profile(account) if account else None}


@router.post('/setup', status_code=201)
def setup(body: Setup, request: Request, response: Response):
    """首次创建本机唯一管理账号，校验旧访问密钥成功后直接开启登录会话。"""
    same_origin(request)
    with credential_attempt('setup'), connect() as conn:
        if conn.execute('SELECT 1 FROM workspace_account').fetchone():
            raise HTTPException(409, '本机账号已设置，请直接登录。')
        if not valid_api_key(body.setup_key.strip()):
            raise HTTPException(401, '旧访问密钥不正确。')
        salt = secrets.token_bytes(16)
        account = conn.execute('''INSERT INTO workspace_account (username, display_name, salt, password_hash)
            VALUES (%s, %s, %s, %s) ON CONFLICT (id) DO NOTHING RETURNING *''',
            (body.username, body.username, salt, password_hash(body.password, salt))).fetchone()
        if not account:
            raise HTTPException(409, '本机账号已设置，请直接登录。')
        start_session(conn, request, response)
        return profile(account)


@router.post('/login')
def login(body: Login, request: Request, response: Response):
    """校验用户名与密码哈希，登录成功后销毁旧会话令牌并签发新会话。"""
    same_origin(request)
    with credential_attempt('login'), connect() as conn:
        account = conn.execute('SELECT * FROM workspace_account WHERE id = 1 FOR UPDATE').fetchone()
        if not account:
            raise HTTPException(409, '请先设置本机账号。')
        candidate = password_hash(body.password, account['salt'])
        if not hmac.compare_digest(candidate, account['password_hash']) or body.username != account['username']:
            raise HTTPException(401, '账号或密码不正确。')
        conn.execute('DELETE FROM workspace_sessions WHERE token_hash = %s', (session_hash(request),))
        start_session(conn, request, response)
        return profile(account)


@router.patch('/profile')
def update_profile(body: ProfileUpdate, request: Request):
    same_origin(request)
    with connect() as conn:
        require_account(conn, request)
        account = conn.execute('''UPDATE workspace_account SET display_name = COALESCE(%s, display_name),
            email = COALESCE(%s, email), bio = COALESCE(%s, bio)
            WHERE id = 1 RETURNING *''', (body.display_name, body.email, body.bio)).fetchone()
        return profile(account)


@router.post('/password', status_code=204)
def change_password(body: PasswordChange, request: Request, response: Response):
    """验证当前密码后轮换新随机盐与密码哈希，同时清空所有旧会话并重新签发当前会话。"""
    same_origin(request)
    with connect() as conn:
        require_account(conn, request)
        conn.execute('SELECT id FROM workspace_account WHERE id = 1 FOR UPDATE')
        account = require_account(conn, request)
        with credential_attempt('password'):
            if not hmac.compare_digest(password_hash(body.current_password, account['salt']), account['password_hash']):
                raise HTTPException(400, '当前密码不正确。')
            salt = secrets.token_bytes(16)
            conn.execute('UPDATE workspace_account SET salt = %s, password_hash = %s WHERE id = 1',
                (salt, password_hash(body.new_password, salt)))
            conn.execute('DELETE FROM workspace_sessions')
            start_session(conn, request, response)


@router.post('/logout', status_code=204)
def logout(request: Request, response: Response):
    same_origin(request)
    digest = session_hash(request)
    if digest is not None:
        with connect() as conn:
            conn.execute('DELETE FROM workspace_sessions WHERE token_hash = %s', (digest,))
    response.delete_cookie(COOKIE, httponly=True, secure=request.url.scheme == 'https', samesite='strict')
