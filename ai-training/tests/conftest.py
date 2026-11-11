"""Fixture dùng chung: Mongo DB tạm (tên ngẫu nhiên, xóa sau test), Settings và TestClient của ai-engine (kiểm tra
artifact vừa huấn luyện được server phục vụ)."""

from __future__ import annotations

import os
import uuid
from pathlib import Path
from typing import Callable, Iterator

import pytest
from pymongo import MongoClient
from pymongo.errors import PyMongoError

# Import training.common trước: thêm ai-engine/ (bên cạnh) vào sys.path để dùng app.*, models_impl.*.
import training.common  # noqa: F401  # isort: skip

MONGO_URL = os.environ.get("AI_TRAINING_TEST_MONGO_URL", "mongodb://localhost:27017")
TEST_DB_PREFIX = "wt_ai_training_test_"


@pytest.fixture
def mongo_db() -> Iterator:
    """DB Mongo tạm tên ngẫu nhiên; bỏ qua test nếu không có Mongo local. Luôn drop DB sau test."""
    client = MongoClient(MONGO_URL, serverSelectionTimeoutMS=1500, tz_aware=True)
    try:
        client.admin.command("ping")
    except PyMongoError:
        client.close()
        pytest.skip(f"Không kết nối được Mongo test tại {MONGO_URL}")
    name = TEST_DB_PREFIX + uuid.uuid4().hex[:12]
    db = client[name]
    try:
        yield db
    finally:
        assert name.startswith(TEST_DB_PREFIX)
        client.drop_database(name)
        client.close()


@pytest.fixture
def make_settings(tmp_path: Path) -> Callable:
    """Settings của ai-engine trỏ vào DB test (cần fastapi: cài ai-engine/requirements-dev.txt)."""
    from app.config import Settings

    def _make(db_name: str | None = None, **overrides) -> Settings:
        values = dict(
            mongodb_uri=f"{MONGO_URL}/{db_name or TEST_DB_PREFIX + 'unused'}",
            mongo_timeout_ms=1500,
            reload_interval_seconds=0,
            artifacts_root=tmp_path / "artifacts",
            log_format="text",
        )
        values.update(overrides)
        return Settings(**values)

    return _make


@pytest.fixture
def make_client() -> Iterator[Callable]:
    """Tạo TestClient của ai-engine (chạy lifespan: nạp model lúc khởi động); tự đóng khi test xong."""
    from fastapi.testclient import TestClient

    from app.main import create_app

    clients: list[TestClient] = []

    def _make(settings) -> TestClient:
        client = TestClient(create_app(settings))
        client.__enter__()
        clients.append(client)
        return client

    yield _make
    for client in clients:
        client.__exit__(None, None, None)
