"""U-Net + attention ở tầng đáy (lai CNN + Transformer).

Giữ nguyên U-Net (tích chập bắt tương tác cục bộ, nối tắt giữ chi tiết) và chèn vài khối Transformer encoder vào tầng nhỏ
nhất (lưới / 2^depth, vd. 18x21 ô với miền 141x161): mỗi ô "chú ý" được tới mọi ô khác của cả miền -> bắt tương tác ở xa
(gió mùa, rãnh áp) với chi phí thấp vì số vị trí ở tầng đáy ít. Vị trí mã hóa bằng sin/cos 2 chiều nên chạy được với kích
thước lưới bất kỳ. Cùng giao diện vào / ra với UNet.
"""

from __future__ import annotations

import math

import torch
from torch import nn

from models_impl.networks.unet import UNet


def sincos_position_2d(h: int, w: int, dim: int, device: torch.device, dtype: torch.dtype) -> torch.Tensor:
    """(h*w, dim) mã hóa vị trí sin/cos theo hàng và cột (dim chia hết cho 4)."""
    quarter = dim // 4
    freq = torch.exp(torch.arange(quarter, device=device, dtype=torch.float32) * (-math.log(10000.0) / max(quarter, 1)))
    ys = torch.arange(h, device=device, dtype=torch.float32)[:, None] * freq[None, :]
    xs = torch.arange(w, device=device, dtype=torch.float32)[:, None] * freq[None, :]
    pos_y = torch.cat([ys.sin(), ys.cos()], dim=1)[:, None, :].expand(h, w, 2 * quarter)
    pos_x = torch.cat([xs.sin(), xs.cos()], dim=1)[None, :, :].expand(h, w, 2 * quarter)
    return torch.cat([pos_y, pos_x], dim=2).reshape(h * w, 4 * quarter).to(dtype)


class BottleneckTransformer(nn.Module):
    """Các khối Transformer encoder (pre-norm) trên lưới đặc trưng (B, C, H, W) của tầng đáy."""

    def __init__(self, channels: int, blocks: int, heads: int, dropout: float = 0.0, mlp_ratio: float = 2.0) -> None:
        super().__init__()
        if channels % heads or channels % 4:
            raise ValueError(f"Số kênh tầng đáy ({channels}) phải chia hết cho attn_heads ({heads}) và cho 4")
        layer = nn.TransformerEncoderLayer(d_model=channels, nhead=heads, dim_feedforward=int(channels * mlp_ratio),
                                           dropout=dropout, activation="gelu", batch_first=True, norm_first=True)
        self.encoder = nn.TransformerEncoder(layer, num_layers=blocks, enable_nested_tensor=False)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        b, c, h, w = x.shape
        tokens = x.flatten(2).transpose(1, 2) + sincos_position_2d(h, w, c, x.device, x.dtype)
        # Chỉ cộng phần Transformer thay đổi (không giữ mã hóa vị trí trong đặc trưng đưa sang nhánh giải mã).
        delta = self.encoder(tokens) - tokens
        return x + delta.transpose(1, 2).reshape(b, c, h, w)


class UNetAttention(UNet):
    def __init__(self, in_channels: int, out_channels: int, base_channels: int = 32, depth: int = 3,
                 dropout: float = 0.0, attn_blocks: int = 2, attn_heads: int = 4) -> None:
        super().__init__(in_channels, out_channels, base_channels=base_channels, depth=depth, dropout=dropout)
        self.bottleneck = BottleneckTransformer(base_channels * (2 ** depth), attn_blocks, attn_heads, dropout)
