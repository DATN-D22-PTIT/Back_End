"""Registry nạp plugin từ ai_model_versions (Mongo DB tạm) + thư mục artifact tạm do fixture tạo."""

from __future__ import annotations

import json
import textwrap
from datetime import datetime, timezone
from pathlib import Path

import pytest
from bson import ObjectId

from tests.conftest import simulate_body

# Plugin test viết thẳng vào thư mục artifact (đường nạp "module nằm trong artifact").
ECHO_PLUGIN = textwrap.dedent('''
    from app.models.base import WeatherModel
    from app.schemas import HourMetrics, PredictionResponse, RegionResult, output_times

    class EchoModel(WeatherModel):
        """Kết quả = baseline + tham số temperature (đủ để kiểm tra luồng, KHÔNG phải model thật)."""

        def load(self, artifact_dir, meta):
            self.offset = float((artifact_dir / "offset.txt").read_text())
            self.meta = meta

        def simulate(self, req):
            results = []
            for region in req.regions:
                delta = req.adjustments.for_region(region.regionCode).get("temperature", 0.0) + self.offset
                by_time = {h.time: h for h in region.baseline}
                hours = []
                for t in output_times(req.start, req.hours, req.stepHours):
                    base = by_time.get(t)
                    temp = None if base is None or base.temp is None else base.temp + delta
                    hours.append(HourMetrics(time=t, temp=temp,
                                             humidity=None if base is None else base.humidity))
                results.append(RegionResult(regionCode=region.regionCode, hours=hours))
            return PredictionResponse(modelVersionId="ignored", results=results)
''')


def write_artifact(root: Path, name: str, manifest: dict, plugin_source: str | None = None) -> Path:
    artifact = root / name
    artifact.mkdir(parents=True)
    (artifact / "model.json").write_text(json.dumps(manifest), encoding="utf-8")
    (artifact / "offset.txt").write_text("0.5")
    if plugin_source is not None:
        (artifact / "echo_plugin.py").write_text(plugin_source, encoding="utf-8")
    return artifact


def insert_model(db, artifact_path: str, *, purpose: str = "SIMULATION", status: str = "DEPLOYED",
                 name: str = "echo", version: str = "1.0.0", deployed_at: datetime | None = None) -> str:
    now = datetime.now(timezone.utc)
    result = db.ai_model_versions.insert_one({
        "name": name, "version": version, "purpose": purpose, "status": status, "framework": "test",
        "artifactPath": artifact_path, "metrics": {}, "changelog": None, "deployedAt": deployed_at or now,
        "createdBy": None, "createdAt": now, "updatedAt": now,
    })
    return str(result.inserted_id)


@pytest.fixture
def echo_artifact(tmp_path: Path) -> Path:
    return write_artifact(tmp_path, "echo-1", {"entrypoint": "echo_plugin:EchoModel", "purpose": "SIMULATION",
                                               "inputs": ["baseline"], "outputs": ["temp"]}, ECHO_PLUGIN)


def test_registry_loads_artifact_plugin_and_serves_simulate(mongo_db, make_settings, make_client, echo_artifact):
    model_id = insert_model(mongo_db, str(echo_artifact))
    client = make_client(make_settings(mongo_db.name))

    health = client.get("/health").json()
    assert health["loadedModels"] == [{"id": model_id, "name": "echo", "version": "1.0.0", "purpose": "SIMULATION"}]

    res = client.post("/v1/simulate", json=simulate_body())
    assert res.status_code == 200, res.text
    body = res.json()
    # modelVersionId luôn là id bản ghi của model đã chạy, không phải giá trị plugin tự điền.
    assert body["modelVersionId"] == model_id
    hours = body["results"][0]["hours"]
    assert [h["time"] for h in hours] == ["2026-10-20T00:00:00Z", "2026-10-20T01:00:00Z", "2026-10-20T02:00:00Z"]
    assert hours[0]["temp"] == pytest.approx(25.0 + 2.0 + 0.5)
    assert hours[2]["humidity"] is None

    # Chọn rõ id cũng chạy được.
    assert client.post("/v1/simulate", json=simulate_body(modelVersionId=model_id)).status_code == 200


def test_area_params_override_global_for_listed_regions(mongo_db, make_settings, make_client, echo_artifact):
    insert_model(mongo_db, str(echo_artifact))
    client = make_client(make_settings(mongo_db.name))
    body = simulate_body()
    second = json.loads(json.dumps(body["regions"][0]))
    second["regionCode"] = "26"
    body["regions"].append(second)
    body["adjustments"] = {"global": {"temperature": 1.0}, "areas": [{"regionCodes": ["26"], "params": {"temperature": 3.0}}]}
    results = {r["regionCode"]: r["hours"][0]["temp"] for r in client.post("/v1/simulate", json=body).json()["results"]}
    assert results == {"01": pytest.approx(26.5), "26": pytest.approx(28.5)}


def test_reload_removes_retired_model(mongo_db, make_settings, make_client, echo_artifact):
    model_id = insert_model(mongo_db, str(echo_artifact))
    client = make_client(make_settings(mongo_db.name))
    registry = client.app.state.registry
    first = registry.resolve("SIMULATION").model

    # Artifact không đổi: nạp lại giữ nguyên instance.
    client.post("/v1/models/reload")
    assert registry.resolve("SIMULATION").model is first

    mongo_db.ai_model_versions.update_one({"_id": ObjectId(model_id)}, {"$set": {"status": "RETIRED"}})
    res = client.post("/v1/models/reload")
    assert res.status_code == 200
    assert res.json()["loadedModels"] == []
    assert client.post("/v1/simulate", json=simulate_body()).status_code == 503


def test_relative_artifact_path_and_sys_path_entrypoint(mongo_db, make_settings, make_client, tmp_path):
    settings = make_settings(mongo_db.name, artifacts_root=tmp_path / "store")
    write_artifact(settings.artifacts_root, "baseline",
                   {"entrypoint": "tests.dummy_plugins:BaselineModel", "purpose": ["SIMULATION"]})
    write_artifact(settings.artifacts_root, "no-simulate",
                   {"entrypoint": "tests.dummy_plugins:NoSimulateModel", "purpose": "SIMULATION"})
    model_id = insert_model(mongo_db, "baseline", name="baseline")
    broken_id = insert_model(mongo_db, "no-simulate", name="no-simulate")
    client = make_client(settings)
    res = client.post("/v1/simulate", json=simulate_body(modelVersionId=model_id))
    assert res.status_code == 200, res.text
    body = res.json()
    assert body["modelVersionId"] == model_id
    assert len(body["results"][0]["hours"]) == 3
    assert body["results"][0]["hours"][0]["temp"] == pytest.approx(25.0)
    # Model không cài simulate: chỉ định id của nó -> 503.
    res = client.post("/v1/simulate", json=simulate_body(modelVersionId=broken_id))
    assert res.status_code == 503


def test_broken_models_are_reported_not_loaded(mongo_db, make_settings, make_client, tmp_path, echo_artifact):
    bad_entry = write_artifact(tmp_path, "bad-entry", {"entrypoint": "echo_plugin:Missing"}, ECHO_PLUGIN)
    wrong_purpose = write_artifact(tmp_path, "wrong-purpose",
                                   {"entrypoint": "echo_plugin:EchoModel", "purpose": "OTHER"}, ECHO_PLUGIN)
    insert_model(mongo_db, str(bad_entry), name="bad-entry")
    insert_model(mongo_db, str(wrong_purpose), name="wrong-purpose")   # manifest không khai báo SIMULATION
    insert_model(mongo_db, str(tmp_path / "does-not-exist"), name="missing-dir")
    insert_model(mongo_db, None, name="no-path")
    ok_id = insert_model(mongo_db, str(echo_artifact), name="ok")
    # Model chưa triển khai (DRAFT) không được nạp.
    insert_model(mongo_db, str(echo_artifact), name="draft", status="DRAFT")

    client = make_client(make_settings(mongo_db.name))
    health = client.get("/health").json()
    assert [m["id"] for m in health["loadedModels"]] == [ok_id]
    failed = {m["name"]: m["error"] for m in health["failedModels"]}
    assert set(failed) == {"bad-entry", "wrong-purpose", "missing-dir", "no-path"}
    assert "WeatherModel" in failed["bad-entry"]
    assert "purpose" in failed["wrong-purpose"]


def test_model_exception_returns_500(mongo_db, make_settings, make_client, tmp_path):
    artifact = write_artifact(tmp_path, "boom", {"entrypoint": "tests.dummy_plugins:ExplodingModel"})
    insert_model(mongo_db, str(artifact), name="boom")
    client = make_client(make_settings(mongo_db.name))
    res = client.post("/v1/simulate", json=simulate_body())
    assert res.status_code == 500
    assert res.json()["code"] == "model.failed"


def test_latest_deployed_model_wins_and_testing_status_opt_in(mongo_db, make_settings, make_client, echo_artifact):
    older = insert_model(mongo_db, str(echo_artifact), version="1.0.0",
                         deployed_at=datetime(2026, 1, 1, tzinfo=timezone.utc))
    newer = insert_model(mongo_db, str(echo_artifact), version="1.1.0",
                         deployed_at=datetime(2026, 6, 1, tzinfo=timezone.utc))
    testing = insert_model(mongo_db, str(echo_artifact), version="2.0.0-rc", status="TESTING")

    client = make_client(make_settings(mongo_db.name))
    assert client.post("/v1/simulate", json=simulate_body()).json()["modelVersionId"] == newer
    assert client.post("/v1/simulate", json=simulate_body(modelVersionId=older)).json()["modelVersionId"] == older
    assert client.post("/v1/simulate", json=simulate_body(modelVersionId=testing)).status_code == 503

    client2 = make_client(make_settings(mongo_db.name, load_statuses="DEPLOYED, testing"))
    assert {m["id"] for m in client2.get("/health").json()["loadedModels"]} == {older, newer, testing}
    # Model TESTING không được chọn mặc định khi đã có DEPLOYED.
    assert client2.post("/v1/simulate", json=simulate_body()).json()["modelVersionId"] == newer
