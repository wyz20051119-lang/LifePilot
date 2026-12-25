"""按 `DATABASE_URL` 分桶的轻量线程安全 `PostgreSQL` 连接池。"""
from __future__ import annotations

import os
import threading
from collections import deque
from contextlib import contextmanager

import psycopg
from psycopg.rows import dict_row

_POOL_LOCK = threading.Lock()
_POOLS: dict[str, deque[psycopg.Connection]] = {}
_MAX_IDLE_PER_DSN = 6


def _acquire_raw(dsn: str) -> psycopg.Connection:
    """优先从对应连接串的空闲队列尾部取出健康连接；队列为空或连接失效时新建连接。"""
    with _POOL_LOCK:
        bucket = _POOLS.get(dsn)
        while bucket:
            conn = bucket.pop()
            if not conn.closed and not conn.broken:
                return conn
    return psycopg.connect(dsn, row_factory=dict_row, connect_timeout=5)


def _release_raw(dsn: str, conn: psycopg.Connection, reusable: bool) -> None:
    """归还可用连接至空闲队列（单连接串最多保留 6 条）；不可复用、已损坏或超出上限时直接关闭。"""
    if not reusable or conn.closed or conn.broken:
        try:
            conn.close()
        except Exception:
            pass
        return
    with _POOL_LOCK:
        bucket = _POOLS.setdefault(dsn, deque())
        if len(bucket) < _MAX_IDLE_PER_DSN:
            bucket.append(conn)
            return
    try:
        conn.close()
    except Exception:
        pass


@contextmanager
def connect():
    """提供与 `psycopg.connect()` 提交和回滚语义一致的池化数据库连接上下文。"""
    dsn = os.environ['DATABASE_URL']
    conn = _acquire_raw(dsn)
    reusable = True
    try:
        yield conn
        if not conn.closed and not conn.autocommit:
            conn.commit()
    except Exception:
        # 异常退出时尝试回滚未提交事务；回滚失败或连接异常关闭则禁止放回连接池
        if not conn.closed and not conn.autocommit:
            try:
                conn.rollback()
            except Exception:
                reusable = False
        else:
            reusable = False
        raise
    finally:
        _release_raw(dsn, conn, reusable)
