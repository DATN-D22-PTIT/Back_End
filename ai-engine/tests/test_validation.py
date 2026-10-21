"""Kiểm tra request: lỗi cú pháp / kiểu -> 422 (code request.invalid), lỗi ngữ nghĩa -> 400 request.invalid."""

from __future__ import annotations

import pytest

from tests.conftest import forecast_body, simulate_body


@pytest.fixture
def client(make_settings, make_client):
    # Mongo không cần cho kiểm tra request: dùng cổng không tồn tại để không phụ thuộc Mongo local.
    return make_client(make_settings(mongodb_uri="mongodb://127.0.0.1:1/weather_db", mongo_timeout_ms=200))


@pytest.mark.parametrize("patch", [
    {"start": None},
    {"start": "not-a-date"},
    {"hours": 0},
    {"stepHours": 25},
    {"regions": []},
    {"regions": [{"regionCode": "01", "lat": 95, "lon": 105}]},
    {"regions": [{"regionCode": "", "lat": 21, "lon": 105}]},
    {"adjustments": {"global": {"precipitation": -150}}},
    {"adjustments": {"global": {"windSpeed": "fast"}}},
    {"adjustments": {"areas": [{"regionCodes": [], "params": {"temperature": 1}}]}},
])
def test_simulate_schema_errors_422(client, patch):
    body = simulate_body(**patch)
    res = client.post("/v1/simulate", json=body)
    assert res.status_code == 422, res.text
    assert res.json()["code"] == "request.invalid"
    assert res.json()["detail"]


def test_missing_body_fields_422(client):
    res = client.post("/v1/simulate", json={"hours": 3})
    assert res.status_code == 422
    fields = {tuple(e["loc"]) for e in res.json()["detail"]}
    assert ("body", "start") in fields and ("body", "regions") in fields


def test_forecast_schema_error_422(client):
    res = client.post("/v1/forecast", json=forecast_body(hours=-1))
    assert res.status_code == 422


def test_hours_over_limit_400(client):
    res = client.post("/v1/simulate", json=simulate_body(hours=10_000))
    assert res.status_code == 400
    assert res.json()["code"] == "request.invalid"


def test_duplicate_regions_400(client):
    body = simulate_body()
    body["regions"] = body["regions"] * 2
    res = client.post("/v1/simulate", json=body)
    assert res.status_code == 400
    assert "01" in res.json()["message"]


def test_area_with_unknown_region_400(client):
    body = simulate_body(adjustments={"global": {}, "areas": [{"regionCodes": ["99"], "params": {"temperature": 1}}]})
    res = client.post("/v1/simulate", json=body)
    assert res.status_code == 400
    assert res.json()["code"] == "request.invalid"


def test_step_greater_than_hours_400(client):
    res = client.post("/v1/forecast", json=forecast_body(hours=2, stepHours=3))
    assert res.status_code == 400


def test_valid_request_without_model_is_503_not_validation_error(client):
    # Naive time = UTC, trường thừa bị bỏ qua (tương thích khi phía Java thêm trường).
    body = simulate_body(start="2026-10-20T00:00:00", extraField=1)
    res = client.post("/v1/simulate", json=body)
    assert res.status_code == 503


def test_api_key_required_when_configured(make_settings, make_client):
    client = make_client(make_settings(mongodb_uri="mongodb://127.0.0.1:1/weather_db", mongo_timeout_ms=200,
                                       api_key="secret"))
    assert client.get("/health").status_code == 200
    res = client.post("/v1/simulate", json=simulate_body())
    assert res.status_code == 401
    assert res.json()["code"] == "auth.unauthorized"
    ok = client.post("/v1/simulate", json=simulate_body(), headers={"X-Api-Key": "secret"})
    assert ok.status_code == 503
