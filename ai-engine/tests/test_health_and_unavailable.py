"""/health và 503 model.unavailable khi chưa triển khai model nào (không có model mẫu / baseline)."""

from __future__ import annotations

from app import __version__
from tests.conftest import forecast_body, simulate_body


def test_health_without_models(mongo_db, make_settings, make_client):
    client = make_client(make_settings(mongo_db.name))
    res = client.get("/health")
    assert res.status_code == 200
    body = res.json()
    assert body["status"] == "UP"
    assert body["version"] == __version__ == "0.1.0"
    assert body["loadedModels"] == []
    assert body["failedModels"] == []
    assert body["mongoReachable"] is True


def test_health_when_mongo_down_is_still_up(make_settings, make_client):
    client = make_client(make_settings(mongodb_uri="mongodb://127.0.0.1:1/weather_db", mongo_timeout_ms=200))
    body = client.get("/health").json()
    assert body["status"] == "UP"
    assert body["loadedModels"] == []
    assert body["mongoReachable"] is False


def test_simulate_without_model_returns_503(mongo_db, make_settings, make_client):
    client = make_client(make_settings(mongo_db.name))
    res = client.post("/v1/simulate", json=simulate_body())
    assert res.status_code == 503
    assert res.json()["code"] == "model.unavailable"
    assert res.json()["message"]


def test_forecast_without_model_returns_503(mongo_db, make_settings, make_client):
    client = make_client(make_settings(mongo_db.name))
    res = client.post("/v1/forecast", json=forecast_body())
    assert res.status_code == 503
    assert res.json()["code"] == "model.unavailable"


def test_unknown_model_id_returns_503(mongo_db, make_settings, make_client):
    client = make_client(make_settings(mongo_db.name))
    res = client.post("/v1/simulate", json=simulate_body(modelVersionId="65f000000000000000000000"))
    assert res.status_code == 503
    assert res.json()["code"] == "model.unavailable"


def test_reload_without_models(mongo_db, make_settings, make_client):
    client = make_client(make_settings(mongo_db.name))
    res = client.post("/v1/models/reload")
    assert res.status_code == 200
    assert res.json()["loadedModels"] == []
    assert res.json()["status"] == "UP"
