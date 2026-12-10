"""Tầng nghiệp vụ suy luận: kiểm tra giới hạn request, chọn model, chạy, chuẩn hóa phản hồi."""

from __future__ import annotations

import logging
import time
from typing import Iterable, Sequence

from app.config import Settings
from app.errors import ModelExecutionError, RequestInvalidError
from app.events import EventStore
from app.registry import ModelRegistry
from app.schemas import PURPOSE_SIMULATION, PredictionResponse, SimulateRequest, WeatherEventInfo

log = logging.getLogger(__name__)


class InferenceService:
    """Điểm vào của /v1/simulate."""

    def __init__(self, settings: Settings, registry: ModelRegistry) -> None:
        self._settings = settings
        self._registry = registry
        self._events = EventStore(settings.events_dir)

    def events(self) -> list[WeatherEventInfo]:
        """Các đợt thời tiết có thật dùng được."""
        return self._events.list()

    def simulate(self, req: SimulateRequest) -> PredictionResponse:
        self._check_common(req.hours, req.stepHours, [r.regionCode for r in req.regions],
                           (len(r.baseline) for r in req.regions))
        known = {r.regionCode for r in req.regions}
        unknown = sorted({code for area in req.adjustments.areas for code in area.regionCodes} - known)
        if unknown:
            raise RequestInvalidError(f"adjustments.areas có mã vùng không nằm trong regions: {', '.join(unknown)}")
        loaded = self._registry.resolve(PURPOSE_SIMULATION, req.modelVersionId)
        codes = [r.regionCode for r in req.regions]
        if req.event is None:
            return self._execute(loaded, "simulate", req, codes)
        event = self._events.load(req.event.id)
        if req.start != event.info.start:
            raise RequestInvalidError(f"start phải là lúc bắt đầu đợt {event.info.id}: {event.info.start.isoformat()}")
        if req.hours > event.info.hours:
            raise RequestInvalidError(f"Đợt {event.info.id} mô phỏng tối đa {event.info.hours} giờ")
        return self._execute(loaded, "simulate_event", req, codes, event)

    def _check_common(self, hours: int, step_hours: int, region_codes: Sequence[str],
                      series_lengths: Iterable[int]) -> None:
        s = self._settings
        if hours > s.max_hours:
            raise RequestInvalidError(f"hours tối đa {s.max_hours}")
        if step_hours > hours:
            raise RequestInvalidError("stepHours không được lớn hơn hours")
        if len(region_codes) > s.max_regions:
            raise RequestInvalidError(f"Tối đa {s.max_regions} vùng mỗi request")
        duplicates = sorted({c for c in region_codes if region_codes.count(c) > 1})
        if duplicates:
            raise RequestInvalidError(f"regionCode bị lặp: {', '.join(duplicates)}")
        if any(n > s.max_series_points for n in series_lengths):
            raise RequestInvalidError(f"Mỗi vùng tối đa {s.max_series_points} mốc giờ đầu vào")

    def _execute(self, loaded, method: str, req, region_codes: list[str], *extra) -> PredictionResponse:
        started = time.perf_counter()
        response = self._registry.run(loaded, method, req, *extra)
        if not isinstance(response, PredictionResponse):
            raise ModelExecutionError(f"Model {loaded.meta.name} trả về kiểu {type(response).__name__}, "
                                      "cần PredictionResponse")
        returned = {r.regionCode for r in response.results}
        missing = [c for c in region_codes if c not in returned]
        if missing:
            raise ModelExecutionError(f"Model {loaded.meta.name} thiếu kết quả cho vùng: {', '.join(missing)}")
        # Id trả về luôn là id bản ghi ai_model_versions của model đã chạy.
        response = response.model_copy(update={"modelVersionId": loaded.meta.id})
        log.info("Suy luận xong", extra={
            "method": method, "modelId": loaded.meta.id, "sessionId": req.sessionId, "regions": len(region_codes),
            "hours": req.hours, "durationMs": round((time.perf_counter() - started) * 1000, 1)})
        return response
