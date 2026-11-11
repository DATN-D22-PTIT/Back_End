"""Tải ERA5 từ bản công khai ARCO-ERA5 trên Google Cloud – phương án dự phòng khi chưa có tài khoản Copernicus CDS.

ARCO-ERA5 (https://github.com/google-research/arco-era5) là cùng dữ liệu ERA5 0,25° theo giờ, Google để công khai, đọc ẩn
danh (không tài khoản, không hàng đợi). Ghi ra **đúng bố cục và tên biến của download_era5.py** nên bước tiền xử lý
(preprocess_era5.py) và mọi bước sau giữ nguyên:

    python -m training.data.download_arco --years 2018-2023 --out-dir data/era5_raw --static
    python -m training.data.download_arco --years 2018-2023 --pressure-levels 850,500 --out-dir data/era5_raw
    python -m training.data.download_arco --years 2018 --months 1 --dry-run        # in kế hoạch + dung lượng ước tính

Kho ARCO chia khối **toàn cầu, mỗi giờ một khối** (biến bề mặt ~4 MB / khối; biến tầng cao gộp cả 37 mực ~150 MB / khối)
nên lấy vùng nhỏ vẫn phải tải nguyên khối:
- Bề mặt: chỉ đọc mốc 00/06/12/18 UTC cho 6 biến + đủ 24 giờ cho mưa (cần để lấy trung bình 6 giờ) -> ~4 GB / tháng.
  Trong file ra, 6 biến kia để NaN ở các giờ khác (tiền xử lý chỉ lấy mốc 6 giờ, NaN nén gần như không tốn chỗ).
- Tầng cao (tùy chọn): ~60 GB / tháng phải đọc -> chạy trên Colab / Kaggle (mạng Google nhanh), không nên chạy ở nhà.
Mỗi tháng ghi vào .part rồi mới đổi tên: ngắt giữa chừng chạy lại an toàn, tháng đã xong được bỏ qua.
"""

from __future__ import annotations

import argparse
import calendar
import logging
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Any, Callable, Optional

import numpy as np

from training.common import (
    COMPUTE_AREA,
    PL_SHORT_TO_CDS,
    SINGLE_LEVEL_VARIABLES,
    resolve_path,
    setup_logging,
)
from training.data.download_era5 import parse_range

log = logging.getLogger("training.download_arco")
ARCO_URL = "gs://gcp-public-data-arco-era5/ar/full_37-1h-0p25deg-chunk-1.zarr-v3"
SYNOPTIC_HOURS = (0, 6, 12, 18)
# Tên biến ARCO trùng tên CDS; static: geopotential_at_surface -> "z" như file static của CDS.
STATIC_ARCO = {"land_sea_mask": "lsm", "geopotential_at_surface": "z"}
# Dung lượng nén ước tính của một khối (MB) – chỉ để in kế hoạch.
SURFACE_CHUNK_MB, PRESSURE_CHUNK_MB = 3.0, 110.0


def open_store(url: str) -> Any:
    """Mở kho Zarr (lười: chỉ đọc metadata). gs:// đọc ẩn danh; đường dẫn cục bộ dùng cho kiểm thử."""
    import xarray as xr

    options = {"storage_options": {"token": "anon"}} if url.startswith("gs://") else {}
    return xr.open_zarr(url, chunks=None, **options)


def area_selector(area: tuple[float, ...]) -> dict[str, slice]:
    north, west, south, east = area
    if not (0.0 <= west < east <= 360.0) or north <= south:
        raise SystemExit("--area cần N,W,S,E với N > S và 0 <= W < E <= 360 (kinh độ ARCO là 0..360)")
    return {"latitude": slice(north, south), "longitude": slice(west, east)}


def _position_slice(values: np.ndarray, low: float, high: float) -> slice:
    idx = np.flatnonzero((values >= low - 1e-6) & (values <= high + 1e-6))
    if idx.size == 0:
        raise SystemExit(f"Vùng [{low}, {high}] nằm ngoài lưới của kho")
    return slice(int(idx[0]), int(idx[-1]) + 1)


def area_positions(store: Any, box: dict[str, slice]) -> dict[str, slice]:
    """Vùng theo CHỈ SỐ (isel). Các luồng đọc chỉ dùng isel: .sel của xarray / pandas không an toàn khi gọi song song."""
    lat_box, lon_box = box["latitude"], box["longitude"]
    return {"latitude": _position_slice(store["latitude"].values, lat_box.stop, lat_box.start),
            "longitude": _position_slice(store["longitude"].values, lon_box.start, lon_box.stop)}


def time_positions(store: Any, times: np.ndarray) -> np.ndarray:
    """Chỉ số của các mốc giờ trong kho (gọi ở luồng chính, trước khi đọc song song)."""
    idx = store.indexes["time"].get_indexer(times.astype("datetime64[ns]"))
    if (idx < 0).any():
        raise SystemExit(f"Kho không có mốc {times[idx < 0][0]}")
    return idx


def month_hours(year: int, month: int) -> np.ndarray:
    start = np.datetime64(f"{year}-{month:02d}-01T00", "h")
    return start + np.arange(calendar.monthrange(year, month)[1] * 24)


def with_retries(fn: Callable[[], np.ndarray], retries: int, what: str) -> np.ndarray:
    for attempt in range(1, retries + 1):
        try:
            return fn()
        except Exception as exc:  # noqa: BLE001 - lỗi mạng: thử lại
            if attempt == retries:
                raise
            log.warning("Đọc %s lỗi (%s), thử lại lần %d", what, exc, attempt + 1)
            time.sleep(min(120, 10 * attempt))
    raise AssertionError("unreachable")


def fetch(store: Any, name: str, time_idx: np.ndarray, pos: dict[str, slice], retries: int,
          level_idx: Optional[np.ndarray] = None) -> np.ndarray:
    """Đọc biến `name` tại các chỉ số giờ `time_idx`, cắt vùng `pos` (và các mực `level_idx`) -> numpy float32."""
    def read() -> np.ndarray:
        index: dict[str, Any] = {"time": time_idx, **pos}
        if level_idx is not None:
            index["level"] = level_idx
        return np.asarray(store[name].isel(index).values, dtype=np.float32)

    return with_retries(read, retries, f"{name} @{int(time_idx[0])}")


def read_parallel(tasks: list[tuple[Any, Callable[[], np.ndarray]]], workers: int) -> dict[Any, np.ndarray]:
    with ThreadPoolExecutor(max_workers=workers) as pool:
        futures = {key: pool.submit(fn) for key, fn in tasks}
        return {key: fut.result() for key, fut in futures.items()}


def coords_of(store: Any, pos: dict[str, slice]) -> tuple[np.ndarray, np.ndarray]:
    lat = store["latitude"].values[pos["latitude"]].astype(np.float64)
    lon = store["longitude"].values[pos["longitude"]].astype(np.float64)
    return lat, lon


def write_netcdf(ds: Any, target: Path) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    part = target.with_name(target.name + ".part")
    encoding = {v: {"zlib": True, "complevel": 1} for v in ds.data_vars}
    ds.to_netcdf(part, engine="netcdf4", encoding=encoding)
    part.replace(target)


def download_single_month(store: Any, year: int, month: int, pos: dict[str, slice], lat: np.ndarray,
                          lon: np.ndarray, target: Path, workers: int, retries: int) -> None:
    import xarray as xr

    hours = month_hours(year, month)
    days = time_positions(store, hours).reshape(-1, 24)
    synoptic_idx = np.array([d * 24 + h for d in range(len(days)) for h in SYNOPTIC_HOURS])
    tasks = []
    for cds_name, (short, _, _) in SINGLE_LEVEL_VARIABLES.items():
        for d, day in enumerate(days):
            wanted = day if short == "tp" else day[list(SYNOPTIC_HOURS)]
            tasks.append(((short, d), lambda n=cds_name, w=wanted: fetch(store, n, w, pos, retries)))
    parts = read_parallel(tasks, workers)
    shape = (len(hours), len(lat), len(lon))
    data_vars = {}
    for cds_name, (short, _, _) in SINGLE_LEVEL_VARIABLES.items():
        if short == "tp":
            values = np.concatenate([parts[(short, d)] for d in range(len(days))])
        else:
            values = np.full(shape, np.nan, dtype=np.float32)
            values[synoptic_idx] = np.concatenate([parts[(short, d)] for d in range(len(days))])
        data_vars[short] = (("time", "latitude", "longitude"), values,
                            {"long_name": cds_name, "units": str(store[cds_name].attrs.get("units", ""))})
    ds = xr.Dataset(data_vars, coords={"time": hours.astype("datetime64[ns]"), "latitude": lat, "longitude": lon},
                    attrs={"source": "ARCO-ERA5 (Google Cloud public dataset)", "note": "biến khác tp chỉ có ở mốc 6 giờ"})
    write_netcdf(ds, target)


def download_pressure_month(store: Any, year: int, month: int, pos: dict[str, slice], lat: np.ndarray,
                            lon: np.ndarray, levels: list[int], pl_vars: list[str], target: Path, workers: int,
                            retries: int) -> None:
    import xarray as xr

    hours = month_hours(year, month)
    synoptic = hours[np.isin((hours - hours.astype("datetime64[D]")).astype(int), SYNOPTIC_HOURS)]
    time_idx = time_positions(store, synoptic)
    level_idx = store.indexes["level"].get_indexer(levels)
    if (level_idx < 0).any():
        raise SystemExit(f"Kho không có mực {np.array(levels)[level_idx < 0].tolist()} hPa")
    # Mỗi khối tầng cao ~150 MB khi giải nén: đọc từng mốc một để giới hạn bộ nhớ (workers x ~300 MB).
    tasks = [((short, i), lambda n=PL_SHORT_TO_CDS[short], t=t: fetch(store, n, np.array([t]), pos, retries,
                                                                       level_idx))
             for short in pl_vars for i, t in enumerate(time_idx)]
    parts = read_parallel(tasks, workers)
    data_vars = {}
    for short in pl_vars:
        values = np.concatenate([parts[(short, i)] for i in range(len(synoptic))])
        cds_name = PL_SHORT_TO_CDS[short]
        data_vars[short] = (("time", "level", "latitude", "longitude"), values,
                            {"long_name": cds_name, "units": str(store[cds_name].attrs.get("units", ""))})
    ds = xr.Dataset(data_vars, coords={"time": synoptic.astype("datetime64[ns]"), "level": np.array(levels),
                                       "latitude": lat, "longitude": lon},
                    attrs={"source": "ARCO-ERA5 (Google Cloud public dataset)"})
    write_netcdf(ds, target)


def download_static(store: Any, pos: dict[str, slice], lat: np.ndarray, lon: np.ndarray, target: Path,
                    retries: int, year: int, month: int) -> None:
    """Mặt nạ đất / biển + địa hình: không đổi theo thời gian, lấy ở giờ đầu tiên của tháng đầu cần tải."""
    import xarray as xr

    when = time_positions(store, month_hours(year, month)[:1])
    data_vars = {short: (("latitude", "longitude"), fetch(store, name, when, pos, retries)[0])
                 for name, short in STATIC_ARCO.items()}
    write_netcdf(xr.Dataset(data_vars, coords={"latitude": lat, "longitude": lon}), target)


def main(argv: Optional[list[str]] = None) -> Path:
    parser = argparse.ArgumentParser(description="Tải ERA5 từ ARCO-ERA5 (Google Cloud, không cần tài khoản)")
    parser.add_argument("--years", required=True, help="vd. 2018-2023 hoặc 2019,2021")
    parser.add_argument("--months", default="1-12")
    parser.add_argument("--out-dir", default="data/era5_raw")
    parser.add_argument("--area", default=",".join(str(a) for a in COMPUTE_AREA), help="N,W,S,E (mặc định vùng tính toán)")
    parser.add_argument("--pressure-levels", default="", help="vd. 850,500 (bỏ trống = không tải tầng cao)")
    parser.add_argument("--pl-variables", default="z,t,u,v,q", help="tên ngắn: z,t,u,v,q")
    parser.add_argument("--static", action="store_true", help="tải land_sea_mask + geopotential bề mặt")
    parser.add_argument("--no-single", action="store_true", help="không tải biến bề mặt")
    parser.add_argument("--workers", type=int, default=8, help="số luồng đọc song song")
    parser.add_argument("--retries", type=int, default=4)
    parser.add_argument("--url", default=ARCO_URL, help="kho Zarr (mặc định ARCO-ERA5 công khai)")
    parser.add_argument("--dry-run", action="store_true", help="chỉ in kế hoạch + dung lượng phải đọc ước tính")
    args = parser.parse_args(argv)
    setup_logging()

    area = tuple(float(a) for a in args.area.split(","))
    if len(area) != 4:
        raise SystemExit("--area cần 4 số N,W,S,E")
    box = area_selector(area)
    out = resolve_path(args.out_dir)
    levels = [int(lv) for lv in args.pressure_levels.split(",") if lv.strip()]
    pl_vars = [v.strip() for v in args.pl_variables.split(",") if v.strip()]
    unknown = [v for v in pl_vars if v not in PL_SHORT_TO_CDS]
    if unknown:
        raise SystemExit(f"Biến tầng cao không hỗ trợ: {unknown}")
    months = [(y, m) for y in parse_range(args.years) for m in parse_range(args.months)]

    if args.dry_run:
        total = 0.0
        for y, m in months:
            days = calendar.monthrange(y, m)[1]
            if not args.no_single:
                total += days * (len(SYNOPTIC_HOURS) * (len(SINGLE_LEVEL_VARIABLES) - 1) + 24) * SURFACE_CHUNK_MB
            if levels:
                total += days * len(SYNOPTIC_HOURS) * len(pl_vars) * PRESSURE_CHUNK_MB
        log.info("[dry-run] %d tháng, bề mặt=%s, tầng cao=%s: phải đọc ~%.0f GB từ %s", len(months),
                 not args.no_single, levels or "không", total / 1024, args.url)
        return out

    store = open_store(args.url)
    stop = str(store.attrs.get("valid_time_stop", ""))
    pos = area_positions(store, box)
    lat, lon = coords_of(store, pos)
    log.info("Kho %s: lưới vùng %dx%d, dữ liệu ERA5 tới %s", args.url, len(lat), len(lon), stop or "?")
    if args.static:
        target = out / "static" / "era5_static.nc"
        if target.exists():
            log.info("Bỏ qua %s (đã có)", target.name)
        else:
            download_static(store, pos, lat, lon, target, args.retries, *months[0])
            log.info("Xong %s", target.name)

    for y, m in months:
        stamp = f"{y}-{m:02d}"
        if stop and f"{stamp}-{calendar.monthrange(y, m)[1]:02d}" > stop:
            log.warning("Bỏ qua %s: ERA5 trên ARCO mới có tới %s", stamp, stop)
            continue
        jobs = []
        if not args.no_single:
            jobs.append((out / "single" / f"era5_sl_{stamp}.nc",
                         lambda t: download_single_month(store, y, m, pos, lat, lon, t, args.workers, args.retries)))
        if levels:
            jobs.append((out / "pressure" / f"era5_pl_{stamp}.nc",
                         lambda t: download_pressure_month(store, y, m, pos, lat, lon, levels, pl_vars, t,
                                                           args.workers, args.retries)))
        for target, job in jobs:
            if target.exists():
                log.info("Bỏ qua %s (đã có)", target.name)
                continue
            started = time.time()
            job(target)
            log.info("Xong %s (%.1f MB, %.0f s)", target.name, target.stat().st_size / 1e6, time.time() - started)
    log.info("Hoàn tất. Bước tiếp: python -m training.data.preprocess_era5 --raw-dir %s --out-dir data/era5_vn_6h", out)
    return out


if __name__ == "__main__":
    main()
