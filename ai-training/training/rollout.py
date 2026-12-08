"""Đánh giá cuộn tự hồi quy nhiều bước (6 h, 12 h, ... ) so với persistence và khí hậu.

    python -m training.rollout --run runs/unet --steps 12                    # 72 giờ, tập test, checkpoint best.pt
    python -m training.rollout --run runs/unet --split val --steps 12        # tập val (dùng để CHỌN model)
    python -m training.rollout --artifact ../ai-engine/artifacts/weathertwin-1.0.0 --store data/era5_6h --update-artifact
    python -m training.rollout --run runs/x --obs-parquet data/openmeteo_archive   # thêm đánh giá tại tâm 34 tỉnh
    python -m training.rollout --run runs/x --save-maps                       # thêm bản đồ RMSE từng ô (24 h, 72 h)

Chấm trên hai vùng: "all" (cả vùng tính toán của model) và "vn" (các ô có tâm nằm trong lãnh thổ Việt Nam - ranh giới 34
tỉnh, `database/mongodb/data/provinces-34.geojson`). Mỗi vùng: RMSE 6 chỉ số service2 theo hạn (model / persistence /
climatology), ACC (tương quan dị thường so với khí hậu) từng biến state, CSI / POD / FAR của mưa theo ngưỡng (mm/h, trung
bình 6 giờ). Kèm thời gian chạy một bước / mẫu. Kho dữ liệu tự cắt đúng lưới của model (model vùng hẹp chấm được trên
kho vùng tính toán).

Kết quả: bảng in ra + JSON (--out, mặc định <run>/rollout_<split>.json). --update-artifact ghi rmse_<chỉ số>_<hạn>h
(24/48/72 h, vùng vn nếu có) vào metrics của model.json để register_model đưa lên ai_model_versions.
"""

from __future__ import annotations

import argparse
import json
import logging
import math
import time
from pathlib import Path
from typing import Any, Optional

import numpy as np

from models_impl.emulator_core import (
    METRIC_KEYS,
    SURFACE_VARIABLES,
    EmulatorStepper,
    Normalizer,
    PointSampler,
    climatology_slot,
    metrics_from_state,
)
from training.common import load_config, resolve_device, resolve_path, save_json, setup_logging

log = logging.getLogger("training.rollout")
SUMMARY_LEADS = (24, 48, 72)
# Ngưỡng mưa để chấm CSI / POD / FAR (mm/h, trung bình 6 giờ; ≈ 0,6 / 3 / 12 mm trong 6 giờ): chỉ là ngưỡng đánh giá, không
# gắn nhãn cường độ mưa (QĐ 18/2021 định nghĩa mưa to theo tổng 24 giờ, xem docs/tieu-chuan-khi-tuong.md).
CSI_THRESHOLDS = (0.1, 0.5, 2.0)
MAP_LEADS = (24, 72)
MAP_VARIABLES = ("t2m", "msl")


class Engine:
    """Mạng + chuẩn hóa + khí hậu + lưới, nạp từ thư mục run (checkpoint) hoặc artifact."""

    def __init__(self, net: Any, stepper: EmulatorStepper, normalizer: Normalizer, clim: np.ndarray,
                 step_hours: int, lat: np.ndarray, lon: np.ndarray, parameters: Optional[int] = None) -> None:
        self.net, self.stepper, self.normalizer, self.clim, self.step_hours = net, stepper, normalizer, clim, step_hours
        self.lat, self.lon, self.parameters = np.asarray(lat), np.asarray(lon), parameters

    @staticmethod
    def from_run(run_dir: Path, checkpoint: str, device: Any) -> "Engine":
        import torch

        from models_impl.networks import build_network, count_parameters

        stats = json.loads((run_dir / "stats.json").read_text(encoding="utf-8"))
        normalizer = Normalizer.from_json(stats["variables"])
        ckpt = torch.load(run_dir / checkpoint, map_location=device, weights_only=False)
        net = build_network(ckpt["architecture"]).to(device)
        net.load_state_dict(ckpt["model"])
        net.eval()
        with np.load(run_dir / "static.npz", allow_pickle=False) as st:
            raw, lat, lon = st["static"], st["lat"], st["lon"]
        static_norm = np.stack([(raw[i] - s["mean"]) / s["std"] for i, s in enumerate(stats["static"])]) \
            if stats.get("static") else raw[:0]
        with np.load(run_dir / "climatology.npz", allow_pickle=False) as c:
            clim = c["clim"]
        return Engine(net, EmulatorStepper(normalizer, static_norm, device), normalizer, clim,
                      int(stats.get("stepHours", 6)), lat, lon, count_parameters(net))

    @staticmethod
    def from_artifact(artifact: Path, device: str) -> "Engine":
        from app.models.base import ModelMeta
        from models_impl.unet_emulator import UNetEmulator

        manifest = json.loads((artifact / "model.json").read_text(encoding="utf-8"))
        model = UNetEmulator()
        model.load(artifact, ModelMeta(id="eval", name="eval", version="0", purpose="SIMULATION", status="TESTING",
                                       artifact_dir=artifact, manifest=manifest, device=device))
        params = sum(p.numel() for p in model.net.parameters()) if hasattr(model.net, "parameters") else None
        return Engine(model.net, model.stepper, model.normalizer, model.climatology, model.step_hours,
                      model.grid_lat, model.grid_lon, params)


class SkillAccumulator:
    def __init__(self, n_leads: int) -> None:
        self.se: dict[tuple[str, str], np.ndarray] = {}
        self.n: dict[tuple[str, str], np.ndarray] = {}
        self.n_leads = n_leads

    def add(self, source: str, metric: str, lead: int, err: np.ndarray) -> None:
        err = err[np.isfinite(err)]
        key = (source, metric)
        if key not in self.se:
            self.se[key] = np.zeros(self.n_leads)
            self.n[key] = np.zeros(self.n_leads)
        self.se[key][lead] += float((err ** 2).sum())
        self.n[key][lead] += err.size

    def rmse(self) -> dict[str, dict[str, list[Optional[float]]]]:
        out: dict[str, dict[str, list[Optional[float]]]] = {}
        for (source, metric), se in self.se.items():
            n = self.n[(source, metric)]
            out.setdefault(metric, {})[source] = [None if n[k] == 0 else round(math.sqrt(se[k] / n[k]), 4)
                                                  for k in range(self.n_leads)]
        return out


class MeanAccumulator:
    """Trung bình theo hạn của một đại lượng tính cho từng mẫu (ACC)."""

    def __init__(self, n_leads: int) -> None:
        self.sum: dict[tuple[str, str], np.ndarray] = {}
        self.n: dict[tuple[str, str], np.ndarray] = {}
        self.n_leads = n_leads

    def add(self, source: str, key: str, lead: int, values: np.ndarray) -> None:
        values = values[np.isfinite(values)]
        k = (source, key)
        if k not in self.sum:
            self.sum[k] = np.zeros(self.n_leads)
            self.n[k] = np.zeros(self.n_leads)
        self.sum[k][lead] += float(values.sum())
        self.n[k][lead] += values.size

    def result(self) -> dict[str, dict[str, list[Optional[float]]]]:
        out: dict[str, dict[str, list[Optional[float]]]] = {}
        for (source, key), s in self.sum.items():
            n = self.n[(source, key)]
            out.setdefault(key, {})[source] = [None if n[i] == 0 else round(s[i] / n[i], 4) for i in range(self.n_leads)]
        return out


class CategoryAccumulator:
    """Bảng tiếp liên (đúng / sót / báo sai) của sự kiện "mưa >= ngưỡng" -> CSI, POD, FAR theo hạn."""

    def __init__(self, n_leads: int) -> None:
        self.counts: dict[tuple[str, float], np.ndarray] = {}
        self.n_leads = n_leads

    def add(self, source: str, threshold: float, lead: int, pred: np.ndarray, truth: np.ndarray) -> None:
        k = (source, threshold)
        if k not in self.counts:
            self.counts[k] = np.zeros((self.n_leads, 3))
        p, o = pred >= threshold, truth >= threshold
        self.counts[k][lead] += [float((p & o).sum()), float((~p & o).sum()), float((p & ~o).sum())]

    def result(self) -> dict[str, dict[str, dict[str, list[Optional[float]]]]]:
        out: dict[str, dict[str, dict[str, list[Optional[float]]]]] = {}
        for (source, thr), c in self.counts.items():
            hits, misses, false = c[:, 0], c[:, 1], c[:, 2]
            ratio = lambda a, b: [None if b[i] == 0 else round(float(a[i] / b[i]), 4) for i in range(self.n_leads)]  # noqa: E731
            out.setdefault(f"{thr:g}", {})[source] = {"csi": ratio(hits, hits + misses + false),
                                                      "pod": ratio(hits, hits + misses),
                                                      "far": ratio(false, hits + false)}
        return out


class RegionScores:
    def __init__(self, n_leads: int) -> None:
        self.rmse = SkillAccumulator(n_leads)
        self.acc = MeanAccumulator(n_leads)
        self.csi = CategoryAccumulator(n_leads)

    def result(self) -> dict[str, Any]:
        return {"rmse": self.rmse.rmse(), "acc": self.acc.result(), "csi": self.csi.result()}


def _metrics(engine: Engine, state: np.ndarray) -> dict[str, np.ndarray]:
    """state (..., C, X) -> 6 chỉ số (..., X)."""
    idx = engine.normalizer.index
    return metrics_from_state({v: state[..., idx[v], :] for v in SURFACE_VARIABLES})


def anomaly_correlation(pred: np.ndarray, truth: np.ndarray, clim: np.ndarray) -> np.ndarray:
    """(B, X) -> (B,) tương quan dị thường (so với khí hậu) trên các ô."""
    a, b = pred - clim, truth - clim
    den = np.sqrt((a * a).sum(axis=-1) * (b * b).sum(axis=-1))
    return np.where(den > 0, (a * b).sum(axis=-1) / np.where(den > 0, den, 1.0), np.nan)


def evaluate_grid(engine: Engine, store, indices: np.ndarray, steps: int, batch: int,
                  points: Optional[PointSampler] = None, obs: Optional[dict] = None,
                  regions: Optional[dict[str, Optional[np.ndarray]]] = None, save_maps: bool = False) -> dict[str, Any]:
    regions = regions if regions is not None else {"all": None}
    order = [store.variables.index(v) for v in engine.normalizer.variables]
    variables = engine.normalizer.variables
    tp = variables.index("tp")
    scores = {name: RegionScores(steps + 1) for name in regions}
    point = SkillAccumulator(steps + 1)
    step_s = np.timedelta64(engine.step_hours * 3600, "s")
    h, w = len(store.lat), len(store.lon)
    map_leads = [lead for lead in MAP_LEADS if lead % engine.step_hours == 0 and lead // engine.step_hours <= steps]
    map_vars = [v for v in MAP_VARIABLES if v in variables]
    maps_se = {(v, lead): np.zeros((h, w)) for v in map_vars for lead in map_leads}
    maps_n = 0
    run_seconds, run_steps = 0.0, 0
    for b in range(0, len(indices), batch):
        sel = indices[b:b + batch]
        prev = np.asarray(store.data[sel - 1], dtype=np.float32)[:, order]
        curr = np.asarray(store.data[sel], dtype=np.float32)[:, order]
        started = time.perf_counter()
        traj = engine.stepper.rollout(engine.net, prev, curr, store.times[sel], engine.step_hours, steps)
        run_seconds += time.perf_counter() - started
        run_steps += steps * len(sel)
        maps_n += len(sel)
        for k in range(1, steps + 1):
            truth = np.asarray(store.data[sel + k], dtype=np.float32)[:, order]
            month, slot = climatology_slot(store.times[sel + k], engine.clim.shape[1])
            clim = engine.clim[month, slot]
            sources = (("model", traj[k]), ("persistence", curr), ("climatology", clim))
            for name, mask in regions.items():
                pick = (lambda a: a.reshape(a.shape[0], a.shape[1], -1)) if mask is None \
                    else (lambda a, m=mask: a[..., m])  # noqa: E731
                t_flat, c_flat = pick(truth), pick(clim)
                t_metrics = _metrics(engine, t_flat)
                sc = scores[name]
                for source, pred in sources:
                    p_flat = pick(pred)
                    p_metrics = _metrics(engine, p_flat)
                    for m in METRIC_KEYS:
                        sc.rmse.add(source, m, k, p_metrics[m] - t_metrics[m])
                    if source == "climatology":
                        continue
                    for c, var in enumerate(variables):
                        sc.acc.add(source, var, k, anomaly_correlation(p_flat[:, c], t_flat[:, c], c_flat[:, c]))
                    for thr in CSI_THRESHOLDS:
                        sc.csi.add(source, thr, k, p_flat[:, tp], t_flat[:, tp])
            lead_h = k * engine.step_hours
            if save_maps and lead_h in map_leads:
                for v in map_vars:
                    c = variables.index(v)
                    maps_se[(v, lead_h)] += ((traj[k][:, c] - truth[:, c]) ** 2).sum(axis=0)
            if points is not None and obs is not None:
                valid_times = store.times[sel] + k * step_s
                sampled = _metrics(engine, points.sample(traj[k]))
                observed = obs["lookup"](valid_times)  # dict metric -> (B, N)
                persist = _metrics(engine, points.sample(curr))
                for m in METRIC_KEYS:
                    point.add("model", m, k, sampled[m] - observed[m])
                    point.add("persistence", m, k, persist[m] - observed[m])
    region_results = {name: sc.result() for name, sc in scores.items()}
    result = {"leadsHours": [k * engine.step_hours for k in range(steps + 1)], "grid": region_results["all"]["rmse"],
              "regions": region_results, "samples": int(len(indices)),
              "regionCells": {name: int(h * w if m is None else m.sum()) for name, m in regions.items()},
              "secondsPerStep": round(run_seconds / max(run_steps, 1), 5), "parameters": engine.parameters}
    if points is not None:
        result["provinces"] = point.rmse()
    if save_maps and maps_n:
        result["maps"] = {f"rmse_{v}_{lead}h": np.sqrt(maps_se[(v, lead)] / maps_n) for v in map_vars for lead in map_leads}
    return result


def observation_lookup(paths: list[str], provinces, step_hours: int):
    """Tra quan trắc tỉnh tại các mốc (mưa: trung bình step_hours giờ trước mốc)."""
    from training.datasets.stations import load_observations, to_hourly_cube

    df = load_observations(paths, regions=[p.code for p in provinces])
    times, regions, cube = to_hourly_cube(df, METRIC_KEYS)
    col = {code: j for j, code in enumerate(regions)}
    order = [col.get(p.code) for p in provinces]
    t0 = times[0]
    precip = METRIC_KEYS.index("precipitation")

    def lookup(valid_times: np.ndarray) -> dict[str, np.ndarray]:
        out = {m: np.full((len(valid_times), len(provinces)), np.nan, dtype=np.float32) for m in METRIC_KEYS}
        for b, t in enumerate(valid_times):
            i = int((t - t0) / np.timedelta64(3600, "s"))
            if i < 0 or i >= len(times):
                continue
            for n, j in enumerate(order):
                if j is None:
                    continue
                for k, m in enumerate(METRIC_KEYS):
                    if k == precip:
                        lo = max(0, i - step_hours + 1)
                        window = cube[lo:i + 1, j, k]
                        out[m][b, n] = np.nanmean(window) if np.isfinite(window).any() else np.nan
                    else:
                        out[m][b, n] = cube[i, j, k]
        return out

    return {"lookup": lookup}


def summary(result: dict[str, Any], step_hours: int) -> dict[str, float]:
    """Chỉ số phẳng (số) cho model.json / ai_model_versions: RMSE 6 chỉ số và ACC t2m / msl tại 24 / 48 / 72 h, ưu tiên
    vùng Việt Nam."""
    regions = result.get("regions") or {}
    region = regions.get("vn") if result.get("regionCells", {}).get("vn") else regions.get("all")
    region = region or {"rmse": result["grid"], "acc": {}}
    flat: dict[str, float] = {}
    for lead in SUMMARY_LEADS:
        k = lead // step_hours
        for metric, sources in region["rmse"].items():
            values = sources.get("model") or []
            if k < len(values) and values[k] is not None:
                flat[f"rmse_{metric}_{lead}h"] = values[k]
        for var in ("t2m", "msl"):
            values = (region.get("acc", {}).get(var) or {}).get("model") or []
            if k < len(values) and values[k] is not None:
                flat[f"acc_{var}_{lead}h"] = values[k]
    return flat


def print_table(result: dict[str, Any], region: str = "all") -> None:
    leads = result["leadsHours"]
    table = result.get("provinces") if region == "provinces" else (result.get("regions", {}).get(region) or {}).get("rmse")
    for metric, sources in (table or {}).items():
        print(f"\n[{region}] RMSE {metric}")
        print("  lead(h) " + " ".join(f"{h:>7d}" for h in leads[1:]))
        for source, values in sources.items():
            print(f"  {source:<11}" + " ".join(f"{(v if v is not None else float('nan')):7.3f}" for v in values[1:]))


def main(argv: Optional[list[str]] = None) -> dict[str, Any]:
    parser = argparse.ArgumentParser(description="Đánh giá cuộn nhiều bước của emulator")
    parser.add_argument("--run", help="thư mục run (config.yaml, stats.json, best.pt...)")
    parser.add_argument("--artifact", help="thư mục artifact đã export (thay cho --run)")
    parser.add_argument("--checkpoint", default="best.pt")
    parser.add_argument("--store", help="kho dữ liệu (mặc định data.store / kho tổng hợp của run)")
    parser.add_argument("--split", default="test", choices=["train", "val", "test"])
    parser.add_argument("--range", nargs=2, metavar=("START", "END"), help="khoảng thời gian thay cho --split")
    parser.add_argument("--steps", type=int, default=12, help="số bước 6 giờ (12 = 72 giờ)")
    parser.add_argument("--stride", type=int, default=4, help="lấy 1 mốc khởi tạo mỗi N mốc (4 = mỗi ngày)")
    parser.add_argument("--max-samples", type=int, default=365)
    parser.add_argument("--batch-size", type=int, default=8)
    parser.add_argument("--device", default="auto")
    parser.add_argument("--no-vn", action="store_true", help="không chấm riêng vùng Việt Nam")
    parser.add_argument("--save-maps", action="store_true", help="lưu bản đồ RMSE từng ô (t2m, msl ở 24 h, 72 h)")
    parser.add_argument("--obs-parquet", nargs="*", help="parquet quan trắc theo tỉnh để đánh giá tại tâm tỉnh")
    parser.add_argument("--out", help="file JSON kết quả")
    parser.add_argument("--update-artifact", action="store_true", help="ghi rmse_*_24/48/72h vào model.json")
    args = parser.parse_args(argv)
    setup_logging()
    if not args.run and not args.artifact:
        raise SystemExit("Cần --run hoặc --artifact")

    from training.datasets.gridded import GriddedStore

    device = resolve_device(args.device)
    run_dir = resolve_path(args.run) if args.run else None
    cfg = load_config(run_dir / "config.yaml") if run_dir else {}
    if args.artifact:
        engine = Engine.from_artifact(resolve_path(args.artifact), str(device))
        if not run_dir:
            # Không có run: lấy cách chia train / val / test đã ghi trong manifest lúc export.
            manifest = json.loads((resolve_path(args.artifact) / "model.json").read_text(encoding="utf-8"))
            cfg = {"data": {"split": (manifest.get("training") or {}).get("split")}}
    else:
        engine = Engine.from_run(run_dir, args.checkpoint, device)
    if args.store:
        store_dir = resolve_path(args.store)
    elif run_dir and (cfg.get("data") or {}).get("synthetic"):
        store_dir = run_dir / "synthetic_store"
    elif (cfg.get("data") or {}).get("store"):
        store_dir = resolve_path(cfg["data"]["store"])
    else:
        raise SystemExit("Thiếu --store")
    # Cắt kho đúng lưới của model (model vùng hẹp chấm trên kho vùng tính toán).
    crop = [float(engine.lat.max()), float(engine.lon.min()), float(engine.lat.min()), float(engine.lon.max())]
    store = GriddedStore(store_dir, crop=crop)
    if (len(store.lat), len(store.lon)) != (len(engine.lat), len(engine.lon)):
        raise SystemExit(f"Lưới kho {len(store.lat)}x{len(store.lon)} khác lưới model {len(engine.lat)}x{len(engine.lon)}")
    if args.range:
        start, end = args.range
    else:
        start, end = ((cfg.get("data") or {}).get("split") or {}).get(args.split) or (None, None)
    indices = store.sample_indices(start, end, rollout_steps=args.steps)[::max(1, args.stride)][:args.max_samples]
    if len(indices) == 0:
        raise SystemExit("Không có mốc khởi tạo nào đủ dài trong khoảng đánh giá")

    regions: dict[str, Optional[np.ndarray]] = {"all": None}
    if not args.no_vn:
        from training.data.provinces import vietnam_mask

        mask = vietnam_mask(store.lat, store.lon)
        if mask.any():
            regions["vn"] = mask
        else:
            log.warning("Lưới không có ô nào trong lãnh thổ Việt Nam: chỉ chấm cả vùng")

    points = obs = None
    if args.obs_parquet:
        from training.data.provinces import load_provinces

        provinces = load_provinces()
        points = PointSampler(store.lat, store.lon, np.array([p.lat for p in provinces]),
                              np.array([p.lon for p in provinces]))
        obs = observation_lookup(args.obs_parquet, provinces, engine.step_hours)

    log.info("Đánh giá %d mốc khởi tạo x %d bước (%d giờ), vùng %s", len(indices), args.steps,
             args.steps * engine.step_hours, ", ".join(f"{k} ({int(len(store.lat) * len(store.lon) if m is None else m.sum())} ô)"
                                                       for k, m in regions.items()))
    result = evaluate_grid(engine, store, indices, args.steps, args.batch_size, points, obs, regions, args.save_maps)
    result["split"] = None if args.range else args.split
    result["summary"] = summary(result, engine.step_hours)
    for name in regions:
        print_table(result, name)
    if "provinces" in result:
        print_table(result, "provinces")
    target_dir = run_dir or resolve_path(args.artifact)
    maps = result.pop("maps", None)
    if maps:
        np.savez_compressed(target_dir / f"rollout_maps_{result['split'] or 'range'}.npz", lat=store.lat, lon=store.lon,
                            vn=regions.get("vn") if regions.get("vn") is not None else np.zeros(0), **maps)
    out = Path(args.out) if args.out else target_dir / f"rollout_{result['split'] or 'range'}.json"
    save_json(result, out)
    log.info("Đã ghi %s", out)
    if args.update_artifact and args.artifact:
        artifact = resolve_path(args.artifact)
        manifest = json.loads((artifact / "model.json").read_text(encoding="utf-8"))
        manifest.setdefault("metrics", {}).update(result["summary"])
        save_json(manifest, artifact / "model.json")
        log.info("Đã thêm %d chỉ số vào %s", len(result["summary"]), artifact / "model.json")
    return result


if __name__ == "__main__":
    main()
