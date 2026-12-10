"""Đo: cập nhật dự báo theo số đo hiện tại (SHOCK nhiệt độ = đo - dự báo) có giảm sai số so với dự báo gốc không.

Dự báo gốc = forecast_archive, "thực tế" = observed_weather_history (Open-Meteo Archive, KHÔNG phải trạm đo); chỉ đọc Mongo.
So với hai cách không dùng AI: giữ nguyên độ lệch; độ lệch nhạt dần exp(-t/tau) với tau chọn trên các ngày khác (bỏ-một-ngày).
Khoảng tin cậy 95%: bootstrap theo ngày phát hành. Chạy (trong ai-training/, khoảng 25 phút CPU):

    ..\\ai-engine\\.venv\\Scripts\\python -m training.nudge_eval run --artifact ../ai-engine/artifacts/weathertwin-unet-1.0.0 --out runs/nudge_eval/nudge.json
    ..\\ai-engine\\.venv\\Scripts\\python -m training.nudge_eval report --data runs/nudge_eval/nudge.json
"""
import argparse
import json
import warnings
from collections import defaultdict
from datetime import timedelta
from pathlib import Path

import numpy as np

from training.common import utf8_stdout
from training.simulation_checks import load_model

from app.schemas import (AdjustmentParams, Adjustments, AreaAdjustment, HourMetrics, SimulateRegion,  # isort: skip
                         SimulateRequest)
from models_impl.emulator_core import haversine_km  # isort: skip

METRICS = ("temp", "humidity", "precipitation", "windSpeed", "windDirection", "pressure", "cloudCover")
HOURS = 24
AGES = (1, 12, 24)  # tuổi dự báo (giờ) lúc có số đo
MIN_PROVINCES = 30
NEIGHBOURS = 4
TAUS = [2, 4, 6, 9, 12, 18, 24, 36, 48]
LEADS = np.arange(25)
BANDS = {"1-6h": slice(1, 7), "7-24h": slice(7, 25)}


def arr(r, k):
    return np.array([np.nan if v is None else v for v in r[k]], float)


def mae(pred, obs, band):
    return np.nanmean(np.abs(pred - obs)[band])


def boot(values, dates, rng):
    """Trung bình hiệu số và KTC 95%, lấy mẫu lại theo ngày."""
    u = sorted(set(dates))
    by = {d: np.array([v for v, x in zip(values, dates) if x == d]) for d in u}
    sums = np.array([by[d].sum() for d in u])
    ns = np.array([len(by[d]) for d in u])
    idx = rng.integers(0, len(u), (4000, len(u)))
    m = sums[idx].sum(1) / ns[idx].sum(1)
    return np.mean(values), *np.percentile(m, [2.5, 97.5])


def load_data(mongo_uri):
    """(tỉnh, số liệu thực tế {tỉnh: {giờ: nhiệt độ}}, các đợt dự báo {giờ phát hành: {tỉnh: bản dự báo}} có từ 30 tỉnh)."""
    from pymongo import MongoClient

    client = MongoClient(mongo_uri, tz_aware=True)
    try:
        db = client.get_default_database(default="weather_db")
        provinces = {str(b["_id"]): b for b in db.administrative_boundaries.find({"level": "PROVINCE"},
                                                                                 {"centroid": 1, "areaKm2": 1})}
        observed = defaultdict(dict)
        for d in db.observed_weather_history.find({"meta.granularity": "HOURLY"},
                                                  {"observedAt": 1, "meta.regionCode": 1, "metrics.temp": 1}):
            if d["metrics"].get("temp") is not None:
                observed[d["meta"]["regionCode"]][d["observedAt"]] = d["metrics"]["temp"]
        batches = defaultdict(dict)
        for d in db.forecast_archive.find({}).sort("issuedAt", 1):
            batches[d["issuedAt"].replace(minute=0, second=0, microsecond=0)][d["regionCode"]] = d
    finally:
        client.close()
    return provinces, observed, {k: v for k, v in batches.items() if len(v) >= MIN_PROVINCES}


def forecast_region(code, province, doc):
    lon, lat = province["centroid"]["coordinates"][:2]
    series = doc["series"]
    n = len(series["temp"])
    hours = [HourMetrics(time=doc["startTime"] + timedelta(hours=i),
                         **{m: (series.get(m) or [None] * n)[i] for m in METRICS}) for i in range(n)]
    return SimulateRegion(regionCode=code, lat=lat, lon=lon, areaKm2=province.get("areaKm2"), baseline=hours)


def simulate(model, regions, start, deltas):
    """Nhiệt độ từng giờ {tỉnh: (HOURS + 1,)} khi cập nhật các tỉnh trong deltas (°C) tại `start`."""
    areas = [AreaAdjustment(regionCodes=[k], params=AdjustmentParams(temperature=round(v, 2))) for k, v in deltas.items()]
    res = model.simulate(SimulateRequest(start=start, hours=HOURS + 1, stepHours=1, regions=regions, mode="SHOCK",
                                         adjustments=Adjustments(areas=areas)))
    return {r.regionCode: [h.temp for h in r.hours] for r in res.results}


def run(artifact, mongo_uri, out):
    provinces, observed, batches = load_data(mongo_uri)
    last = max(max(v) for v in observed.values())
    model = load_model(Path(artifact).resolve())
    rows = []
    for issue, docs in batches.items():
        regions = [forecast_region(k, provinces[k], docs[k]) for k in sorted(docs) if k in provinces]
        center = {r.regionCode: (np.array(r.lat), np.array(r.lon)) for r in regions}
        forecast = {r.regionCode: {h.time: h.temp for h in r.baseline} for r in regions}
        for age in AGES:
            start = issue + timedelta(hours=age)
            if start + timedelta(hours=HOURS) > last:
                continue
            times = [start + timedelta(hours=i) for i in range(HOURS + 1)]
            obs = {k: [observed[k].get(t) for t in times] for k in forecast}
            fc = {k: [forecast[k].get(t) for t in times] for k in forecast}
            deltas = {k: obs[k][0] - fc[k][0] for k in forecast if obs[k][0] is not None and fc[k][0] is not None}
            everywhere = simulate(model, regions, start, deltas)
            for k, delta in deltas.items():
                one = simulate(model, regions, start, {k: delta}) if round(delta, 2) else fc
                near = sorted((q for q in deltas if q != k), key=lambda q: float(haversine_km(*center[k], *center[q])))
                rows.append({"issue": issue.isoformat(), "date": issue.strftime("%m-%d"), "age": age, "region": k,
                             "delta": delta, "obs": obs[k], "fc": fc[k], "one": one[k], "all": everywhere[k],
                             "near": [{"obs": obs[q], "fc": fc[q], "one": one[q]} for q in near[:NEIGHBOURS]]})
        print(issue, len(rows), flush=True)
    Path(out).parent.mkdir(parents=True, exist_ok=True)
    Path(out).write_text(json.dumps(rows), encoding="utf-8")


def report(data):
    rows = json.loads(Path(data).read_text(encoding="utf-8"))
    rng = np.random.default_rng(0)
    for age in AGES:
        R = [r for r in rows if r["age"] == age]
        if not R:
            continue
        dates = [r["date"] for r in R]
        dl = [r["delta"] for r in R]
        print(f"\n=== tuổi dự báo {age} giờ: {len(R)} mẫu, {len({r['issue'] for r in R})} đợt, {len(set(dates))} ngày; "
              f"|lệch| lúc đo: TB {np.mean(np.abs(dl)):.2f}, trung vị {np.median(np.abs(dl)):.2f} °C")
        for name, band in BANDS.items():
            # Bỏ mẫu không có cặp dự báo - thực tế nào trong khoảng hạn (bản dự báo ngắn).
            S = [r for r in R if np.isfinite(mae(arr(r, "fc"), arr(r, "obs"), band))]
            dates = [r["date"] for r in S]
            obs = [arr(r, "obs") for r in S]
            fc = [arr(r, "fc") for r in S]
            dl = [r["delta"] for r in S]
            base = np.array([mae(f, o, band) for f, o in zip(fc, obs)])
            err = {"model (1 tỉnh)": np.array([mae(arr(r, "one"), o, band) for r, o in zip(S, obs)]),
                   "model (34 tỉnh)": np.array([mae(arr(r, "all"), o, band) for r, o in zip(S, obs)]),
                   "giữ nguyên độ lệch": np.array([mae(f + d, o, band) for f, d, o in zip(fc, dl, obs)])}
            # độ lệch nhạt dần exp(-t/tau): tau chọn trên các ngày khác (bỏ-một-ngày)
            per = np.array([[mae(f + d * np.exp(-LEADS / t), o, band) for f, d, o in zip(fc, dl, obs)] for t in TAUS])
            dec = np.empty(len(S))
            chosen = []
            D = np.array(dates)
            for d in sorted(set(dates)):
                tr = D != d
                b = int(np.argmin(per[:, tr].mean(1))) if tr.any() else 2
                chosen.append(TAUS[b])
                dec[~tr] = per[b, ~tr]
            err["độ lệch nhạt dần"] = dec
            print(f"  {name}: {len(S)} mẫu, dự báo gốc MAE {base.mean():.3f}   (tau chọn: {sorted(set(chosen))})")
            for k, e in err.items():
                d, lo, hi = boot(e - base, dates, rng)
                print(f"    {k:20s} MAE {e.mean():.3f}  so với gốc {d:+.3f} [{lo:+.3f}; {hi:+.3f}]  ({100 * d / base.mean():+.1f}%)")
            d, lo, hi = boot(err["model (1 tỉnh)"] - dec, dates, rng)
            print(f"    model - nhạt dần: {d:+.3f} [{lo:+.3f}; {hi:+.3f}]")
            nb = np.array([np.nanmean([mae(arr(q, "fc"), arr(q, "obs"), band) for q in r["near"]]) for r in S])
            nm = np.array([np.nanmean([mae(arr(q, "one"), arr(q, "obs"), band) for q in r["near"]]) for r in S])
            d, lo, hi = boot(nm - nb, dates, rng)
            print(f"    4 tỉnh lân cận (không có số đo): gốc {nb.mean():.3f}, model {nm.mean():.3f}, {d:+.3f} [{lo:+.3f}; {hi:+.3f}]")


def main(argv=None):
    utf8_stdout()
    warnings.filterwarnings("ignore", category=RuntimeWarning)
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    sub = parser.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("run")
    p.add_argument("--artifact", required=True)
    p.add_argument("--mongo-uri", default="mongodb://localhost:27017/weather_db")
    p.add_argument("--out", default="runs/nudge_eval/nudge.json")
    p = sub.add_parser("report")
    p.add_argument("--data", default="runs/nudge_eval/nudge.json")
    args = parser.parse_args(argv)
    if args.cmd == "run":
        run(args.artifact, args.mongo_uri, args.out)
    else:
        report(args.data)


if __name__ == "__main__":
    main()
