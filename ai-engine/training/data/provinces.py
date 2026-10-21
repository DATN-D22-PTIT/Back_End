"""Danh sách 34 tỉnh / thành (sau sáp nhập 2025) và tâm (centroid): đọc từ Mongo administrative_boundaries (level
PROVINCE), không được thì từ database/mongodb/data/provinces-34.geojson của repo."""

from __future__ import annotations

import json
import logging
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Optional

from training.common import ENGINE_ROOT

log = logging.getLogger(__name__)
DEFAULT_GEOJSON = ENGINE_ROOT.parent / "database" / "mongodb" / "data" / "provinces-34.geojson"


@dataclass(frozen=True)
class Province:
    code: str
    name: str
    lat: float
    lon: float


def from_mongo(mongo_uri: str, timeout_ms: int = 5000) -> list[Province]:
    from pymongo import MongoClient

    client = MongoClient(mongo_uri, serverSelectionTimeoutMS=timeout_ms)
    try:
        db = client.get_default_database(default="weather_db")
        rows = db.administrative_boundaries.find({"level": "PROVINCE"}, {"name": 1, "centroid": 1})
        out = []
        for row in rows:
            coords = (row.get("centroid") or {}).get("coordinates")
            if coords and len(coords) >= 2:
                out.append(Province(code=str(row["_id"]), name=str(row.get("name") or row["_id"]),
                                    lat=float(coords[1]), lon=float(coords[0])))
        return sorted(out, key=lambda p: p.code)
    finally:
        client.close()


def from_geojson(path: Path = DEFAULT_GEOJSON) -> list[Province]:
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    out = []
    for feature in data.get("features", []):
        props = feature.get("properties") or {}
        if props.get("ma_tinh") is None or props.get("lat") is None:
            continue
        out.append(Province(code=str(props["ma_tinh"]).zfill(2), name=str(props.get("ten_tinh") or props["ma_tinh"]),
                            lat=float(props["lat"]), lon=float(props["lon"])))
    return sorted(out, key=lambda p: p.code)


def load_provinces(mongo_uri: Optional[str] = None, geojson: Optional[Path] = None,
                   only: Optional[Iterable[str]] = None) -> list[Province]:
    """Ưu tiên Mongo (nếu có URI và đọc được), sau đó GeoJSON. only: lọc theo mã tỉnh."""
    provinces: list[Province] = []
    if mongo_uri:
        try:
            provinces = from_mongo(mongo_uri)
        except Exception as exc:  # noqa: BLE001 - rơi về GeoJSON
            log.warning("Không đọc được tâm tỉnh từ Mongo (%s), dùng GeoJSON", exc)
    if not provinces:
        provinces = from_geojson(geojson or DEFAULT_GEOJSON)
    if only:
        wanted = {c.strip() for c in only if c.strip()}
        provinces = [p for p in provinces if p.code in wanted]
    return provinces
