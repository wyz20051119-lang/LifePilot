"""Lightweight thread-safe PostgreSQL connection pool keyed by DATABASE_URL."""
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
    with _POOL_LOCK:
        bucket = _POOLS.get(dsn)
        while bucket:
            conn = bucket.pop()
            if not conn.closed and not conn.broken:
                return conn
    return psycopg.connect(dsn, row_factory=dict_row, connect_timeout=5)


def _release_raw(dsn: str, conn: psycopg.Connection, reusable: bool) -> None:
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
    """Context-managed pooled DB connection with identical commit/rollback semantics to psycopg.connect()."""
    dsn = os.environ['DATABASE_URL']
    conn = _acquire_raw(dsn)
    reusable = True
    try:
        yield conn
        if not conn.closed and not conn.autocommit:
            conn.commit()
    except Exception:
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
