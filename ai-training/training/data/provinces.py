"""Danh sách 34 tỉnh / thành (sau sáp nhập 2025) và tâm (centroid): đọc từ Mongo administrative_boundaries (level
PROVINCE), không được thì từ database/mongodb/data/provinces-34.geojson của repo."""

from __future__ import annotations

import json
import logging
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Optional

from training.common import REPO_ROOT

log = logging.getLogger(__name__)
DEFAULT_GEOJSON = REPO_ROOT / "database" / "mongodb" / "data" / "provinces-34.geojson"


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


def vietnam_mask(lat, lon, geojson: Optional[Path] = None):
    """Mặt nạ (H, W) bool của lưới đều: ô có tâm nằm trong ranh giới 34 tỉnh (lãnh thổ đất liền + đảo có trong GeoJSON).
    Dùng để chấm điểm / hiển thị chỉ trong Việt Nam trong khi model tính trên vùng rộng hơn (vùng đệm)."""
    import numpy as np
    from matplotlib.path import Path as PolygonPath

    lat = np.asarray(lat, dtype=np.float64)
    lon = np.asarray(lon, dtype=np.float64)
    grid_lat, grid_lon = np.meshgrid(lat, lon, indexing="ij")
    points = np.column_stack([grid_lon.ravel(), grid_lat.ravel()])
    mask = np.zeros(len(points), dtype=bool)
    data = json.loads(Path(geojson or DEFAULT_GEOJSON).read_text(encoding="utf-8"))
    for feature in data.get("features", []):
        geometry = feature.get("geometry") or {}
        polygons = geometry.get("coordinates") or []
        if geometry.get("type") == "Polygon":
            polygons = [polygons]
        for rings in polygons:
            outer = np.asarray(rings[0], dtype=np.float64)[:, :2]
            box = ((points[:, 0] >= outer[:, 0].min()) & (points[:, 0] <= outer[:, 0].max())
                   & (points[:, 1] >= outer[:, 1].min()) & (points[:, 1] <= outer[:, 1].max()))
            idx = np.nonzero(box & ~mask)[0]
            if idx.size == 0:
                continue
            inside = PolygonPath(outer).contains_points(points[idx])
            for hole in rings[1:]:
                inside &= ~PolygonPath(np.asarray(hole, dtype=np.float64)[:, :2]).contains_points(points[idx])
            mask[idx[inside]] = True
    return mask.reshape(len(lat), len(lon))
