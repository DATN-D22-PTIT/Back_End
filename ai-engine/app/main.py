"""Khởi tạo ứng dụng FastAPI: nạp model lúc khởi động, nạp lại định kỳ, log mỗi request một dòng.

Chạy: `python -m app` (đọc AI_ENGINE_HOST / AI_ENGINE_PORT) hoặc `uvicorn app.main:app --port 8090`.
"""

from __future__ import annotations

import asyncio
import contextlib
import logging
import time
import uuid
from contextlib import asynccontextmanager
from typing import AsyncIterator, Optional

from fastapi import FastAPI, Request
from fastapi.concurrency import run_in_threadpool

from app import __version__
from app.api.routes import router
from app.config import Settings, get_settings
from app.errors import install_error_handlers
from app.inference import InferenceService
from app.logging_config import configure_logging
from app.registry import ModelRegistry

log = logging.getLogger("app")
REQUEST_ID_HEADER = "X-Request-Id"


async def _periodic_reload(registry: ModelRegistry, interval: int) -> None:
    while True:
        await asyncio.sleep(interval)
        try:
            await run_in_threadpool(registry.reload)
        except Exception:  # noqa: BLE001 - vòng nạp lại không được chết
            log.exception("Nạp lại model định kỳ lỗi")


def create_app(settings: Optional[Settings] = None, registry: Optional[ModelRegistry] = None) -> FastAPI:
    """Tạo app; test truyền Settings / registry riêng (vd. Mongo DB tạm)."""
    settings = settings or get_settings()
    registry = registry or ModelRegistry(settings)

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        await run_in_threadpool(registry.reload)
        task = None
        if settings.reload_interval_seconds > 0:
            task = asyncio.create_task(_periodic_reload(registry, settings.reload_interval_seconds))
        log.info("ai-engine sẵn sàng", extra={"version": __version__, "port": settings.port,
                                              "loadedModels": len(registry.loaded())})
        try:
            yield
        finally:
            if task is not None:
                task.cancel()
                with contextlib.suppress(asyncio.CancelledError):
                    await task
            await run_in_threadpool(registry.close)

    app = FastAPI(title="WeatherTwin ai-engine", version=__version__, lifespan=lifespan)
    app.state.settings = settings
    app.state.registry = registry
    app.state.inference = InferenceService(settings, registry)
    install_error_handlers(app)
    app.include_router(router)

    @app.middleware("http")
    async def access_log(request: Request, call_next):
        request_id = request.headers.get(REQUEST_ID_HEADER) or uuid.uuid4().hex[:16]
        started = time.perf_counter()
        response = await call_next(request)
        response.headers[REQUEST_ID_HEADER] = request_id
        if request.url.path != "/health":
            log.info("request", extra={"requestId": request_id, "method": request.method, "path": request.url.path,
                                       "status": response.status_code,
                                       "durationMs": round((time.perf_counter() - started) * 1000, 1)})
        return response

    return app


def _default_app() -> FastAPI:
    settings = get_settings()
    configure_logging(settings.log_level, settings.log_format)
    return create_app(settings)


# Dùng cho `uvicorn app.main:app`; import module không tự kết nối Mongo (chỉ khi lifespan chạy).
app = _default_app()
