"""Pipeline huấn luyện WeatherTwin-Net (emulator lưới ERA5 khu vực Việt Nam, bước 6 giờ).

Chạy từ thư mục ai-training/:  python -m training.train --config configs/smoke.yaml
Xem ai-training/README.md để biết bài toán và đủ các bước tải dữ liệu -> train -> export -> đăng ký.
"""
import sys as _sys
from pathlib import Path as _Path

# ai-engine/ nằm cạnh (models_impl, app dùng chung): thêm vào sys.path ngay khi import gói, trước mọi module con, để
# `python -m training.<lệnh>` chạy được dù module con import models_impl trước training.common.
_ENGINE_ROOT = str(_Path(__file__).resolve().parents[2] / "ai-engine")
if _ENGINE_ROOT not in _sys.path:
    _sys.path.append(_ENGINE_ROOT)

# Console Windows mặc định cp1252: chuyển sang UTF-8 ngay khi import để cả --help / lỗi tham số (in trước setup_logging)
# hiển thị được tiếng Việt.
for _stream in (_sys.stdout, _sys.stderr):
    try:
        _stream.reconfigure(encoding="utf-8", errors="replace")  # type: ignore[union-attr]
    except (AttributeError, ValueError):
        pass
