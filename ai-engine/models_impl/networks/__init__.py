"""Kiến trúc mạng của emulator lưới, dùng chung cho cả hai phía: ai-training huấn luyện, UNetEmulator dựng lại mạng
theo manifest "architecture" (vd. "models_impl.networks.unet:UNet") khi nạp artifact dạng state_dict.

Mọi kiến trúc cùng giao diện: vào (B, in_channels, H, W) = [state(t) | state(t-6h) | static | thời gian] đã chuẩn hóa,
ra phần dư 6 giờ đã chuẩn hóa (B, out_channels, H, W), H / W bất kỳ, lớp cuối khởi tạo 0 (= persistence).
Không import torch ở mức module (server chạy được khi chưa cài torch).
"""

from __future__ import annotations

import importlib
import inspect
import logging
from typing import Any, Mapping

log = logging.getLogger(__name__)

# model.type trong cấu hình huấn luyện -> lớp mạng.
NETWORKS: dict[str, str] = {
    "unet": "models_impl.networks.unet:UNet",                         # CNN
    "unet_attn": "models_impl.networks.unet_attn:UNetAttention",      # lai CNN + Transformer
    "swin_unet": "models_impl.networks.swin_unet:SwinUNet",           # Transformer
    "convlstm": "models_impl.networks.convlstm:ConvLSTMNet",          # hồi quy (RNN)
}


def network_class(entrypoint: str) -> Any:
    module_name, class_name = entrypoint.split(":")
    return getattr(importlib.import_module(module_name), class_name)


def make_architecture(model_type: str, in_channels: int, out_channels: int, options: Mapping[str, Any]) -> dict:
    """Mô tả kiến trúc lưu vào checkpoint / manifest: {type, entrypoint, kwargs}. Tham số không thuộc lớp mạng (vd. khóa
    của kiến trúc khác do cấu hình kế thừa) bị bỏ qua."""
    if model_type not in NETWORKS:
        raise ValueError(f"model.type không hợp lệ: {model_type} (chọn: {', '.join(NETWORKS)})")
    entrypoint = NETWORKS[model_type]
    accepted = set(inspect.signature(network_class(entrypoint).__init__).parameters) - {"self"}
    kwargs: dict[str, Any] = {"in_channels": int(in_channels), "out_channels": int(out_channels)}
    ignored = []
    for key, value in options.items():
        if key == "type":
            continue
        if key in accepted:
            kwargs[key] = list(value) if isinstance(value, tuple) else value
        else:
            ignored.append(key)
    if ignored:
        log.info("Bỏ qua tham số không thuộc %s: %s", model_type, ", ".join(sorted(ignored)))
    return {"type": model_type, "entrypoint": entrypoint, "kwargs": kwargs}


def build_network(arch: Mapping[str, Any]) -> Any:
    """Dựng mạng (chưa nạp trọng số) từ mô tả kiến trúc của checkpoint / manifest."""
    return network_class(str(arch["entrypoint"]))(**(arch.get("kwargs") or {}))


def count_parameters(model: Any) -> int:
    return sum(p.numel() for p in model.parameters() if p.requires_grad)
