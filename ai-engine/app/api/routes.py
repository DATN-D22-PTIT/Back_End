"""Endpoint HTTP của ai-engine (hợp đồng 2.3). Endpoint đồng bộ (def) chạy trong threadpool nên suy luận không chặn
event loop."""

from __future__ import annotations

from fastapi import APIRouter, Depends, Request
from fastapi.concurrency import run_in_threadpool

from app import __version__
from app.errors import UnauthorizedError
from app.inference import InferenceService
from app.registry import ModelRegistry
from app.schemas import HealthResponse, PredictionResponse, SimulateRequest, WeatherEventInfo

# Header khóa nội bộ (chỉ kiểm tra khi AI_ENGINE_API_KEY được đặt).
API_KEY_HEADER = "X-Api-Key"
STATUS_UP = "UP"


def _registry(request: Request) -> ModelRegistry:
    return request.app.state.registry


def _inference(request: Request) -> InferenceService:
    return request.app.state.inference


def require_api_key(request: Request) -> None:
    expected = request.app.state.settings.api_key
    if expected and request.headers.get(API_KEY_HEADER) != expected:
        raise UnauthorizedError(f"Thiếu hoặc sai header {API_KEY_HEADER}")


def health_body(registry: ModelRegistry) -> HealthResponse:
    return HealthResponse(status=STATUS_UP, version=__version__, loadedModels=registry.loaded(),
                          failedModels=registry.failed(), lastReloadAt=registry.last_reload_at,
                          mongoReachable=registry.mongo_reachable)


router = APIRouter()


@router.get("/health", response_model=HealthResponse, tags=["health"])
def health(registry: ModelRegistry = Depends(_registry)) -> HealthResponse:
    """Trạng thái engine + danh sách model đang nạp (simulation-service dùng để kiểm tra model sẵn sàng)."""
    return health_body(registry)


@router.post("/v1/models/reload", response_model=HealthResponse, tags=["models"],
             dependencies=[Depends(require_api_key)])
async def reload_models(registry: ModelRegistry = Depends(_registry)) -> HealthResponse:
    """Nạp lại mọi model DEPLOYED từ weather_db.ai_model_versions."""
    await run_in_threadpool(registry.reload)
    return health_body(registry)


@router.get("/v1/events", response_model=list[WeatherEventInfo], tags=["inference"],
            dependencies=[Depends(require_api_key)])
def events(service: InferenceService = Depends(_inference)) -> list[WeatherEventInfo]:
    """Các đợt thời tiết có thật có thể mô phỏng (event.id của /v1/simulate), mới nhất trước."""
    return service.events()


@router.post("/v1/simulate", response_model=PredictionResponse, tags=["inference"],
             dependencies=[Depends(require_api_key)])
def simulate(req: SimulateRequest, service: InferenceService = Depends(_inference)) -> PredictionResponse:
    """Mô phỏng what-if; không có model SIMULATION được nạp -> 503 model.unavailable."""
    return service.simulate(req)
