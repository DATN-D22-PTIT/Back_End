"""Swin U-Net (Transformer) cho emulator lưới (theo Liu et al. 2021 - Swin Transformer, Cao et al. 2021 - Swin-Unet).

- Chia lưới thành "patch" patch_size x patch_size -> token; mỗi khối Swin tính self-attention trong cửa sổ window_size x
  window_size, khối xen kẽ dịch cửa sổ nửa ô (shifted window) để thông tin lan qua ranh giới cửa sổ; độ lệch vị trí tương
  đối học được (relative position bias).
- Hình chữ U: nhánh mã hóa gộp patch (patch merging, /2 mỗi tầng), nhánh giải mã mở rộng patch (patch expanding, x2) và
  nối tắt với tầng mã hóa cùng độ phân giải. Thêm một nhánh tích chập nông ở độ phân giải gốc để giữ chi tiết từng ô.
- Cùng giao diện vào / ra với UNet: (B, in_channels, H, W) -> phần dư 6 giờ (B, out_channels, H, W); H, W bất kỳ (tự đệm
  replicate lên bội số patch_size * window_size * 2^(số tầng - 1) rồi cắt lại); lớp cuối khởi tạo 0 (= persistence).
"""

from __future__ import annotations

from typing import Optional, Sequence

import torch
import torch.nn.functional as F
from torch import nn


def window_partition(x: torch.Tensor, ws: int) -> torch.Tensor:
    """(B, H, W, C) -> (B * số cửa sổ, ws * ws, C)."""
    b, h, w, c = x.shape
    x = x.view(b, h // ws, ws, w // ws, ws, c).permute(0, 1, 3, 2, 4, 5)
    return x.reshape(-1, ws * ws, c)


def window_reverse(windows: torch.Tensor, ws: int, h: int, w: int) -> torch.Tensor:
    """(B * số cửa sổ, ws * ws, C) -> (B, H, W, C)."""
    c = windows.shape[-1]
    b = windows.shape[0] // ((h // ws) * (w // ws))
    x = windows.view(b, h // ws, w // ws, ws, ws, c).permute(0, 1, 3, 2, 4, 5)
    return x.reshape(b, h, w, c)


def shifted_window_mask(h: int, w: int, ws: int, shift: int, device: torch.device) -> torch.Tensor:
    """Mặt nạ (số cửa sổ, ws*ws, ws*ws): -100 giữa các ô thuộc vùng khác nhau sau khi cuộn (không được chú ý lẫn nhau)."""
    region = torch.zeros(1, h, w, 1, device=device)
    label = 0
    for hs in (slice(0, -ws), slice(-ws, -shift), slice(-shift, None)):
        for wsl in (slice(0, -ws), slice(-ws, -shift), slice(-shift, None)):
            region[:, hs, wsl, :] = label
            label += 1
    windows = window_partition(region, ws).squeeze(-1)
    diff = windows.unsqueeze(1) - windows.unsqueeze(2)
    return diff.masked_fill(diff != 0, -100.0).masked_fill(diff == 0, 0.0)


class WindowAttention(nn.Module):
    def __init__(self, dim: int, heads: int, ws: int, dropout: float = 0.0) -> None:
        super().__init__()
        if dim % heads:
            raise ValueError(f"dim {dim} không chia hết cho heads {heads}")
        self.heads = heads
        self.scale = (dim // heads) ** -0.5
        self.qkv = nn.Linear(dim, dim * 3)
        self.proj = nn.Linear(dim, dim)
        self.drop = nn.Dropout(dropout)
        self.bias_table = nn.Parameter(torch.zeros((2 * ws - 1) ** 2, heads))
        nn.init.trunc_normal_(self.bias_table, std=0.02)
        coords = torch.stack(torch.meshgrid(torch.arange(ws), torch.arange(ws), indexing="ij")).flatten(1)
        rel = (coords[:, :, None] - coords[:, None, :]).permute(1, 2, 0) + (ws - 1)
        self.register_buffer("bias_index", rel[..., 0] * (2 * ws - 1) + rel[..., 1], persistent=False)

    def forward(self, x: torch.Tensor, mask: Optional[torch.Tensor]) -> torch.Tensor:
        bw, n, c = x.shape
        qkv = self.qkv(x).reshape(bw, n, 3, self.heads, c // self.heads).permute(2, 0, 3, 1, 4)
        q, k, v = qkv[0], qkv[1], qkv[2]
        attn = (q * self.scale) @ k.transpose(-2, -1)
        bias = self.bias_table[self.bias_index.reshape(-1)].reshape(n, n, -1).permute(2, 0, 1)
        attn = attn + bias.unsqueeze(0).to(attn.dtype)
        if mask is not None:
            nw = mask.shape[0]
            attn = attn.view(bw // nw, nw, self.heads, n, n) + mask.unsqueeze(1).unsqueeze(0).to(attn.dtype)
            attn = attn.view(bw, self.heads, n, n)
        attn = self.drop(attn.softmax(dim=-1))
        return self.proj((attn @ v).transpose(1, 2).reshape(bw, n, c))


class SwinBlock(nn.Module):
    def __init__(self, dim: int, heads: int, ws: int, shift: bool, mlp_ratio: float, dropout: float) -> None:
        super().__init__()
        self.ws = ws
        self.shift = shift
        self.norm1 = nn.LayerNorm(dim)
        self.attn = WindowAttention(dim, heads, ws, dropout)
        self.norm2 = nn.LayerNorm(dim)
        self.mlp = nn.Sequential(nn.Linear(dim, int(dim * mlp_ratio)), nn.GELU(), nn.Dropout(dropout),
                                 nn.Linear(int(dim * mlp_ratio), dim), nn.Dropout(dropout))

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        """x: (B, H, W, C)."""
        _, h, w, c = x.shape
        shift = self.ws // 2 if self.shift and min(h, w) > self.ws else 0
        y = self.norm1(x)
        if shift:
            y = torch.roll(y, shifts=(-shift, -shift), dims=(1, 2))
            mask = shifted_window_mask(h, w, self.ws, shift, x.device)
        else:
            mask = None
        y = window_reverse(self.attn(window_partition(y, self.ws), mask), self.ws, h, w)
        if shift:
            y = torch.roll(y, shifts=(shift, shift), dims=(1, 2))
        x = x + y
        return x + self.mlp(self.norm2(x))


class SwinStage(nn.Module):
    def __init__(self, dim: int, blocks: int, heads: int, ws: int, mlp_ratio: float, dropout: float) -> None:
        super().__init__()
        self.blocks = nn.ModuleList([SwinBlock(dim, heads, ws, i % 2 == 1, mlp_ratio, dropout) for i in range(blocks)])

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        for block in self.blocks:
            x = block(x)
        return x


class PatchMerging(nn.Module):
    """(B, H, W, C) -> (B, H/2, W/2, 2C)."""

    def __init__(self, dim: int) -> None:
        super().__init__()
        self.norm = nn.LayerNorm(4 * dim)
        self.reduce = nn.Linear(4 * dim, 2 * dim, bias=False)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        x = torch.cat([x[:, 0::2, 0::2], x[:, 1::2, 0::2], x[:, 0::2, 1::2], x[:, 1::2, 1::2]], dim=-1)
        return self.reduce(self.norm(x))


class PatchExpanding(nn.Module):
    """(B, H, W, C) -> (B, 2H, 2W, C/2)."""

    def __init__(self, dim: int) -> None:
        super().__init__()
        self.expand = nn.Linear(dim, 2 * dim, bias=False)
        self.norm = nn.LayerNorm(dim // 2)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        b, h, w, c = x.shape
        x = self.expand(x).view(b, h, w, 2, 2, c // 2).permute(0, 1, 3, 2, 4, 5).reshape(b, 2 * h, 2 * w, c // 2)
        return self.norm(x)


class SwinUNet(nn.Module):
    def __init__(self, in_channels: int, out_channels: int, embed_dim: int = 48, depths: Sequence[int] = (2, 2, 2),
                 heads: Sequence[int] = (3, 6, 12), window_size: int = 4, patch_size: int = 2, mlp_ratio: float = 2.0,
                 dropout: float = 0.0) -> None:
        super().__init__()
        if len(depths) != len(heads):
            raise ValueError("depths và heads phải cùng độ dài")
        self.stages_n = len(depths)
        self.ws = window_size
        self.patch = patch_size
        dims = [embed_dim * (2 ** i) for i in range(self.stages_n)]
        self.shallow = nn.Sequential(nn.Conv2d(in_channels, embed_dim, 3, padding=1), nn.GELU())
        self.embed = nn.Conv2d(in_channels, embed_dim, patch_size, stride=patch_size)
        self.embed_norm = nn.LayerNorm(embed_dim)
        self.encoder = nn.ModuleList([SwinStage(dims[i], depths[i], heads[i], window_size, mlp_ratio, dropout)
                                      for i in range(self.stages_n)])
        self.merge = nn.ModuleList([PatchMerging(dims[i]) for i in range(self.stages_n - 1)])
        self.expand = nn.ModuleList([PatchExpanding(dims[i + 1]) for i in range(self.stages_n - 1)])
        self.fuse = nn.ModuleList([nn.Linear(2 * dims[i], dims[i]) for i in range(self.stages_n - 1)])
        self.decoder = nn.ModuleList([SwinStage(dims[i], depths[i], heads[i], window_size, mlp_ratio, dropout)
                                      for i in range(self.stages_n - 1)])
        self.refine = nn.Sequential(nn.Conv2d(2 * embed_dim, embed_dim, 3, padding=1), nn.GELU())
        self.head = nn.Conv2d(embed_dim, out_channels, 1)
        nn.init.zeros_(self.head.weight)
        nn.init.zeros_(self.head.bias)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        h, w = x.shape[-2], x.shape[-1]
        mult = self.patch * self.ws * (2 ** (self.stages_n - 1))
        x = F.pad(x, (0, (mult - w % mult) % mult, 0, (mult - h % mult) % mult), mode="replicate")
        shallow = self.shallow(x)
        y = self.embed_norm(self.embed(x).permute(0, 2, 3, 1))          # (B, H/p, W/p, C)
        skips = []
        for i, stage in enumerate(self.encoder):
            y = stage(y)
            if i < self.stages_n - 1:
                skips.append(y)
                y = self.merge[i](y)
        for i in reversed(range(self.stages_n - 1)):
            y = self.expand[i](y)
            y = self.decoder[i](self.fuse[i](torch.cat([y, skips[i]], dim=-1)))
        y = F.interpolate(y.permute(0, 3, 1, 2), size=shallow.shape[-2:], mode="bilinear", align_corners=False)
        y = self.refine(torch.cat([y, shallow], dim=1))
        return self.head(y)[..., :h, :w]
