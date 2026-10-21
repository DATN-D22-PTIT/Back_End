"""Fixture dùng chung: Mongo DB tạm (tên ngẫu nhiên, xóa sau test), Settings và TestClient cho app."""

from __future__ import annotations

import os
import sys
import uuid
from pathlib import Path
from typing import Callable, Iterator

import pytest
from fastapi.testclient import TestClient
from pymongo import MongoClient
from pymongo.errors import PyMongoError

ENGINE_ROOT = Path(__file__).resolve().parent.parent
if str(ENGINE_ROOT) not in sys.path:
    sys.path.insert(0, str(ENGINE_ROOT))

from app.config import Settings  # noqa: E402
from app.main import create_app  # noqa: E402

MONGO_URL = os.environ.get("AI_ENGINE_TEST_MONGO_URL", "mongodb://localhost:27017")
TEST_DB_PREFIX = "wt_ai_engine_test_"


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
def make_settings(tmp_path: Path) -> Callable[..., Settings]:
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
def make_client() -> Iterator[Callable[[Settings], TestClient]]:
    """Tạo TestClient (chạy lifespan: nạp model lúc khởi động); tự đóng khi test xong."""
    clients: list[TestClient] = []

    def _make(settings: Settings) -> TestClient:
        client = TestClient(create_app(settings))
        client.__enter__()
        clients.append(client)
        return client

    yield _make
    for client in clients:
        client.__exit__(None, None, None)


def simulate_body(**overrides) -> dict:
    body = {
        "sessionId": "s-1",
        "start": "2026-10-20T00:00:00Z",
        "hours": 3,
        "stepHours": 1,
        "regions": [{
            "regionCode": "01", "lat": 21.03, "lon": 105.85,
            "baseline": [
                {"time": "2026-10-20T00:00:00Z", "temp": 25.0, "humidity": 80, "precipitation": 0.2,
                 "windSpeed": 2.5, "pressure": 1010.0, "cloudCover": 60},
                {"time": "2026-10-20T01:00:00Z", "temp": 25.5, "humidity": 78, "precipitation": 0.0,
                 "windSpeed": 3.0, "pressure": 1010.5, "cloudCover": 55},
                {"time": "2026-10-20T02:00:00Z", "temp": 26.0, "humidity": None, "precipitation": 0.0,
                 "windSpeed": 3.2, "pressure": 1011.0, "cloudCover": 50},
            ],
        }],
        "adjustments": {"global": {"temperature": 2.0, "humidity": -10, "precipitation": 30, "windSpeed": 0,
                                   "pressure": 0, "cloudCover": 0},
                        "areas": []},
    }
    body.update(overrides)
    return body


def forecast_body(**overrides) -> dict:
    body = {
        "start": "2026-10-20T00:00:00Z",
        "hours": 6,
        "regions": [{
            "regionCode": "01", "lat": 21.03, "lon": 105.85,
            "history": [{"time": f"2026-10-19T{h:02d}:00:00Z", "temp": 24.0 + h / 10, "humidity": 80,
                         "precipitation": 0.0, "windSpeed": 2.0, "pressure": 1012.0, "cloudCover": 40}
                        for h in range(24)],
        }],
    }
    body.update(overrides)
    return body
