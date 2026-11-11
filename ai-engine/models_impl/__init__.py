"""Cài đặt model tham chiếu cho ai-engine (được manifest model.json trỏ tới qua entrypoint).

Chỉ có UNetEmulator - lớp nạp artifact do ai-training (training/export.py) xuất. Không có model mẫu / baseline nào
được đăng ký sẵn. networks/: kiến trúc mạng dùng chung (ai-training huấn luyện, UNetEmulator dựng lại khi nạp state_dict).
"""
