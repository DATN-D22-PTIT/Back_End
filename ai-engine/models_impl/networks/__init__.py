"""Kiến trúc mạng của emulator lưới, dùng chung cho cả hai phía: ai-training huấn luyện, UNetEmulator dựng lại mạng
theo manifest "architecture" (vd. "models_impl.networks.unet:UNet") khi nạp artifact dạng state_dict.

Thêm kiến trúc mới (Swin U-Net, ConvLSTM...) vào đây, giữ giao diện vào/ra của U-Net (xem unet.py).
"""
