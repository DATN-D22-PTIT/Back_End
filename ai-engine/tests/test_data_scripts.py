"""Script dữ liệu (không gọi mạng): tiền xử lý ERA5 từ NetCDF giả lập, backfill Open-Meteo (phân tích JSON, ghi Mongo
idempotent, giới hạn tốc độ), xuất Mongo ra parquet, dataset theo tỉnh, danh sách tỉnh."""

from __future__ import annotations

from datetime import datetime, timedelta, timezone
from pathlib import Path

import numpy as np
import pytest

from tests.conftest import MONGO_URL

pd = pytest.importorskip("pandas")
pytest.importorskip("pyarrow")

GRAVITY = 9.80665


# ----------------------------------------------------------------------------- tỉnh

def test_provinces_from_geojson():
    from training.data.provinces import load_provinces

    provinces = load_provinces()
    assert len(provinces) == 34
    codes = {p.code for p in provinces}
    assert {"01", "79", "48"} <= codes and all(len(c) == 2 for c in codes)
    hanoi = next(p for p in provinces if p.code == "01")
    assert 20.5 < hanoi.lat < 21.5 and 105 < hanoi.lon < 106.5
    assert [p.code for p in load_provinces(only=["79", "01"])] == ["01", "79"]


# ----------------------------------------------------------------------------- ERA5

def _write_era5_month(path: Path, start: str, hours: int, lat, lon, hour_offset: int) -> None:
    xr = pytest.importorskip("xarray")
    times = pd.date_range(start, periods=hours, freq="h")
    shape = (hours, len(lat), len(lon))
    idx = (np.arange(hours) + hour_offset)[:, None, None] * np.ones(shape)
    ds = xr.Dataset(
        {"t2m": (("valid_time", "latitude", "longitude"), np.full(shape, 300.15)),
         "d2m": (("valid_time", "latitude", "longitude"), np.full(shape, 295.15)),
         "u10": (("valid_time", "latitude", "longitude"), np.full(shape, 3.0)),
         "v10": (("valid_time", "latitude", "longitude"), np.full(shape, -4.0)),
         "msl": (("valid_time", "latitude", "longitude"), np.full(shape, 101000.0)),
         # Lượng mưa giờ (m) tăng dần theo chỉ số giờ toàn cục -> kiểm tra trung bình 6 giờ nối qua tháng.
         "tp": (("valid_time", "latitude", "longitude"), idx * 1e-4),
         "tcc": (("valid_time", "latitude", "longitude"), np.full(shape, 0.5))},
        coords={"valid_time": times, "latitude": lat, "longitude": lon, "number": 0,
                "expver": ("valid_time", np.array(["0001"] * hours))})
    path.parent.mkdir(parents=True, exist_ok=True)
    ds.to_netcdf(path)


def test_preprocess_era5_new_cds_format(tmp_path):
    xr = pytest.importorskip("xarray")
    pytest.importorskip("netCDF4")
    from training.data import preprocess_era5
    from training.datasets.gridded import GriddedStore

    raw = tmp_path / "raw"
    lat = np.array([25.0, 24.75, 24.5])
    lon = np.array([100.0, 100.25, 100.5, 100.75])
    _write_era5_month(raw / "single" / "era5_sl_2020-01.nc", "2020-01-30", 48, lat, lon, 0)
    _write_era5_month(raw / "single" / "era5_sl_2020-02.nc", "2020-02-01", 48, lat, lon, 48)
    for stamp, start in (("2020-01", "2020-01-30"), ("2020-02", "2020-02-01")):
        times = pd.date_range(start, periods=8, freq="6h")
        shape = (8, 2, len(lat), len(lon))
        pl = xr.Dataset({"z": (("valid_time", "pressure_level", "latitude", "longitude"), np.full(shape, 1500 * GRAVITY)),
                         "q": (("valid_time", "pressure_level", "latitude", "longitude"), np.full(shape, 0.012))},
                        coords={"valid_time": times, "pressure_level": [500.0, 850.0], "latitude": lat,
                                "longitude": lon})
        (raw / "pressure").mkdir(parents=True, exist_ok=True)
        pl.to_netcdf(raw / "pressure" / f"era5_pl_{stamp}.nc")
    static = xr.Dataset({"lsm": (("valid_time", "latitude", "longitude"), np.ones((1, 3, 4))),
                         "z": (("valid_time", "latitude", "longitude"), np.full((1, 3, 4), 200 * GRAVITY))},
                        coords={"valid_time": pd.date_range("2020-01-01", periods=1), "latitude": lat,
                                "longitude": lon})
    (raw / "static").mkdir()
    static.to_netcdf(raw / "static" / "era5_static.nc")

    out = preprocess_era5.main(["--raw-dir", str(raw), "--out-dir", str(tmp_path / "store"),
                                "--pl-variables", "z,q"])
    store = GriddedStore(out)
    assert store.variables == ["t2m", "d2m", "u10", "v10", "msl", "tp", "tcc", "z850", "q850", "z500", "q500"]
    assert store.shape == (16, 11, 3, 4)       # 4 ngày x 4 mốc
    first = store.data[0]
    v = {name: first[i, 0, 0] for i, name in enumerate(store.variables)}
    assert v["t2m"] == pytest.approx(27.0) and v["d2m"] == pytest.approx(22.0)
    assert v["msl"] == pytest.approx(1010.0) and v["tcc"] == pytest.approx(50.0)
    assert v["z850"] == pytest.approx(1500.0) and v["q500"] == pytest.approx(12.0)
    # 2020-02-01 00:00 = giờ toàn cục 48: trung bình 6 giờ (43..48) x 0.1 mm = 4.55 mm/h (nối qua ranh giới tháng).
    k = int(np.nonzero(store.times == np.datetime64("2020-02-01T00:00:00"))[0][0])
    assert store.data[k, store.variables.index("tp"), 1, 1] == pytest.approx(4.55, abs=1e-4)
    assert store.static_names == ["lsm", "orography"]
    assert store.static[1, 0, 0] == pytest.approx(200.0)
    idx = store.sample_indices("2020-01-30T00:00:00", "2020-02-02T18:00:00")
    assert len(idx) == 14
    stats = store.compute_stats(idx)
    assert stats[0].name == "t2m" and stats[0].mean == pytest.approx(27.0)
    clim = store.compute_climatology(idx)
    assert clim.shape == (12, 4, 11, 3, 4)


# ----------------------------------------------------------------------------- Open-Meteo Archive

def _archive_body(start: datetime, hours: int) -> dict:
    from training.data.backfill_openmeteo_archive import ARCHIVE_VARIABLES

    hourly = {"time": [int((start + timedelta(hours=h)).timestamp()) for h in range(hours)]}
    for name in ARCHIVE_VARIABLES:
        hourly[name] = [1.0 + h for h in range(hours)]
    hourly["temperature_2m"] = [28.0] * hours
    hourly["dew_point_2m"] = [24.0] * hours
    hourly["pressure_msl"] = [1005.5] * hours
    hourly["surface_pressure"] = [990.0] * hours
    hourly["weather_code"] = [95, 96, 3] + [0] * (hours - 3)
    hourly["is_day"] = [0, 1] * (hours // 2) + [0] * (hours % 2)
    # Giờ cuối: Archive chưa có số liệu -> bị bỏ.
    for name in ("temperature_2m", "relative_humidity_2m", "precipitation", "wind_speed_10m", "pressure_msl"):
        hourly[name][-1] = None
    return {"hourly": hourly, "utc_offset_seconds": 0}


def test_parse_archive_matches_service2_fields():
    from training.data.backfill_openmeteo_archive import parse_archive, to_documents

    start = datetime(2024, 5, 1, tzinfo=timezone.utc)
    df = parse_archive(_archive_body(start, 6), "01")
    assert len(df) == 5
    assert df["time"].iloc[0] == pd.Timestamp("2024-05-01T00:00:00Z")
    assert {"temp", "humidity", "precipitation", "windSpeed", "pressure", "cloudCover", "surfacePressure",
            "windGusts", "et0", "cloudBase", "thunderRisk"} <= set(df.columns)
    assert df["cloudBase"].iloc[0] == 500.0
    assert list(df["thunderRisk"].iloc[:2]) == ["HIGH", "VERY_HIGH"] and df["thunderRisk"].iloc[2] is pd.NA
    doc = to_documents(df.iloc[:1])[0]
    assert doc["meta"] == {"regionCode": "01", "granularity": "HOURLY", "sourceCode": "OPEN_METEO_ARCHIVE"}
    assert doc["metricsVersion"] == 2 and doc["observedAt"] == start
    assert doc["metrics"]["weatherCode"] == 95 and doc["metrics"]["isDay"] is False
    # pressure = pressure_msl (metricsVersion 2), surfacePressure = surface_pressure.
    assert doc["metrics"]["pressure"] == 1005.5 and doc["metrics"]["surfacePressure"] == 990.0
    assert "rain" in doc["metrics"] and None not in doc["metrics"].values()


def test_write_mongo_idempotent_and_protects_recent_days(mongo_db):
    from training.data.backfill_openmeteo_archive import parse_archive, write_mongo

    now = datetime(2026, 10, 20, 12, tzinfo=timezone.utc)
    start = now - timedelta(days=5)
    df = parse_archive(_archive_body(start, 24 * 4), "01")      # 5 ngày trước -> 1 ngày trước
    coll = mongo_db.observed_weather_history
    # Bản ghi cũ của service2 trong cùng khoảng (bị thay) và ngoài khoảng (giữ nguyên).
    coll.insert_one({"observedAt": start, "meta": {"regionCode": "01", "granularity": "HOURLY", "sourceCode": "OPEN_METEO"},
                     "metrics": {"temp": 1.0}})
    coll.insert_one({"observedAt": start - timedelta(days=1), "meta": {"regionCode": "01", "granularity": "HOURLY",
                                                                       "sourceCode": "OPEN_METEO"}, "metrics": {}})
    written = write_mongo(coll, df, now=now)
    cutoff = now - timedelta(days=3)
    assert written == int((df["time"] < pd.Timestamp(cutoff)).sum()) == 48
    assert coll.count_documents({"observedAt": {"$gte": cutoff}}) == 0
    assert write_mongo(coll, df, now=now) == written
    assert coll.count_documents({"meta.sourceCode": "OPEN_METEO_ARCHIVE"}) == written
    assert coll.count_documents({"meta.sourceCode": "OPEN_METEO"}) == 1


def test_rate_limiter_waits_for_hourly_budget():
    from training.data.backfill_openmeteo_archive import RateLimiter, request_weight

    clock = {"t": 0.0}
    sleeps = []

    def sleep(s):
        sleeps.append(s)
        clock["t"] += s

    limiter = RateLimiter(per_hour=100, per_day=1000, min_interval=1.0, clock=lambda: clock["t"], sleep=sleep)
    w = request_weight(20, 365)
    assert w == pytest.approx(2 * 365 / 14)
    limiter.acquire(w)
    limiter.acquire(w)            # 2 x 52 > 100 -> chờ tới khi lượt đầu ra khỏi cửa sổ 1 giờ
    assert sleeps and clock["t"] >= 3600


# ----------------------------------------------------------------------------- xuất Mongo + dataset tỉnh

def test_export_mongo_and_station_dataset(mongo_db, tmp_path):
    from training.data import export_mongo
    from training.datasets.stations import ProvinceWindowDataset, load_observations, to_hourly_cube

    t0 = datetime(2026, 1, 1, tzinfo=timezone.utc)
    docs = []
    for code in ("01", "79"):
        for h in range(72):
            metrics = {"temp": 20.0 + h % 24, "humidity": 70.0, "precipitation": 0.0, "windSpeed": 2.0,
                       "pressure": 1012.0, "cloudCover": 40.0}
            if h == 5:
                metrics["thunderRisk"] = "HIGH"
            docs.append({"observedAt": t0 + timedelta(hours=h), "metricsVersion": 2, "metrics": metrics,
                         "meta": {"regionCode": code, "granularity": "HOURLY", "sourceCode": "OPEN_METEO_ARCHIVE"}})
    docs.append({"observedAt": t0, "meta": {"regionCode": "01", "granularity": "DAILY"}, "metrics": {"temp": 0}})
    mongo_db.observed_weather_history.insert_many(docs)
    mongo_db.forecast_archive.insert_one({
        "regionCode": "01", "issuedAt": t0, "sourceType": "EXTERNAL_API", "sourceCode": "OPEN_METEO",
        "startTime": t0, "stepHours": 1, "leadHours": 3, "metricsVersion": 2,
        "series": {"temp": [20.0, 21.0, None], "humidity": [70, 71, 72], "weatherCode": [1, 2, 3]}})

    counts = export_mongo.main(["--mongo-uri", f"{MONGO_URL}/{mongo_db.name}", "--out", str(tmp_path)])
    assert counts == {"observations": 144, "forecastArchive": 3}
    fa = pd.read_parquet(tmp_path / "forecast_archive.parquet")
    assert list(fa["leadHours"]) == [0, 1, 2]
    assert fa["validTime"].iloc[2] == pd.Timestamp("2026-01-01T02:00:00Z") and np.isnan(fa["temp"].iloc[2])

    df = load_observations([tmp_path / "observations.parquet"])
    assert set(df["regionCode"]) == {"01", "79"} and df["thunderRisk"].dropna().tolist() == ["HIGH", "HIGH"]
    times, regions, cube = to_hourly_cube(df)
    assert cube.shape == (72, 2, 6) and list(regions) == ["01", "79"]
    ds = ProvinceWindowDataset(times, regions, cube, history_hours=24, horizon_hours=12, stride_hours=6)
    assert len(ds) == 2 * len(range(0, 72 - 36 + 1, 6))
    sample = ds[0]
    assert sample["history"].shape == (24, 6) and sample["target"].shape == (12, 6)
    assert sample["targetMask"].all()
