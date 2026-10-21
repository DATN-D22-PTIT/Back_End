"""Tiền xử lý ERA5 đã tải (download_era5.py) thành kho lưới 6 giờ cho huấn luyện (datasets/gridded.py).

    python -m training.data.preprocess_era5 --raw-dir data/era5_raw --out-dir data/era5_vn_6h --start 2010-01 --end 2024-12

- Đổi đơn vị: t2m, d2m K -> °C; msl Pa -> hPa; tcc 0..1 -> %; tp m/giờ -> mm, rồi lấy TRUNG BÌNH 6 giờ trước mỗi mốc
  (mm/h, nối tiếp qua ranh giới tháng); tầng cao: z m²/s² -> m, t K -> °C, q kg/kg -> g/kg; gió giữ m/s.
- Lấy mốc 00/06/12/18 UTC; static: land-sea mask + độ cao địa hình (geopotential / g).
- Chịu được định dạng NetCDF của CDS mới (valid_time, pressure_level, number / expver) lẫn cũ (time, level, expver).
"""

from __future__ import annotations

import argparse
import logging
from pathlib import Path
from typing import Any, Optional

import numpy as np

from training.common import GRAVITY, PRESSURE_LEVEL_VARIABLES, SINGLE_LEVEL_VARIABLES, resolve_path, setup_logging
from training.datasets.gridded import StoreWriter

log = logging.getLogger("training.preprocess_era5")
SURFACE_ORDER = [state for (_, state, _) in SINGLE_LEVEL_VARIABLES.values()]
SHORT_OF_STATE = {state: short for (short, state, _) in SINGLE_LEVEL_VARIABLES.values()}


def open_era5(path: Path, load: bool = True) -> Any:
    """Đọc NetCDF ERA5 vào RAM (đóng file ngay: HDF5 trên Windows lỗi khi mở lại file còn handle) và chuẩn hóa tên
    chiều: time, latitude, longitude, level. load=False: chỉ đọc tọa độ (nhanh, cho lượt quét)."""
    import xarray as xr

    with xr.open_dataset(path) as raw:
        ds = _normalize(raw)
        ds = ds.load() if load else ds.drop_vars(list(ds.data_vars)).load()
    return ds


def _normalize(ds: Any) -> Any:
    rename = {}
    if "valid_time" in ds.dims or "valid_time" in ds.coords:
        rename["valid_time"] = "time"
    if "pressure_level" in ds.dims:
        rename["pressure_level"] = "level"
    if "lat" in ds.dims:
        rename["lat"] = "latitude"
    if "lon" in ds.dims:
        rename["lon"] = "longitude"
    ds = ds.rename(rename)
    if "expver" in ds.dims:
        # CDS cũ: trộn ERA5 (expver 1) và ERA5T (expver 5) theo chiều expver -> lấy giá trị khác NaN đầu tiên.
        ds = ds.max("expver", skipna=True, keep_attrs=True)
    if "number" in ds.dims:
        ds = ds.isel(number=0)
    drop = [c for c in ("number", "expver") if c in ds.coords]
    return ds.drop_vars(drop)


def month_files(raw_dir: Path, kind: str, start: Optional[str], end: Optional[str]) -> list[tuple[str, Path]]:
    prefix = {"single": "era5_sl_", "pressure": "era5_pl_"}[kind]
    out = []
    for f in sorted((raw_dir / kind).glob(f"{prefix}*.nc")):
        stamp = f.stem[len(prefix):]
        if (start and stamp < start) or (end and stamp > end):
            continue
        out.append((stamp, f))
    return out


def synoptic_mask(times: np.ndarray, step_hours: int) -> np.ndarray:
    hours = (times.astype("datetime64[h]") - times.astype("datetime64[D]")).astype(np.int64)
    minutes = (times.astype("datetime64[m]") - times.astype("datetime64[h]")).astype(np.int64)
    return (hours % step_hours == 0) & (minutes == 0)


def convert_surface(ds: Any, state: str) -> Any:
    short = SHORT_OF_STATE[state]
    da = ds[short]
    if state in ("t2m", "d2m"):
        return da - 273.15
    if state == "msl":
        return da / 100.0
    if state == "tcc":
        return da * 100.0
    return da


def convert_pressure(da: Any, short: str) -> Any:
    if short == "z":
        return da / GRAVITY
    if short == "t":
        return da - 273.15
    if short == "q":
        return da * 1000.0
    return da


def main(argv: Optional[list[str]] = None) -> Path:
    parser = argparse.ArgumentParser(description="ERA5 thô -> kho lưới 6 giờ")
    parser.add_argument("--raw-dir", default="data/era5_raw")
    parser.add_argument("--out-dir", default="data/era5_vn_6h")
    parser.add_argument("--start", help="YYYY-MM (mặc định: tháng đầu có file)")
    parser.add_argument("--end", help="YYYY-MM (mặc định: tháng cuối có file)")
    parser.add_argument("--step-hours", type=int, default=6)
    parser.add_argument("--levels", default="auto", help="mực áp suất, vd. 850,500; auto = theo file pressure/; none")
    parser.add_argument("--pl-variables", default="z,t,u,v,q")
    args = parser.parse_args(argv)
    setup_logging()

    import xarray as xr

    raw = resolve_path(args.raw_dir)
    out = resolve_path(args.out_dir)
    step = args.step_hours
    singles = month_files(raw, "single", args.start, args.end)
    if not singles:
        raise SystemExit(f"Không có file {raw}/single/era5_sl_*.nc trong khoảng đã chọn")
    pressures = dict(month_files(raw, "pressure", args.start, args.end))

    # Lượt 1: lưới + danh sách mốc 6 giờ.
    first = open_era5(singles[0][1], load=False)
    lat = first["latitude"].values.astype(np.float64)
    lon = first["longitude"].values.astype(np.float64)
    all_times = []
    for stamp, f in singles:
        ds = open_era5(f, load=False)
        t = ds["time"].values.astype("datetime64[s]")
        if ds["latitude"].size != lat.size or ds["longitude"].size != lon.size:
            raise SystemExit(f"Lưới của {f.name} khác tháng đầu")
        all_times.append(t[synoptic_mask(t, step)])
    times = np.concatenate(all_times)

    levels: list[int] = []
    pl_short = [v.strip() for v in args.pl_variables.split(",") if v.strip()]
    if args.levels == "auto" and pressures:
        levels = sorted({int(v) for v in open_era5(next(iter(pressures.values())), load=False)["level"].values},
                        reverse=True)
    elif args.levels not in ("auto", "none", ""):
        levels = [int(v) for v in args.levels.split(",")]
    if levels:
        missing = [stamp for stamp, _ in singles if stamp not in pressures]
        if missing:
            raise SystemExit(f"Thiếu file pressure cho các tháng: {missing[:5]}...")
    pl_names = [f"{s}{lv}" for lv in levels for s in pl_short]
    variables = SURFACE_ORDER + pl_names
    units = {s: u for (_, s, u) in SINGLE_LEVEL_VARIABLES.values()}
    pl_units = {short: unit for (short, _, unit) in PRESSURE_LEVEL_VARIABLES.values()}
    units.update({f"{s}{lv}": pl_units[s] for lv in levels for s in pl_short})
    log.info("Kho %s: %d mốc, lưới %dx%d, biến %s", out, len(times), len(lat), len(lon), variables)
    writer = StoreWriter(out, variables, lat, lon, times, step, "ERA5", units)

    # Lượt 2: ghi từng tháng; mưa trung bình 6 giờ cần (step - 1) giờ cuối của tháng trước.
    carry = None
    offset = 0
    for stamp, f in singles:
        with open_era5(f) as ds:
            ds = ds.sortby("time")
            tp_mm = ds["tp"] * 1000.0
            tp_all = xr.concat([carry, tp_mm], dim="time") if carry is not None else tp_mm
            tp_mean = tp_all.rolling(time=step, min_periods=1).mean()
            carry = tp_mm.isel(time=slice(-(step - 1), None)).load() if step > 1 else None
            t = ds["time"].values.astype("datetime64[s]")
            sel_times = t[synoptic_mask(t, step)]
            block = np.empty((len(sel_times), len(variables), len(lat), len(lon)), dtype=np.float32)
            for i, state in enumerate(SURFACE_ORDER):
                da = tp_mean if state == "tp" else convert_surface(ds, state)
                block[:, i] = da.sel(time=sel_times).values.astype(np.float32)
            if levels:
                with open_era5(pressures[stamp]) as pl:
                    for j, name in enumerate(pl_names):
                        short = name.rstrip("0123456789")
                        level = int(name[len(short):])
                        da = convert_pressure(pl[short].sel(level=level), short)
                        block[:, len(SURFACE_ORDER) + j] = da.sel(time=sel_times).values.astype(np.float32)
        if not np.isfinite(block).all():
            bad = int((~np.isfinite(block)).sum())
            log.warning("%s có %d giá trị NaN (điền bằng trung bình theo thời gian của tháng)", stamp, bad)
            mean = np.nanmean(block, axis=0, keepdims=True)
            block = np.where(np.isfinite(block), block, np.nan_to_num(mean))
        writer.write(offset, block)
        offset += len(sel_times)
        log.info("Đã ghi %s (%d mốc)", stamp, len(sel_times))

    static_path = raw / "static" / "era5_static.nc"
    if static_path.exists():
        with open_era5(static_path) as st:
            if "time" in st.dims:
                st = st.isel(time=0)
            lsm = st["lsm"].values.astype(np.float32)
            orography = (st["z"].values / GRAVITY).astype(np.float32)
        if lsm.shape != (len(lat), len(lon)):
            raise SystemExit("Lưới static khác lưới dữ liệu (tải lại static cùng --grid)")
        writer.write_static(["lsm", "orography"], np.stack([lsm, orography]))
    else:
        log.warning("Không có %s: mô hình sẽ không có kênh static", static_path)
    path = writer.finalize({"levels": levels, "months": [s for s, _ in singles]})
    log.info("Xong: %s. Bước tiếp: sửa data.store trong training/configs/era5_vn.yaml rồi chạy training.train", path)
    return path


if __name__ == "__main__":
    main()
