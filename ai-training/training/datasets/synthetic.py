"""Kho dữ liệu lưới TỔNG HỢP (ngẫu nhiên có quy luật) cùng định dạng kho ERA5 đã tiền xử lý.

Chỉ dùng cho smoke test / kiểm tra pipeline trên CPU (configs/smoke.yaml): trường nhiệt, ẩm, gió, áp, mưa, mây có chu
kỳ năm + ngày, gradient theo vĩ độ và nhiễu trơn trôi theo gió tây -> mạng học được chút ít, KHÔNG phải dữ liệu thật.
"""

from __future__ import annotations

from pathlib import Path
from typing import Any, Mapping

import numpy as np

from models_impl.emulator_core import SURFACE_VARIABLES
from training.common import COMPUTE_AREA
from training.datasets.gridded import StoreWriter


def _smooth_noise(rng: np.random.Generator, shape: tuple[int, int], passes: int = 3) -> np.ndarray:
    field = rng.standard_normal(shape)
    for _ in range(passes):
        field = (field + np.roll(field, 1, 0) + np.roll(field, -1, 0) + np.roll(field, 1, 1) + np.roll(field, -1, 1)) / 5
    return field / max(field.std(), 1e-6)


def generate_store(root: str | Path, cfg: Mapping[str, Any]) -> Path:
    """Sinh kho tại root theo cfg: height, width, steps, start, seed, stepHours, area [N, W, S, E] (mặc định vùng tính
    toán)."""
    root = Path(root)
    h = int(cfg.get("height", 16))
    w = int(cfg.get("width", 16))
    steps = int(cfg.get("steps", 240))
    step_hours = int(cfg.get("stepHours", 6))
    rng = np.random.default_rng(int(cfg.get("seed", 0)))
    north, west, south, east = (float(v) for v in (cfg.get("area") or COMPUTE_AREA))
    lat = np.linspace(north, south, h)
    lon = np.linspace(west, east, w)
    start = np.datetime64(str(cfg.get("start", "2020-01-01T00:00:00")), "s")
    times = start + np.arange(steps) * np.timedelta64(step_hours * 3600, "s")

    lat2d = np.repeat(lat[:, None], w, axis=1)
    lsm = (_smooth_noise(rng, (h, w), 5) > -0.2).astype(np.float32)
    orography = np.clip(_smooth_noise(rng, (h, w), 5) * 600 + 400, 0, None) * lsm
    writer = StoreWriter(root, SURFACE_VARIABLES, lat, lon, times, step_hours, "SYNTHETIC")
    writer.write_static(["lsm", "orography"], np.stack([lsm, orography]).astype(np.float32))

    anomaly = _smooth_noise(rng, (h, w))
    moisture = _smooth_noise(rng, (h, w))
    hours = (times - times.astype("datetime64[D]").astype("datetime64[s]")).astype(np.float64) / 3600
    doy = (times - times.astype("datetime64[Y]").astype("datetime64[s]")).astype(np.float64) / 86400
    block = np.empty((steps, len(SURFACE_VARIABLES), h, w), dtype=np.float32)
    for k in range(steps):
        # Nhiễu trôi về phía đông 1 ô / bước (gió tây) + một phần nhiễu mới: có quy luật để mạng học được.
        anomaly = 0.9 * np.roll(anomaly, 1, axis=1) + 0.1 * _smooth_noise(rng, (h, w))
        moisture = 0.85 * np.roll(moisture, 1, axis=1) + 0.15 * _smooth_noise(rng, (h, w))
        season = np.cos(2 * np.pi * (doy[k] - 196) / 365.25)
        diurnal = np.cos(2 * np.pi * (hours[k] + 7 - 14) / 24)  # đỉnh nhiệt ~14h giờ VN
        t2m = 22 + 5 * season - 0.35 * (lat2d - 15) + 3 * diurnal * lsm - orography / 160 + 1.5 * anomaly
        dep = np.clip(4 - 2 * moisture, 0.3, 12)
        u10 = 3 + 1.5 * anomaly
        v10 = -1 + 1.5 * _smooth_noise(rng, (h, w))
        msl = 1010 - 4 * season - 2 * anomaly
        tp = np.maximum(0.0, 1.5 * (moisture - 0.4)) ** 1.5
        tcc = np.clip(50 + 35 * moisture, 0, 100)
        block[k] = np.stack([t2m, t2m - dep, u10, v10, msl, tp, tcc])
    writer.write(0, block)
    return writer.finalize({"synthetic": dict(cfg)})
