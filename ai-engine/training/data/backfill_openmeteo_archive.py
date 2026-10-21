"""Nạp quan trắc lịch sử theo giờ cho 34 tỉnh từ Open-Meteo Archive (ERA5-based) ra parquet, tùy chọn ghi Mongo.

    python -m training.data.backfill_openmeteo_archive --start-year 2015 --end-year 2025 --out-dir data/openmeteo_archive
    python -m training.data.backfill_openmeteo_archive --start-year 2024 --end-year 2024 --regions 01,79 --to-mongo

Khớp service2 (OpenMeteoForecastClient.ARCHIVE_VARIABLES + ánh xạ metrics()): cùng 20 biến, gió m/s
(wind_speed_unit=ms), pressure = pressure_msl (metricsVersion 2), precipitation mm trong giờ (= mm/h); thêm cloudBase
(125 m / °C chênh nhiệt độ - điểm sương) và thunderRisk (Archive không có CAPE: chỉ mã WMO 95 -> HIGH, 96/99 -> VERY_HIGH).

Lịch sự với Open-Meteo: một request = (số biến / 10) x (số ngày / 14) lượt hạn mức; script giới hạn tổng lượt theo
giờ / ngày (--max-weight-per-hour / --max-weight-per-day, mặc định dưới hạn mức miễn phí 5.000 / 10.000), giãn cách
--min-interval giây, thử lại khi 429 / 5xx. Chạy lại được: (tỉnh, năm) đã có file parquet thì không tải lại.

--to-mongo: ghi observed_weather_history {observedAt, meta: {regionCode, granularity: "HOURLY", sourceCode:
"OPEN_METEO_ARCHIVE"}, metrics, metricsVersion: 2}; xóa đúng khoảng (tỉnh, giờ đầu..giờ cuối) trước khi ghi (idempotent),
KHÔNG bao giờ ghi các giờ trong 3 ngày gần nhất (service2 quản lý khoảng đó).
"""

from __future__ import annotations

import argparse
import logging
import math
import os
import time
from collections import deque
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from typing import TYPE_CHECKING, Any, Optional

import numpy as np

if TYPE_CHECKING:  # chỉ cho chú thích kiểu; pandas được import khi dùng
    import pandas as pd

from training.common import resolve_path, setup_logging
from training.data.provinces import Province, load_provinces

log = logging.getLogger("training.backfill_openmeteo")

ARCHIVE_URL = "https://archive-api.open-meteo.com/v1/archive"
SOURCE_CODE = "OPEN_METEO_ARCHIVE"
GRANULARITY = "HOURLY"
METRICS_VERSION = 2
COLLECTION = "observed_weather_history"
PROTECTED_RECENT_DAYS = 3
CLOUD_BASE_METERS_PER_DEGREE = 125.0

# Biến Archive (đúng thứ tự service2) -> tên trường WeatherMetrics.
ARCHIVE_VARIABLES: dict[str, str] = {
    "temperature_2m": "temp",
    "apparent_temperature": "feelsLike",
    "relative_humidity_2m": "humidity",
    "dew_point_2m": "dewPoint",
    "precipitation": "precipitation",
    "rain": "rain",
    "showers": "showers",
    "weather_code": "weatherCode",
    "is_day": "isDay",
    "pressure_msl": "pressure",
    "surface_pressure": "surfacePressure",
    "cloud_cover": "cloudCover",
    "cloud_cover_low": "cloudCoverLow",
    "cloud_cover_mid": "cloudCoverMid",
    "cloud_cover_high": "cloudCoverHigh",
    "wind_speed_10m": "windSpeed",
    "wind_direction_10m": "windDirection",
    "wind_gusts_10m": "windGusts",
    "shortwave_radiation": "shortwaveRadiation",
    "et0_fao_evapotranspiration": "et0",
}
INT_FIELDS = {"weatherCode"}
BOOL_FIELDS = {"isDay"}
# Mốc không có chỉ số cốt lõi nào bị bỏ (giống ObservationIngestionServiceImpl.isEmpty).
CORE_FIELDS = ("temp", "humidity", "precipitation", "windSpeed", "pressure")


def request_weight(n_variables: int, days: int) -> float:
    """Số lượt hạn mức Open-Meteo của một request."""
    return max(1.0, n_variables / 10.0) * max(1.0, days / 14.0)


class RateLimiter:
    """Giới hạn tổng lượt (có trọng số) trong cửa sổ trượt 1 giờ và 24 giờ + khoảng cách tối thiểu giữa hai request."""

    def __init__(self, per_hour: float, per_day: float, min_interval: float, clock=time.monotonic,
                 sleep=time.sleep) -> None:
        self.per_hour, self.per_day, self.min_interval = per_hour, per_day, min_interval
        self.events: deque[tuple[float, float]] = deque()
        self.last = -math.inf
        self.clock, self.sleep = clock, sleep

    def acquire(self, weight: float) -> None:
        while True:
            now = self.clock()
            while self.events and now - self.events[0][0] > 86400:
                self.events.popleft()
            hour = sum(w for t, w in self.events if now - t <= 3600)
            day = sum(w for _, w in self.events)
            wait = max(0.0, self.last + self.min_interval - now)
            if hour + weight > self.per_hour:
                oldest = next(t for t, _ in self.events if now - t <= 3600)
                wait = max(wait, oldest + 3600 - now + 1)
            if day + weight > self.per_day and self.events:
                wait = max(wait, self.events[0][0] + 86400 - now + 1)
            if wait <= 0:
                self.events.append((now, weight))
                self.last = now
                return
            log.info("Chờ %.0f s để không vượt hạn mức Open-Meteo (giờ %.0f, ngày %.0f lượt)", wait, hour, day)
            self.sleep(wait)


def fetch_archive(session: Any, url: str, province: Province, start: date, end: date, retries: int,
                  limiter: RateLimiter) -> dict[str, Any]:
    params = {
        "latitude": province.lat, "longitude": province.lon,
        "start_date": start.isoformat(), "end_date": end.isoformat(),
        "hourly": ",".join(ARCHIVE_VARIABLES), "timezone": "GMT", "timeformat": "unixtime",
        "wind_speed_unit": "ms",
    }
    weight = request_weight(len(ARCHIVE_VARIABLES), (end - start).days + 1)
    for attempt in range(1, retries + 1):
        limiter.acquire(weight)
        try:
            res = session.get(url, params=params, timeout=120)
            if res.status_code == 429 or res.status_code >= 500:
                raise RuntimeError(f"HTTP {res.status_code}: {res.text[:200]}")
            if res.status_code >= 400:
                raise ValueError(f"Open-Meteo từ chối ({res.status_code}): {res.text[:300]}")
            body = res.json()
            if body.get("error"):
                raise ValueError(f"Open-Meteo báo lỗi: {body.get('reason')}")
            return body
        except ValueError:
            raise
        except Exception as exc:  # noqa: BLE001 - lỗi mạng / 429 / 5xx: thử lại
            if attempt == retries:
                raise
            delay = min(900, 60 * attempt)
            log.warning("%s %s..%s lỗi lần %d (%s), thử lại sau %d s", province.code, start, end, attempt, exc, delay)
            time.sleep(delay)
    raise RuntimeError("unreachable")


def parse_archive(body: dict[str, Any], region_code: str) -> pd.DataFrame:
    """JSON Archive (timeformat=unixtime) -> DataFrame: time (UTC), regionCode, trường WeatherMetrics + chỉ số tính thêm."""
    import pandas as pd

    hourly = body.get("hourly") or {}
    times = hourly.get("time") or []
    df = pd.DataFrame({"time": pd.to_datetime(np.asarray(times, dtype=np.int64), unit="s", utc=True)})
    df["regionCode"] = region_code
    for api_name, field in ARCHIVE_VARIABLES.items():
        values = hourly.get(api_name)
        if values is None:
            df[field] = np.nan
            continue
        series = pd.Series(values, dtype="float64")
        if field in INT_FIELDS:
            df[field] = series.round().astype("Int64")
        elif field in BOOL_FIELDS:
            df[field] = series.map(lambda v: None if pd.isna(v) else bool(int(v))).astype("boolean")
        else:
            df[field] = series
    empty = df[list(CORE_FIELDS)].isna().all(axis=1)
    df = df.loc[~empty].reset_index(drop=True)
    spread = df["temp"] - df["dewPoint"]
    df["cloudBase"] = (np.maximum(0.0, CLOUD_BASE_METERS_PER_DEGREE * spread)).round(0)
    df["thunderRisk"] = df["weatherCode"].map(_thunder_risk).astype("string")
    return df


def _thunder_risk(code: Any) -> Optional[str]:
    """Như ThunderRiskRules của service2 khi thiếu CAPE: 96/99 -> VERY_HIGH, 95 -> HIGH, còn lại null."""
    try:
        if code is None or (isinstance(code, float) and math.isnan(code)):
            return None
        code = int(code)
    except (TypeError, ValueError):
        return None
    if code in (96, 99):
        return "VERY_HIGH"
    if code == 95:
        return "HIGH"
    return None


def to_documents(df: pd.DataFrame) -> list[dict[str, Any]]:
    """Hàng DataFrame -> document observed_weather_history (bỏ trường null, như Spring Data)."""
    import pandas as pd

    fields = [f for f in list(ARCHIVE_VARIABLES.values()) + ["cloudBase", "thunderRisk"] if f in df.columns]
    docs = []
    for row in df.itertuples(index=False):
        values = row._asdict()
        metrics: dict[str, Any] = {}
        for field in fields:
            v = values[field]
            if v is None or v is pd.NA or (isinstance(v, float) and math.isnan(v)):
                continue
            if field in INT_FIELDS:
                v = int(v)
            elif field in BOOL_FIELDS:
                v = bool(v)
            elif field == "thunderRisk":
                v = str(v)
            else:
                v = float(v)
            metrics[field] = v
        observed = values["time"].to_pydatetime()
        docs.append({"observedAt": observed,
                     "meta": {"regionCode": values["regionCode"], "granularity": GRANULARITY, "sourceCode": SOURCE_CODE},
                     "metrics": metrics, "metricsVersion": METRICS_VERSION})
    return docs


def write_mongo(collection: Any, df: pd.DataFrame, now: Optional[datetime] = None,
                batch: int = 5000) -> int:
    """Xóa đúng khoảng (tỉnh, giờ đầu..giờ cuối) rồi chèn lại; bỏ các giờ trong PROTECTED_RECENT_DAYS ngày gần nhất."""
    import pandas as pd

    now = now or datetime.now(timezone.utc)
    cutoff = pd.Timestamp(now - timedelta(days=PROTECTED_RECENT_DAYS))
    df = df[df["time"] < cutoff]
    written = 0
    for code, part in df.groupby("regionCode"):
        if part.empty:
            continue
        first, last = part["time"].min().to_pydatetime(), part["time"].max().to_pydatetime()
        deleted = collection.delete_many({"meta.regionCode": code, "meta.granularity": GRANULARITY,
                                          "observedAt": {"$gte": first, "$lte": last}}).deleted_count
        docs = to_documents(part)
        for k in range(0, len(docs), batch):
            collection.insert_many(docs[k:k + batch], ordered=False)
        written += len(docs)
        log.info("Mongo %s: xóa %d, ghi %d giờ (%s .. %s)", code, deleted, len(docs), first, last)
    return written


def year_chunks(start: date, end: date) -> list[tuple[int, date, date]]:
    out = []
    for year in range(start.year, end.year + 1):
        a = max(start, date(year, 1, 1))
        b = min(end, date(year, 12, 31))
        if a <= b:
            out.append((year, a, b))
    return out


def main(argv: Optional[list[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Backfill Open-Meteo Archive theo tỉnh -> parquet (+ Mongo)")
    parser.add_argument("--start-year", type=int)
    parser.add_argument("--end-year", type=int)
    parser.add_argument("--start", help="YYYY-MM-DD (thay cho --start-year)")
    parser.add_argument("--end", help="YYYY-MM-DD (thay cho --end-year; mặc định hôm qua)")
    parser.add_argument("--out-dir", default="data/openmeteo_archive")
    parser.add_argument("--regions", help="mã tỉnh, vd. 01,79 (mặc định cả 34)")
    parser.add_argument("--mongo-uri", default=os.environ.get("WEATHER_MONGODB_URI"),
                        help="đọc tâm tỉnh (administrative_boundaries) và ghi khi --to-mongo")
    parser.add_argument("--geojson", help="GeoJSON tỉnh dự phòng (mặc định database/mongodb/data/provinces-34.geojson)")
    parser.add_argument("--to-mongo", action="store_true")
    parser.add_argument("--overwrite", action="store_true", help="tải lại cả (tỉnh, năm) đã có parquet")
    parser.add_argument("--archive-url", default=ARCHIVE_URL)
    parser.add_argument("--min-interval", type=float, default=1.0)
    parser.add_argument("--max-weight-per-hour", type=float, default=4000)
    parser.add_argument("--max-weight-per-day", type=float, default=9000)
    parser.add_argument("--retries", type=int, default=5)
    args = parser.parse_args(argv)
    setup_logging()

    import pandas as pd
    import requests

    today = datetime.now(timezone.utc).date()
    start = date.fromisoformat(args.start) if args.start else date(args.start_year or today.year, 1, 1)
    end = date.fromisoformat(args.end) if args.end else (date(args.end_year, 12, 31) if args.end_year else today)
    end = min(end, today - timedelta(days=1))
    if start > end:
        raise SystemExit("Khoảng thời gian rỗng")
    provinces = load_provinces(args.mongo_uri, Path(args.geojson) if args.geojson else None,
                               args.regions.split(",") if args.regions else None)
    if not provinces:
        raise SystemExit("Không có tỉnh nào")
    out = resolve_path(args.out_dir)
    collection = client = None
    if args.to_mongo:
        if not args.mongo_uri:
            raise SystemExit("--to-mongo cần --mongo-uri hoặc biến WEATHER_MONGODB_URI")
        from pymongo import MongoClient

        client = MongoClient(args.mongo_uri, serverSelectionTimeoutMS=5000, tz_aware=True)
        collection = client.get_default_database(default="weather_db")[COLLECTION]

    limiter = RateLimiter(args.max_weight_per_hour, args.max_weight_per_day, args.min_interval)
    session = requests.Session()
    session.headers["User-Agent"] = "WeatherTwin-ai-engine/backfill"
    total = 0
    try:
        for province in provinces:
            for year, a, b in year_chunks(start, end):
                target = out / province.code / f"{year}.parquet"
                complete = target.exists() and not args.overwrite
                if complete:
                    df = pd.read_parquet(target)
                    covered = df["time"].min().date() <= a and df["time"].max().date() >= b if len(df) else False
                    complete = covered
                if not complete:
                    body = fetch_archive(session, args.archive_url, province, a, b, args.retries, limiter)
                    df = parse_archive(body, province.code)
                    target.parent.mkdir(parents=True, exist_ok=True)
                    df.to_parquet(target.with_suffix(".parquet.tmp"), index=False)
                    target.with_suffix(".parquet.tmp").replace(target)
                    log.info("%s %s (%s): %d giờ -> %s", province.code, year, province.name, len(df), target)
                total += len(df)
                if collection is not None:
                    write_mongo(collection, df)
    finally:
        if client is not None:
            client.close()
    log.info("Xong: %d giờ cho %d tỉnh", total, len(provinces))
    return total


if __name__ == "__main__":
    main()
