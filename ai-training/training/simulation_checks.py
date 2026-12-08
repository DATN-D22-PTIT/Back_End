"""Kiểm chứng mô phỏng what-if trên model đã export (chạy local, không cần server): hợp lý vật lý + độ nhạy tham số.

Dùng baseline thật trong Mongo (hourly_forecasts mới nhất của 34 tỉnh, chỉ đọc), tâm và diện tích tỉnh từ
administrative_boundaries, chạy trực tiếp plugin UNetEmulator của ai-engine. Các phép kiểm (ai-training/README.md mục 1.5):

1. Không điều chỉnh -> kết quả trùng baseline (sai khác tối đa).
2. Tỉ lệ: hiệu ứng của +2 °C / hiệu ứng của +1 °C tại tỉnh mục tiêu (gần 2 nếu phản ứng gần tuyến tính với thay đổi nhỏ).
3. Lan truyền / tắt dần: hiệu ứng nhiệt độ theo hạn tại tỉnh mục tiêu và các tỉnh gần nhất.
4. Độ nhạy: nhân độ dài tương quan của phân tích (analysis) và của vùng điều chỉnh (perturbation) với 0,5 / 1 / 2.

Chạy (từ ai-training/, dùng venv của ai-engine vì cần torch):
  ..\\ai-engine\\.venv\\Scripts\\python -m training.simulation_checks \\
      --artifact ../ai-engine/artifacts/weathertwin-unet-1.0.0 --region 01 --out runs/simulation_checks
"""

from __future__ import annotations

import argparse
import copy
import json
import logging
import math
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Optional

import numpy as np

from training.common import save_json, setup_logging, utf8_stdout

from app.models.base import ModelMeta  # isort: skip
from app.schemas import Adjustments, AdjustmentParams, AreaAdjustment, HourMetrics, SimulateRegion, SimulateRequest  # isort: skip
from models_impl.emulator_core import haversine_km  # isort: skip
from models_impl.unet_emulator import UNetEmulator  # isort: skip

log = logging.getLogger("training.simulation_checks")
METRICS = ("temp", "humidity", "precipitation", "windSpeed", "windDirection", "pressure", "cloudCover")
LEADS = (6, 12, 24, 48, 72)
MULTIPLIERS = (0.5, 1.0, 2.0)


def load_regions(mongo_uri: str) -> tuple[list[SimulateRegion], datetime]:
    """34 tỉnh: tâm, diện tích, baseline = bản dự báo theo giờ mới nhất. Trả (regions, mốc bắt đầu chung đầu tiên, tròn 6 h)."""
    from pymongo import MongoClient

    client = MongoClient(mongo_uri, serverSelectionTimeoutMS=5000, tz_aware=True)
    try:
        db = client.get_default_database(default="weather_db")
        regions: list[SimulateRegion] = []
        firsts = []
        for b in db.administrative_boundaries.find({"level": "PROVINCE"}, {"centroid": 1, "areaKm2": 1}).sort("_id", 1):
            code = str(b["_id"])
            latest = db.hourly_forecasts.find_one({"regionCode": code}, sort=[("issuedAt", -1)], projection={"issuedAt": 1})
            if not latest or not b.get("centroid"):
                continue
            rows = db.hourly_forecasts.find({"regionCode": code, "issuedAt": latest["issuedAt"]},
                                            {"forecastTime": 1, "metrics": 1}).sort("forecastTime", 1)
            hours = [HourMetrics(time=r["forecastTime"], **{m: (r.get("metrics") or {}).get(m) for m in METRICS})
                     for r in rows]
            if not hours:
                continue
            firsts.append(hours[0].time)
            lon, lat = b["centroid"]["coordinates"][:2]
            regions.append(SimulateRegion(regionCode=code, lat=lat, lon=lon, areaKm2=b.get("areaKm2"), baseline=hours))
    finally:
        client.close()
    if not regions:
        raise SystemExit("Không có hourly_forecasts trong Mongo")
    start = max(firsts).astimezone(timezone.utc)
    start = start.replace(minute=0, second=0, microsecond=0)
    start += timedelta(hours=(-start.hour) % 6)
    return regions, start


def load_model(artifact: Path) -> UNetEmulator:
    manifest = json.loads((artifact / "model.json").read_text(encoding="utf-8"))
    model = UNetEmulator()
    model.load(artifact, ModelMeta(id="check", name=manifest.get("name", artifact.name), version="-", purpose="SIMULATION",
                                   status="CHECK", artifact_dir=artifact, manifest=manifest, device="auto"))
    return model


def scaled(model: UNetEmulator, analysis: float = 1.0, perturbation: float = 1.0) -> UNetEmulator:
    """Bản sao nông của model với độ dài tương quan phân tích / vùng điều chỉnh nhân hệ số."""
    m = copy.copy(model)
    m.analysis_length_km = model.analysis_length_km * analysis
    m.analysis_by_variable = {v: {**cfg, **({"lengthScaleKm": cfg["lengthScaleKm"] * analysis}
                                            if "lengthScaleKm" in cfg else {})}
                              for v, cfg in model.analysis_by_variable.items()}
    m.perturbation_length_km = model.perturbation_length_km * perturbation
    m.perturbation_length_by_param = {k: v * perturbation for k, v in model.perturbation_length_by_param.items()}
    return m


def _spread_only_adjusted(original):
    """Bọc spread_point_values: chỉ các tỉnh có điều chỉnh khác 0 tham gia trải ra lưới. Tỉnh lân cận có trong request để
    đọc kết quả, nhưng không thuộc kịch bản (như khi người dùng chỉ chọn tỉnh mục tiêu) nên không "chặn" vùng điều chỉnh."""

    def spread(grid_lat, grid_lon, lat, lon, values, radius_km, decay_km, blend_km):
        values = np.atleast_2d(np.asarray(values, dtype=np.float64))
        keep = np.any(values != 0, axis=0)
        radii = np.broadcast_to(np.asarray(radius_km, dtype=np.float64), keep.shape)
        return original(grid_lat, grid_lon, np.asarray(lat)[keep], np.asarray(lon)[keep], values[:, keep], radii[keep],
                        decay_km, blend_km)

    return spread


def effects(model: UNetEmulator, regions: list[SimulateRegion], start: datetime, hours: int, target: str,
            params: Optional[dict[str, float]]) -> dict[str, np.ndarray]:
    """{mã tỉnh: (len(LEADS),) kết quả - baseline của nhiệt độ}; params None = không điều chỉnh. Chỉ tỉnh mục tiêu thuộc
    kịch bản; các tỉnh khác chỉ để quan sát (xem _spread_only_adjusted)."""
    import models_impl.unet_emulator as emulator_module

    adj = Adjustments(areas=[AreaAdjustment(regionCodes=[target], params=AdjustmentParams(**params))] if params else [])
    req = SimulateRequest(start=start, hours=hours, stepHours=1, regions=regions, adjustments=adj)
    original = emulator_module.spread_point_values
    emulator_module.spread_point_values = _spread_only_adjusted(original)
    try:
        res = model.simulate(req)
    finally:
        emulator_module.spread_point_values = original
    out = {}
    for region, result in zip(regions, res.results):
        base = {h.time: h.temp for h in region.baseline}
        sim = {h.time: h.temp for h in result.hours}
        out[region.regionCode] = np.array([
            (sim.get(start + timedelta(hours=lead)) or math.nan) - (base.get(start + timedelta(hours=lead)) or math.nan)
            for lead in LEADS])
    return out


def max_abs_vs_baseline(model: UNetEmulator, regions, start, hours) -> float:
    req = SimulateRequest(start=start, hours=hours, stepHours=1, regions=regions, adjustments=Adjustments())
    res = model.simulate(req)
    worst = 0.0
    for region, result in zip(regions, res.results):
        base = {h.time: h for h in region.baseline}
        for h in result.hours:
            b = base.get(h.time)
            for m in ("temp", "humidity", "precipitation", "windSpeed", "pressure", "cloudCover"):
                x, y = getattr(h, m), getattr(b, m) if b else None
                if x is not None and y is not None:
                    worst = max(worst, abs(x - y))
    return worst


def run(args: argparse.Namespace) -> dict[str, Any]:
    artifact = Path(args.artifact).resolve()
    model = load_model(artifact)
    regions, start = load_regions(args.mongo_uri)
    by_code = {r.regionCode: r for r in regions}
    if args.region not in by_code:
        raise SystemExit(f"Không có tỉnh {args.region} trong dữ liệu")
    t = by_code[args.region]
    dist = {r.regionCode: float(haversine_km(np.array(t.lat), np.array(t.lon), np.array(r.lat), np.array(r.lon)))
            for r in regions}
    near = sorted((c for c in dist if c != args.region), key=dist.get)[: args.neighbours]
    watch = [args.region, *near]
    log.info("Model %s, %d tỉnh, bắt đầu %s, tỉnh mục tiêu %s, lân cận %s", artifact.name, len(regions), start,
             args.region, near)

    result: dict[str, Any] = {"artifact": artifact.name, "start": start.isoformat(), "hours": args.hours,
                              "target": args.region, "leads": list(LEADS),
                              "watch": [{"code": c, "distanceKm": round(dist[c], 1)} for c in watch]}
    result["noAdjustmentMaxAbsDiff"] = max_abs_vs_baseline(model, regions, start, args.hours)
    e1 = effects(model, regions, start, args.hours, args.region, {"temperature": 1.0})
    e2 = effects(model, regions, start, args.hours, args.region, {"temperature": 2.0})
    result["effectPlus1"] = {c: e1[c].round(3).tolist() for c in watch}
    result["effectPlus2"] = {c: e2[c].round(3).tolist() for c in watch}
    with np.errstate(invalid="ignore", divide="ignore"):
        result["linearityRatio"] = (e2[args.region] / e1[args.region]).round(3).tolist()
    sens: dict[str, Any] = {}
    for kind in ("analysis", "perturbation"):
        for mult in MULTIPLIERS:
            m = scaled(model, **{kind: mult})
            e = effects(m, regions, start, args.hours, args.region, {"temperature": 2.0})
            sens[f"{kind}x{mult}"] = {c: e[c].round(3).tolist() for c in watch}
    result["sensitivity"] = sens
    return result


def write_report(result: dict[str, Any], out: Path) -> None:
    leads = result["leads"]
    head = "| Tỉnh (km tới mục tiêu) | " + " | ".join(f"+{h} h" for h in leads) + " |"
    sep = "|" + "---|" * (len(leads) + 1)

    def table(effects: dict[str, list[float]]) -> list[str]:
        rows = [head, sep]
        for w in result["watch"]:
            vals = effects[w["code"]]
            rows.append(f"| {w['code']} ({w['distanceKm']:.0f}) | " + " | ".join(f"{v:+.3f}" for v in vals) + " |")
        return rows

    lines = [
        f"# Kiểm chứng mô phỏng what-if – {result['artifact']}", "",
        f"Baseline: hourly_forecasts mới nhất của {len(result['watch'])} tỉnh theo dõi / toàn bộ tỉnh có dữ liệu; bắt đầu "
        f"{result['start']}, {result['hours']} giờ; tỉnh mục tiêu {result['target']}. Hiệu ứng = kết quả − baseline "
        "của nhiệt độ (°C).", "",
        f"1. Không điều chỉnh: sai khác tối đa so với baseline = {result['noAdjustmentMaxAbsDiff']:.4f} (mọi chỉ số, mọi "
        "tỉnh, mọi giờ).", "",
        "2. Tỉ lệ hiệu ứng (+2 °C) / (+1 °C) tại tỉnh mục tiêu theo hạn: "
        + ", ".join(f"+{h} h: {r}" for h, r in zip(leads, result["linearityRatio"])), "",
        "3. Hiệu ứng của +2 °C:", "", *table(result["effectPlus2"]), "",
        "4. Độ nhạy (+2 °C): độ dài tương quan nhân hệ số", "",
    ]
    for key, eff in result["sensitivity"].items():
        lines += [f"**{key}**", "", *table(eff), ""]
    (out / f"report_{result['artifact']}.md").write_text("\n".join(lines) + "\n", encoding="utf-8")


def main(argv: Optional[list[str]] = None) -> None:
    utf8_stdout()
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--artifact", required=True)
    parser.add_argument("--mongo-uri", default="mongodb://localhost:27017/weather_db")
    parser.add_argument("--region", default="01", help="mã tỉnh mục tiêu (mặc định Hà Nội)")
    parser.add_argument("--neighbours", type=int, default=4)
    parser.add_argument("--hours", type=int, default=73, help="73 để có mốc +72 h")
    parser.add_argument("--out", default="runs/simulation_checks")
    parser.add_argument("-v", "--verbose", action="store_true")
    args = parser.parse_args(argv)
    setup_logging(args.verbose)
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    result = run(args)
    save_json(result, out / f"{result['artifact']}.json")
    write_report(result, out)
    log.info("Xong: %s", out)


if __name__ == "__main__":
    main()
