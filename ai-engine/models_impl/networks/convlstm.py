"""ConvLSTM (Shi et al. 2015) cho emulator lưới: mạng hồi quy có trí nhớ theo thời gian, phép nhân ma trận của LSTM thay
bằng tích chập để giữ cấu trúc không gian.

Nhận cùng đầu vào như các mạng khác ([state(t) | state(t-6h) | static | thời gian], xem emulator_core.EmulatorStepper),
tách thành chuỗi 2 khung theo thời gian [state(t-6h) | static | thời gian] -> [state(t) | static | thời gian], cho qua các
tầng ConvLSTM (ở độ phân giải / downsample để tiết kiệm bộ nhớ), rồi giải mã trạng thái ẩn cuối ra phần dư 6 giờ
(B, out_channels, H, W). Lớp cuối khởi tạo 0 (= persistence).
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


class ConvLSTMCell(nn.Module):
    def __init__(self, in_channels: int, hidden_channels: int, kernel_size: int = 3) -> None:
        super().__init__()
        self.hidden = hidden_channels
        self.gates = nn.Conv2d(in_channels + hidden_channels, 4 * hidden_channels, kernel_size,
                               padding=kernel_size // 2)

    def forward(self, x: torch.Tensor, h: torch.Tensor, c: torch.Tensor) -> tuple[torch.Tensor, torch.Tensor]:
        i, f, o, g = torch.chunk(self.gates(torch.cat([x, h], dim=1)), 4, dim=1)
        c = torch.sigmoid(f) * c + torch.sigmoid(i) * torch.tanh(g)
        h = torch.sigmoid(o) * torch.tanh(c)
        return h, c


class ConvLSTMNet(nn.Module):
    def __init__(self, in_channels: int, out_channels: int, hidden_channels: int = 64, layers: int = 2,
                 kernel_size: int = 3, downsample: int = 2, dropout: float = 0.0) -> None:
        super().__init__()
        self.state_channels = out_channels
        extra = in_channels - 2 * out_channels
        if extra < 0:
            raise ValueError("in_channels phải >= 2 * out_channels (state(t) và state(t-6h))")
        frame_channels = out_channels + extra
        self.downsample = downsample
        self.encode = nn.Sequential(
            nn.Conv2d(frame_channels, hidden_channels, 3, stride=downsample, padding=1),
            nn.GroupNorm(_groups(hidden_channels), hidden_channels), nn.SiLU())
        self.cells = nn.ModuleList([ConvLSTMCell(hidden_channels, hidden_channels, kernel_size) for _ in range(layers)])
        self.drop = nn.Dropout2d(dropout) if dropout > 0 else nn.Identity()
        self.decode = nn.Sequential(
            nn.Conv2d(hidden_channels + frame_channels, hidden_channels, 3, padding=1),
            nn.GroupNorm(_groups(hidden_channels), hidden_channels), nn.SiLU())
        self.head = nn.Conv2d(hidden_channels, out_channels, 1)
        nn.init.zeros_(self.head.weight)
        nn.init.zeros_(self.head.bias)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        c = self.state_channels
        curr, prev, extra = x[:, :c], x[:, c:2 * c], x[:, 2 * c:]
        frames = [torch.cat([prev, extra], dim=1), torch.cat([curr, extra], dim=1)]
        states: list[tuple[torch.Tensor, torch.Tensor]] = []
        z = None
        for frame in frames:
            z = self.encode(frame)
            if not states:
                zeros = torch.zeros(z.shape[0], self.cells[0].hidden, z.shape[2], z.shape[3], device=z.device,
                                    dtype=z.dtype)
                states = [(zeros, zeros) for _ in self.cells]
            for k, cell in enumerate(self.cells):
                h, cs = cell(z, *states[k])
                states[k] = (h, cs)
                z = self.drop(h)
        y = F.interpolate(z, size=x.shape[-2:], mode="bilinear", align_corners=False)
        return self.head(self.decode(torch.cat([y, frames[-1]], dim=1)))
