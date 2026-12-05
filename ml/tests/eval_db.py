"""Shared by the tests that need the eval database (decisions 0024, 0025).

Locally they skip when it isn't running (`docker compose --profile eval up -d eval-db`).
In CI they must run: a skipped test there would hide a broken method, so a missing database fails.
"""

import os

import psycopg
import pytest

from eval.fts import database_url


def _database_up() -> bool:
    try:
        psycopg.connect(database_url(), connect_timeout=2).close()
        return True
    except psycopg.OperationalError:
        if os.environ.get("CI"):
            raise
        return False


requires_eval_db = pytest.mark.skipif(not _database_up(), reason="eval database not running")
