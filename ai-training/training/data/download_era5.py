"""Tải ERA5 (Copernicus CDS) vùng Việt Nam theo từng tháng, chạy lại được (bỏ qua tháng đã tải xong).

Cần tài khoản CDS + file ~/.cdsapirc (https://cds.climate.copernicus.eu/how-to-api):
    url: https://cds.climate.copernicus.eu/api
    key: <PERSONAL-ACCESS-TOKEN>
và chấp nhận giấy phép dataset "ERA5 hourly data on single levels" (+ "pressure levels" nếu dùng) trên trang CDS.

    python -m training.data.download_era5 --years 2010-2024 --out-dir data/era5_raw --static
    python -m training.data.download_era5 --years 2023 --months 1-3 --pressure-levels 850,500

Bố cục: <out>/single/era5_sl_YYYY-MM.nc (theo giờ, 7 biến bề mặt), <out>/pressure/era5_pl_YYYY-MM.nc (00/06/12/18 UTC,
z/t/u/v/q tại các mực), <out>/static/era5_static.nc (land_sea_mask, geopotential bề mặt). Mỗi file tải vào .part rồi
mới đổi tên nên ngắt giữa chừng chạy lại an toàn. CDS trả zip (nhiều stepType) thì giải nén và gộp thành một NetCDF.
"""

from __future__ import annotations

import argparse
import calendar
import logging
import tempfile
import time
import zipfile
from pathlib import Path
from typing import Any, Iterable, Optional

from training.common import (
    PL_SHORT_TO_CDS,
    SINGLE_LEVEL_VARIABLES,
    STATIC_VARIABLES,
    COMPUTE_AREA,
    resolve_path,
    setup_logging,
)

log = logging.getLogger("training.download_era5")
SINGLE_DATASET = "reanalysis-era5-single-levels"
PRESSURE_DATASET = "reanalysis-era5-pressure-levels"
SYNOPTIC_TIMES = ["00:00", "06:00", "12:00", "18:00"]
HOURLY_TIMES = [f"{h:02d}:00" for h in range(24)]


def parse_range(text: str) -> list[int]:
    """"2010-2012,2015" -> [2010, 2011, 2012, 2015]."""
    out: list[int] = []
    for part in text.split(","):
        part = part.strip()
        if not part:
            continue
        if "-" in part:
            a, b = part.split("-", 1)
            out.extend(range(int(a), int(b) + 1))
        else:
            out.append(int(part))
    return sorted(set(out))


def base_request(variables: Iterable[str], year: int, month: int, times: list[str], area: tuple[float, ...],
                 grid: Optional[float]) -> dict[str, Any]:
    days = calendar.monthrange(year, month)[1]
    request: dict[str, Any] = {
        "product_type": ["reanalysis"],
        "variable": list(variables),
        "year": [f"{year}"],
        "month": [f"{month:02d}"],
        "day": [f"{d:02d}" for d in range(1, days + 1)],
        "time": times,
        "data_format": "netcdf",
        "download_format": "unarchived",
        "area": [float(a) for a in area],
    }
    if grid:
        request["grid"] = [f"{grid}", f"{grid}"]
    return request


def finalize_download(part: Path, target: Path) -> None:
    """Đổi .part thành file đích; nếu CDS trả zip (biến instant + accum tách file) thì gộp bằng xarray."""
    if zipfile.is_zipfile(part):
        import xarray as xr

        with tempfile.TemporaryDirectory() as tmp:
            with zipfile.ZipFile(part) as zf:
                zf.extractall(tmp)
            files = sorted(Path(tmp).rglob("*.nc"))
            if not files:
                raise RuntimeError(f"File zip {part} không có NetCDF")
            datasets = [xr.open_dataset(f) for f in files]
            try:
                merged = xr.merge(datasets, compat="override", join="outer")
                merged.load()
            finally:
                for ds in datasets:
                    ds.close()
            merged.to_netcdf(target.with_suffix(".nc.tmp"))
        target.with_suffix(".nc.tmp").replace(target)
        part.unlink()
    else:
        part.replace(target)


def retrieve(client: Any, dataset: str, request: dict[str, Any], target: Path, retries: int, dry_run: bool) -> bool:
    if target.exists():
        log.info("Bỏ qua %s (đã có)", target.name)
        return False
    if dry_run:
        log.info("[dry-run] %s -> %s: %s", dataset, target, request)
        return False
    target.parent.mkdir(parents=True, exist_ok=True)
    part = target.with_name(target.name + ".part")
    for attempt in range(1, retries + 1):
        try:
            log.info("Tải %s (%s) lần %d", target.name, dataset, attempt)
            started = time.time()
            client.retrieve(dataset, request).download(str(part))
            finalize_download(part, target)
            log.info("Xong %s (%.1f MB, %.0f s)", target.name, target.stat().st_size / 1e6, time.time() - started)
            return True
        except Exception as exc:  # noqa: BLE001 - lỗi mạng / hàng đợi CDS: thử lại
            log.warning("Tải %s lỗi (%s)", target.name, exc)
            part.unlink(missing_ok=True)
            if attempt == retries:
                raise
            time.sleep(min(600, 30 * attempt))
    return False


def main(argv: Optional[list[str]] = None) -> None:
    parser = argparse.ArgumentParser(description="Tải ERA5 vùng Việt Nam theo tháng (CDS)")
    parser.add_argument("--years", required=True, help="vd. 2010-2024 hoặc 2019,2021")
    parser.add_argument("--months", default="1-12")
    parser.add_argument("--out-dir", default="data/era5_raw")
    parser.add_argument("--area", default=",".join(str(a) for a in COMPUTE_AREA), help="N,W,S,E (mặc định vùng tính toán)")
    parser.add_argument("--grid", type=float, help="độ phân giải (độ), vd. 0.5; mặc định 0.25 gốc")
    parser.add_argument("--pressure-levels", default="", help="vd. 850,500 (bỏ trống = không tải)")
    parser.add_argument("--pl-variables", default="z,t,u,v,q", help="tên ngắn: z,t,u,v,q")
    parser.add_argument("--static", action="store_true", help="tải land_sea_mask + geopotential bề mặt")
    parser.add_argument("--no-single", action="store_true", help="không tải biến bề mặt theo giờ")
    parser.add_argument("--retries", type=int, default=3)
    parser.add_argument("--dry-run", action="store_true", help="chỉ in request")
    args = parser.parse_args(argv)
    setup_logging()

    area = tuple(float(a) for a in args.area.split(","))
    if len(area) != 4:
        raise SystemExit("--area cần 4 số N,W,S,E")
    out = resolve_path(args.out_dir)
    client = None
    if not args.dry_run:
        import cdsapi

        client = cdsapi.Client()

    if args.static:
        request = base_request(list(STATIC_VARIABLES), 2020, 1, ["00:00"], area, args.grid)
        request["day"] = ["01"]
        retrieve(client, SINGLE_DATASET, request, out / "static" / "era5_static.nc", args.retries, args.dry_run)

    levels = [lv.strip() for lv in args.pressure_levels.split(",") if lv.strip()]
    pl_vars = [PL_SHORT_TO_CDS[v.strip()] for v in args.pl_variables.split(",") if v.strip()]
    for year in parse_range(args.years):
        for month in parse_range(args.months):
            stamp = f"{year}-{month:02d}"
            if not args.no_single:
                request = base_request(list(SINGLE_LEVEL_VARIABLES), year, month, HOURLY_TIMES, area, args.grid)
                retrieve(client, SINGLE_DATASET, request, out / "single" / f"era5_sl_{stamp}.nc", args.retries,
                         args.dry_run)
            if levels:
                request = base_request(pl_vars, year, month, SYNOPTIC_TIMES, area, args.grid)
                request["pressure_level"] = levels
                retrieve(client, PRESSURE_DATASET, request, out / "pressure" / f"era5_pl_{stamp}.nc", args.retries,
                         args.dry_run)
    log.info("Hoàn tất. Bước tiếp: python -m training.data.preprocess_era5 --raw-dir %s --out-dir data/era5_vn_6h", out)


if __name__ == "__main__":
    main()
