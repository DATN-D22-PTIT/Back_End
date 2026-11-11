"""Plugin CHỈ DÙNG TRONG TEST (không đăng ký / đóng gói cho engine thật): nạp qua sys.path bằng entrypoint
"tests.dummy_plugins:<Class>"."""

from __future__ import annotations

from pathlib import Path

from app.models.base import ModelMeta, WeatherModel
from app.schemas import HourMetrics, PredictionResponse, RegionResult, SimulateRequest


class BaselineModel(WeatherModel):
    """Mô phỏng = trả nguyên baseline của từng vùng (chỉ để test đường đi request -> plugin -> response)."""

    def load(self, artifact_dir: Path, meta: ModelMeta) -> None:
        self.loaded_from = artifact_dir

    def simulate(self, req: SimulateRequest) -> PredictionResponse:
        results = [RegionResult(regionCode=region.regionCode,
                                hours=[HourMetrics(**h.model_dump()) for h in sorted(region.baseline, key=lambda h: h.time)])
                   for region in req.regions]
        return PredictionResponse(modelVersionId="", results=results)


class NoSimulateModel(WeatherModel):
    """Không cài simulate (test 503 model.unavailable khi model không hỗ trợ thao tác)."""

    def load(self, artifact_dir: Path, meta: ModelMeta) -> None:
        pass


class ExplodingModel(WeatherModel):
    """Chạy luôn lỗi (test 500 model.failed)."""

    def load(self, artifact_dir: Path, meta: ModelMeta) -> None:
        pass

    def simulate(self, req):
        raise RuntimeError("boom")
