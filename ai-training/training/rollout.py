"""Đánh giá cuộn tự hồi quy nhiều bước (6 h, 12 h, ... ) trên tập test, so với persistence và khí hậu.

    python -m training.rollout --run runs/unet-era5-vn --steps 12            # 72 giờ, checkpoint best.pt của run
    python -m training.rollout --artifact artifacts/weathertwin-unet-1.0.0 --store data/era5_vn_6h --update-artifact
    python -m training.rollout --run runs/x --obs-parquet data/openmeteo_archive   # thêm đánh giá tại tâm 34 tỉnh

Kết quả: bảng RMSE theo hạn dự báo (in ra + JSON --out, mặc định <run>/rollout_metrics.json). --update-artifact ghi
thêm rmse_<chỉ số>_<hạn>h (24/48/72 h) vào metrics của model.json để register_model đưa lên ai_model_versions.
"""

from __future__ import annotations

import argparse
import json
import logging
import math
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


class Engine:
    """Mạng + chuẩn hóa + khí hậu, nạp từ thư mục run (checkpoint) hoặc artifact."""

    def __init__(self, net: Any, stepper: EmulatorStepper, normalizer: Normalizer, clim: np.ndarray,
                 step_hours: int) -> None:
        self.net, self.stepper, self.normalizer, self.clim, self.step_hours = net, stepper, normalizer, clim, step_hours

    @staticmethod
    def from_run(run_dir: Path, checkpoint: str, device: Any) -> "Engine":
        import torch

        from models_impl.networks.unet import UNet

        stats = json.loads((run_dir / "stats.json").read_text(encoding="utf-8"))
        normalizer = Normalizer.from_json(stats["variables"])
        ckpt = torch.load(run_dir / checkpoint, map_location=device, weights_only=False)
        net = UNet(**ckpt["architecture"]["kwargs"]).to(device)
        net.load_state_dict(ckpt["model"])
        net.eval()
        with np.load(run_dir / "static.npz", allow_pickle=False) as st:
            raw = st["static"]
        static_norm = np.stack([(raw[i] - s["mean"]) / s["std"] for i, s in enumerate(stats["static"])]) \
            if stats.get("static") else raw[:0]
        with np.load(run_dir / "climatology.npz", allow_pickle=False) as c:
            clim = c["clim"]
        return Engine(net, EmulatorStepper(normalizer, static_norm, device), normalizer, clim,
                      int(stats.get("stepHours", 6)))

    @staticmethod
    def from_artifact(artifact: Path, device: str) -> "Engine":
        from app.models.base import ModelMeta
        from models_impl.unet_emulator import UNetEmulator

        manifest = json.loads((artifact / "model.json").read_text(encoding="utf-8"))
        model = UNetEmulator()
        model.load(artifact, ModelMeta(id="eval", name="eval", version="0", purpose="SIMULATION", status="TESTING",
                                       artifact_dir=artifact, manifest=manifest, device=device))
        return Engine(model.net, model.stepper, model.normalizer, model.climatology, model.step_hours)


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


def _metrics(engine: Engine, state: np.ndarray) -> dict[str, np.ndarray]:
    """state (..., C, X) -> 6 chỉ số (..., X)."""
    idx = engine.normalizer.index
    return metrics_from_state({v: state[..., idx[v], :] for v in SURFACE_VARIABLES})


def evaluate_grid(engine: Engine, store, indices: np.ndarray, steps: int, batch: int,
                  points: Optional[PointSampler] = None, obs: Optional[dict] = None) -> dict[str, Any]:
    order = [store.variables.index(v) for v in engine.normalizer.variables]
    grid = SkillAccumulator(steps + 1)
    point = SkillAccumulator(steps + 1)
    step_s = np.timedelta64(engine.step_hours * 3600, "s")
    for b in range(0, len(indices), batch):
        sel = indices[b:b + batch]
        prev = np.asarray(store.data[sel - 1], dtype=np.float32)[:, order]
        curr = np.asarray(store.data[sel], dtype=np.float32)[:, order]
        traj = engine.stepper.rollout(engine.net, prev, curr, store.times[sel], engine.step_hours, steps)
        for k in range(1, steps + 1):
            truth = np.asarray(store.data[sel + k], dtype=np.float32)[:, order]
            month, slot = climatology_slot(store.times[sel + k], engine.clim.shape[1])
            clim = engine.clim[month, slot]
            flat = lambda a: a.reshape(a.shape[0], a.shape[1], -1)  # noqa: E731
            t_metrics = _metrics(engine, flat(truth))
            for source, pred in (("model", traj[k]), ("persistence", curr), ("climatology", clim)):
                p_metrics = _metrics(engine, flat(pred))
                for m in METRIC_KEYS:
                    grid.add(source, m, k, p_metrics[m] - t_metrics[m])
            if points is not None and obs is not None:
                valid_times = store.times[sel] + k * step_s
                sampled = _metrics(engine, points.sample(traj[k]))
                observed = obs["lookup"](valid_times)  # dict metric -> (B, N)
                persist = _metrics(engine, points.sample(curr))
                for m in METRIC_KEYS:
                    point.add("model", m, k, sampled[m] - observed[m])
                    point.add("persistence", m, k, persist[m] - observed[m])
    result = {"leadsHours": [k * engine.step_hours for k in range(steps + 1)], "grid": grid.rmse(),
              "samples": int(len(indices))}
    if points is not None:
        result["provinces"] = point.rmse()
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
    flat: dict[str, float] = {}
    for metric, sources in result["grid"].items():
        for lead in SUMMARY_LEADS:
            k = lead // step_hours
            values = sources.get("model") or []
            if k < len(values) and values[k] is not None:
                flat[f"rmse_{metric}_{lead}h"] = values[k]
    return flat


def print_table(result: dict[str, Any], key: str = "grid") -> None:
    leads = result["leadsHours"]
    for metric, sources in result.get(key, {}).items():
        print(f"\n[{key}] RMSE {metric}")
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
    store = GriddedStore(store_dir)
    if args.range:
        start, end = args.range
    else:
        start, end = ((cfg.get("data") or {}).get("split") or {}).get(args.split) or (None, None)
    indices = store.sample_indices(start, end, rollout_steps=args.steps)[::max(1, args.stride)][:args.max_samples]
    if len(indices) == 0:
        raise SystemExit("Không có mốc khởi tạo nào đủ dài trong khoảng đánh giá")

    points = obs = None
    if args.obs_parquet:
        from training.data.provinces import load_provinces

        provinces = load_provinces()
        points = PointSampler(store.lat, store.lon, np.array([p.lat for p in provinces]),
                              np.array([p.lon for p in provinces]))
        obs = observation_lookup(args.obs_parquet, provinces, engine.step_hours)

    log.info("Đánh giá %d mốc khởi tạo x %d bước (%d giờ)", len(indices), args.steps, args.steps * engine.step_hours)
    result = evaluate_grid(engine, store, indices, args.steps, args.batch_size, points, obs)
    result["summary"] = summary(result, engine.step_hours)
    print_table(result, "grid")
    if "provinces" in result:
        print_table(result, "provinces")
    out = Path(args.out) if args.out else (run_dir or resolve_path(args.artifact)) / "rollout_metrics.json"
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
