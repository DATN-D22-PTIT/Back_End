"""Ước lượng tham số đồng hóa (OI) và vùng điều chỉnh của mô phỏng từ dữ liệu ERA5 (không train lại model).

Các tham số này chỉ dùng lúc mô phỏng (mục `analysis` / `simulation` của model.json, đọc bởi
ai-engine/models_impl/unet_emulator.py), không ảnh hưởng trọng số mạng hay kết quả benchmark (rollout chấm từ trạng thái ERA5,
không qua OI).

Dữ liệu: giá trị ERA5 tại tâm 34 tỉnh (nội suy song tuyến như ai-engine). "Quan trắc" y = giá trị tại tâm tỉnh, "nền"
x_b = khí hậu (tháng x khung giờ, chỉ tính trên tập train) - đúng như lúc mô phỏng; độ lệch d = y - x_b.
Chia tập như khi train (data.split của config): ước lượng trên train, chọn trên val, báo kết quả trên test.

Phương pháp (từng biến bề mặt):
1. Hollingsworth & Lönnberg (1986, Tellus A 38): tương quan của d giữa các cặp tỉnh theo khoảng cách, khớp
   rho(r) = a * exp(-r^2 / 2L^2) (cùng dạng hàm hiệp phương sai Gauss của ai-engine). L = độ dài tương quan sai số nền;
   phần hụt 1 - a tại r = 0 là sai số "quan trắc" (gồm sai số đại diện) -> tỉ số nhiễu R / B = (1 - a) / a.
2. Kiểm chứng chéo bỏ-một-tỉnh trên val: quét lưới (L, noise), chọn cặp có RMSE nhỏ nhất khi dựng lại tỉnh bị bỏ từ
   các tỉnh còn lại. Dùng công thức LOO đóng của hồi quy quá trình Gauss (giống OI):
   phần dư tại k = [A^-1 d]_k / [A^-1]_kk, A = K + noise * I (kiểm bằng cách tính trực tiếp trong test).
3. Kiểm tra nhất quán Desroziers et al. (2005, QJRMS 131): với tham số đã chọn, E[(y - Hx_a)(y - Hx_b)] ước lượng phương
   sai sai số quan trắc, E[(Hx_a - Hx_b)(y - Hx_b)] ước lượng phương sai sai số nền; tỉ số hai số này so với noise.
4. Vùng điều chỉnh: lõi = bán kính tương đương của tỉnh √(diện tích / π) (simulation-service gửi areaKm2); tắt dần ra
   ngoài theo L đã chọn ở bước 2 (cùng hàm tương quan với phân tích). Không dùng L của bước 1: tương quan thật có hai
   thang (giảm nhanh trong ~300 km rồi đuôi dài), một hàm Gauss khớp toàn dải bị đuôi kéo L lên (vd. t2m 665 km so với
   200 km) và biến kịch bản một tỉnh thành dị thường cả vùng (lần chạy ERA5 ngày 8/12/2026). Độ trộn giữa hai tỉnh
   kề nhau = 1 ô lưới (độ phân giải nhỏ nhất model phân biệt được).

Chạy (từ ai-training/):
  python -m training.calibrate_analysis run --config configs/era5_vn.yaml --out runs/calibration
  python -m training.calibrate_analysis apply --calibration runs/calibration/calibration.json \
      --artifacts ../ai-engine/artifacts/weathertwin-unet-1.0.0 [...]
"""

from __future__ import annotations

import argparse
import json
import logging
import math
from pathlib import Path
from typing import Any, Optional, Sequence

import numpy as np

from training.common import load_config, parse_overrides, resolve_path, save_json, setup_logging, utf8_stdout

from models_impl.emulator_core import SURFACE_VARIABLES, PointSampler, climatology_slot, haversine_km  # isort: skip

log = logging.getLogger("training.calibrate_analysis")

KM_PER_DEGREE = 111.195
# Lưới quét (km / tỉ số). L phải đủ rộng để chứa cả biến tương quan ngắn (mưa) lẫn dài (khí áp).
LENGTH_GRID_KM = tuple(range(25, 1525, 25))
NOISE_GRID = (0.001, 0.003, 0.01, 0.03, 0.05, 0.1, 0.2, 0.3, 0.5, 1.0, 2.0)
FIT_LENGTH_GRID_KM = np.arange(10.0, 3000.0, 5.0)
CURRENT = {"lengthScaleKm": 250.0, "noise": 0.1}   # giá trị trước khi hiệu chỉnh (để so sánh trong báo cáo)
# Tham số điều chỉnh của mô phỏng -> biến state dùng L của nó.
PARAM_VARIABLES = {"temperature": ("t2m",), "humidity": ("d2m",), "windSpeed": ("u10", "v10"),
                   "precipitation": ("tp",), "pressure": ("msl",), "cloudCover": ("tcc",)}


# ----------------------------------------------------------------------------- dữ liệu tại điểm

def point_series(data: np.ndarray, channels: Sequence[int], sampler: PointSampler, indices: np.ndarray,
                 chunk: int = 64) -> np.ndarray:
    """(T, C, N) giá trị nội suy song tuyến tại các điểm từ kho (T, C, H, W). Đọc tuần tự từng khối thời điểm (memmap trên
    Google Drive đọc ngẫu nhiên rất chậm), lấy kênh / ô cần trong bộ nhớ."""
    ch = np.asarray(channels, dtype=np.int64)
    out = np.empty((len(indices), len(ch), len(sampler.i0)), dtype=np.float64)
    for s in range(0, len(indices), chunk):
        block = np.asarray(data[np.asarray(indices[s:s + chunk], dtype=np.int64)])[:, ch].astype(np.float64)
        out[s:s + chunk] = sampler.sample(block)
        if s // chunk % 20 == 0:
            log.info("Đã đọc %d / %d thời điểm", min(s + chunk, len(indices)), len(indices))
    return out


def point_climatology(values: np.ndarray, month: np.ndarray, slot: np.ndarray, train: np.ndarray,
                      slots_per_day: int) -> np.ndarray:
    """(12, slots, C, N) trung bình theo tháng x khung giờ trên các mẫu train (giống GriddedStore.compute_climatology:
    khung thiếu lấy trung bình tháng, tháng thiếu lấy trung bình chung)."""
    _, c, n = values.shape
    overall = values[train].mean(axis=0)
    clim = np.empty((12, slots_per_day, c, n), dtype=np.float64)
    for m in range(12):
        in_month = train & (month == m)
        month_mean = values[in_month].mean(axis=0) if in_month.any() else overall
        for s in range(slots_per_day):
            sel = in_month & (slot == s)
            clim[m, s] = values[sel].mean(axis=0) if sel.any() else month_mean
    return clim


# ----------------------------------------------------------------------------- bước 1: Hollingsworth–Lönnberg

def pair_correlations(d: np.ndarray, dist: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """d (T, N) -> (khoảng cách, tương quan) của mọi cặp tỉnh khác nhau (bỏ cặp không xác định)."""
    centered = d - d.mean(axis=0, keepdims=True)
    std = centered.std(axis=0)
    with np.errstate(invalid="ignore", divide="ignore"):
        corr = (centered.T @ centered) / len(d) / np.outer(std, std)
    iu = np.triu_indices(d.shape[1], k=1)
    r, rho = dist[iu], corr[iu]
    ok = np.isfinite(rho)
    return r[ok], rho[ok]


def fit_gaussian_correlation(r: np.ndarray, rho: np.ndarray,
                             lengths: np.ndarray = FIT_LENGTH_GRID_KM) -> dict[str, float]:
    """Bình phương tối thiểu rho ≈ a * exp(-r^2 / 2L^2), 0 < a <= 1: quét L, a có nghiệm đóng. Trả L, a, noise."""
    best: Optional[tuple[float, float, float]] = None
    for length in lengths:
        g = np.exp(-r ** 2 / (2.0 * length ** 2))
        gg = float(g @ g)
        if gg <= 0:
            continue
        a = float(np.clip((g @ rho) / gg, 1e-6, 1.0))
        sse = float(((rho - a * g) ** 2).sum())
        if best is None or sse < best[2]:
            best = (float(length), a, sse)
    if best is None:
        raise ValueError("Không khớp được hàm tương quan (không có cặp điểm)")
    length, a, sse = best
    return {"lengthScaleKm": length, "intercept": a, "noise": (1.0 - a) / a,
            "rmseFit": math.sqrt(sse / max(len(r), 1)), "pairs": int(len(r))}


# ----------------------------------------------------------------------------- bước 2: kiểm chứng chéo

def gaussian_kernel(dist: np.ndarray, length_km: float) -> np.ndarray:
    return np.exp(-dist ** 2 / (2.0 * length_km ** 2))


def loo_residuals(d: np.ndarray, dist: np.ndarray, length_km: float, noise: float) -> np.ndarray:
    """(T, N) phần dư y_k - dự đoán OI tại k từ các điểm còn lại (công thức LOO đóng, không lặp từng điểm)."""
    a_inv = np.linalg.inv(gaussian_kernel(dist, length_km) + noise * np.eye(dist.shape[0]))
    return (d @ a_inv) / np.diag(a_inv)[None, :]


def loo_residuals_direct(d: np.ndarray, dist: np.ndarray, length_km: float, noise: float) -> np.ndarray:
    """Như loo_residuals nhưng bỏ từng điểm và giải trực tiếp (chậm; dùng để kiểm công thức đóng)."""
    k = gaussian_kernel(dist, length_km)
    n = dist.shape[0]
    out = np.empty_like(d)
    for j in range(n):
        o = np.array([i for i in range(n) if i != j])
        w = np.linalg.solve(k[np.ix_(o, o)] + noise * np.eye(len(o)), d[:, o].T)
        out[:, j] = d[:, j] - k[j, o] @ w
    return out


def rmse(x: np.ndarray) -> float:
    return float(np.sqrt(np.mean(x ** 2)))


def cv_grid(d: np.ndarray, dist: np.ndarray, lengths: Sequence[float] = LENGTH_GRID_KM,
            noises: Sequence[float] = NOISE_GRID) -> np.ndarray:
    """(len(lengths), len(noises)) RMSE bỏ-một-tỉnh."""
    return np.array([[rmse(loo_residuals(d, dist, float(length), float(nz))) for nz in noises] for length in lengths])


# ----------------------------------------------------------------------------- bước 3: Desroziers

def desroziers_ratio(d: np.ndarray, dist: np.ndarray, length_km: float, noise: float) -> dict[str, float]:
    """Phương sai sai số quan trắc / nền ước lượng từ phần dư (đơn vị của biến) và tỉ số của chúng."""
    k = gaussian_kernel(dist, length_km)
    increment = d @ np.linalg.solve(k + noise * np.eye(dist.shape[0]), k).T   # (T, N) = H x_a - H x_b
    sigma_o2 = float(np.mean((d - increment) * d))
    sigma_b2 = float(np.mean(increment * d))
    return {"sigmaO2": sigma_o2, "sigmaB2": sigma_b2, "ratio": sigma_o2 / sigma_b2 if sigma_b2 > 0 else float("nan")}


# ----------------------------------------------------------------------------- chạy

def _split_mask(times: np.ndarray, rng: Optional[Sequence[str]]) -> np.ndarray:
    if not rng:
        return np.zeros(len(times), dtype=bool)
    return (times >= np.datetime64(rng[0], "s")) & (times <= np.datetime64(rng[1], "s"))


def calibrate(times: np.ndarray, values: np.ndarray, variables: Sequence[str], lat: np.ndarray, lon: np.ndarray,
              split: dict[str, Sequence[str]], slots_per_day: int, grid_step_deg: float,
              lengths: Sequence[float] = LENGTH_GRID_KM, noises: Sequence[float] = NOISE_GRID) -> dict[str, Any]:
    """values (T, C, N) tại các điểm -> kết quả hiệu chỉnh (dict, ghi ra calibration.json)."""
    times = np.asarray(times).astype("datetime64[s]")
    masks = {name: _split_mask(times, split.get(name)) for name in ("train", "val", "test")}
    if not masks["train"].any() or not masks["val"].any():
        raise ValueError("Cần dữ liệu trong cả tập train và val")
    month, slot = climatology_slot(times, slots_per_day)
    clim = point_climatology(values, month, slot, masks["train"], slots_per_day)
    innov = values - clim[month, slot]
    dist = haversine_km(lat[:, None], lon[:, None], lat[None, :], lon[None, :])

    per_var: dict[str, Any] = {}
    curves: dict[str, Any] = {}
    for c, var in enumerate(variables):
        d = {name: innov[m, c, :] for name, m in masks.items()}
        r, rho = pair_correlations(d["train"], dist)
        hl = fit_gaussian_correlation(r, rho)
        grid = cv_grid(d["val"], dist, lengths, noises)
        li, ni = np.unravel_index(int(np.argmin(grid)), grid.shape)
        chosen = {"lengthScaleKm": float(lengths[li]), "noise": float(noises[ni])}

        def score(name: str, length: float, nz: float) -> Optional[float]:
            return rmse(loo_residuals(d[name], dist, length, nz)) if len(d[name]) else None

        def scores(name: str) -> dict[str, Optional[float]]:
            if not len(d[name]):
                return {}
            return {"climatology": rmse(d[name]),
                    "current": score(name, CURRENT["lengthScaleKm"], CURRENT["noise"]),
                    "hollingsworthLonnberg": score(name, hl["lengthScaleKm"], max(hl["noise"], 1e-6)),
                    "chosen": score(name, chosen["lengthScaleKm"], chosen["noise"])}

        per_var[var] = {
            "hollingsworthLonnberg": hl,
            "chosen": chosen,
            "looRmse": {"val": scores("val"), "test": scores("test")},
            "desroziers": desroziers_ratio(d["val"], dist, chosen["lengthScaleKm"], chosen["noise"]),
            "samples": {name: int(m.sum()) for name, m in masks.items()},
        }
        bins = np.arange(0.0, float(r.max()) + 100.0, 100.0)
        idx = np.digitize(r, bins) - 1
        curves[var] = {"binCenters": [float(bins[b] + 50.0) for b in range(len(bins)) if (idx == b).any()],
                       "binMeans": [float(rho[idx == b].mean()) for b in range(len(bins)) if (idx == b).any()],
                       "cvRmseByLength": [float(v) for v in grid.min(axis=1)]}
        log.info("%s: H-L L=%.0f km a=%.3f | CV L=%.0f km noise=%.3f | RMSE val clim %.3f cur %.3f chọn %.3f", var,
                 hl["lengthScaleKm"], hl["intercept"], chosen["lengthScaleKm"], chosen["noise"],
                 per_var[var]["looRmse"]["val"]["climatology"], per_var[var]["looRmse"]["val"]["current"],
                 per_var[var]["looRmse"]["val"]["chosen"])

    by_param = {}
    for param, vars_ in PARAM_VARIABLES.items():
        ls = [per_var[v]["chosen"]["lengthScaleKm"] for v in vars_ if v in per_var]
        if ls:
            by_param[param] = float(np.mean(ls))
    t2m = per_var.get("t2m", next(iter(per_var.values())))
    manifest = {
        "analysis": {"lengthScaleKm": t2m["chosen"]["lengthScaleKm"], "noise": t2m["chosen"]["noise"],
                     "byVariable": {v: dict(p["chosen"]) for v, p in per_var.items()}},
        "simulation": {"perturbationRadiusFromArea": True,
                       "perturbationLengthScaleKm": by_param.get("temperature", t2m["chosen"]["lengthScaleKm"]),
                       "perturbationLengthScaleKmByParam": by_param,
                       "perturbationBlendKm": round(abs(grid_step_deg) * KM_PER_DEGREE, 1)},
    }
    return {"method": "Hollingsworth-Lonnberg (train) + leave-one-province-out CV (val) + Desroziers check (val)",
            "split": {k: list(v) for k, v in split.items() if v}, "points": int(len(lat)),
            "lengthGridKm": [float(x) for x in lengths], "noiseGrid": [float(x) for x in noises],
            "current": CURRENT, "variables": per_var, "curves": curves, "manifest": manifest}


def write_report(result: dict[str, Any], out_dir: Path) -> None:
    """report.md (bảng cho báo cáo) + hình tương quan theo khoảng cách và RMSE kiểm chứng chéo theo L."""
    rows = ["| Biến | L H-L (km) | a | noise H-L | L chọn (km) | noise chọn | RMSE val: khí hậu / hiện tại / chọn |"
            " RMSE test: khí hậu / hiện tại / chọn | Desroziers R/B |", "|" + "---|" * 9]
    f = lambda x: "–" if x is None else f"{x:.3f}"  # noqa: E731
    for var, p in result["variables"].items():
        hl, ch, val, test = p["hollingsworthLonnberg"], p["chosen"], p["looRmse"]["val"], p["looRmse"]["test"]
        rows.append(f"| {var} | {hl['lengthScaleKm']:.0f} | {hl['intercept']:.3f} | {hl['noise']:.3f} | "
                    f"{ch['lengthScaleKm']:.0f} | {ch['noise']:.3f} | {f(val.get('climatology'))} / "
                    f"{f(val.get('current'))} / {f(val.get('chosen'))} | {f(test.get('climatology'))} / "
                    f"{f(test.get('current'))} / {f(test.get('chosen'))} | {p['desroziers']['ratio']:.3f} |")
    samples = next(iter(result["variables"].values()))["samples"]
    text = [
        "# Hiệu chỉnh tham số đồng hóa (OI) và vùng điều chỉnh của mô phỏng", "",
        f"Phương pháp: {result['method']}. Điểm: {result['points']} tâm tỉnh. Mẫu (bước 6 giờ): train {samples['train']},"
        f" val {samples['val']}, test {samples['test']}.", "",
        "RMSE bỏ-một-tỉnh (đơn vị của biến: °C, m/s, hPa, mm/h, %): dựng lại tỉnh bị bỏ từ các tỉnh còn lại. "
        f"\"Khí hậu\" = không nội suy (dị thường 0); \"hiện tại\" = L {CURRENT['lengthScaleKm']:.0f} km, noise "
        f"{CURRENT['noise']}; \"chọn\" = (L, noise) nhỏ nhất trên val.", "", *rows, "",
        "Tham số ghi vào model.json:", "", "```json", json.dumps(result["manifest"], ensure_ascii=False, indent=2), "```",
    ]
    (out_dir / "report.md").write_text("\n".join(text) + "\n", encoding="utf-8")
    try:
        import matplotlib

        matplotlib.use("Agg")
        import matplotlib.pyplot as plt
    except ImportError:  # pragma: no cover
        log.warning("Không có matplotlib: bỏ qua hình")
        return
    variables = list(result["variables"])
    cols = min(4, len(variables))
    rows_n = math.ceil(len(variables) / cols)
    for kind in ("correlation", "cv"):
        fig, axes = plt.subplots(rows_n, cols, figsize=(4 * cols, 3.2 * rows_n), squeeze=False)
        for ax, var in zip(axes.ravel(), variables):
            p, curve = result["variables"][var], result["curves"][var]
            if kind == "correlation":
                hl = p["hollingsworthLonnberg"]
                ax.scatter(curve["binCenters"], curve["binMeans"], s=12, label="trung bình theo 100 km")
                x = np.linspace(0, max(curve["binCenters"] or [1.0]), 200)
                ax.plot(x, hl["intercept"] * np.exp(-x ** 2 / (2 * hl["lengthScaleKm"] ** 2)), "r-",
                        label=f"a·exp(-r²/2L²), L={hl['lengthScaleKm']:.0f} km")
                ax.set_xlabel("khoảng cách (km)")
                ax.set_ylabel("tương quan")
            else:
                ax.plot(result["lengthGridKm"], curve["cvRmseByLength"], "-o", ms=2)
                ax.axvline(p["chosen"]["lengthScaleKm"], color="r", ls="--", label="chọn")
                ax.axvline(CURRENT["lengthScaleKm"], color="gray", ls=":", label="hiện tại")
                ax.set_xlabel("L (km)")
                ax.set_ylabel("RMSE bỏ-một-tỉnh (val)")
            ax.set_title(var)
            ax.legend(fontsize=7)
        for ax in axes.ravel()[len(variables):]:
            ax.axis("off")
        fig.tight_layout()
        fig.savefig(out_dir / f"{kind}.png", dpi=130)
        plt.close(fig)


def cmd_run(args: argparse.Namespace) -> None:
    from training.data.provinces import load_provinces
    from training.datasets.gridded import GriddedStore

    cfg = load_config(args.config, parse_overrides(args.set))
    store = GriddedStore(resolve_path(args.store or cfg["data"]["store"]), crop=cfg["data"].get("crop"))
    provinces = load_provinces(args.mongo_uri)
    lat = np.array([p.lat for p in provinces])
    lon = np.array([p.lon for p in provinces])
    sampler = PointSampler(store.lat, store.lon, lat, lon)
    if sampler.outside.any():
        raise SystemExit("Có tâm tỉnh nằm ngoài lưới của kho")
    variables = [v for v in SURFACE_VARIABLES if v in store.variables]
    indices = np.arange(0, len(store.times), max(1, args.stride))
    log.info("Đọc %d thời điểm x %d biến x %d tỉnh từ %s", len(indices), len(variables), len(lat), store.root)
    values = point_series(store.data, [store.variables.index(v) for v in variables], sampler, indices)
    slots = int(round(24 / store.step_hours))
    result = calibrate(store.times[indices], values, variables, lat, lon, cfg["data"]["split"], slots,
                       float(store.lat[1] - store.lat[0]))
    result["provinces"] = [p.code for p in provinces]
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    save_json(result, out / "calibration.json")
    write_report(result, out)
    log.info("Xong: %s (calibration.json, report.md, correlation.png, cv.png)", out)


def apply_manifest(manifest_path: Path, calibration: dict[str, Any]) -> dict[str, Any]:
    """Ghi mục analysis / simulation của kết quả hiệu chỉnh vào model.json (giữ các khóa khác)."""
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    for section in ("analysis", "simulation"):
        merged = dict(manifest.get(section) or {})
        merged.update(calibration["manifest"][section])
        manifest[section] = merged
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return manifest


def cmd_apply(args: argparse.Namespace) -> None:
    calibration = json.loads(Path(args.calibration).read_text(encoding="utf-8"))
    for artifact in args.artifacts:
        path = Path(artifact) / "model.json"
        apply_manifest(path, calibration)
        log.info("Đã cập nhật %s", path)


def main(argv: Optional[list[str]] = None) -> None:
    utf8_stdout()
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    sub = parser.add_subparsers(dest="cmd", required=True)
    run = sub.add_parser("run", help="ước lượng tham số từ kho ERA5")
    run.add_argument("--config", default="configs/era5_vn.yaml")
    run.add_argument("--store", help="thư mục kho (mặc định data.store của config)")
    run.add_argument("--out", default="runs/calibration")
    run.add_argument("--stride", type=int, default=1, help="lấy 1 trong mỗi N thời điểm (đọc nhanh hơn)")
    run.add_argument("--mongo-uri", help="đọc tâm tỉnh từ Mongo (mặc định GeoJSON của repo)")
    run.add_argument("--set", action="append", help="ghi đè config, vd. data.split.val=[...]")
    run.add_argument("-v", "--verbose", action="store_true")
    run.set_defaults(func=cmd_run)
    ap = sub.add_parser("apply", help="ghi tham số vào model.json của artifact")
    ap.add_argument("--calibration", required=True)
    ap.add_argument("--artifacts", nargs="+", required=True)
    ap.add_argument("-v", "--verbose", action="store_true")
    ap.set_defaults(func=cmd_apply)
    args = parser.parse_args(argv)
    setup_logging(args.verbose)
    args.func(args)


if __name__ == "__main__":
    main()
