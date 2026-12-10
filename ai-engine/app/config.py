"""Cấu hình ai-engine: đọc từ biến môi trường (tiền tố AI_ENGINE_) hoặc file .env cạnh thư mục ai-engine.

Riêng chuỗi kết nối Mongo dùng chung biến WEATHER_MONGODB_URI với các service Java (AI_ENGINE_MONGODB_URI cũng được).
"""

from __future__ import annotations

from functools import lru_cache
from pathlib import Path

from pydantic import AliasChoices, Field, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

# Thư mục gốc ai-engine/ (chứa app/, models_impl/; code huấn luyện ở ai-training/ bên cạnh).
ENGINE_ROOT = Path(__file__).resolve().parent.parent


class Settings(BaseSettings):
    """Mọi tham số chỉnh được của ai-engine (giá trị mặc định dùng cho máy dev)."""

    model_config = SettingsConfigDict(
        env_prefix="AI_ENGINE_",
        env_file=str(ENGINE_ROOT / ".env"),
        env_file_encoding="utf-8",
        extra="ignore",
        populate_by_name=True,
    )

    # Mặc định chỉ nghe trên máy local: engine không có xác thực người dùng, chỉ service nội bộ gọi.
    host: str = "127.0.0.1"
    port: int = 8090

    mongodb_uri: str = Field(
        default="mongodb://localhost:27017/weather_db",
        validation_alias=AliasChoices("WEATHER_MONGODB_URI", "AI_ENGINE_MONGODB_URI", "mongodb_uri"),
    )
    # DB dùng khi URI không ghi tên DB.
    mongodb_default_db: str = "weather_db"
    mongo_timeout_ms: int = Field(default=3000, ge=100)

    # Chu kỳ tự nạp lại model từ ai_model_versions (giây); 0 = chỉ nạp lúc khởi động và khi gọi /v1/models/reload.
    reload_interval_seconds: int = Field(default=300, ge=0)
    # Trạng thái model được nạp, phân tách bằng dấu phẩy; thêm TESTING (vd. "DEPLOYED,TESTING") để thử model trước khi
    # triển khai (simulation-service chỉ coi model là sẵn sàng khi id của nó nằm trong loadedModels).
    load_statuses: str = "DEPLOYED"
    # artifactPath tương đối được tính từ thư mục này.
    artifacts_root: Path = ENGINE_ROOT / "artifacts"
    # Các đợt thời tiết có thật cho mô phỏng (ai-training/training/build_events.py).
    events_dir: Path = ENGINE_ROOT / "artifacts" / "events"
    # Thiết bị suy luận cho model PyTorch: cpu | cuda | auto.
    device: str = "cpu"

    # Giới hạn request (chặn request quá lớn làm treo engine).
    max_hours: int = Field(default=168, ge=1)
    max_regions: int = Field(default=500, ge=1)
    max_series_points: int = Field(default=2000, ge=1)

    # Khóa tùy chọn: khi đặt, mọi endpoint trừ /health yêu cầu header X-Api-Key bằng giá trị này.
    api_key: str | None = None

    log_level: str = "INFO"
    # json (một dòng JSON / sự kiện) hoặc text.
    log_format: str = "json"

    @property
    def statuses_to_load(self) -> list[str]:
        """load_statuses dạng danh sách (viết hoa, bỏ khoảng trắng)."""
        return [part.strip().upper() for part in self.load_statuses.split(",") if part.strip()]

    @field_validator("device")
    @classmethod
    def _check_device(cls, value: str) -> str:
        value = value.strip().lower()
        if value not in {"cpu", "cuda", "auto"} and not value.startswith("cuda:"):
            raise ValueError("device phải là cpu, cuda, cuda:<n> hoặc auto")
        return value


@lru_cache
def get_settings() -> Settings:
    """Settings dùng chung trong tiến trình (test tạo Settings riêng và truyền vào create_app)."""
    return Settings()
