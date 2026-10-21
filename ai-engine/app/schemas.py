"""Schema request / response của ai-engine (hợp đồng 2.3, dùng chung với simulation-service).

Tên chỉ số trùng WeatherMetrics của service2: temp (°C), humidity (%), precipitation (mm/h), windSpeed (m/s),
pressure (hPa, mực biển), cloudCover (%). Tham số điều chỉnh: temperature, humidity, pressure, cloudCover là DELTA
(cộng thêm, cùng đơn vị chỉ số); precipitation, windSpeed là PERCENT (nhân 1 + p/100).
Thời điểm là ISO-8601; thời điểm không kèm múi giờ được hiểu là UTC, phản hồi luôn trả UTC dạng ...Z.
"""

from __future__ import annotations

import math
from datetime import datetime, timedelta, timezone
from typing import Optional

from pydantic import BaseModel, ConfigDict, Field, field_validator

# Thứ tự chuẩn của 6 chỉ số trong request / response.
METRIC_KEYS: tuple[str, ...] = ("temp", "humidity", "precipitation", "windSpeed", "pressure", "cloudCover")

# Tham số điều chỉnh -> chỉ số tương ứng.
ADJUSTMENT_TO_METRIC: dict[str, str] = {
    "temperature": "temp",
    "humidity": "humidity",
    "precipitation": "precipitation",
    "windSpeed": "windSpeed",
    "pressure": "pressure",
    "cloudCover": "cloudCover",
}
# Tham số kiểu phần trăm (còn lại là cộng thêm).
PERCENT_ADJUSTMENTS: frozenset[str] = frozenset({"precipitation", "windSpeed"})

# Mục đích model (khớp enum purpose của ai_model_versions).
PURPOSE_FORECAST = "FORECAST"
PURPOSE_SIMULATION = "SIMULATION"
PURPOSE_NOWCAST = "NOWCAST"


def to_utc(value: datetime) -> datetime:
    """Chuẩn hóa về UTC có múi giờ (thời điểm không múi giờ coi là UTC)."""
    if value.tzinfo is None:
        return value.replace(tzinfo=timezone.utc)
    return value.astimezone(timezone.utc)


class _Base(BaseModel):
    # Bỏ qua trường thừa để phía Java thêm trường mới không làm hỏng request.
    model_config = ConfigDict(extra="ignore", populate_by_name=True)


class HourMetrics(_Base):
    """Bộ 6 chỉ số của một mốc giờ; thiếu số liệu = null."""

    time: datetime
    temp: Optional[float] = None
    humidity: Optional[float] = None
    precipitation: Optional[float] = None
    windSpeed: Optional[float] = None
    pressure: Optional[float] = None
    cloudCover: Optional[float] = None

    @field_validator("time")
    @classmethod
    def _utc(cls, value: datetime) -> datetime:
        return to_utc(value)

    @field_validator(*METRIC_KEYS)
    @classmethod
    def _finite(cls, value: Optional[float]) -> Optional[float]:
        # NaN / vô cực (vd. model trả về) đổi thành null để JSON hợp lệ.
        if value is None or not math.isfinite(value):
            return None
        return value

    def metric(self, key: str) -> Optional[float]:
        return getattr(self, key)


class AdjustmentParams(_Base):
    """Giá trị điều chỉnh; null / thiếu = không điều chỉnh."""

    temperature: Optional[float] = None
    humidity: Optional[float] = None
    precipitation: Optional[float] = Field(default=None, ge=-100)
    windSpeed: Optional[float] = Field(default=None, ge=-100)
    pressure: Optional[float] = None
    cloudCover: Optional[float] = None

    def as_dict(self) -> dict[str, float]:
        """Các tham số khác null."""
        return {k: v for k, v in self.model_dump().items() if v is not None}


class AreaAdjustment(_Base):
    """Điều chỉnh riêng cho một nhóm vùng: tham số có giá trị ở đây THAY THẾ tham số global cùng tên cho các vùng đó."""

    regionCodes: list[str] = Field(min_length=1)
    params: AdjustmentParams = Field(default_factory=AdjustmentParams)


class Adjustments(_Base):
    global_: AdjustmentParams = Field(default_factory=AdjustmentParams, alias="global")
    areas: list[AreaAdjustment] = Field(default_factory=list)

    def for_region(self, region_code: str) -> dict[str, float]:
        """Tham số hiệu lực của một vùng: global, rồi lần lượt ghi đè bởi các area chứa vùng đó (area sau thắng)."""
        effective = self.global_.as_dict()
        for area in self.areas:
            if region_code in area.regionCodes:
                effective.update(area.params.as_dict())
        return effective


class SimulateRegion(_Base):
    regionCode: str = Field(min_length=1)
    lat: float = Field(ge=-90, le=90)
    lon: float = Field(ge=-180, le=180)
    baseline: list[HourMetrics] = Field(default_factory=list)


class SimulateRequest(_Base):
    sessionId: Optional[str] = None
    modelVersionId: Optional[str] = None
    start: datetime
    hours: int = Field(ge=1)
    stepHours: int = Field(default=1, ge=1, le=24)
    regions: list[SimulateRegion] = Field(min_length=1)
    adjustments: Adjustments = Field(default_factory=Adjustments)

    @field_validator("start")
    @classmethod
    def _utc(cls, value: datetime) -> datetime:
        return to_utc(value)


class ForecastRegion(_Base):
    regionCode: str = Field(min_length=1)
    lat: float = Field(ge=-90, le=90)
    lon: float = Field(ge=-180, le=180)
    # Quan trắc gần nhất (thường 48 giờ trước start), theo giờ.
    history: list[HourMetrics] = Field(default_factory=list)


class ForecastRequest(_Base):
    modelVersionId: Optional[str] = None
    start: datetime
    hours: int = Field(ge=1)
    stepHours: int = Field(default=1, ge=1, le=24)
    regions: list[ForecastRegion] = Field(min_length=1)

    @field_validator("start")
    @classmethod
    def _utc(cls, value: datetime) -> datetime:
        return to_utc(value)


class RegionResult(_Base):
    regionCode: str
    hours: list[HourMetrics]


class PredictionResponse(_Base):
    """Phản hồi chung của /v1/simulate và /v1/forecast."""

    modelVersionId: str
    results: list[RegionResult]


class LoadedModelInfo(_Base):
    id: str
    name: str
    version: str
    purpose: str


class FailedModelInfo(_Base):
    id: str
    name: Optional[str] = None
    version: Optional[str] = None
    purpose: Optional[str] = None
    error: str


class HealthResponse(_Base):
    status: str
    version: str
    loadedModels: list[LoadedModelInfo]
    # Trường bổ sung (ngoài hợp đồng tối thiểu): model nạp lỗi, lần nạp gần nhất, Mongo có kết nối được không.
    failedModels: list[FailedModelInfo] = Field(default_factory=list)
    lastReloadAt: Optional[datetime] = None
    mongoReachable: Optional[bool] = None


def output_times(start: datetime, hours: int, step_hours: int) -> list[datetime]:
    """Các mốc kết quả: start, start + step, ... (< start + hours)."""
    start = to_utc(start)
    return [start + timedelta(hours=h) for h in range(0, hours, step_hours)]
