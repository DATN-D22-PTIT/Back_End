"""UNetEmulator: plugin phục vụ artifact do ai-training (training/export.py) xuất (emulator lưới WeatherTwin-Net, bước 6 giờ).

Artifact (thư mục artifactPath):
    model.json        manifest (entrypoint "models_impl.unet_emulator:UNetEmulator")
    model.pt          trọng số: "format": "state_dict" (mặc định; kiến trúc lấy từ manifest "architecture", vd.
                      models_impl.networks.unet:UNet) hoặc "torchscript" (tự chứa kiến trúc)
    stats.json        thống kê chuẩn hóa từng biến (chỉ tính trên tập train) + static
    static.npz        lat, lon (lưới), static (S, H, W) thô, static_names
    climatology.npz   clim (12 tháng, 4 khung giờ, C, H, W) vật lý - trường nền khi dựng điều kiện ban đầu

Ánh xạ request cấp tỉnh <-> lưới:
1. Điều kiện ban đầu = khí hậu (tháng, khung giờ) + dị thường nội suy tối ưu (OI, hiệp phương sai Gauss) từ giá trị
   baseline của các tỉnh tại t0 (mưa: trung bình 6 giờ). Độ dài tương quan / tỉ số nhiễu: analysis.lengthScaleKm / noise,
   riêng từng biến theo analysis.byVariable (ước lượng bằng ai-training/training/calibrate_analysis.py). Biến không có giá trị (tầng cao) giữ khí hậu.
   Trạng thái t0 - 6h: khí hậu tại t0 - 6h + cùng dị thường.
2. Mô phỏng: điều chỉnh của từng tỉnh (global, area ghi đè) được trải ra lưới (đủ giá trị trong bán kính
   perturbationRadiusKm quanh tâm tỉnh - hoặc bán kính tương đương √(areaKm2 / π) của từng tỉnh khi
   perturbationRadiusFromArea = true - tắt dần Gauss perturbationLengthScaleKm ra ngoài vùng kịch bản, riêng từng tham số
   theo perturbationLengthScaleKmByParam) và áp như nhiễu điều kiện ban đầu; cuộn song song bản đối chứng và bản nhiễu. Kết quả tại tỉnh =
   baseline + (nhiễu - đối chứng) (tỉ số nhiễu / đối chứng với mưa, tốc độ gió), nội suy song tuyến tại lat / lon và nội
   suy tuyến tính theo thời gian từ bước 6 giờ về bước giờ của request.
Chỉ phục vụ mô phỏng (SIMULATION); hệ thống không dùng AI để dự báo.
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
from app.events import EventState
from app.models.base import ModelMeta, WeatherModel
from app.schemas import (
    METRIC_KEYS,
    HourMetrics,
    PredictionResponse,
    RegionResult,
    SimulateRequest,
    SimulationMode,
    output_times,
)
from models_impl.emulator_core import (
    SURFACE_VARIABLES,
    EmulatorStepper,
    Normalizer,
    PointSampler,
    apply_metric_perturbation,
    climatology_slot,
    dewpoint,
    gaussian_analysis,
    metrics_from_state,
    observations_to_state,
    relative_humidity,
    series_value,
    spread_point_values,
    to_datetime64,
)

log = logging.getLogger(__name__)

# Chỉ số kiểu phần trăm: kết quả = baseline * (nhiễu + eps) / (đối chứng + eps).
_RATIO_EPS = {"precipitation": 0.05, "windSpeed": 0.3}
_RATIO_MAX = 10.0
_BOUNDS = {"humidity": (0.0, 100.0), "cloudCover": (0.0, 100.0), "precipitation": (0.0, None), "windSpeed": (0.0, None)}
_DECIMALS = 2
# Biến bề mặt được giữ theo từng chỉ số điều chỉnh khi SUSTAINED (độ ẩm: điểm sương, tính riêng trong _sustain).
_SUSTAINED_VARIABLES = {"temperature": ("t2m",), "windSpeed": ("u10", "v10"), "precipitation": ("tp",),
                        "pressure": ("msl",), "cloudCover": ("tcc",)}


class UNetEmulator(WeatherModel):
    """Emulator U-Net cho mô phỏng what-if (SIMULATION)."""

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
        self.analysis_by_variable: dict[str, dict[str, float]] = {}
        self.perturbation_radius_from_area = False
        self.perturbation_length_by_param: dict[str, float] = {}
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
        self.analysis_by_variable = {str(v): {k: float(x) for k, x in (cfg or {}).items() if k in ("lengthScaleKm", "noise")}
                                     for v, cfg in (analysis.get("byVariable") or {}).items()}
        simulation = manifest.get("simulation") or {}
        self.perturbation_radius_km = float(simulation.get("perturbationRadiusKm", self.perturbation_radius_km))
        self.perturbation_length_km = float(simulation.get("perturbationLengthScaleKm", self.perturbation_length_km))
        self.perturbation_blend_km = float(simulation.get("perturbationBlendKm", self.perturbation_blend_km))
        self.perturbation_radius_from_area = bool(simulation.get("perturbationRadiusFromArea", False))
        self.perturbation_length_by_param = {str(k): float(v) for k, v in
                                             (simulation.get("perturbationLengthScaleKmByParam") or {}).items()}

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
        # Chỉ các tỉnh có điều chỉnh (thuộc kịch bản) tham gia trải ra lưới; tỉnh không điều chỉnh vẫn dùng để dựng điều kiện
        # ban đầu và đọc kết quả nhưng không "chặn" vùng điều chỉnh (như khi hiệu chỉnh tham số, training.simulation_checks).
        active = np.any(values != 0, axis=0)
        s_lat, s_lon, s_values = lat[active], lon[active], values[:, active]
        s_radii = np.asarray(self._perturbation_radii([r.areaKm2 for r in regions]), dtype=np.float64)[active]
        decays = [self.perturbation_length_by_param.get(k, self.perturbation_length_km) for k in keys]
        fields = spread_point_values(self.grid_lat, self.grid_lon, s_lat, s_lon, s_values, s_radii, decays,
                                     self.perturbation_blend_km)
        perturbation = {k: fields[i] for i, k in enumerate(keys)}
        pert_curr = self._perturb(curr, perturbation)
        pert_prev = self._perturb(prev, perturbation)

        after_step = None
        if req.mode == SimulationMode.SUSTAINED:
            # Duy trì điều chỉnh suốt thời gian mô phỏng: sau mỗi bước, chỉ kéo chỉ số ĐƯỢC ĐIỀU CHỈNH của thành viên kịch bản
            # về (thành viên đối chứng + điều chỉnh) theo trọng số phủ của chỉ số đó (1 trong lõi vùng kịch bản, tắt dần ra
            # ngoài giống trường điều chỉnh); các chỉ số khác và ngoài vùng do model tự tính.
            mask = (s_values != 0).astype(np.float64)
            weights = spread_point_values(self.grid_lat, self.grid_lon, s_lat, s_lon, mask, s_radii, decays,
                                          self.perturbation_blend_km)
            after_step = self._sustain(perturbation, {k: np.clip(weights[i], 0.0, 1.0) for i, k in enumerate(keys)})

        n_steps = int(math.ceil(leads.max() / self.step_hours)) if leads.size else 0
        traj = self.stepper.rollout(self.net, np.stack([prev, pert_prev]), np.stack([curr, pert_curr]), t0,
                                    self.step_hours, n_steps, after_step)
        sampled = sampler.sample(traj)  # (n + 1, 2, C, N)
        effects = self._effects(self._metrics(sampled[:, 0]), self._metrics(sampled[:, 1]), leads)
        return self._response(codes, times, series, effects)

    def simulate_event(self, req: SimulateRequest, event: EventState) -> PredictionResponse:
        """Trạng thái ban đầu = bản đồ ERA5 cả vùng lúc bắt đầu đợt. Bản kịch bản: độ lệch so với khí hậu của mọi biến trong
        vùng khối khí (event.forcing_weights) nhân với strength; kết quả = baseline + (kịch bản - đối chứng), như simulate.
        replay = bản đối chứng (model tự tái hiện đợt, không dùng baseline)."""
        if event.variables != tuple(self.normalizer.variables) or not np.allclose(event.lat, self.grid_lat) \
                or not np.allclose(event.lon, self.grid_lon):
            raise RequestInvalidError(f"Đợt {event.info.id} không cùng lưới / biến với model")
        regions = req.regions
        codes = [r.regionCode for r in regions]
        sampler, _, _ = self._sampler(codes, [r.lat for r in regions], [r.lon for r in regions])
        series = [_Series(r.baseline) for r in regions]
        times = output_times(req.start, req.hours, req.stepHours)
        leads = np.array([(t - req.start).total_seconds() / 3600.0 for t in times])
        extra = (req.event.strength - 1.0) * event.forcing_weights()

        def members(state: np.ndarray, at: datetime) -> np.ndarray:
            background = self._background(at)
            state = self.normalizer.clamp_physical(state)
            return np.stack([state, self.normalizer.clamp_physical(state + (state - background) * extra)])

        step = timedelta(hours=self.step_hours)
        n_steps = int(math.ceil(leads.max() / self.step_hours)) if leads.size else 0
        traj = self.stepper.rollout(self.net, members(event.prev, req.start - step).astype(np.float32),
                                    members(event.curr, req.start).astype(np.float32), req.start, self.step_hours, n_steps, None)
        sampled = sampler.sample(traj)
        control = self._metrics(sampled[:, 0])
        response = self._response(codes, times, series, self._effects(control, self._metrics(sampled[:, 1]), leads))
        model_leads = np.arange(n_steps + 1, dtype=np.float64) * self.step_hours
        # Hướng gió: bỏ bước nhảy 360 độ trước khi nội suy theo thời gian.
        control["windDirection"] = np.unwrap(control["windDirection"], axis=0, period=360.0)
        values = {m: _interp_leads(model_leads, control[m], leads) for m in (*METRIC_KEYS, "windDirection")}
        replay = [RegionResult(regionCode=code, hours=[
            HourMetrics(time=t, **{m: _finish(m, values[m][i, j]) for m in METRIC_KEYS},
                        windDirection=round(float(values["windDirection"][i, j]) % 360.0, 1))
            for i, t in enumerate(times)]) for j, code in enumerate(codes)]
        return response.model_copy(update={"replay": replay})

    # ------------------------------------------------------------------ nội bộ

    def _effects(self, control: dict[str, np.ndarray], perturbed: dict[str, np.ndarray],
                 leads: np.ndarray) -> dict[str, np.ndarray]:
        """Tác động của kịch bản theo từng hạn (T, N): hiệu nhiễu - đối chứng, hoặc tỉ số với mưa / tốc độ gió."""
        model_leads = np.arange(control["temp"].shape[0], dtype=np.float64) * self.step_hours
        effects: dict[str, np.ndarray] = {}
        for metric in METRIC_KEYS:
            if metric in _RATIO_EPS:
                eps = _RATIO_EPS[metric]
                effect = np.clip((perturbed[metric] + eps) / (control[metric] + eps), 0.0, _RATIO_MAX)
            else:
                effect = perturbed[metric] - control[metric]
            effects[metric] = _interp_leads(model_leads, effect, leads)  # (T, N)
        # Độ lệch góc gió (độ, [-180, 180]) để cộng vào hướng gió baseline.
        dir_diff = (perturbed["windDirection"] - control["windDirection"] + 180.0) % 360.0 - 180.0
        effects["windDirection"] = _interp_leads(model_leads, dir_diff, leads)
        return effects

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
        observed["windDirection"] = np.array([s.wind_direction(at64) for s in series])
        obs_state = observations_to_state(observed, {v: bg_points[norm.index[v]] for v in SURFACE_VARIABLES})
        innovations = np.full(bg_points.shape, np.nan, dtype=np.float64)
        for var, values in obs_state.items():
            innovations[norm.index[var]] = values - bg_points[norm.index[var]]
        variables = norm.variables
        lengths = [self.analysis_by_variable.get(v, {}).get("lengthScaleKm", self.analysis_length_km) for v in variables]
        noises = [self.analysis_by_variable.get(v, {}).get("noise", self.analysis_noise) for v in variables]
        anomaly = gaussian_analysis(self.grid_lat, self.grid_lon, lat, lon, innovations, lengths, noises)
        return norm.clamp_physical(background + anomaly), anomaly

    def _perturbation_radii(self, areas: Sequence[Optional[float]]) -> list[float]:
        """Bán kính lõi vùng điều chỉnh của từng tỉnh: √(diện tích / π) khi bật perturbationRadiusFromArea và có diện tích,
        còn lại perturbationRadiusKm."""
        if not self.perturbation_radius_from_area:
            return [self.perturbation_radius_km] * len(areas)
        return [math.sqrt(a / math.pi) if a else self.perturbation_radius_km for a in areas]

    def _sustain(self, perturbation: dict[str, np.ndarray], weights: dict[str, np.ndarray]):
        """Hàm gọi sau mỗi bước cuộn (state (2, C, H, W): [đối chứng, kịch bản]) cho chế độ SUSTAINED. weights: trọng số phủ
        (H, W) theo chỉ số được điều chỉnh; chỉ số không điều chỉnh giữ nguyên giá trị model tính."""
        index = self.normalizer.index
        pinned = {v: weights[k] for k, variables in _SUSTAINED_VARIABLES.items() if k in weights for v in variables}

        def after_step(state: np.ndarray) -> np.ndarray:
            target = self._perturb(state[0], perturbation)
            out = state.copy()
            for var, weight in pinned.items():
                c = index[var]
                out[1, c] = state[1, c] + weight * (target[c] - state[1, c])
            if "humidity" in weights:
                # Độ ẩm tương đối phụ thuộc nhiệt độ của chính bản kịch bản -> tính lại điểm sương từ độ ẩm đích.
                t, d = index["t2m"], index["d2m"]
                goal = dewpoint(out[1, t], relative_humidity(target[t], target[d]))
                out[1, d] = state[1, d] + weights["humidity"] * (goal - state[1, d])
            out[1] = self.normalizer.clamp_physical(out[1])
            return out

        return after_step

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
                b_dir = None if base is None else base.windDirection
                if b_dir is None:
                    values["windDirection"] = None
                elif effects is None:
                    values["windDirection"] = round(float(b_dir) % 360.0, 1)
                else:
                    values["windDirection"] = round((float(b_dir) + float(effects["windDirection"][i, j])) % 360.0, 1)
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
        self.wind_dirs = np.array([np.nan if h.windDirection is None else h.windDirection for h in ordered],
                                  dtype=np.float64)
        self._by_time = {int(t.astype("datetime64[s]").astype(np.int64)): h for t, h in zip(self.times, ordered)}

    def at(self, t: datetime) -> Optional[HourMetrics]:
        return self._by_time.get(int(to_datetime64([t])[0].astype(np.int64)))

    def value(self, metric: str, at: np.datetime64, step_hours: int) -> float:
        col = METRIC_KEYS.index(metric)
        window = step_hours if metric == "precipitation" else 0
        return series_value(self.times, self.values[:, col], at, mean_window_hours=window)

    def wind_direction(self, at: np.datetime64) -> float:
        """Nội suy tròn theo sin/cos để không bị nhảy góc ở 0°/360°."""
        valid = np.isfinite(self.wind_dirs)
        if not valid.any():
            return float("nan")
        rad = np.radians(self.wind_dirs[valid])
        s = series_value(self.times[valid], np.sin(rad), at, mean_window_hours=0)
        c = series_value(self.times[valid], np.cos(rad), at, mean_window_hours=0)
        if not (math.isfinite(s) and math.isfinite(c)) or (abs(s) < 1e-9 and abs(c) < 1e-9):
            return float("nan")
        return float(np.degrees(np.arctan2(s, c)) % 360.0)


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
