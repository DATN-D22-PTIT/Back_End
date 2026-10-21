"""Pipeline huấn luyện WeatherTwin-Net (emulator lưới ERA5 khu vực Việt Nam, bước 6 giờ).

Chạy từ thư mục ai-engine/:  python -m training.train --config training/configs/smoke.yaml
Xem ai-engine/README.md (mục "Huấn luyện") để biết đủ các bước tải dữ liệu -> train -> export -> đăng ký.
"""
import sys as _sys

# Console Windows mặc định cp1252: chuyển sang UTF-8 ngay khi import để cả --help / lỗi tham số (in trước setup_logging)
# hiển thị được tiếng Việt.
for _stream in (_sys.stdout, _sys.stderr):
    try:
        _stream.reconfigure(encoding="utf-8", errors="replace")  # type: ignore[union-attr]
    except (AttributeError, ValueError):
        pass
