"""Plugin CHỈ DÙNG TRONG TEST (không đăng ký / đóng gói cho engine thật): nạp qua sys.path bằng entrypoint
"tests.dummy_plugins:<Class>"."""

from __future__ import annotations

from pathlib import Path

from app.models.base import ModelMeta, WeatherModel
from app.schemas import ForecastRequest, HourMetrics, PredictionResponse, RegionResult


class PersistenceForecastModel(WeatherModel):
    """Dự báo = giá trị quan trắc cuối cùng của từng vùng (chỉ để test đường đi request -> plugin -> response)."""

    def load(self, artifact_dir: Path, meta: ModelMeta) -> None:
        self.loaded_from = artifact_dir

    def forecast(self, req: ForecastRequest) -> PredictionResponse:
        from app.schemas import output_times

        results = []
        for region in req.regions:
            last = sorted(region.history, key=lambda h: h.time)[-1]
            values = last.model_dump(exclude={"time"})
            results.append(RegionResult(regionCode=region.regionCode,
                                        hours=[HourMetrics(time=t, **values)
                                               for t in output_times(req.start, req.hours, req.stepHours)]))
        return PredictionResponse(modelVersionId="", results=results)


class ExplodingModel(WeatherModel):
    """Chạy luôn lỗi (test 500 model.failed)."""

    def load(self, artifact_dir: Path, meta: ModelMeta) -> None:
        pass

    def simulate(self, req):
        raise RuntimeError("boom")
