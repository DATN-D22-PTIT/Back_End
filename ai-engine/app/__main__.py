"""`python -m app`: chạy uvicorn với host / port / log của Settings."""

from __future__ import annotations

import uvicorn

from app.config import get_settings
from app.logging_config import configure_logging


def main() -> None:
    settings = get_settings()
    configure_logging(settings.log_level, settings.log_format)
    uvicorn.run("app.main:app", host=settings.host, port=settings.port, log_config=None,
                log_level=settings.log_level.lower(), proxy_headers=False)


if __name__ == "__main__":
    main()
