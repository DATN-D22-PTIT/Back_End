"""U-Net gọn cho emulator lưới (baseline của WeatherTwin-Net; ConvLSTM / Swin U-Net sẽ thay sau, cùng giao diện).

Đầu vào (B, in_channels, H, W): [state(t) | state(t-6h) | static | đặc trưng thời gian] đã chuẩn hóa.
Đầu ra (B, out_channels, H, W): phần dư 6 giờ đã chuẩn hóa. Lớp cuối khởi tạo 0 nên lúc đầu mạng = persistence.
H, W bất kỳ: tự đệm (replicate) lên bội số 2^depth rồi cắt lại. Viết để torch.jit.trace được (export TorchScript).
"""

from __future__ import annotations

import torch
import torch.nn.functional as F
from torch import nn


def _groups(channels: int) -> int:
    for g in (8, 4, 2, 1):
        if channels % g == 0:
            return g
    return 1


class ConvBlock(nn.Module):
    """(Conv3x3 -> GroupNorm -> SiLU) x 2 + nhánh tắt."""

    def __init__(self, in_ch: int, out_ch: int, dropout: float = 0.0) -> None:
        super().__init__()
        self.body = nn.Sequential(
            nn.Conv2d(in_ch, out_ch, 3, padding=1, bias=False),
            nn.GroupNorm(_groups(out_ch), out_ch),
            nn.SiLU(),
            nn.Dropout2d(dropout) if dropout > 0 else nn.Identity(),
            nn.Conv2d(out_ch, out_ch, 3, padding=1, bias=False),
            nn.GroupNorm(_groups(out_ch), out_ch),
            nn.SiLU(),
        )
        self.skip = nn.Conv2d(in_ch, out_ch, 1) if in_ch != out_ch else nn.Identity()

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        return self.body(x) + self.skip(x)


class UNet(nn.Module):
    def __init__(self, in_channels: int, out_channels: int, base_channels: int = 32, depth: int = 3,
                 dropout: float = 0.0) -> None:
        super().__init__()
        self.depth = depth
        widths = [base_channels * (2 ** i) for i in range(depth + 1)]
        self.stem = ConvBlock(in_channels, widths[0], dropout)
        self.down = nn.ModuleList([nn.Conv2d(widths[i], widths[i], 3, stride=2, padding=1) for i in range(depth)])
        self.enc = nn.ModuleList([ConvBlock(widths[i], widths[i + 1], dropout) for i in range(depth)])
        self.up = nn.ModuleList([nn.Conv2d(widths[i + 1], widths[i], 1) for i in reversed(range(depth))])
        self.dec = nn.ModuleList([ConvBlock(widths[i] * 2, widths[i], dropout) for i in reversed(range(depth))])
        # Khối xử lý ở tầng đáy (U-Net thuần: không làm gì, không có tham số; UNetAttention thay bằng Transformer).
        self.bottleneck: nn.Module = nn.Identity()
        self.head = nn.Conv2d(widths[0], out_channels, 1)
        nn.init.zeros_(self.head.weight)
        nn.init.zeros_(self.head.bias)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        h, w = x.shape[-2], x.shape[-1]
        mult = 2 ** self.depth
        pad_h = (mult - h % mult) % mult
        pad_w = (mult - w % mult) % mult
        x = F.pad(x, (0, pad_w, 0, pad_h), mode="replicate")
        skips = []
        y = self.stem(x)
        for down, enc in zip(self.down, self.enc):
            skips.append(y)
            y = enc(down(y))
        y = self.bottleneck(y)
        for up, dec in zip(self.up, self.dec):
            skip = skips.pop()
            y = F.interpolate(y, size=skip.shape[-2:], mode="bilinear", align_corners=False)
            y = dec(torch.cat([up(y), skip], dim=1))
        return self.head(y)[..., :h, :w]


def count_parameters(model: nn.Module) -> int:
    return sum(p.numel() for p in model.parameters() if p.requires_grad)
