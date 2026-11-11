"""download_arco (ERA5 từ ARCO-ERA5 / Google Cloud) trên kho Zarr GIẢ cục bộ cùng cấu trúc (không cần mạng): file ra đúng
bố cục download_era5 và preprocess_era5 đọc được, đổi đơn vị đúng, mưa trung bình 6 giờ đúng, chạy lại bỏ qua tháng đã có."""

from __future__ import annotations

import numpy as np
import pytest

xr = pytest.importorskip("xarray")
pytest.importorskip("zarr")

GRAVITY = 9.80665


def make_fake_arco(path):
    """Lưới 1°, 40..-5°N x 85..135°E (giống ARCO: vĩ độ giảm dần), tháng 2/2021 theo giờ, mực 1000/850/500."""
    times = np.arange(np.datetime64("2021-02-01T00", "h"), np.datetime64("2021-03-01T00", "h")).astype("datetime64[ns]")
    lat = np.arange(40.0, -5.5, -1.0)
    lon = np.arange(85.0, 135.5, 1.0)
    levels = np.array([500, 850, 1000])
    t, ny, nx = len(times), len(lat), len(lon)
    hour = (times.astype("datetime64[h]") - times.astype("datetime64[D]")).astype(int).astype(np.float32)

    def surface(value):
        return (("time", "latitude", "longitude"), np.full((t, ny, nx), value, dtype=np.float32))

    def upper(per_level):
        arr = np.empty((t, len(levels), ny, nx), dtype=np.float32)
        for k, lv in enumerate(levels):
            arr[:, k] = per_level(lv)
        return (("time", "level", "latitude", "longitude"), arr)

    t2m = np.broadcast_to((290.0 + hour)[:, None, None], (t, ny, nx)).astype(np.float32)   # K, đổi theo giờ
    ds = xr.Dataset(
        {
            "2m_temperature": (("time", "latitude", "longitude"), t2m),
            "2m_dewpoint_temperature": surface(285.0),
            "10m_u_component_of_wind": surface(3.0),
            "10m_v_component_of_wind": surface(-2.0),
            "mean_sea_level_pressure": surface(101000.0),
            "total_precipitation": surface(0.001),            # 1 mm mỗi giờ
            "total_cloud_cover": surface(0.5),
            "land_sea_mask": surface(1.0),
            "geopotential_at_surface": surface(100.0 * GRAVITY),
            "geopotential": upper(lambda lv: GRAVITY * (10000.0 - 10.0 * lv)),
            "temperature": upper(lambda lv: 273.15 + lv / 100.0),
            "u_component_of_wind": upper(lambda lv: 5.0),
            "v_component_of_wind": upper(lambda lv: 1.0),
            "specific_humidity": upper(lambda lv: 0.01),
        },
        coords={"time": times, "latitude": lat, "longitude": lon, "level": levels},
        attrs={"valid_time_stop": "2021-02-28"},
    )
    # Khối 1 giờ như ARCO (không cần dask).
    encoding = {name: {"chunks": (1,) + da.shape[1:]} for name, da in ds.data_vars.items()}
    ds.to_zarr(path, mode="w", encoding=encoding)
    return path


def test_arco_download_then_preprocess(tmp_path):
    from training.data import download_arco, preprocess_era5
    from training.datasets.gridded import GriddedStore

    url = str(make_fake_arco(tmp_path / "arco.zarr"))
    raw = tmp_path / "raw"
    args = ["--url", url, "--years", "2021", "--months", "2-3", "--out-dir", str(raw), "--static",
            "--pressure-levels", "850,500", "--workers", "4"]
    download_arco.main(args)
    assert (raw / "single" / "era5_sl_2021-02.nc").exists() and (raw / "pressure" / "era5_pl_2021-02.nc").exists()
    assert not (raw / "single" / "era5_sl_2021-03.nc").exists()          # sau valid_time_stop: bỏ qua
    assert not list(raw.rglob("*.part"))

    with xr.open_dataset(raw / "single" / "era5_sl_2021-02.nc") as sl:
        assert sl["tp"].sizes["time"] == 28 * 24 and sl.sizes["latitude"] == 36 and sl.sizes["longitude"] == 41
        assert float(sl["latitude"][0]) == 35.0 and float(sl["longitude"][-1]) == 130.0
        assert np.isfinite(sl["t2m"].sel(time="2021-02-03T06").values).all()
        assert np.isnan(sl["t2m"].sel(time="2021-02-03T07").values).all()  # chỉ tải mốc 6 giờ

    before = (raw / "single" / "era5_sl_2021-02.nc").stat().st_mtime_ns
    download_arco.main(args)                                               # chạy lại: bỏ qua, không ghi đè
    assert (raw / "single" / "era5_sl_2021-02.nc").stat().st_mtime_ns == before

    store_dir = preprocess_era5.main(["--raw-dir", str(raw), "--out-dir", str(tmp_path / "store")])
    store = GriddedStore(store_dir)
    assert store.data.shape == (28 * 4, 7 + 10, 36, 41)
    v = {name: store.data[:, i] for i, name in enumerate(store.variables)}
    assert np.allclose(v["t2m"][1], 290.0 + 6 - 273.15, atol=1e-4)      # mốc 06 UTC, K -> °C
    assert np.allclose(v["d2m"], 285.0 - 273.15, atol=1e-4)
    assert np.allclose(v["msl"], 1010.0) and np.allclose(v["tcc"], 50.0)
    assert np.allclose(v["tp"], 1.0, atol=1e-5)                          # trung bình 6 giờ, mm/h
    assert np.allclose(v["z850"], 10000.0 - 8500.0, atol=1e-2) and np.allclose(v["z500"], 5000.0, atol=1e-2)
    assert np.allclose(v["t850"], 8.5, atol=1e-4) and np.allclose(v["q500"], 10.0, atol=1e-4)
    assert store.static_names == ["lsm", "orography"] and np.allclose(store.static[1], 100.0)


def test_arco_dry_run_and_bad_area(tmp_path):
    from training.data import download_arco

    download_arco.main(["--years", "2018", "--months", "1", "--dry-run", "--out-dir", str(tmp_path)])
    assert not any(tmp_path.iterdir())                                     # dry-run không mở kho, không ghi gì
    with pytest.raises(SystemExit):
        download_arco.main(["--years", "2018", "--area", "35,-10,0,130", "--dry-run", "--out-dir", str(tmp_path)])
