"""Đợt thời tiết có thật dùng cho mô phỏng: trạng thái lưới ERA5 cả vùng tính toán tại lúc bắt đầu đợt (t0) và t0 - 6 giờ.

Thư mục events_dir (mặc định artifacts/events), mỗi đợt một thư mục do ai-training/training/build_events.py tạo:

    <id>/event.json   {"id", "type", "start", "hours", "source", "forcing": {"latZero", "latFull"}}
    <id>/state.npz    lat, lon, variables, prev (C, H, W), curr (C, H, W) - đơn vị vật lý, float32

forcing: vùng khối khí được đổi độ mạnh - trọng số 0 tới vĩ độ latZero, tăng đều tới 1 ở latFull trở lên phía Bắc.
"""

from __future__ import annotations

import json
import logging
import re
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path

import numpy as np

from app.errors import RequestInvalidError
from app.schemas import WeatherEventInfo, to_utc

log = logging.getLogger(__name__)

META_FILE = "event.json"
STATE_FILE = "state.npz"
_ID_PATTERN = re.compile(r"[A-Za-z0-9_-]+")


@dataclass(frozen=True)
class EventState:
    """Một đợt đã nạp: thông tin + trạng thái lưới vật lý."""

    info: WeatherEventInfo
    lat_zero: float
    lat_full: float
    lat: np.ndarray
    lon: np.ndarray
    variables: tuple[str, ...]
    prev: np.ndarray
    curr: np.ndarray

    def forcing_weights(self) -> np.ndarray:
        """Trọng số (H, 1) của vùng khối khí theo vĩ độ."""
        return np.clip((self.lat - self.lat_zero) / (self.lat_full - self.lat_zero), 0.0, 1.0)[:, None]


class EventStore:
    """Đọc các đợt trong events_dir (đọc lại mỗi lần gọi: thêm đợt mới không cần khởi động lại engine)."""

    def __init__(self, root: Path) -> None:
        self._root = root

    def list(self) -> list[WeatherEventInfo]:
        """Các đợt dùng được, mới nhất trước; thư mục hỏng bị bỏ qua (ghi log)."""
        out = []
        for meta in sorted(self._root.glob(f"*/{META_FILE}")) if self._root.is_dir() else []:
            try:
                if not (meta.parent / STATE_FILE).is_file():
                    raise ValueError(f"thiếu {STATE_FILE}")
                out.append(self._info(meta))
            except (OSError, ValueError, KeyError) as exc:
                log.warning("Bỏ qua đợt thời tiết %s: %s", meta.parent.name, exc)
        return sorted(out, key=lambda e: e.start, reverse=True)

    def load(self, event_id: str) -> EventState:
        """Đợt theo id; không có -> 400 request.invalid."""
        folder = self._root / event_id
        if not _ID_PATTERN.fullmatch(event_id) or not (folder / META_FILE).is_file() or not (folder / STATE_FILE).is_file():
            raise RequestInvalidError(f"Không có đợt thời tiết {event_id}")
        raw = json.loads((folder / META_FILE).read_text(encoding="utf-8"))
        forcing = raw["forcing"]
        with np.load(folder / STATE_FILE, allow_pickle=False) as z:
            return EventState(info=self._info(folder / META_FILE), lat_zero=float(forcing["latZero"]),
                              lat_full=float(forcing["latFull"]), lat=z["lat"], lon=z["lon"],
                              variables=tuple(str(v) for v in z["variables"]), prev=z["prev"], curr=z["curr"])

    @staticmethod
    def _info(meta: Path) -> WeatherEventInfo:
        raw = json.loads(meta.read_text(encoding="utf-8"))
        if raw["id"] != meta.parent.name:
            raise ValueError(f"id {raw['id']} khác tên thư mục")
        start = to_utc(datetime.fromisoformat(str(raw["start"]).replace("Z", "+00:00")))
        return WeatherEventInfo(id=raw["id"], type=raw["type"], start=start, hours=int(raw["hours"]),
                                source=raw.get("source"))
