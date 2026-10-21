"""Logging có cấu trúc: mỗi sự kiện một dòng JSON (hoặc dạng text khi chạy tay), gồm cả log của uvicorn."""

from __future__ import annotations

import json
import logging
import sys
from datetime import datetime, timezone

# Thuộc tính chuẩn của LogRecord, không đưa vào phần "extra" của dòng JSON.
_STANDARD_ATTRS = set(vars(logging.LogRecord("", 0, "", 0, "", (), None))) | {"message", "asctime", "taskName",
                                                                              "color_message"}


class JsonFormatter(logging.Formatter):
    """Định dạng một dòng JSON: ts, level, logger, msg + các trường truyền qua extra={...}."""

    def format(self, record: logging.LogRecord) -> str:
        payload: dict[str, object] = {
            "ts": datetime.fromtimestamp(record.created, tz=timezone.utc).isoformat(timespec="milliseconds"),
            "level": record.levelname,
            "logger": record.name,
            "msg": record.getMessage(),
        }
        for key, value in vars(record).items():
            if key not in _STANDARD_ATTRS and not key.startswith("_"):
                payload[key] = value
        if record.exc_info:
            payload["exc"] = self.formatException(record.exc_info)
        return json.dumps(payload, ensure_ascii=False, default=str)


class TextFormatter(logging.Formatter):
    """Dạng text dễ đọc, vẫn in các trường extra ở cuối dòng."""

    def __init__(self) -> None:
        super().__init__("%(asctime)s %(levelname)-5s %(name)s - %(message)s")

    def format(self, record: logging.LogRecord) -> str:
        base = super().format(record)
        extras = {k: v for k, v in vars(record).items() if k not in _STANDARD_ATTRS and not k.startswith("_")}
        return f"{base} {extras}" if extras else base


def configure_logging(level: str = "INFO", fmt: str = "json") -> None:
    """Gắn một handler stdout cho root logger và cho uvicorn (bỏ handler mặc định của uvicorn)."""
    try:
        # Console Windows mặc định cp1252: in tiếng Việt bằng UTF-8.
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")  # type: ignore[union-attr]
    except (AttributeError, ValueError):
        pass
    handler = logging.StreamHandler(sys.stdout)
    handler.setFormatter(JsonFormatter() if fmt.lower() == "json" else TextFormatter())
    root = logging.getLogger()
    root.handlers[:] = [handler]
    root.setLevel(level.upper())
    for name in ("uvicorn", "uvicorn.error", "uvicorn.access"):
        lg = logging.getLogger(name)
        lg.handlers[:] = []
        lg.propagate = True
    # Log truy cập của uvicorn trùng với middleware ghi log request của app.
    logging.getLogger("uvicorn.access").setLevel(logging.WARNING)
    logging.getLogger("pymongo").setLevel(logging.WARNING)
