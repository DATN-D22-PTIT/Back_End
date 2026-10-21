"""Lỗi nghiệp vụ của ai-engine và cách trả về HTTP: thân lỗi luôn là {"code", "message"} (+ "errors" khi có)."""

from __future__ import annotations

import logging

from fastapi import FastAPI, Request
from fastapi.encoders import jsonable_encoder
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse

log = logging.getLogger(__name__)

# Mã lỗi trả về (simulation-service ánh xạ sang thông điệp i18n của nó).
CODE_MODEL_UNAVAILABLE = "model.unavailable"
CODE_REQUEST_INVALID = "request.invalid"
CODE_MODEL_FAILED = "model.failed"
CODE_UNAUTHORIZED = "auth.unauthorized"
CODE_INTERNAL = "internal.error"


class EngineError(Exception):
    """Lỗi có mã + HTTP status, được handler chuyển thành JSON {"code", "message"}."""

    status_code = 500
    code = CODE_INTERNAL

    def __init__(self, message: str, *, errors: list | None = None) -> None:
        super().__init__(message)
        self.message = message
        self.errors = errors


class ModelUnavailableError(EngineError):
    """Không có model nào được nạp cho mục đích / id yêu cầu (HTTP 503)."""

    status_code = 503
    code = CODE_MODEL_UNAVAILABLE


class RequestInvalidError(EngineError):
    """Request đúng cú pháp nhưng sai ngữ nghĩa (vượt giới hạn, tọa độ ngoài lưới...) (HTTP 400)."""

    status_code = 400
    code = CODE_REQUEST_INVALID


class ModelExecutionError(EngineError):
    """Model nạp được nhưng chạy lỗi (HTTP 500)."""

    status_code = 500
    code = CODE_MODEL_FAILED


class UnauthorizedError(EngineError):
    """Thiếu / sai X-Api-Key khi AI_ENGINE_API_KEY được đặt (HTTP 401)."""

    status_code = 401
    code = CODE_UNAUTHORIZED


def _body(code: str, message: str, errors: list | None = None) -> dict:
    body: dict = {"code": code, "message": message}
    if errors:
        body["errors"] = errors
    return body


def install_error_handlers(app: FastAPI) -> None:
    """Đăng ký handler cho EngineError, lỗi validate của FastAPI (422) và lỗi không lường trước (500)."""

    @app.exception_handler(EngineError)
    async def _engine_error(_: Request, exc: EngineError) -> JSONResponse:
        if exc.status_code >= 500 and not isinstance(exc, ModelUnavailableError):
            log.error("Lỗi engine: %s", exc.message)
        return JSONResponse(status_code=exc.status_code, content=_body(exc.code, exc.message, exc.errors))

    @app.exception_handler(RequestValidationError)
    async def _validation_error(_: Request, exc: RequestValidationError) -> JSONResponse:
        # Giữ status 422 mặc định của FastAPI, thêm code để phía Java đọc thống nhất; "detail" giữ dạng chuẩn FastAPI.
        detail = jsonable_encoder(exc.errors())
        body = _body(CODE_REQUEST_INVALID, "Request không hợp lệ")
        body["detail"] = detail
        return JSONResponse(status_code=422, content=body)

    @app.exception_handler(Exception)
    async def _unexpected(_: Request, exc: Exception) -> JSONResponse:
        log.exception("Lỗi không lường trước: %s", exc)
        return JSONResponse(status_code=500, content=_body(CODE_INTERNAL, "Lỗi nội bộ ai-engine"))
