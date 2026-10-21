"""Xuất một run đã huấn luyện thành thư mục artifact cho ai-engine (UNetEmulator).

    python -m training.export --run runs/unet-era5-vn --out artifacts/weathertwin-unet-1.0.0 [--checkpoint best.pt]

Ghi: model.json (manifest), model.pt (state_dict + "architecture" trong manifest, hoặc TorchScript với --format
torchscript), stats.json, static.npz,
climatology.npz, metrics.json. Mặc định kiểm tra lại: nạp artifact bằng UNetEmulator và chạy thử một mô phỏng + dự báo.
"""

from __future__ import annotations

import argparse
import json
import logging
import shutil
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

import numpy as np

from training.common import load_config, resolve_path, save_json, setup_logging

log = logging.getLogger("training.export")
ENTRYPOINT = "models_impl.unet_emulator:UNetEmulator"
COPY_FILES = ("stats.json", "static.npz", "climatology.npz")


def build_manifest(cfg: dict[str, Any], stats: dict[str, Any], arch: dict[str, Any], static: Any, metrics: dict,
                   train_info: dict, run_dir: Path, fmt: str) -> dict[str, Any]:
    lat, lon = static["lat"], static["lon"]
    variables = [v["name"] for v in stats["variables"]]
    static_names = [str(s) for s in static["static_names"]]
    export_cfg = cfg.get("export") or {}
    data_cfg = cfg.get("data") or {}
    step = int(stats.get("stepHours", 6))
    return {
        "entrypoint": ENTRYPOINT,
        "name": cfg.get("run_name", "unet"),
        "purpose": ["SIMULATION", "FORECAST"],
        "framework": "pytorch",
        "architecture": arch,
        "format": fmt,
        "weights": "model.pt",
        "normalization": "stats.json",
        "static": "static.npz",
        "climatology": "climatology.npz",
        "stepHours": step,
        "historySteps": 2,
        "inChannels": int(arch["kwargs"]["in_channels"]),
        "inputs": [f"state(t): {', '.join(variables)}", f"state(t-{step}h): {', '.join(variables)}",
                   f"static: {', '.join(static_names) or '-'}", "time: doy_sin, doy_cos, hod_sin, hod_cos"],
        "outputs": variables,
        "grid": {"latMin": float(np.min(lat)), "latMax": float(np.max(lat)), "lonMin": float(np.min(lon)),
                 "lonMax": float(np.max(lon)), "shape": [int(len(lat)), int(len(lon))],
                 "resolutionDeg": float(abs(lat[1] - lat[0])) if len(lat) > 1 else None},
        "analysis": export_cfg.get("analysis") or {"lengthScaleKm": 250, "noise": 0.1},
        "simulation": export_cfg.get("simulation") or {"perturbationRadiusKm": 50, "perturbationLengthScaleKm": 150,
                                                        "perturbationBlendKm": 30},
        "forecast": export_cfg.get("forecast") or {"maxInitAgeHours": 240},
        "training": {
            "run": str(run_dir), "source": stats.get("source"), "split": data_cfg.get("split"),
            "trainSamples": stats.get("trainSamples"), "bestEpoch": metrics.get("bestEpoch"),
            "valLoss": metrics.get("valLoss"), "device": train_info.get("device"), "gpu": train_info.get("gpu"),
            "minutes": train_info.get("minutes"), "model": cfg.get("model"),
        },
        "metrics": metrics.get("flat") or {},
        "exportedAt": datetime.now(timezone.utc).isoformat(timespec="seconds"),
    }


def verify_artifact(artifact: Path) -> dict[str, Any]:
    """Nạp artifact bằng UNetEmulator (như ai-engine) và chạy thử mô phỏng + dự báo tại tâm lưới."""
    from app.models.base import ModelMeta
    from app.schemas import ForecastRequest, SimulateRequest
    from models_impl.unet_emulator import UNetEmulator

    manifest = json.loads((artifact / "model.json").read_text(encoding="utf-8"))
    model = UNetEmulator()
    model.load(artifact, ModelMeta(id="verify", name="verify", version="0", purpose="SIMULATION", status="TESTING",
                                   artifact_dir=artifact, manifest=manifest))
    lat = float(model.grid_lat.mean())
    lon = float(model.grid_lon.mean())
    start = datetime(2024, 7, 1, tzinfo=timezone.utc)
    hours = [{"time": (start + timedelta(hours=h)).isoformat(), "temp": 28.0, "humidity": 80.0, "precipitation": 0.5,
              "windSpeed": 3.0, "pressure": 1008.0, "cloudCover": 70.0} for h in range(12)]
    sim = model.simulate(SimulateRequest.model_validate({
        "start": start.isoformat(), "hours": 12, "regions": [{"regionCode": "X", "lat": lat, "lon": lon,
                                                              "baseline": hours}],
        "adjustments": {"global": {"temperature": 2.0, "precipitation": 50}}}))
    history = [{**h, "time": (start - timedelta(hours=24 - i)).isoformat()} for i, h in enumerate(hours * 2)]
    fc = model.forecast(ForecastRequest.model_validate({
        "start": start.isoformat(), "hours": 12, "regions": [{"regionCode": "X", "lat": lat, "lon": lon,
                                                              "history": history}]}))
    first = sim.results[0].hours[0]
    values = [v for h in sim.results[0].hours + fc.results[0].hours for v in h.model_dump(exclude={"time"}).values()]
    if any(v is None for v in values):
        raise RuntimeError("Kiểm tra artifact: kết quả có giá trị null")
    return {"simulateFirstHour": first.model_dump(mode="json"),
            "forecastLastHour": fc.results[0].hours[-1].model_dump(mode="json")}


def main(argv: Optional[list[str]] = None) -> Path:
    parser = argparse.ArgumentParser(description="Xuất run thành artifact cho ai-engine")
    parser.add_argument("--run", required=True, help="thư mục run (out_dir của train.py)")
    parser.add_argument("--out", required=True, help="thư mục artifact sẽ tạo")
    parser.add_argument("--checkpoint", default="best.pt")
    # state_dict (mặc định): trọng số thuần + kiến trúc training.models.unet trong repo - bền qua các bản torch.
    # torchscript: tự chứa kiến trúc (không cần mã training/ trên server) nhưng torch >= 2.10 đã báo sắp bỏ.
    parser.add_argument("--format", choices=["state_dict", "torchscript"], default="state_dict")
    parser.add_argument("--force", action="store_true", help="ghi đè thư mục --out nếu đã có")
    parser.add_argument("--no-verify", action="store_true")
    args = parser.parse_args(argv)
    setup_logging()

    import torch

    from training.models.unet import UNet

    run_dir = resolve_path(args.run)
    out = resolve_path(args.out)
    if out.exists():
        if not args.force:
            raise SystemExit(f"{out} đã tồn tại (dùng --force để ghi đè)")
        shutil.rmtree(out)
    out.mkdir(parents=True)

    cfg = load_config(run_dir / "config.yaml")
    stats = json.loads((run_dir / "stats.json").read_text(encoding="utf-8"))
    ckpt = torch.load(run_dir / args.checkpoint, map_location="cpu", weights_only=False)
    arch = ckpt["architecture"]
    net = UNet(**arch["kwargs"])
    net.load_state_dict(ckpt["model"])
    net.eval()

    with np.load(run_dir / "static.npz", allow_pickle=False) as static:
        static_data = {k: static[k] for k in static.files}
    h, w = len(static_data["lat"]), len(static_data["lon"])
    if args.format == "torchscript":
        example = torch.zeros(1, int(arch["kwargs"]["in_channels"]), h, w)
        with torch.no_grad():
            traced = torch.jit.trace(net, example, check_trace=False)
            batch2 = torch.randn(2, example.shape[1], h, w)
            if not torch.allclose(traced(batch2), net(batch2), atol=1e-5):
                raise RuntimeError("TorchScript khác mô hình gốc")
        traced.save(str(out / "model.pt"))
    else:
        torch.save(net.state_dict(), out / "model.pt")
    for name in COPY_FILES:
        shutil.copy2(run_dir / name, out / name)
    metrics = json.loads((run_dir / "metrics.json").read_text(encoding="utf-8")) \
        if (run_dir / "metrics.json").exists() else {}
    train_info = json.loads((run_dir / "train_info.json").read_text(encoding="utf-8")) \
        if (run_dir / "train_info.json").exists() else {}
    save_json(metrics, out / "metrics.json")
    manifest = build_manifest(cfg, stats, arch, static_data, metrics, train_info, run_dir, args.format)
    save_json(manifest, out / "model.json")
    log.info("Đã xuất artifact %s", out)

    if not args.no_verify:
        sample = verify_artifact(out)
        log.info("Kiểm tra artifact OK: %s", json.dumps(sample, ensure_ascii=False))
    log.info("Bước tiếp: chép thư mục %s vào máy chạy ai-engine (vd. ai-engine/artifacts/%s) rồi chạy "
             "python -m training.register_model --artifact <đường dẫn> --name ... --version ... --purpose SIMULATION",
             out, out.name)
    return out


if __name__ == "__main__":
    main()
