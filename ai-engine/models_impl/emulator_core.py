"""Phần lõi dùng chung giữa huấn luyện (training/) và phục vụ (UNetEmulator) của emulator lưới WeatherTwin-Net.

Không import torch ở mức module (server chạy được khi chưa cài torch); các hàm cần torch import bên trong.

Quy ước state "vật lý" (đã đổi đơn vị từ ERA5 khi tiền xử lý, khớp tên chỉ số của service2):
    t2m, d2m  °C          (nhiệt độ / điểm sương 2 m)
    u10, v10  m/s         (gió 10 m)
    msl       hPa         (áp suất mực biển)
    tp        mm/h        (lượng mưa TRUNG BÌNH của 6 giờ trước mốc)
    tcc       %           (tổng lượng mây)
    + biến tầng cao tùy chọn: z500 (m), t850 (°C), q850 (g/kg), u850 / v850 (m/s)...
State "biến đổi" = state vật lý, riêng biến có transform "log1p" (mặc định tp) lấy log1p. Mạng nhận state biến đổi đã chuẩn
hóa ((x - mean) / std) và dự đoán phần dư 6 giờ đã chuẩn hóa ((x[t+6h] - x[t]) / diffStd), trong không gian biến đổi.

Thứ tự kênh đầu vào: [state(t) | state(t-6h) | static | đặc trưng thời gian (doy_sin, doy_cos, hod_sin, hod_cos)].
"""

from __future__ import annotations

import math
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import Any, Callable, Iterable, Mapping, Optional, Sequence

import numpy as np

SURFACE_VARIABLES: tuple[str, ...] = ("t2m", "d2m", "u10", "v10", "msl", "tp", "tcc")
TIME_FEATURES: tuple[str, ...] = ("doy_sin", "doy_cos", "hod_sin", "hod_cos")
METRIC_KEYS: tuple[str, ...] = ("temp", "humidity", "precipitation", "windSpeed", "pressure", "cloudCover")
EARTH_RADIUS_KM = 6371.0
# Hằng số Magnus (Alduchov & Eskridge 1996).
_MAGNUS_A = 17.625
_MAGNUS_B = 243.04
_MAGNUS_E0 = 6.1094
_DAYS_PER_YEAR = 365.2425


# ----------------------------------------------------------------------------- thời gian

def to_datetime64(times: Iterable[Any]) -> np.ndarray:
    """datetime (có / không múi giờ, không múi giờ = UTC), chuỗi ISO hoặc datetime64 -> datetime64[s] (UTC, naive)."""
    out = []
    for t in times:
        if isinstance(t, datetime):
            if t.tzinfo is not None:
                t = t.astimezone(timezone.utc).replace(tzinfo=None)
            out.append(np.datetime64(t, "s"))
        elif isinstance(t, str):
            out.append(np.datetime64(t.replace("Z", "").split("+")[0], "s"))
        else:
            out.append(np.datetime64(t, "s"))
    return np.array(out, dtype="datetime64[s]")


def to_datetime(value: np.datetime64) -> datetime:
    """datetime64 -> datetime UTC có múi giờ."""
    seconds = (np.datetime64(value, "s") - np.datetime64(0, "s")).astype(np.int64)
    return datetime(1970, 1, 1, tzinfo=timezone.utc) + timedelta(seconds=int(seconds))


def time_features(times: Iterable[Any]) -> np.ndarray:
    """(N, 4) float32: sin/cos ngày trong năm, sin/cos giờ UTC trong ngày."""
    t = to_datetime64(times)
    year_start = t.astype("datetime64[Y]").astype("datetime64[s]")
    day_start = t.astype("datetime64[D]").astype("datetime64[s]")
    doy = (t - year_start).astype(np.float64) / 86400.0 / _DAYS_PER_YEAR
    hod = (t - day_start).astype(np.float64) / 86400.0
    feats = np.stack([np.sin(2 * np.pi * doy), np.cos(2 * np.pi * doy),
                      np.sin(2 * np.pi * hod), np.cos(2 * np.pi * hod)], axis=-1)
    return feats.astype(np.float32)


def climatology_slot(times: Iterable[Any], slots_per_day: int = 4) -> tuple[np.ndarray, np.ndarray]:
    """(chỉ số tháng 0-11, chỉ số khung giờ 0..slots_per_day-1) của mỗi thời điểm (khung gần nhất)."""
    t = to_datetime64(times)
    month = t.astype("datetime64[M]").astype(np.int64) % 12
    hours = (t - t.astype("datetime64[D]").astype("datetime64[s]")).astype(np.float64) / 3600.0
    slot = np.rint(hours / (24.0 / slots_per_day)).astype(np.int64) % slots_per_day
    return month, slot


# ----------------------------------------------------------------------------- ẩm độ

def saturation_vapour_pressure(temp_c: np.ndarray) -> np.ndarray:
    return _MAGNUS_E0 * np.exp(_MAGNUS_A * temp_c / (temp_c + _MAGNUS_B))


def relative_humidity(temp_c: np.ndarray, dewpoint_c: np.ndarray) -> np.ndarray:
    """Độ ẩm tương đối (%) từ nhiệt độ và điểm sương (°C), giới hạn 0..100."""
    rh = 100.0 * saturation_vapour_pressure(dewpoint_c) / saturation_vapour_pressure(temp_c)
    return np.clip(rh, 0.0, 100.0)


def dewpoint(temp_c: np.ndarray, rh_percent: np.ndarray) -> np.ndarray:
    """Điểm sương (°C) từ nhiệt độ (°C) và độ ẩm (%; giới hạn 1..100)."""
    rh = np.clip(rh_percent, 1.0, 100.0) / 100.0
    gamma = np.log(rh) + _MAGNUS_A * temp_c / (_MAGNUS_B + temp_c)
    return _MAGNUS_B * gamma / (_MAGNUS_A - gamma)


# ----------------------------------------------------------------------------- chuẩn hóa

@dataclass(frozen=True)
class VariableSpec:
    name: str
    mean: float
    std: float
    diff_std: float
    transform: str = "none"
    unit: str = ""
    min: Optional[float] = None
    max: Optional[float] = None

    def to_json(self) -> dict[str, Any]:
        return {"name": self.name, "unit": self.unit, "mean": self.mean, "std": self.std, "diffStd": self.diff_std,
                "transform": self.transform, "min": self.min, "max": self.max}

    @staticmethod
    def from_json(raw: Mapping[str, Any]) -> "VariableSpec":
        return VariableSpec(name=str(raw["name"]), mean=float(raw["mean"]), std=float(raw["std"]),
                            diff_std=float(raw["diffStd"]), transform=str(raw.get("transform") or "none"),
                            unit=str(raw.get("unit") or ""),
                            min=None if raw.get("min") is None else float(raw["min"]),
                            max=None if raw.get("max") is None else float(raw["max"]))


class Normalizer:
    """Đổi state vật lý <-> biến đổi <-> chuẩn hóa theo thống kê tập train (stats.json)."""

    def __init__(self, specs: Sequence[VariableSpec]) -> None:
        self.specs = list(specs)
        self.variables = [s.name for s in self.specs]
        self.index = {name: i for i, name in enumerate(self.variables)}
        self.mean = np.array([s.mean for s in self.specs], dtype=np.float32)
        self.std = np.array([max(s.std, 1e-6) for s in self.specs], dtype=np.float32)
        self.diff_std = np.array([max(s.diff_std, 1e-6) for s in self.specs], dtype=np.float32)
        self.log1p = np.array([s.transform == "log1p" for s in self.specs], dtype=bool)
        self.lower = np.array([-np.inf if s.min is None else s.min for s in self.specs], dtype=np.float32)
        self.upper = np.array([np.inf if s.max is None else s.max for s in self.specs], dtype=np.float32)

    @property
    def channels(self) -> int:
        return len(self.specs)

    def _shape(self, arr: np.ndarray, axis: int) -> tuple[int, ...]:
        shape = [1] * arr.ndim
        shape[axis] = self.channels
        return tuple(shape)

    def clamp_physical(self, x: np.ndarray, axis: int = -3) -> np.ndarray:
        """Giới hạn vật lý (min / max của từng biến, d2m <= t2m)."""
        axis = axis % x.ndim
        x = np.clip(x, self.lower.reshape(self._shape(x, axis)), self.upper.reshape(self._shape(x, axis)))
        if "t2m" in self.index and "d2m" in self.index:
            t_idx = _channel(x.ndim, axis, self.index["t2m"])
            d_idx = _channel(x.ndim, axis, self.index["d2m"])
            x[d_idx] = np.minimum(x[d_idx], x[t_idx])
        return x

    def encode(self, phys: np.ndarray, axis: int = -3) -> np.ndarray:
        """Vật lý -> biến đổi (log1p cho biến có transform)."""
        axis = axis % phys.ndim
        out = np.array(phys, dtype=np.float32, copy=True)
        for c in np.nonzero(self.log1p)[0]:
            idx = _channel(out.ndim, axis, int(c))
            out[idx] = np.log1p(np.maximum(out[idx], 0.0))
        return out

    def decode(self, trans: np.ndarray, axis: int = -3) -> np.ndarray:
        """Biến đổi -> vật lý, kèm giới hạn vật lý."""
        axis = axis % trans.ndim
        out = np.array(trans, dtype=np.float32, copy=True)
        for c in np.nonzero(self.log1p)[0]:
            idx = _channel(out.ndim, axis, int(c))
            out[idx] = np.expm1(np.clip(out[idx], 0.0, 30.0))
        return self.clamp_physical(out, axis)

    def to_json(self) -> list[dict[str, Any]]:
        return [s.to_json() for s in self.specs]

    @staticmethod
    def from_json(raw: Sequence[Mapping[str, Any]]) -> "Normalizer":
        return Normalizer([VariableSpec.from_json(item) for item in raw])


def _channel(ndim: int, axis: int, c: int) -> tuple:
    """Chỉ mục chọn kênh c trên trục axis."""
    idx: list = [slice(None)] * ndim
    idx[axis] = c
    return tuple(idx)


# ----------------------------------------------------------------------------- bước tích phân (torch)

class EmulatorStepper:
    """Ghép đầu vào, tính mục tiêu phần dư và chạy một bước 6 giờ; dùng chung cho train (nn.Module) và serving
    (TorchScript). State truyền vào / trả ra là tensor biến đổi (B, C, H, W) trên device."""

    def __init__(self, normalizer: Normalizer, static_norm: np.ndarray, device: Any) -> None:
        import torch

        self.torch = torch
        self.device = torch.device(device) if not isinstance(device, torch.device) else device
        self.normalizer = normalizer

        def _t(a: np.ndarray) -> Any:
            return torch.as_tensor(a, dtype=torch.float32, device=self.device).view(1, -1, 1, 1)

        self.mean = _t(normalizer.mean)
        self.std = _t(normalizer.std)
        self.diff_std = _t(normalizer.diff_std)
        log1p = normalizer.log1p
        lower = np.where(log1p, np.log1p(np.maximum(normalizer.lower, 0.0)), normalizer.lower)
        upper = np.where(log1p, np.log1p(np.maximum(normalizer.upper, 0.0)), normalizer.upper)
        self.lower = _t(np.nan_to_num(lower, neginf=-3.0e38, posinf=3.0e38))
        self.upper = _t(np.nan_to_num(upper, neginf=-3.0e38, posinf=3.0e38))
        self.static = torch.as_tensor(static_norm, dtype=torch.float32, device=self.device).unsqueeze(0)
        self.t_idx = normalizer.index.get("t2m")
        self.d_idx = normalizer.index.get("d2m")

    @property
    def in_channels(self) -> int:
        return 2 * self.normalizer.channels + int(self.static.shape[1]) + len(TIME_FEATURES)

    def make_input(self, prev: Any, curr: Any, tfeat: Any) -> Any:
        torch = self.torch
        b, _, h, w = curr.shape
        tfeat = torch.as_tensor(tfeat, dtype=torch.float32, device=self.device).view(b, -1, 1, 1).expand(b, -1, h, w)
        static = self.static.expand(b, -1, h, w)
        return torch.cat([(curr - self.mean) / self.std, (prev - self.mean) / self.std, static, tfeat], dim=1)

    def residual_target(self, curr: Any, nxt: Any) -> Any:
        return (nxt - curr) / self.diff_std

    def apply_residual(self, curr: Any, residual_norm: Any) -> Any:
        nxt = curr + residual_norm * self.diff_std
        return self.clamp(nxt)

    def clamp(self, x: Any) -> Any:
        x = self.torch.maximum(self.torch.minimum(x, self.upper), self.lower)
        if self.t_idx is not None and self.d_idx is not None:
            # Ghép lại thay vì gán tại chỗ: gán tại chỗ làm hỏng lan truyền ngược khi train cuộn nhiều bước.
            d = self.torch.minimum(x[:, self.d_idx], x[:, self.t_idx]).unsqueeze(1)
            x = self.torch.cat([x[:, :self.d_idx], d, x[:, self.d_idx + 1:]], dim=1)
        return x

    def step(self, net: Any, prev: Any, curr: Any, tfeat: Any) -> Any:
        out = net(self.make_input(prev, curr, tfeat))
        return self.apply_residual(curr, out.float())

    def rollout(self, net: Any, prev_phys: np.ndarray, curr_phys: np.ndarray, t0: Any, step_hours: int,
                n_steps: int, after_step: Optional[Callable[[np.ndarray], np.ndarray]] = None) -> np.ndarray:
        """Cuộn tự hồi quy n_steps bước từ (t0 - step, t0). t0: một thời điểm chung hoặc danh sách theo từng phần tử
        của batch (datetime / datetime64). Trả (n_steps + 1, B, C, H, W) vật lý (phần tử 0 = t0).

        after_step: nếu có, được gọi với state vật lý (B, C, H, W) sau mỗi bước; state nó trả về được dùng làm kết quả
        bước đó và đầu vào bước sau (vd. duy trì điều chỉnh của kịch bản suốt thời gian mô phỏng)."""
        torch = self.torch
        norm = self.normalizer
        prev = torch.as_tensor(norm.encode(prev_phys), device=self.device)
        curr = torch.as_tensor(norm.encode(curr_phys), device=self.device)
        batch = curr.shape[0]
        starts = to_datetime64(t0 if isinstance(t0, (list, tuple, np.ndarray)) else [t0] * batch)
        frames = [curr_phys.astype(np.float32)]
        with torch.inference_mode():
            for k in range(n_steps):
                tfeat = time_features(starts + np.timedelta64(step_hours * k * 3600, "s"))
                nxt = self.step(net, prev, curr, tfeat)
                phys = norm.decode(nxt.detach().cpu().numpy())
                if after_step is not None:
                    phys = np.asarray(after_step(phys), dtype=np.float32)
                    nxt = torch.as_tensor(norm.encode(phys), device=self.device, dtype=nxt.dtype)
                prev, curr = curr, nxt
                frames.append(phys)
        return np.stack(frames, axis=0)


# ----------------------------------------------------------------------------- hình học

def haversine_km(lat1: np.ndarray, lon1: np.ndarray, lat2: np.ndarray, lon2: np.ndarray) -> np.ndarray:
    """Khoảng cách mặt cầu (km), broadcast numpy."""
    p1, p2 = np.radians(lat1), np.radians(lat2)
    dphi = p2 - p1
    dlmb = np.radians(lon2) - np.radians(lon1)
    a = np.sin(dphi / 2) ** 2 + np.cos(p1) * np.cos(p2) * np.sin(dlmb / 2) ** 2
    return 2 * EARTH_RADIUS_KM * np.arcsin(np.sqrt(np.clip(a, 0.0, 1.0)))


def _frac_index(axis_values: np.ndarray, coords: np.ndarray) -> np.ndarray:
    n = len(axis_values)
    idx = np.arange(n, dtype=np.float64)
    if axis_values[0] <= axis_values[-1]:
        return np.interp(coords, axis_values, idx)
    return np.interp(coords, axis_values[::-1], idx[::-1])


class PointSampler:
    """Nội suy song tuyến tại các điểm (lat, lon) trên lưới đều (lat có thể giảm dần như ERA5)."""

    def __init__(self, grid_lat: np.ndarray, grid_lon: np.ndarray, lat: np.ndarray, lon: np.ndarray) -> None:
        grid_lat = np.asarray(grid_lat, dtype=np.float64)
        grid_lon = np.asarray(grid_lon, dtype=np.float64)
        lat = np.asarray(lat, dtype=np.float64)
        lon = np.asarray(lon, dtype=np.float64)
        lat_lo, lat_hi = min(grid_lat[0], grid_lat[-1]), max(grid_lat[0], grid_lat[-1])
        lon_lo, lon_hi = min(grid_lon[0], grid_lon[-1]), max(grid_lon[0], grid_lon[-1])
        outside = (lat < lat_lo) | (lat > lat_hi) | (lon < lon_lo) | (lon > lon_hi)
        self.outside = outside
        fi = _frac_index(grid_lat, np.clip(lat, lat_lo, lat_hi))
        fj = _frac_index(grid_lon, np.clip(lon, lon_lo, lon_hi))
        h, w = len(grid_lat), len(grid_lon)
        self.i0 = np.clip(np.floor(fi).astype(np.int64), 0, max(h - 2, 0))
        self.j0 = np.clip(np.floor(fj).astype(np.int64), 0, max(w - 2, 0))
        self.i1 = np.minimum(self.i0 + 1, h - 1)
        self.j1 = np.minimum(self.j0 + 1, w - 1)
        self.wi = (fi - self.i0).astype(np.float32)
        self.wj = (fj - self.j0).astype(np.float32)

    def sample(self, field: np.ndarray) -> np.ndarray:
        """(..., H, W) -> (..., N)."""
        f00 = field[..., self.i0, self.j0]
        f01 = field[..., self.i0, self.j1]
        f10 = field[..., self.i1, self.j0]
        f11 = field[..., self.i1, self.j1]
        top = f00 * (1 - self.wj) + f01 * self.wj
        bottom = f10 * (1 - self.wj) + f11 * self.wj
        return top * (1 - self.wi) + bottom * self.wi


def grid_distances(grid_lat: np.ndarray, grid_lon: np.ndarray, lat: np.ndarray, lon: np.ndarray) -> np.ndarray:
    """(H*W, N) khoảng cách km từ từng ô lưới tới từng điểm."""
    glat, glon = np.meshgrid(np.asarray(grid_lat, dtype=np.float64), np.asarray(grid_lon, dtype=np.float64),
                             indexing="ij")
    return haversine_km(glat.reshape(-1, 1), glon.reshape(-1, 1), np.asarray(lat)[None, :], np.asarray(lon)[None, :])


def _per_channel(value: float | Sequence[float], channels: int, name: str) -> np.ndarray:
    """Một số chung hoặc một giá trị cho từng kênh -> mảng (channels,)."""
    arr = np.atleast_1d(np.asarray(value, dtype=np.float64))
    if arr.size == 1:
        return np.full(channels, float(arr[0]))
    if arr.size != channels:
        raise ValueError(f"{name} có {arr.size} giá trị, cần 1 hoặc {channels}")
    return arr


def gaussian_analysis(grid_lat: np.ndarray, grid_lon: np.ndarray, lat: np.ndarray, lon: np.ndarray,
                      innovations: np.ndarray, length_km: float | Sequence[float],
                      noise: float | Sequence[float]) -> np.ndarray:
    """Nội suy tối ưu (OI) hiệp phương sai Gauss: trường dị thường (C, H, W) khớp innovations (C, N) tại các điểm,
    tắt dần về 0 (tức về nền khí hậu) ở xa các điểm. NaN = điểm không có quan trắc cho biến đó.

    length_km (độ dài tương quan sai số nền, km) và noise (tỉ số phương sai sai số quan trắc / sai số nền) là một số
    chung hoặc một giá trị cho từng kênh C (ước lượng bằng ai-training/training/calibrate_analysis.py)."""
    lat = np.asarray(lat, dtype=np.float64)
    lon = np.asarray(lon, dtype=np.float64)
    innovations = np.atleast_2d(np.asarray(innovations, dtype=np.float64))
    channels = innovations.shape[0]
    h, w = len(grid_lat), len(grid_lon)
    out = np.zeros((channels, h, w), dtype=np.float32)
    if lat.size == 0:
        return out
    lengths = _per_channel(length_km, channels, "length_km")
    noises = _per_channel(noise, channels, "noise")
    d_gp2 = grid_distances(grid_lat, grid_lon, lat, lon) ** 2
    d_pp2 = haversine_km(lat[:, None], lon[:, None], lat[None, :], lon[None, :]) ** 2
    kernels: dict[float, tuple[np.ndarray, np.ndarray]] = {}
    for c in range(channels):
        valid = np.isfinite(innovations[c])
        if not valid.any():
            continue
        length = float(lengths[c])
        if length not in kernels:
            scale = 2.0 * length ** 2
            kernels[length] = (np.exp(-d_gp2 / scale), np.exp(-d_pp2 / scale))
        k_gp, k_pp = kernels[length]
        kv = k_pp[np.ix_(valid, valid)] + noises[c] * np.eye(int(valid.sum()))
        weights = np.linalg.solve(kv, innovations[c, valid])
        out[c] = (k_gp[:, valid] @ weights).reshape(h, w).astype(np.float32)
    return out


def spread_point_values(grid_lat: np.ndarray, grid_lon: np.ndarray, lat: np.ndarray, lon: np.ndarray,
                        values: np.ndarray, radius_km: float | Sequence[float], decay_km: float | Sequence[float],
                        blend_km: float) -> np.ndarray:
    """Trải giá trị điều chỉnh của từng điểm (tâm tỉnh) ra lưới. values (K, N) -> (K, H, W).

    - Giá trị tại một ô = trung bình trọng số Gauss (độ rộng blend_km, tính tương đối so với điểm gần nhất) của các
      điểm: tại / gần một điểm thì gần như đúng giá trị của điểm đó (tỉnh kề nhau có điều chỉnh khác nhau không bị trộn).
    - Nhân độ phủ: 1 trong bán kính radius_km quanh điểm gần nhất (một số chung hoặc một giá trị cho từng điểm N, vd.
      bán kính tương đương của từng tỉnh), ngoài đó tắt dần Gauss với độ rộng decay_km (một số chung hoặc một giá trị
      cho từng hàng K) -> nhiễu chỉ nằm quanh vùng kịch bản.
    """
    values = np.atleast_2d(np.asarray(values, dtype=np.float64))
    k, n = values.shape
    h, w = len(grid_lat), len(grid_lon)
    radii = _per_channel(radius_km, n, "radius_km")
    decays = np.maximum(_per_channel(decay_km, k, "decay_km"), 1e-3)
    dist = grid_distances(grid_lat, grid_lon, lat, lon)
    nearest = dist.argmin(axis=1)
    dmin = dist[np.arange(dist.shape[0]), nearest][:, None]
    weights = np.exp(-(dist ** 2 - dmin ** 2) / (2.0 * max(blend_km, 1e-3) ** 2))
    avg = (weights @ values.T) / weights.sum(axis=1, keepdims=True)  # (H*W, K)
    beyond = np.maximum(0.0, dmin[:, 0] - radii[nearest])
    coverage = np.exp(-beyond[:, None] ** 2 / (2.0 * decays[None, :] ** 2))  # (H*W, K)
    field = avg * coverage
    return field.T.reshape(k, h, w).astype(np.float32)


# ----------------------------------------------------------------------------- chỉ số <-> biến

def metrics_from_state(state: Mapping[str, np.ndarray]) -> dict[str, np.ndarray]:
    """6 chỉ số service2 + hướng gió (độ khí tượng 0..360) từ state vật lý (mỗi biến một mảng cùng shape)."""
    u, v = state["u10"], state["v10"]
    return {
        "temp": state["t2m"],
        "humidity": relative_humidity(state["t2m"], state["d2m"]),
        "precipitation": np.maximum(state["tp"], 0.0),
        "windSpeed": np.hypot(u, v),
        "windDirection": np.mod(np.degrees(np.arctan2(-u, -v)), 360.0),
        "pressure": state["msl"],
        "cloudCover": np.clip(state["tcc"], 0.0, 100.0),
    }


def observations_to_state(metrics: Mapping[str, np.ndarray], background: Mapping[str, np.ndarray]) -> dict[str, np.ndarray]:
    """Đổi quan trắc chỉ số tại các điểm sang biến state (NaN = thiếu). Thiếu hướng gió thì giữ hướng của nền."""
    nan = np.full_like(background["t2m"], np.nan)
    temp = metrics.get("temp", nan)
    hum = metrics.get("humidity", nan)
    out: dict[str, np.ndarray] = {
        "t2m": temp,
        # Thiếu nhiệt độ quan trắc thì dùng nhiệt độ nền để quy đổi độ ẩm.
        "d2m": np.where(np.isfinite(hum), dewpoint(np.where(np.isfinite(temp), temp, background["t2m"]), hum), np.nan),
        "msl": metrics.get("pressure", nan),
        "tp": metrics.get("precipitation", nan),
        "tcc": metrics.get("cloudCover", nan),
    }
    speed = metrics.get("windSpeed", nan)
    wdir = metrics.get("windDirection", nan)
    bg_u, bg_v = background["u10"], background["v10"]
    bg_speed = np.hypot(bg_u, bg_v)
    calm = bg_speed < 0.1
    ratio = np.where(calm, 0.0, speed / np.maximum(bg_speed, 0.1))
    bg_u_scaled = np.where(calm, speed / math.sqrt(2.0), bg_u * ratio)
    bg_v_scaled = np.where(calm, speed / math.sqrt(2.0), bg_v * ratio)
    has_dir = np.isfinite(speed) & np.isfinite(wdir)
    rad = np.radians(np.where(has_dir, wdir, 0.0))
    out["u10"] = np.where(has_dir, -speed * np.sin(rad), bg_u_scaled)
    out["v10"] = np.where(has_dir, -speed * np.cos(rad), bg_v_scaled)
    return out


def apply_metric_perturbation(state: dict[str, np.ndarray], perturbation: Mapping[str, np.ndarray]) -> dict[str, np.ndarray]:
    """Áp điều chỉnh theo chỉ số lên state vật lý (bản sao). perturbation: temperature / humidity / pressure / cloudCover
    là cộng thêm; precipitation / windSpeed là phần trăm. Tăng nhiệt độ giữ nguyên độ ẩm tương đối (trừ khi humidity
    cũng được điều chỉnh)."""
    out = {k: np.array(v, dtype=np.float32, copy=True) for k, v in state.items()}
    d_temp = perturbation.get("temperature")
    d_hum = perturbation.get("humidity")
    if d_temp is not None or d_hum is not None:
        rh = relative_humidity(out["t2m"], out["d2m"])
        if d_temp is not None:
            out["t2m"] = out["t2m"] + d_temp
        if d_hum is not None:
            rh = rh + d_hum
        out["d2m"] = np.minimum(dewpoint(out["t2m"], rh), out["t2m"]).astype(np.float32)
    if perturbation.get("windSpeed") is not None:
        factor = np.maximum(0.0, 1.0 + perturbation["windSpeed"] / 100.0)
        out["u10"] = out["u10"] * factor
        out["v10"] = out["v10"] * factor
    if perturbation.get("precipitation") is not None:
        out["tp"] = np.maximum(0.0, out["tp"] * np.maximum(0.0, 1.0 + perturbation["precipitation"] / 100.0))
    if perturbation.get("pressure") is not None:
        out["msl"] = out["msl"] + perturbation["pressure"]
    if perturbation.get("cloudCover") is not None:
        out["tcc"] = np.clip(out["tcc"] + perturbation["cloudCover"], 0.0, 100.0)
    return {k: v.astype(np.float32) for k, v in out.items()}


# ----------------------------------------------------------------------------- chuỗi theo giờ

def series_value(times: np.ndarray, values: np.ndarray, at: np.datetime64, *, mean_window_hours: int = 0,
                 max_gap_hours: float = 3.0) -> float:
    """Giá trị của chuỗi giờ tại `at`.

    mean_window_hours > 0: trung bình các mốc trong (at - window, at] (lượng mưa trung bình 6 giờ); không có mốc nào thì
    rơi về cách thường. Cách thường: nội suy tuyến tính giữa hai mốc kề (cách nhau <= 2 * max_gap_hours), hoặc mốc gần
    nhất trong max_gap_hours; không có -> NaN.
    """
    valid = np.isfinite(values)
    if not valid.any():
        return float("nan")
    t = times[valid]
    v = values[valid]
    at = np.datetime64(at, "s")
    if mean_window_hours > 0:
        lo = at - np.timedelta64(mean_window_hours * 3600, "s")
        sel = (t > lo) & (t <= at)
        if sel.any():
            return float(v[sel].mean())
    dt = (t - at).astype(np.float64) / 3600.0
    exact = np.abs(dt) < 1e-6
    if exact.any():
        return float(v[exact][0])
    before = dt < 0
    after = dt > 0
    if before.any() and after.any():
        ib = np.argmax(np.where(before, dt, -np.inf))
        ia = np.argmin(np.where(after, dt, np.inf))
        if dt[ia] - dt[ib] <= 2 * max_gap_hours:
            frac = -dt[ib] / (dt[ia] - dt[ib])
            return float(v[ib] + frac * (v[ia] - v[ib]))
    nearest = np.argmin(np.abs(dt))
    return float(v[nearest]) if abs(dt[nearest]) <= max_gap_hours else float("nan")
