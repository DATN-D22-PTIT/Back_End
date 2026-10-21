"""Xuất dữ liệu huấn luyện / đánh giá từ weather_db ra parquet (đọc, không sửa DB).

    python -m training.data.export_mongo --what observations --from 2025-01-01 --to 2026-01-01 --out data/export
    python -m training.data.export_mongo --what forecast-archive --regions 01,79 --out data/export

- observations: observed_weather_history (HOURLY mặc định) -> observations.parquet, cột time (UTC), regionCode,
  sourceCode, granularity, metricsVersion + mọi trường metrics (temp, humidity, precipitation, windSpeed m/s, pressure
  hPa mực biển, cloudCover...). Dùng làm "sự thật" cho đánh giá / hiệu chỉnh sai số cấp tỉnh.
- forecast-archive: forecast_archive (service2 lưu mỗi lần làm mới dự báo tỉnh) -> forecast_archive.parquet dạng dài:
  regionCode, issuedAt, validTime = startTime + i * stepHours, leadHours, sourceType, sourceCode, metricsVersion + từng
  biến của series. Dùng so sánh dự báo Open-Meteo với quan trắc / huấn luyện hậu xử lý.
Ghi theo lô (pyarrow ParquetWriter) nên không giữ cả collection trong RAM.
"""

from __future__ import annotations

import argparse
import logging
import os
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Iterable, Iterator, Optional

from training.common import resolve_path, setup_logging

log = logging.getLogger("training.export_mongo")
DEFAULT_MONGO_URI = "mongodb://localhost:27017/weather_db"
BATCH_ROWS = 50_000
STRING_COLUMNS = {"regionCode", "sourceCode", "granularity", "sourceType", "thunderRisk"}

# Cột chỉ số luôn có (kể cả khi toàn null) để các file xuất cùng schema.
OBS_METRICS = ("temp", "feelsLike", "humidity", "dewPoint", "precipitation", "rain", "showers", "weatherCode", "isDay",
               "pressure", "surfacePressure", "cloudCover", "cloudCoverLow", "cloudCoverMid", "cloudCoverHigh",
               "windSpeed", "windDirection", "windGusts", "shortwaveRadiation", "et0", "cloudBase", "thunderRisk")


def _parse_time(value: Optional[str]) -> Optional[datetime]:
    if not value:
        return None
    dt = datetime.fromisoformat(value.replace("Z", "+00:00"))
    return dt if dt.tzinfo else dt.replace(tzinfo=timezone.utc)


def observation_rows(cursor: Iterable[dict[str, Any]]) -> Iterator[dict[str, Any]]:
    for doc in cursor:
        meta = doc.get("meta") or {}
        metrics = doc.get("metrics") or {}
        row = {"time": doc.get("observedAt"), "regionCode": meta.get("regionCode"),
               "sourceCode": meta.get("sourceCode"), "granularity": meta.get("granularity"),
               "metricsVersion": doc.get("metricsVersion") or 1}
        for key in OBS_METRICS:
            row[key] = metrics.get(key)
        yield row


def forecast_archive_rows(cursor: Iterable[dict[str, Any]]) -> Iterator[dict[str, Any]]:
    for doc in cursor:
        series = doc.get("series") or {}
        start = doc.get("startTime")
        step = int(doc.get("stepHours") or 1)
        n = max((len(v) for v in series.values() if isinstance(v, list)), default=0)
        for i in range(n):
            row = {"regionCode": doc.get("regionCode"), "issuedAt": doc.get("issuedAt"),
                   "validTime": start + timedelta(hours=i * step) if start else None, "leadHours": i * step,
                   "sourceType": doc.get("sourceType"), "sourceCode": doc.get("sourceCode"),
                   "metricsVersion": doc.get("metricsVersion")}
            for key, values in series.items():
                row[key] = values[i] if isinstance(values, list) and i < len(values) else None
            yield row


def write_parquet(rows: Iterator[dict[str, Any]], target: Path, time_columns: Iterable[str]) -> int:
    """Ghi lô BATCH_ROWS hàng; schema của lô đầu (cột mới ở lô sau bị bỏ, cột thiếu điền null)."""
    time_columns = set(time_columns)
    import pandas as pd
    import pyarrow as pa
    import pyarrow.parquet as pq

    target.parent.mkdir(parents=True, exist_ok=True)
    tmp = target.with_suffix(".parquet.tmp")
    writer = None
    schema = None
    total = 0
    buffer: list[dict[str, Any]] = []

    def flush() -> None:
        nonlocal writer, schema, total
        if not buffer:
            return
        df = pd.DataFrame(buffer)
        for col in df.columns:
            if col in time_columns:
                df[col] = pd.to_datetime(df[col], utc=True)
            elif col in STRING_COLUMNS:
                df[col] = df[col].astype("string")
            else:
                # Số (kể cả mã thời tiết, isDay 0/1) đều float64 để mọi lô cùng kiểu, null = NaN.
                df[col] = pd.to_numeric(df[col], errors="coerce").astype("float64")
        if schema is None:
            table = pa.Table.from_pandas(df, preserve_index=False)
            schema = table.schema
            writer = pq.ParquetWriter(tmp, schema)
        else:
            df = df.reindex(columns=schema.names)
            table = pa.Table.from_pandas(df, schema=schema, preserve_index=False, safe=False)
        writer.write_table(table)
        total += len(buffer)
        buffer.clear()

    try:
        for row in rows:
            buffer.append(row)
            if len(buffer) >= BATCH_ROWS:
                flush()
        flush()
    finally:
        if writer is not None:
            writer.close()
    if total:
        tmp.replace(target)
    return total


def main(argv: Optional[list[str]] = None) -> dict[str, int]:
    parser = argparse.ArgumentParser(description="Xuất observed_weather_history / forecast_archive ra parquet")
    parser.add_argument("--what", nargs="+", choices=["observations", "forecast-archive"],
                        default=["observations", "forecast-archive"])
    parser.add_argument("--mongo-uri", default=os.environ.get("WEATHER_MONGODB_URI", DEFAULT_MONGO_URI))
    parser.add_argument("--from", dest="time_from", help="ISO-8601, mặc định không giới hạn")
    parser.add_argument("--to", dest="time_to", help="ISO-8601 (không gồm), mặc định không giới hạn")
    parser.add_argument("--regions", help="mã vùng, vd. 01,79")
    parser.add_argument("--granularity", default="HOURLY", help="HOURLY | DAILY | ALL (observations)")
    parser.add_argument("--source", help="lọc meta.sourceCode (observations), vd. OPEN_METEO_ARCHIVE")
    parser.add_argument("--out", default="data/export")
    args = parser.parse_args(argv)
    setup_logging()

    from pymongo import MongoClient

    out = resolve_path(args.out)
    t_from, t_to = _parse_time(args.time_from), _parse_time(args.time_to)
    regions = [r.strip() for r in args.regions.split(",") if r.strip()] if args.regions else None
    client = MongoClient(args.mongo_uri, serverSelectionTimeoutMS=5000, tz_aware=True)
    counts: dict[str, int] = {}
    try:
        db = client.get_default_database(default="weather_db")
        if "observations" in args.what:
            query: dict[str, Any] = {}
            if args.granularity.upper() != "ALL":
                query["meta.granularity"] = args.granularity.upper()
            if regions:
                query["meta.regionCode"] = {"$in": regions}
            if args.source:
                query["meta.sourceCode"] = args.source
            if t_from or t_to:
                query["observedAt"] = {k: v for k, v in (("$gte", t_from), ("$lt", t_to)) if v}
            cursor = db.observed_weather_history.find(query, {"_id": 0}).sort(
                [("meta.regionCode", 1), ("observedAt", 1)]).batch_size(5000)
            counts["observations"] = write_parquet(observation_rows(cursor), out / "observations.parquet", ["time"])
        if "forecast-archive" in args.what:
            query = {}
            if regions:
                query["regionCode"] = {"$in": regions}
            if t_from or t_to:
                query["issuedAt"] = {k: v for k, v in (("$gte", t_from), ("$lt", t_to)) if v}
            cursor = db.forecast_archive.find(query, {"_id": 0}).sort([("regionCode", 1), ("issuedAt", 1)])
            counts["forecastArchive"] = write_parquet(forecast_archive_rows(cursor.batch_size(500)),
                                                      out / "forecast_archive.parquet",
                                                      ["issuedAt", "validTime"])
    finally:
        client.close()
    log.info("Xong: %s -> %s", counts, out)
    return counts


if __name__ == "__main__":
    main()
