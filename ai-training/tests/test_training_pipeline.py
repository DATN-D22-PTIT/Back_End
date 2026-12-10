"""Smoke test pipeline huấn luyện trên dữ liệu TỔNG HỢP (CPU): train -> export -> register -> ai-engine phục vụ.

Bỏ qua cả file nếu chưa cài torch / pyyaml (server vẫn test được không cần torch).
"""

from __future__ import annotations

import json
from pathlib import Path

import numpy as np
import pytest

torch = pytest.importorskip("torch")
pytest.importorskip("yaml")

from bson import ObjectId  # noqa: E402

from tests.conftest import MONGO_URL  # noqa: E402

HANOI = {"regionCode": "01", "lat": 21.03, "lon": 105.85}
HCMC = {"regionCode": "79", "lat": 10.78, "lon": 106.70}


@pytest.fixture(scope="module")
def smoke_run(tmp_path_factory) -> Path:
    from training import train

    out = tmp_path_factory.mktemp("smoke") / "run"
    train.main(["--config", "configs/smoke.yaml", "--out-dir", str(out), "--epochs", "1"])
    return out


@pytest.fixture(scope="module")
def artifact(smoke_run, tmp_path_factory) -> Path:
    from training import export

    out = tmp_path_factory.mktemp("artifacts") / "unet-smoke"
    export.main(["--run", str(smoke_run), "--out", str(out)])   # export tự kiểm tra bằng UNetEmulator
    return out


def test_smoke_training_writes_run_outputs(smoke_run):
    for name in ("config.yaml", "stats.json", "climatology.npz", "static.npz", "best.pt", "last.pt", "metrics.json",
                 "history.json", "train_info.json"):
        assert (smoke_run / name).is_file(), name
    metrics = json.loads((smoke_run / "metrics.json").read_text(encoding="utf-8"))
    assert {"rmse_temp_6h", "rmse_persistence_temp_6h", "mae_windSpeed_6h"} <= set(metrics["flat"])
    stats = json.loads((smoke_run / "stats.json").read_text(encoding="utf-8"))
    assert [v["name"] for v in stats["variables"]] == ["t2m", "d2m", "u10", "v10", "msl", "tp", "tcc"]
    assert next(v for v in stats["variables"] if v["name"] == "tp")["transform"] == "log1p"
    # Resume chạy tiếp từ last.pt (thêm 1 epoch).
    from training import train

    train.main(["--config", str(smoke_run / "config.yaml"), "--out-dir", str(smoke_run), "--epochs", "2", "--resume"])
    assert len(json.loads((smoke_run / "history.json").read_text(encoding="utf-8"))) == 2


def test_rollout_evaluation(smoke_run, tmp_path):
    from training import rollout

    result = rollout.main(["--run", str(smoke_run), "--split", "val", "--steps", "4", "--stride", "2",
                           "--out", str(tmp_path / "r.json")])
    assert result["leadsHours"] == [0, 6, 12, 18, 24]
    temp = result["grid"]["temp"]
    assert set(temp) == {"model", "persistence", "climatology"}
    assert all(v is not None and v >= 0 for v in temp["model"][1:])
    assert "rmse_temp_24h" in result["summary"]


def test_export_manifest(artifact):
    manifest = json.loads((artifact / "model.json").read_text(encoding="utf-8"))
    assert manifest["entrypoint"] == "models_impl.unet_emulator:UNetEmulator"
    assert manifest["purpose"] == ["SIMULATION"]
    assert manifest["format"] == "state_dict" and manifest["weights"] == "model.pt"
    assert manifest["stepHours"] == 6 and manifest["inChannels"] == 2 * 7 + 2 + 4
    for name in ("model.pt", "stats.json", "static.npz", "climatology.npz", "metrics.json"):
        assert (artifact / name).is_file()


def _baseline(start_hour: int = 0, hours: int = 12, temp: float = 27.0) -> list[dict]:
    return [{"time": f"2020-02-10T{h:02d}:00:00Z", "temp": temp + 0.2 * h, "humidity": 75.0, "precipitation": 0.4,
             "windSpeed": 3.0, "pressure": 1009.0, "cloudCover": 60.0} for h in range(start_hour, start_hour + hours)]


def test_registered_emulator_is_served(artifact, mongo_db, make_settings, make_client):
    from training import register_model

    uri = f"{MONGO_URL}/{mongo_db.name}"
    model_id = register_model.main(["--artifact", str(artifact), "--version", "0.0.1-test", "--purpose", "SIMULATION",
                                    "--name", "WeatherTwin-Net smoke", "--mongo-uri", uri,
                                    "--artifact-path", str(artifact), "--changelog", "smoke"])
    row = mongo_db.ai_model_versions.find_one({"_id": ObjectId(model_id)})
    assert row["status"] == "DRAFT" and row["purpose"] == "SIMULATION" and row["framework"] == "pytorch"
    assert "rmse_temp_6h" in row["metrics"] and row["trainingInfo"]["stepHours"] == 6
    with pytest.raises(SystemExit):
        register_model.main(["--artifact", str(artifact), "--version", "0.0.1-test", "--purpose", "SIMULATION",
                             "--name", "WeatherTwin-Net smoke", "--mongo-uri", uri])

    client = make_client(make_settings(mongo_db.name))
    body = {"start": "2020-02-10T00:00:00Z", "hours": 12, "stepHours": 1,
            "regions": [{**HANOI, "baseline": _baseline()}, {**HCMC, "baseline": _baseline(temp=31.0)}],
            "adjustments": {"global": {"temperature": 2.0, "precipitation": 50},
                            "areas": [{"regionCodes": ["79"], "params": {"temperature": 4.0}}]}}
    assert client.post("/v1/simulate", json=body).status_code == 503        # DRAFT chưa được nạp

    mongo_db.ai_model_versions.update_one({"_id": ObjectId(model_id)}, {"$set": {"status": "DEPLOYED"}})
    health = client.post("/v1/models/reload").json()
    assert [m["id"] for m in health["loadedModels"]] == [model_id], health

    res = client.post("/v1/simulate", json=body)
    assert res.status_code == 200, res.text
    results = {r["regionCode"]: r["hours"] for r in res.json()["results"]}
    assert res.json()["modelVersionId"] == model_id
    assert [h["time"] for h in results["01"]][:2] == ["2020-02-10T00:00:00Z", "2020-02-10T01:00:00Z"]
    assert len(results["01"]) == 12 and len(results["79"]) == 12
    # Giờ đầu: nhiễu đúng bằng điều chỉnh (global +2 ở Hà Nội, area ghi đè +4 ở TP.HCM), mưa x1.5.
    assert results["01"][0]["temp"] == pytest.approx(27.0 + 2.0, abs=0.3)
    assert results["79"][0]["temp"] == pytest.approx(31.0 + 4.0, abs=0.4)
    assert results["01"][0]["precipitation"] == pytest.approx(0.6, abs=0.1)
    for hours in results.values():
        for h in hours:
            assert 0 <= h["humidity"] <= 100 and 0 <= h["cloudCover"] <= 100
            assert h["precipitation"] >= 0 and h["windSpeed"] >= 0
            assert all(np.isfinite(h[k]) for k in ("temp", "pressure"))

    # SUSTAINED: điều chỉnh được duy trì -> tại tâm tỉnh hiệu ứng giữ gần đúng mức điều chỉnh tới giờ cuối.
    sustained = client.post("/v1/simulate", json={**body, "mode": "SUSTAINED"})
    assert sustained.status_code == 200, sustained.text
    s_results = {r["regionCode"]: r["hours"] for r in sustained.json()["results"]}
    assert s_results["01"][0]["temp"] == pytest.approx(results["01"][0]["temp"], abs=1e-6)
    for i in (6, 11):
        assert s_results["01"][i]["temp"] == pytest.approx(27.0 + 0.2 * i + 2.0, abs=0.5)
        assert s_results["79"][i]["temp"] == pytest.approx(31.0 + 0.2 * i + 4.0, abs=0.6)
    assert client.post("/v1/simulate", json={**body, "mode": "OTHER"}).status_code == 422

    # SUSTAINED chỉ giữ chỉ số được điều chỉnh: chỉ số khác do model tính (không bị khóa bằng baseline).
    def effect(params, metric, i):
        res = client.post("/v1/simulate", json={**body, "mode": "SUSTAINED", "adjustments": {"global": params}}).json()
        hours = {r["regionCode"]: r["hours"] for r in res["results"]}["01"]
        base = client.post("/v1/simulate", json={**body, "adjustments": {"global": {}}}).json()
        base_hours = {r["regionCode"]: r["hours"] for r in base["results"]}["01"]
        return hours[i][metric] - base_hours[i][metric]

    assert effect({"temperature": 4}, "temp", 6) == pytest.approx(4.0, abs=0.1)
    assert any(abs(effect({"temperature": 4}, m, 6)) > 0 for m in ("humidity", "pressure", "windSpeed", "cloudCover"))
    assert effect({"humidity": -10}, "humidity", 6) == pytest.approx(-10.0, abs=1.0)
    assert effect({"pressure": -3}, "pressure", 6) == pytest.approx(-3.0, abs=0.1)

    # Không điều chỉnh -> trùng baseline; thiếu baseline một giờ -> null giờ đó.
    plain = {**body, "adjustments": {"global": {}}}
    plain["regions"] = [{**HANOI, "baseline": _baseline()[:-1]}]
    hours = client.post("/v1/simulate", json=plain).json()["results"][0]["hours"]
    assert hours[0]["temp"] == 27.0 and hours[-1]["temp"] is None

    # Vùng ngoài lưới model -> 400.
    outside = {**body, "regions": [{"regionCode": "XX", "lat": 40.0, "lon": 105.0, "baseline": _baseline()}],
               "adjustments": {"global": {"temperature": 1}}}
    res = client.post("/v1/simulate", json=outside)
    assert res.status_code == 400 and res.json()["code"] == "request.invalid"


def test_event_simulation(artifact, mongo_db, make_settings, make_client, tmp_path):
    """Mô phỏng theo đợt thời tiết: đọc file đợt, strength 1 = baseline, strength khác 1 đổi kết quả, có bản tái hiện."""
    import json

    from training import register_model

    with np.load(artifact / "static.npz") as z:
        lat, lon = z["lat"], z["lon"]
    with np.load(artifact / "climatology.npz") as z:
        clim = z["clim"]
    variables = json.loads((artifact / "model.json").read_text(encoding="utf-8"))["outputs"]
    north = float(lat.max())
    curr = clim[1, 0].astype(np.float32).copy()
    curr[variables.index("t2m")] -= 6.0
    folder = tmp_path / "events" / "surge"
    folder.mkdir(parents=True)
    np.savez(folder / "state.npz", lat=lat, lon=lon, variables=np.array(variables), prev=curr, curr=curr)
    (folder / "event.json").write_text(json.dumps({
        "id": "surge", "type": "COLD_SURGE", "start": "2020-02-10T00:00:00Z", "hours": 12,
        "forcing": {"latZero": float(lat.min()) - 2.0, "latFull": north}}), encoding="utf-8")
    broken = tmp_path / "events" / "broken"
    broken.mkdir()
    (broken / "event.json").write_text("{}", encoding="utf-8")

    uri = f"{MONGO_URL}/{mongo_db.name}"
    model_id = register_model.main(["--artifact", str(artifact), "--version", "0.0.2-test", "--purpose", "SIMULATION",
                                    "--name", "smoke event", "--mongo-uri", uri, "--artifact-path", str(artifact)])
    mongo_db.ai_model_versions.update_one({"_id": ObjectId(model_id)}, {"$set": {"status": "DEPLOYED"}})
    client = make_client(make_settings(mongo_db.name, events_dir=tmp_path / "events"))
    events = client.get("/v1/events").json()
    assert [(e["id"], e["type"], e["start"], e["hours"]) for e in events] == [
        ("surge", "COLD_SURGE", "2020-02-10T00:00:00Z", 12)]

    def run(strength, **overrides):
        return client.post("/v1/simulate", json={
            "start": "2020-02-10T00:00:00Z", "hours": 12, "regions": [{**HANOI, "baseline": _baseline()}],
            "event": {"id": "surge", "strength": strength}, **overrides})

    def temps(response, key="results"):
        assert response.status_code == 200, response.text
        return [h["temp"] for h in response.json()[key][0]["hours"]]

    base = [h["temp"] for h in _baseline()]
    assert temps(run(1)) == pytest.approx(base, abs=0.01)
    none, strong = temps(run(0)), temps(run(1.5))
    assert none[0] > base[0] > strong[0]                       # bỏ khối lạnh -> ấm hơn, mạnh hơn -> lạnh hơn
    replay = temps(run(1.5), "replay")
    assert len(replay) == 12 and replay == temps(run(0), "replay")      # tái hiện không phụ thuộc độ mạnh
    assert client.post("/v1/simulate", json={
        "start": "2020-02-10T00:00:00Z", "hours": 12, "regions": [{**HANOI, "baseline": _baseline()}]}).json()["replay"] is None

    for bad in (run(1, event={"id": "khong-co", "strength": 1}), run(1, event={"id": "../surge", "strength": 1}),
                run(1, start="2020-02-10T06:00:00Z"), run(1, hours=24)):
        assert bad.status_code == 400 and bad.json()["code"] == "request.invalid"
    assert run(3).status_code == 422
