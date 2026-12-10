"""Giao diện plugin model của ai-engine.

Mỗi model triển khai là một thư mục artifact (artifactPath của ai_model_versions) chứa manifest model.json:

    {
      "entrypoint": "package.module:ClassName",   # lớp con WeatherModel (trong thư mục artifact hoặc ai-engine/models_impl)
      "purpose": "SIMULATION" | ["SIMULATION"],
      "inputs": [...], "outputs": [...],          # mô tả (tùy model)
      "normalization": "stats.json", "weights": "model.pt", ...
    }

Registry tạo instance (constructor không tham số), gọi load(artifact_dir, meta) một lần, sau đó gọi simulate
(mỗi lần một request trên cùng instance, registry khóa tuần tự). Model ném RequestInvalidError khi request không phù hợp
với model (vd. tọa độ ngoài lưới), ModelExecutionError khi chạy lỗi.
"""

from __future__ import annotations

from abc import ABC, abstractmethod
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

from app.events import EventState
from app.schemas import PredictionResponse, SimulateRequest


@dataclass(frozen=True)
class ModelMeta:
    """Thông tin model lấy từ bản ghi ai_model_versions + manifest."""

    id: str
    name: str
    version: str
    purpose: str
    status: str
    artifact_dir: Path
    manifest: dict[str, Any] = field(default_factory=dict)
    # Thiết bị suy luận cấu hình cho engine (cpu | cuda | cuda:<n> | auto).
    device: str = "cpu"


class WeatherModel(ABC):
    """Lớp cơ sở của mọi model AI phục vụ qua ai-engine."""

    #: Mục đích của bản ghi ai_model_versions (registry gán sau khi load).
    purpose: str = ""

    @abstractmethod
    def load(self, artifact_dir: Path, meta: ModelMeta) -> None:
        """Nạp trọng số / thống kê chuẩn hóa từ thư mục artifact. Ném exception nếu artifact hỏng."""

    def simulate(self, req: SimulateRequest) -> PredictionResponse:
        """Mô phỏng kịch bản what-if: baseline của từng vùng + điều chỉnh -> chỉ số dự đoán theo giờ."""
        raise NotImplementedError(f"{type(self).__name__} không hỗ trợ mô phỏng")

    def simulate_event(self, req: SimulateRequest, event: EventState) -> PredictionResponse:
        """Mô phỏng trên một đợt thời tiết có thật (req.event.strength), kèm bản model tự tái hiện đợt đó (replay)."""
        raise NotImplementedError(f"{type(self).__name__} không hỗ trợ mô phỏng theo đợt thời tiết")

    def close(self) -> None:
        """Giải phóng tài nguyên khi model bị gỡ (mặc định không làm gì)."""
