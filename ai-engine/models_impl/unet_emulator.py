"""UNetEmulator: plugin phục vụ artifact do training/export.py xuất (emulator lưới WeatherTwin-Net, bước 6 giờ).

Artifact (thư mục artifactPath):
    model.json        manifest (entrypoint "models_impl.unet_emulator:UNetEmulator")
    model.pt          trọng số: "format": "state_dict" (mặc định; kiến trúc lấy từ manifest "architecture", vd.
                      training.models.unet:UNet trong repo) hoặc "torchscript" (tự chứa kiến trúc)
    stats.json        thống kê chuẩn hóa từng biến (chỉ tính trên tập train) + static
    static.npz        lat, lon (lưới), static (S, H, W) thô, static_names
    climatology.npz   clim (12 tháng, 4 khung giờ, C, H, W) vật lý - trường nền khi dựng điều kiện ban đầu

Ánh xạ request cấp tỉnh <-> lưới:
1. Điều kiện ban đầu = khí hậu (tháng, khung giờ) + dị thường nội suy tối ưu (OI, hiệp phương sai Gauss) từ giá trị
   baseline / quan trắc của các tỉnh tại t0 (mưa: trung bình 6 giờ). Biến không có quan trắc (tầng cao) giữ khí hậu.
   Trạng thái t0 - 6h: khí hậu tại t0 - 6h + cùng dị thường (mô phỏng) hoặc phân tích riêng từ lịch sử (dự báo).
2. Mô phỏng: điều chỉnh của từng tỉnh (global, area ghi đè) được trải ra lưới (đủ giá trị trong bán kính
   perturbationRadiusKm quanh tâm tỉnh, tắt dần Gauss perturbationLengthScaleKm ra ngoài vùng kịch bản) và áp như nhiễu
   điều kiện ban đầu; cuộn song song bản đối chứng và bản nhiễu. Kết quả tại tỉnh =
   baseline + (nhiễu - đối chứng) (tỉ số nhiễu / đối chứng với mưa, tốc độ gió), nội suy song tuyến tại lat / lon và nội
   suy tuyến tính theo thời gian từ bước 6 giờ về bước giờ của request.
3. Dự báo: cuộn từ phân tích tại mốc lịch sử cuối cùng (<= start), lấy giá trị tuyệt đối tại tỉnh.
torch chỉ được import khi load (server chạy được khi chưa cài torch nếu không triển khai model này).
"""

from __future__ import annotations

import importlib
import json
import logging
import math
import warnings
from datetime import datetime, timedelta
from pathlib import Path
from typing import Any, Optional, Sequence

import numpy as np

from app.errors import RequestInvalidError
from app.models.base import ModelMeta, WeatherModel
from app.schemas import (
    METRIC_KEYS,
    ForecastRequest,
    HourMetrics,
    PredictionResponse,
    RegionResult,
    SimulateRequest,
    output_times,
)
from models_impl.emulator_core import (
    SURFACE_VARIABLES,
    EmulatorStepper,
    Normalizer,
    PointSampler,
    apply_metric_perturbation,
    climatology_slot,
    gaussian_analysis,
    metrics_from_state,
    observations_to_state,
    series_value,
    spread_point_values,
    to_datetime,
    to_datetime64,
)

log = logging.getLogger(__name__)

# Chỉ số kiểu phần trăm: kết quả = baseline * (nhiễu + eps) / (đối chứng + eps).
_RATIO_EPS = {"precipitation": 0.05, "windSpeed": 0.3}
_RATIO_MAX = 10.0
_BOUNDS = {"humidity": (0.0, 100.0), "cloudCover": (0.0, 100.0), "precipitation": (0.0, None), "windSpeed": (0.0, None)}
_DECIMALS = 2


class UNetEmulator(WeatherModel):
    """Emulator U-Net cho cả SIMULATION và FORECAST."""

    def __init__(self) -> None:
        self.net: Any = None
        self.stepper: Optional[EmulatorStepper] = None
        self.normalizer: Optional[Normalizer] = None
        self.grid_lat = np.zeros(0)
        self.grid_lon = np.zeros(0)
        self.climatology = np.zeros(0)
        self.slots_per_day = 4
        self.step_hours = 6
        self.analysis_length_km = 250.0
        self.analysis_noise = 0.1
        self.perturbation_radius_km = 50.0
        self.perturbation_length_km = 150.0
        self.perturbation_blend_km = 30.0
        self.max_init_age_hours = 240
        self.device = "cpu"

    # ------------------------------------------------------------------ nạp

    def load(self, artifact_dir: Path, meta: ModelMeta) -> None:
        import torch

        manifest = meta.manifest or json.loads((artifact_dir / "model.json").read_text(encoding="utf-8"))
        stats = json.loads((artifact_dir / manifest.get("normalization", "stats.json")).read_text(encoding="utf-8"))
        self.normalizer = Normalizer.from_json(stats["variables"])
        missing = [v for v in SURFACE_VARIABLES if v not in self.normalizer.index]
        if missing:
            raise ValueError(f"stats.json thiếu biến bề mặt: {missing}")

        with np.load(artifact_dir / manifest.get("static", "static.npz"), allow_pickle=False) as static:
            self.grid_lat = static["lat"].astype(np.float64)
            self.grid_lon = static["lon"].astype(np.float64)
            raw_static = static["static"].astype(np.float32)
        static_stats = stats.get("static") or []
        static_norm = np.stack([(raw_static[i] - float(s["mean"])) / max(float(s["std"]), 1e-6)
                                for i, s in enumerate(static_stats)]) if static_stats else raw_static[:0]
        with np.load(artifact_dir / manifest.get("climatology", "climatology.npz"), allow_pickle=False) as clim:
            self.climatology = clim["clim"].astype(np.float32)
        expected = (12, self.climatology.shape[1], self.normalizer.channels, len(self.grid_lat), len(self.grid_lon))
        if self.climatology.shape != expected:
            raise ValueError(f"climatology.npz có shape {self.climatology.shape}, cần {expected}")
        self.slots_per_day = int(self.climatology.shape[1])
        self.step_hours = int(manifest.get("stepHours", stats.get("stepHours", 6)))
        analysis = manifest.get("analysis") or {}
        self.analysis_length_km = float(analysis.get("lengthScaleKm", self.analysis_length_km))
        self.analysis_noise = float(analysis.get("noise", self.analysis_noise))
        simulation = manifest.get("simulation") or {}
        self.perturbation_radius_km = float(simulation.get("perturbationRadiusKm", self.perturbation_radius_km))
        self.perturbation_length_km = float(simulation.get("perturbationLengthScaleKm", self.perturbation_length_km))
        self.perturbation_blend_km = float(simulation.get("perturbationBlendKm", self.perturbation_blend_km))
        self.max_init_age_hours = int((manifest.get("forecast") or {}).get("maxInitAgeHours", self.max_init_age_hours))

        self.device = _resolve_device(torch, meta.device)
        weights = artifact_dir / manifest.get("weights", "model.pt")
        fmt = str(manifest.get("format", "torchscript")).lower()
        if fmt == "torchscript":
            with warnings.catch_warnings():
                # torch >= 2.10 báo TorchScript sắp bỏ; artifact TorchScript cũ vẫn nạp được.
                warnings.simplefilter("ignore", FutureWarning)
                net = torch.jit.load(str(weights), map_location=self.device)
        elif fmt == "state_dict":
            arch = manifest.get("architecture") or {}
            module_name, class_name = str(arch["entrypoint"]).split(":")
            net = getattr(importlib.import_module(module_name), class_name)(**(arch.get("kwargs") or {}))
            net.load_state_dict(torch.load(str(weights), map_location=self.device, weights_only=True))
            net.to(self.device)
        else:
            raise ValueError(f"format không hỗ trợ: {fmt}")
        net.eval()
        self.net = net
        self.stepper = EmulatorStepper(self.normalizer, static_norm, self.device)
        declared = manifest.get("inChannels")
        if declared is not None and int(declared) != self.stepper.in_channels:
            raise ValueError(f"inChannels {declared} khác số kênh dựng được {self.stepper.in_channels}")
        log.info("UNetEmulator sẵn sàng", extra={"modelId": meta.id, "grid": [len(self.grid_lat), len(self.grid_lon)],
                                                  "variables": self.normalizer.variables, "device": str(self.device)})

    def close(self) -> None:
        self.net = None
        self.stepper = None
        try:
            import torch

            if torch.cuda.is_available():
                torch.cuda.empty_cache()
        except ImportError:  # pragma: no cover
            pass

    # ------------------------------------------------------------------ mô phỏng

    def simulate(self, req: SimulateRequest) -> PredictionResponse:
        regions = req.regions
        codes = [r.regionCode for r in regions]
        sampler, lat, lon = self._sampler(codes, [r.lat for r in regions], [r.lon for r in regions])
        series = [_Series(r.baseline) for r in regions]
        t0 = req.start
        times = output_times(req.start, req.hours, req.stepHours)
        leads = np.array([(t - t0).total_seconds() / 3600.0 for t in times])

        params = [req.adjustments.for_region(code) for code in codes]
        keys = sorted({k for p in params for k, v in p.items() if v})
        if not keys:
            # Không có điều chỉnh: kết quả trùng baseline.
            return self._response(codes, times, series, None)

        step = timedelta(hours=self.step_hours)
        curr, anomaly = self._analysis(t0, series, sampler, lat, lon)
        prev = self.normalizer.clamp_physical(self._background(t0 - step) + anomaly)
        values = np.array([[p.get(k, 0.0) or 0.0 for p in params] for k in keys], dtype=np.float64)
        fields = spread_point_values(self.grid_lat, self.grid_lon, lat, lon, values, self.perturbation_radius_km,
                                     self.perturbation_length_km, self.perturbation_blend_km)
        perturbation = {k: fields[i] for i, k in enumerate(keys)}
        pert_curr = self._perturb(curr, perturbation)
        pert_prev = self._perturb(prev, perturbation)

        n_steps = int(math.ceil(leads.max() / self.step_hours)) if leads.size else 0
        traj = self.stepper.rollout(self.net, np.stack([prev, pert_prev]), np.stack([curr, pert_curr]), t0,
                                    self.step_hours, n_steps)
        sampled = sampler.sample(traj)  # (n + 1, 2, C, N)
        control = self._metrics(sampled[:, 0])
        perturbed = self._metrics(sampled[:, 1])
        model_leads = np.arange(n_steps + 1, dtype=np.float64) * self.step_hours
        effects: dict[str, np.ndarray] = {}
        for metric in METRIC_KEYS:
            if metric in _RATIO_EPS:
                eps = _RATIO_EPS[metric]
                effect = np.clip((perturbed[metric] + eps) / (control[metric] + eps), 0.0, _RATIO_MAX)
            else:
                effect = perturbed[metric] - control[metric]
            effects[metric] = _interp_leads(model_leads, effect, leads)  # (T, N)
        return self._response(codes, times, series, effects)

    # ------------------------------------------------------------------ dự báo

    def forecast(self, req: ForecastRequest) -> PredictionResponse:
        regions = req.regions
        codes = [r.regionCode for r in regions]
        sampler, lat, lon = self._sampler(codes, [r.lat for r in regions], [r.lon for r in regions])
        series = [_Series(r.history) for r in regions]
        start64 = to_datetime64([req.start])[0]
        observed = [s.times[np.isfinite(s.values).any(axis=1)] for s in series]
        candidates = np.concatenate([t[t <= start64] for t in observed]) if observed else np.array([])
        if candidates.size == 0:
            raise RequestInvalidError("history không có quan trắc nào tại hoặc trước start")
        t0 = to_datetime(candidates.max())
        age = (req.start - t0).total_seconds() / 3600.0
        if age > self.max_init_age_hours:
            raise RequestInvalidError(f"Quan trắc mới nhất cách start {age:.0f} giờ (tối đa {self.max_init_age_hours})")

        step = timedelta(hours=self.step_hours)
        curr, _ = self._analysis(t0, series, sampler, lat, lon)
        prev, _ = self._analysis(t0 - step, series, sampler, lat, lon)
        times = output_times(req.start, req.hours, req.stepHours)
        leads = np.array([(t - t0).total_seconds() / 3600.0 for t in times])
        n_steps = int(math.ceil(leads.max() / self.step_hours))
        traj = self.stepper.rollout(self.net, prev[None], curr[None], t0, self.step_hours, n_steps)
        absolute = self._metrics(sampler.sample(traj)[:, 0])
        model_leads = np.arange(n_steps + 1, dtype=np.float64) * self.step_hours
        values = {m: _interp_leads(model_leads, absolute[m], leads) for m in METRIC_KEYS}
        results = []
        for j, code in enumerate(codes):
            hours = [HourMetrics(time=t, **{m: _finish(m, values[m][i, j]) for m in METRIC_KEYS})
                     for i, t in enumerate(times)]
            results.append(RegionResult(regionCode=code, hours=hours))
        return PredictionResponse(modelVersionId="", results=results)

    # ------------------------------------------------------------------ nội bộ

    def _sampler(self, codes: Sequence[str], lat: Sequence[float], lon: Sequence[float]):
        lat_arr = np.asarray(lat, dtype=np.float64)
        lon_arr = np.asarray(lon, dtype=np.float64)
        sampler = PointSampler(self.grid_lat, self.grid_lon, lat_arr, lon_arr)
        if sampler.outside.any():
            bad = [c for c, o in zip(codes, sampler.outside) if o]
            raise RequestInvalidError(
                f"Vùng nằm ngoài lưới model (lat {self.grid_lat.min():.2f}..{self.grid_lat.max():.2f}, "
                f"lon {self.grid_lon.min():.2f}..{self.grid_lon.max():.2f}): {', '.join(bad)}")
        return sampler, lat_arr, lon_arr

    def _background(self, t: datetime) -> np.ndarray:
        month, slot = climatology_slot([t], self.slots_per_day)
        return self.climatology[int(month[0]), int(slot[0])].copy()

    def _analysis(self, at: datetime, series: Sequence["_Series"], sampler: PointSampler, lat: np.ndarray,
                  lon: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
        """(state vật lý (C, H, W), dị thường (C, H, W)) tại `at` từ giá trị chỉ số của các vùng."""
        norm = self.normalizer
        background = self._background(at)
        bg_points = sampler.sample(background)  # (C, N)
        at64 = to_datetime64([at])[0]
        observed = {m: np.array([s.value(m, at64, self.step_hours) for s in series]) for m in METRIC_KEYS}
        obs_state = observations_to_state(observed, {v: bg_points[norm.index[v]] for v in SURFACE_VARIABLES})
        innovations = np.full(bg_points.shape, np.nan, dtype=np.float64)
        for var, values in obs_state.items():
            innovations[norm.index[var]] = values - bg_points[norm.index[var]]
        anomaly = gaussian_analysis(self.grid_lat, self.grid_lon, lat, lon, innovations, self.analysis_length_km,
                                    self.analysis_noise)
        return norm.clamp_physical(background + anomaly), anomaly

    def _perturb(self, state: np.ndarray, perturbation: dict[str, np.ndarray]) -> np.ndarray:
        norm = self.normalizer
        as_dict = {v: state[norm.index[v]] for v in SURFACE_VARIABLES}
        changed = apply_metric_perturbation(as_dict, perturbation)
        out = state.copy()
        for v, arr in changed.items():
            out[norm.index[v]] = arr
        return norm.clamp_physical(out)

    def _metrics(self, sampled: np.ndarray) -> dict[str, np.ndarray]:
        """(K, C, N) vật lý -> chỉ số (K, N)."""
        return metrics_from_state({v: sampled[:, self.normalizer.index[v], :] for v in SURFACE_VARIABLES})

    @staticmethod
    def _response(codes: Sequence[str], times: Sequence[datetime], series: Sequence["_Series"],
                  effects: Optional[dict[str, np.ndarray]]) -> PredictionResponse:
        """Kết quả mô phỏng = baseline (+ hiệu ứng cộng hoặc x tỉ số theo chỉ số); giờ thiếu baseline -> null."""
        results = []
        for j, code in enumerate(codes):
            hours = []
            for i, t in enumerate(times):
                base = series[j].at(t)
                values: dict[str, Optional[float]] = {}
                for metric in METRIC_KEYS:
                    b = None if base is None else base.metric(metric)
                    if b is None:
                        values[metric] = None
                    elif effects is None:
                        values[metric] = _finish(metric, b)
                    elif metric in _RATIO_EPS:
                        values[metric] = _finish(metric, b * float(effects[metric][i, j]))
                    else:
                        values[metric] = _finish(metric, b + float(effects[metric][i, j]))
                hours.append(HourMetrics(time=t, **values))
            results.append(RegionResult(regionCode=code, hours=hours))
        return PredictionResponse(modelVersionId="", results=results)


class _Series:
    """Chuỗi giờ của một vùng: tra theo thời điểm chính xác và lấy giá trị nội suy / trung bình cho phân tích."""

    def __init__(self, hours: Sequence[HourMetrics]) -> None:
        ordered = sorted(hours, key=lambda h: h.time)
        self.times = to_datetime64([h.time for h in ordered])
        self.values = np.array([[np.nan if h.metric(m) is None else h.metric(m) for m in METRIC_KEYS]
                                for h in ordered], dtype=np.float64).reshape(len(ordered), len(METRIC_KEYS))
        self._by_time = {int(t.astype("datetime64[s]").astype(np.int64)): h for t, h in zip(self.times, ordered)}

    def at(self, t: datetime) -> Optional[HourMetrics]:
        return self._by_time.get(int(to_datetime64([t])[0].astype(np.int64)))

    def value(self, metric: str, at: np.datetime64, step_hours: int) -> float:
        col = METRIC_KEYS.index(metric)
        window = step_hours if metric == "precipitation" else 0
        return series_value(self.times, self.values[:, col], at, mean_window_hours=window)


def _interp_leads(model_leads: np.ndarray, values: np.ndarray, leads: np.ndarray) -> np.ndarray:
    """values (K, N) theo model_leads -> (T, N) theo leads (giữ giá trị biên ngoài khoảng)."""
    if values.shape[0] == 1:
        return np.repeat(values, len(leads), axis=0)
    return np.stack([np.interp(leads, model_leads, values[:, j]) for j in range(values.shape[1])], axis=1)


def _finish(metric: str, value: float) -> Optional[float]:
    if value is None or not math.isfinite(value):
        return None
    lo, hi = _BOUNDS.get(metric, (None, None))
    if lo is not None:
        value = max(lo, value)
    if hi is not None:
        value = min(hi, value)
    return round(float(value), _DECIMALS)


def _resolve_device(torch: Any, wanted: str) -> Any:
    if wanted == "auto":
        return torch.device("cuda" if torch.cuda.is_available() else "cpu")
    if wanted.startswith("cuda") and not torch.cuda.is_available():
        log.warning("Không có CUDA, UNetEmulator chạy trên CPU")
        return torch.device("cpu")
    return torch.device(wanted)
