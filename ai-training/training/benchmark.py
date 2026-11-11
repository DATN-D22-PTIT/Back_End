"""Đợt so sánh các kiến trúc theo cùng một quy trình, chọn model bằng số liệu (chương "Thực nghiệm" của báo cáo).

    # 1) Train + đánh giá. Chạy lại để tiếp tục khi Colab ngắt: phần đã xong được bỏ qua, phần dở chạy tiếp (--resume).
    python -m training.benchmark run --configs configs/unet.yaml configs/unet_attn.yaml configs/swin_unet.yaml \\
        configs/convlstm.yaml configs/unet_narrow.yaml --seeds 1 2 3 --sweep-root runs/sweep --root runs/benchmark
    # 2) Tổng hợp bảng + biểu đồ + chọn model.
    python -m training.benchmark report --root runs/benchmark

Quy trình cho mỗi cấu hình, mỗi seed (số seed tối đa: benchmark.max_seeds của cấu hình, vd. ConvLSTM 2):
  giai đoạn 1 (cấu hình + thông số tốt nhất của bước dò <sweep-root>/<tên>/best.yaml nếu có) -> giai đoạn 2 tinh chỉnh
  cuộn nhiều bước (benchmark.finetune, --init-from best.pt giai đoạn 1) -> đánh giá cuộn --steps bước (mặc định 28 = 7
  ngày) trên tập val (để CHỌN) và tập test (để BÁO CÁO, kèm bản đồ RMSE từng ô).

Chọn model (report): trong các cấu hình vùng tính toán đầy đủ (không có data.crop), model có tỉ số "RMSE model / RMSE
persistence" trung bình (6 chỉ số, các hạn 24-72 h, lãnh thổ Việt Nam, tập val) thấp nhất thắng; model khác nằm trong
khoảng mean + std (theo seed) của model đứng đầu coi như ngang nhau -> chọn model ít tham số hơn. Cấu hình có data.crop
(vd. unet_narrow) được báo cáo riêng ở thí nghiệm kích thước vùng, so với cấu hình cùng kiến trúc không cắt.
"""

from __future__ import annotations

import argparse
import json
import logging
import math
from pathlib import Path
from typing import Any, Optional

import numpy as np

from training.common import load_config, resolve_path, save_json, setup_logging
from training.sweep import to_set_args

log = logging.getLogger("training.benchmark")
METRICS = ("temp", "humidity", "precipitation", "windSpeed", "pressure", "cloudCover")
METRIC_LABELS = {"temp": "Nhiệt độ (°C)", "humidity": "Độ ẩm (%)", "precipitation": "Mưa (mm/h)",
                 "windSpeed": "Tốc độ gió (m/s)", "pressure": "Khí áp (hPa)", "cloudCover": "Mây (%)"}
SELECT_LEADS = (24, 72)
REPORT_LEADS = (24, 48, 72, 168)


# ----------------------------------------------------------------------------- run

def _flatten(prefix: str, node: Any, out: dict[str, Any]) -> dict[str, Any]:
    if isinstance(node, dict):
        for key, value in node.items():
            _flatten(f"{prefix}.{key}" if prefix else str(key), value, out)
    else:
        out[prefix] = node
    return out


def _train(cfg_path: str, out_dir: Path, seed: int, sets: list[str], init_from: Optional[Path] = None) -> None:
    from training import train

    if (out_dir / "train_info.json").exists():
        log.info("Bỏ qua %s (đã train xong)", out_dir)
        return
    argv = ["--config", cfg_path, "--out-dir", str(out_dir), "--seed", str(seed), *sets]
    if (out_dir / "last.pt").exists():
        argv.append("--resume")
    elif init_from is not None:
        argv += ["--init-from", str(init_from)]
    train.main(argv)


def run(args: argparse.Namespace) -> None:
    import yaml

    from training import rollout

    root = resolve_path(args.root)
    for cfg_path in args.configs:
        cfg = load_config(cfg_path)
        name = str(cfg.get("run_name") or Path(cfg_path).stem)
        bcfg = cfg.get("benchmark") or {}
        seeds = list(args.seeds)[: int(bcfg.get("max_seeds", len(args.seeds)))]
        overlay: dict[str, Any] = {}
        if args.sweep_root:
            best = resolve_path(args.sweep_root) / str(bcfg.get("sweep_name", name)) / "best.yaml"
            if best.exists():
                overlay = {k: v for k, v in (yaml.safe_load(best.read_text(encoding="utf-8")) or {}).items()
                           if k != "sweep"}
                log.info("%s: dùng thông số dò được ở %s", name, best)
            else:
                log.warning("%s: chưa có %s, dùng thông số trong cấu hình", name, best)
        sets = to_set_args(_flatten("", overlay, {})) + [a for item in args.set for a in ("--set", item)]
        finetune = None if args.skip_finetune else bcfg.get("finetune")
        model_dir = root / name
        model_dir.mkdir(parents=True, exist_ok=True)
        save_json({"config": str(cfg_path), "name": name, "type": (cfg.get("model") or {}).get("type", "unet"),
                   "crop": (cfg.get("data") or {}).get("crop"), "seeds": seeds, "overlay": overlay,
                   "finetune": finetune, "steps": args.steps}, model_dir / "benchmark_info.json")
        for seed in seeds:
            seed_dir = model_dir / f"seed{seed}"
            stage1 = seed_dir / "stage1"
            _train(cfg_path, stage1, seed, sets)
            final = stage1
            if finetune:
                final = seed_dir / "final"
                _train(cfg_path, final, seed, sets + to_set_args(_flatten("train", finetune, {})),
                       init_from=stage1 / "best.pt")
            for split in ("val", "test"):
                if (final / f"rollout_{split}.json").exists():
                    continue
                rollout.main(["--run", str(final), "--split", split, "--steps", str(args.steps),
                              "--stride", str(args.stride), "--max-samples", str(args.max_samples),
                              "--batch-size", str(args.batch_size)] + (["--save-maps"] if split == "test" else []))
    log.info("Xong. Tổng hợp: python -m training.benchmark report --root %s", root)


# ----------------------------------------------------------------------------- report

def _load(path: Path) -> Optional[dict]:
    return json.loads(path.read_text(encoding="utf-8")) if path.exists() else None


def _region(result: dict) -> dict:
    regions = result.get("regions") or {}
    return regions["vn"] if result.get("regionCells", {}).get("vn") else regions.get("all", {"rmse": result["grid"]})


def _series(result: dict, table: str, key: str, source: str, sub: Optional[str] = None) -> np.ndarray:
    node = (_region(result).get(table) or {}).get(key) or {}
    values = node.get(source) or []
    if sub is not None:
        values = (values or {}).get(sub) or []
    return np.array([np.nan if v is None else float(v) for v in values], dtype=np.float64)


def _lead_index(result: dict, lead: int) -> Optional[int]:
    leads = result["leadsHours"]
    return leads.index(lead) if lead in leads else None


def _skill_ratio(result: dict) -> float:
    """Trung bình RMSE model / RMSE persistence (6 chỉ số, các hạn trong SELECT_LEADS)."""
    leads = np.array(result["leadsHours"])
    used = (leads >= SELECT_LEADS[0]) & (leads <= SELECT_LEADS[1])
    ratios = []
    for m in METRICS:
        model, persist = _series(result, "rmse", m, "model"), _series(result, "rmse", m, "persistence")
        n = min(len(model), len(persist), len(used))
        r = model[:n][used[:n]] / persist[:n][used[:n]]
        ratios.extend(r[np.isfinite(r)].tolist())
    return float(np.mean(ratios)) if ratios else float("nan")


def _mean_std(values: list[float]) -> tuple[float, float]:
    arr = np.array([v for v in values if v is not None and math.isfinite(v)], dtype=np.float64)
    if arr.size == 0:
        return float("nan"), float("nan")
    return float(arr.mean()), float(arr.std())


def _fmt(mean: float, std: float, digits: int = 3) -> str:
    if not math.isfinite(mean):
        return "-"
    return f"{mean:.{digits}f} ± {std:.{digits}f}" if math.isfinite(std) and std > 0 else f"{mean:.{digits}f}"


def collect(root: Path) -> list[dict]:
    models = []
    for info_path in sorted(root.glob("*/benchmark_info.json")):
        info = _load(info_path) or {}
        runs = []
        for seed_dir in sorted(info_path.parent.glob("seed*")):
            final = seed_dir / "final" if (seed_dir / "final" / "rollout_test.json").exists() else seed_dir / "stage1"
            val, test = _load(final / "rollout_val.json"), _load(final / "rollout_test.json")
            if not val or not test:
                continue
            stage1_info = _load(seed_dir / "stage1" / "train_info.json") or {}
            final_info = _load(final / "train_info.json") or {}
            minutes = (stage1_info.get("minutes") or 0) + ((final_info.get("minutes") or 0) if final != seed_dir / "stage1" else 0)
            runs.append({"seed": seed_dir.name, "dir": final, "val": val, "test": test, "info": final_info,
                         "stage1": stage1_info, "minutes": minutes})
        if runs:
            models.append({"name": info.get("name", info_path.parent.name), "type": info.get("type"),
                           "crop": info.get("crop"), "runs": runs})
    return models


def summarize(model: dict) -> dict[str, Any]:
    runs = model["runs"]
    first = runs[0]["test"]
    out: dict[str, Any] = {"name": model["name"], "type": model["type"], "crop": model["crop"], "seeds": len(runs),
                           "valRatio": _mean_std([_skill_ratio(r["val"]) for r in runs]),
                           "parameters": runs[0]["info"].get("parameters") or runs[0]["test"].get("parameters"),
                           "minutes": _mean_std([r["minutes"] for r in runs]),
                           "secondsPerEpoch": _mean_std([r["stage1"].get("secondsPerEpoch") or float("nan") for r in runs]),
                           "peakGpuMemoryMb": _mean_std([r["stage1"].get("peakGpuMemoryMb") or float("nan") for r in runs]),
                           "secondsPerStep": _mean_std([r["test"].get("secondsPerStep") or float("nan") for r in runs]),
                           "leads": first["leadsHours"], "rmse": {}, "acc": {}, "csi": {}}
    for m in METRICS:
        stack = np.array([_series(r["test"], "rmse", m, "model") for r in runs])
        out["rmse"][m] = {"mean": np.nanmean(stack, axis=0).tolist(), "std": np.nanstd(stack, axis=0).tolist()}
    for var in ("t2m", "msl"):
        stack = np.array([_series(r["test"], "acc", var, "model") for r in runs])
        out["acc"][var] = {"mean": np.nanmean(stack, axis=0).tolist(), "std": np.nanstd(stack, axis=0).tolist()}
    for thr in ("0.5", "2"):
        stack = np.array([_series(r["test"], "csi", thr, "model", "csi") for r in runs])
        out["csi"][thr] = {"mean": np.nanmean(stack, axis=0).tolist(), "std": np.nanstd(stack, axis=0).tolist()}
    return out


def baselines(result: dict) -> dict[str, Any]:
    return {source: {m: _series(result, "rmse", m, source).tolist() for m in METRICS}
            for source in ("persistence", "climatology")} | {
        "accPersistence": {var: _series(result, "acc", var, "persistence").tolist() for var in ("t2m", "msl")}}


def choose(summaries: list[dict]) -> tuple[Optional[dict], str]:
    main_models = [s for s in summaries if not s["crop"] and math.isfinite(s["valRatio"][0])]
    if not main_models:
        return None, "Không có model nào đủ kết quả để chọn"
    ranked = sorted(main_models, key=lambda s: s["valRatio"][0])
    best = ranked[0]
    limit = best["valRatio"][0] + (best["valRatio"][1] if math.isfinite(best["valRatio"][1]) else 0.0)
    ties = [s for s in ranked if s["valRatio"][0] <= limit]
    winner = min(ties, key=lambda s: s["parameters"] or float("inf"))
    if winner is best:
        reason = (f"{winner['name']} có tỉ số RMSE / persistence (24-72 h, val, lãnh thổ Việt Nam) thấp nhất: "
                  f"{_fmt(*winner['valRatio'])}.")
    else:
        reason = (f"{best['name']} đứng đầu ({_fmt(*best['valRatio'])}) nhưng {winner['name']} "
                  f"({_fmt(*winner['valRatio'])}) nằm trong khoảng dao động giữa các seed và ít tham số hơn "
                  f"({winner['parameters']:,} so với {best['parameters']:,}) -> chọn {winner['name']}.")
    return winner, reason


def _value_at(summary: dict, table: str, key: str, lead: int) -> tuple[float, float]:
    leads = summary["leads"]
    if lead not in leads:
        return float("nan"), float("nan")
    i = leads.index(lead)
    node = summary[table][key]
    return float(node["mean"][i]), float(node["std"][i])


def write_markdown(summaries: list[dict], base: dict, winner: Optional[dict], reason: str, out: Path) -> str:
    main_models = [s for s in summaries if not s["crop"]]
    leads = [lead for lead in REPORT_LEADS if summaries and lead in summaries[0]["leads"]]
    base_leads = summaries[0]["leads"] if summaries else []
    lines = ["# Kết quả so sánh model", "", f"**Model được chọn:** {winner['name'] if winner else '-'}. {reason}", "",
             "## 1. Chọn model (tập val, lãnh thổ Việt Nam)", "",
             "Tỉ số = RMSE model / RMSE persistence, trung bình 6 chỉ số và các hạn 24–72 h (< 1 là tốt hơn giữ nguyên "
             "trạng thái).", "", "| Model | Kiến trúc | Số seed | Tỉ số (mean ± std) | Số tham số |", "|---|---|---|---|---|"]
    for s in sorted(main_models, key=lambda s: s["valRatio"][0]):
        lines.append(f"| {s['name']} | {s['type']} | {s['seeds']} | {_fmt(*s['valRatio'])} | {s['parameters'] or 0:,} |")
    lines += ["", "## 2. Kết quả cuối (tập test, lãnh thổ Việt Nam) – RMSE", ""]
    for m in METRICS:
        lines += [f"**{METRIC_LABELS[m]}**", "", "| Model | " + " | ".join(f"{h} h" for h in leads) + " |",
                  "|---|" + "---|" * len(leads)]
        for s in main_models:
            lines.append(f"| {s['name']} | " + " | ".join(_fmt(*_value_at(s, 'rmse', m, h)) for h in leads) + " |")
        for source, label in (("persistence", "Persistence"), ("climatology", "Climatology")):
            vals = base[source][m]
            lines.append(f"| {label} | " + " | ".join(
                _fmt(vals[base_leads.index(h)], float("nan")) if h in base_leads else "-" for h in leads) + " |")
        lines.append("")
    lines += ["## 3. Tương quan dị thường (ACC, tập test, cao hơn là tốt hơn)", "",
              "| Model | " + " | ".join(f"t2m {h} h" for h in leads) + " | " + " | ".join(f"msl {h} h" for h in leads) + " |",
              "|---|" + "---|" * (2 * len(leads))]
    for s in main_models:
        lines.append(f"| {s['name']} | " + " | ".join(_fmt(*_value_at(s, 'acc', 't2m', h)) for h in leads) + " | "
                     + " | ".join(_fmt(*_value_at(s, 'acc', 'msl', h)) for h in leads) + " |")
    lines += ["", "## 4. Mưa: CSI (tập test, cao hơn là tốt hơn)", "",
              "| Model | ≥ 0,5 mm/h 24 h | ≥ 0,5 mm/h 72 h | ≥ 2 mm/h 24 h | ≥ 2 mm/h 72 h |", "|---|---|---|---|---|"]
    for s in main_models:
        lines.append(f"| {s['name']} | {_fmt(*_value_at(s, 'csi', '0.5', 24))} | {_fmt(*_value_at(s, 'csi', '0.5', 72))} | "
                     f"{_fmt(*_value_at(s, 'csi', '2', 24))} | {_fmt(*_value_at(s, 'csi', '2', 72))} |")
    lines += ["", "## 5. Chi phí", "",
              "| Model | Số tham số | Phút train / seed | Giây / epoch | Bộ nhớ GPU đỉnh (MB) | Giây / bước mô phỏng |",
              "|---|---|---|---|---|---|"]
    for s in main_models:
        lines.append(f"| {s['name']} | {s['parameters'] or 0:,} | {_fmt(*s['minutes'], 1)} | {_fmt(*s['secondsPerEpoch'], 1)} | "
                     f"{_fmt(*s['peakGpuMemoryMb'], 0)} | {_fmt(*s['secondsPerStep'], 4)} |")
    domain = [s for s in summaries if s["crop"]]
    if domain:
        lines += ["", "## 6. Thí nghiệm kích thước vùng (tập test, lãnh thổ Việt Nam) – RMSE", ""]
        for d in domain:
            wide = next((s for s in main_models if s["type"] == d["type"]), None)
            if wide is None:
                continue
            lines += [f"So sánh **{wide['name']}** (vùng tính toán đầy đủ) với **{d['name']}** (vùng cắt {d['crop']}).",
                      "", "| Chỉ số | Vùng | " + " | ".join(f"{h} h" for h in leads) + " |", "|---|---|" + "---|" * len(leads)]
            for m in ("temp", "pressure", "windSpeed", "precipitation"):
                for s, label in ((wide, "đầy đủ"), (d, "hẹp")):
                    lines.append(f"| {METRIC_LABELS[m]} | {label} | " + " | ".join(_fmt(*_value_at(s, 'rmse', m, h))
                                                                                  for h in leads) + " |")
            lines.append("")
    lines += ["", "Hình: `rmse_<chỉ số>.png`, `acc_t2m.png`, `cost_vs_skill.png`, `domain_*.png` trong cùng thư mục."]
    text = "\n".join(lines) + "\n"
    (out / "results.md").write_text(text, encoding="utf-8")
    return text


def plot(summaries: list[dict], base: dict, models: list[dict], out: Path) -> list[str]:
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    files = []
    main_models = [s for s in summaries if not s["crop"]]
    leads = np.array(summaries[0]["leads"])

    def band(ax, s, table, key):
        mean, std = np.array(s[table][key]["mean"]), np.array(s[table][key]["std"])
        ax.plot(leads[1:], mean[1:], marker="o", ms=3, label=s["name"])
        ax.fill_between(leads[1:], (mean - std)[1:], (mean + std)[1:], alpha=0.2)

    for m in METRICS:
        fig, ax = plt.subplots(figsize=(7, 4))
        for s in main_models:
            band(ax, s, "rmse", m)
        ax.plot(leads[1:], np.array(base["persistence"][m])[1:], "k--", label="Persistence")
        ax.plot(leads[1:], np.array(base["climatology"][m])[1:], "k:", label="Climatology")
        ax.set(xlabel="Hạn (giờ)", ylabel=f"RMSE {METRIC_LABELS[m]}", title=f"RMSE {METRIC_LABELS[m]} – test, Việt Nam")
        ax.grid(alpha=0.3)
        ax.legend(fontsize=8)
        fig.tight_layout()
        fig.savefig(out / f"rmse_{m}.png", dpi=150)
        plt.close(fig)
        files.append(f"rmse_{m}.png")

    fig, ax = plt.subplots(figsize=(7, 4))
    for s in main_models:
        band(ax, s, "acc", "t2m")
    ax.plot(leads[1:], np.array(base["accPersistence"]["t2m"])[1:], "k--", label="Persistence")
    ax.set(xlabel="Hạn (giờ)", ylabel="ACC nhiệt độ 2 m", title="Tương quan dị thường – test, Việt Nam")
    ax.grid(alpha=0.3)
    ax.legend(fontsize=8)
    fig.tight_layout()
    fig.savefig(out / "acc_t2m.png", dpi=150)
    plt.close(fig)
    files.append("acc_t2m.png")

    fig, ax = plt.subplots(figsize=(6, 4))
    for s in main_models:
        ax.errorbar(s["parameters"] or 1, s["valRatio"][0], yerr=s["valRatio"][1], fmt="o", capsize=3)
        ax.annotate(s["name"], (s["parameters"] or 1, s["valRatio"][0]), textcoords="offset points", xytext=(5, 5))
    ax.set(xscale="log", xlabel="Số tham số", ylabel="RMSE / persistence (val, 24–72 h)", title="Chi phí và độ chính xác")
    ax.grid(alpha=0.3)
    fig.tight_layout()
    fig.savefig(out / "cost_vs_skill.png", dpi=150)
    plt.close(fig)
    files.append("cost_vs_skill.png")

    by_name = {m["name"]: m for m in models}
    for d in [s for s in summaries if s["crop"]]:
        wide = next((s for s in main_models if s["type"] == d["type"]), None)
        if wide is None:
            continue
        fig, axes = plt.subplots(1, 2, figsize=(11, 4))
        for ax, m in zip(axes, ("temp", "pressure")):
            band(ax, wide, "rmse", m)
            band(ax, d, "rmse", m)
            ax.set(xlabel="Hạn (giờ)", ylabel=f"RMSE {METRIC_LABELS[m]}", title=f"Vùng đầy đủ và vùng hẹp – {METRIC_LABELS[m]}")
            ax.grid(alpha=0.3)
            ax.legend(fontsize=8)
        fig.tight_layout()
        fig.savefig(out / f"domain_rmse_{d['name']}.png", dpi=150)
        plt.close(fig)
        files.append(f"domain_rmse_{d['name']}.png")
        maps = {name: _mean_map(by_name[name]["runs"], "rmse_t2m_72h") for name in (wide["name"], d["name"])}
        if all(v is not None for v in maps.values()):
            (wlat, wlon, wmap, vn), (nlat, nlon, nmap, _) = maps[wide["name"]], maps[d["name"]]
            rows = np.isin(np.round(wlat, 4), np.round(nlat, 4))
            cols = np.isin(np.round(wlon, 4), np.round(nlon, 4))
            wide_crop = wmap[np.ix_(rows, cols)]
            extent = [float(nlon.min()), float(nlon.max()), float(nlat.min()), float(nlat.max())]
            vmax = float(np.nanmax([wide_crop, nmap]))
            fig, axes = plt.subplots(1, 3, figsize=(15, 4.5))
            panels = ((wide_crop, f"{wide['name']} (vùng đầy đủ)", "viridis", 0, vmax),
                      (nmap, f"{d['name']} (vùng hẹp)", "viridis", 0, vmax),
                      (nmap - wide_crop, "Hẹp − đầy đủ (> 0: vùng hẹp sai nhiều hơn)", "RdBu_r", None, None))
            origin = "upper" if nlat[0] > nlat[-1] else "lower"
            vn_crop = vn[np.ix_(rows, cols)].astype(float) if vn.size else None
            for ax, (data, title, cmap, lo, hi) in zip(axes, panels):
                if lo is None:
                    lim = float(np.nanmax(np.abs(data))) or 1.0
                    lo, hi = -lim, lim
                im = ax.imshow(data, extent=extent, origin=origin, cmap=cmap, vmin=lo, vmax=hi, aspect="auto")
                if vn_crop is not None:
                    # Đường viền lãnh thổ Việt Nam (mặt nạ ô).
                    ax.contour(vn_crop, levels=[0.5], colors="k", linewidths=0.6, extent=extent, origin=origin)
                ax.set_title(title, fontsize=9)
                fig.colorbar(im, ax=ax, shrink=0.8, label="RMSE nhiệt độ 72 h (°C)")
            fig.tight_layout()
            fig.savefig(out / f"domain_map_{d['name']}.png", dpi=150)
            plt.close(fig)
            files.append(f"domain_map_{d['name']}.png")
    return files


def _mean_map(runs: list[dict], key: str) -> Optional[tuple]:
    arrays, lat, lon, vn = [], None, None, np.zeros(0)
    for r in runs:
        path = r["dir"] / "rollout_maps_test.npz"
        if not path.exists():
            continue
        with np.load(path, allow_pickle=False) as data:
            if key not in data.files:
                continue
            arrays.append(data[key])
            lat, lon = data["lat"], data["lon"]
            vn = data["vn"] if "vn" in data.files else vn
    if not arrays:
        return None
    return lat, lon, np.mean(arrays, axis=0), vn


def report(args: argparse.Namespace) -> dict[str, Any]:
    root = resolve_path(args.root)
    out = resolve_path(args.out) if args.out else root / "report"
    out.mkdir(parents=True, exist_ok=True)
    models = collect(root)
    if not models:
        raise SystemExit(f"Chưa có kết quả nào trong {root} (chạy `benchmark run` trước)")
    summaries = [summarize(m) for m in models]
    base = baselines(models[0]["runs"][0]["test"])
    winner, reason = choose(summaries)
    text = write_markdown(summaries, base, winner, reason, out)
    files = plot(summaries, base, models, out)
    result = {"winner": winner["name"] if winner else None, "winnerRun": None, "reason": reason,
              "models": summaries, "baselines": base, "figures": files}
    if winner:
        best_run = min(next(m for m in models if m["name"] == winner["name"])["runs"], key=lambda r: _skill_ratio(r["val"]))
        result["winnerRun"] = str(best_run["dir"])
    save_json(result, out / "results.json")
    print(text)
    log.info("Đã ghi %s (model được chọn: %s; run tốt nhất trên val để export: %s)", out, result["winner"],
             result["winnerRun"])
    return result


def main(argv: Optional[list[str]] = None) -> Any:
    parser = argparse.ArgumentParser(description="Đợt so sánh các kiến trúc emulator")
    sub = parser.add_subparsers(dest="command", required=True)
    p_run = sub.add_parser("run", help="train + đánh giá các cấu hình")
    p_run.add_argument("--configs", nargs="+", required=True)
    p_run.add_argument("--seeds", nargs="+", type=int, default=[1, 2, 3])
    p_run.add_argument("--root", default="runs/benchmark")
    p_run.add_argument("--sweep-root", help="thư mục kết quả dò thông số (<sweep-root>/<run_name>/best.yaml)")
    p_run.add_argument("--set", action="append", default=[], help="ghi đè chung cho mọi cấu hình, vd. train.batch_size=8")
    p_run.add_argument("--skip-finetune", action="store_true", help="bỏ giai đoạn 2 (tinh chỉnh cuộn nhiều bước)")
    p_run.add_argument("--steps", type=int, default=28, help="số bước khi đánh giá (28 = 7 ngày)")
    p_run.add_argument("--stride", type=int, default=4)
    p_run.add_argument("--max-samples", type=int, default=365)
    p_run.add_argument("--batch-size", type=int, default=8)
    p_rep = sub.add_parser("report", help="tổng hợp bảng, biểu đồ, chọn model")
    p_rep.add_argument("--root", default="runs/benchmark")
    p_rep.add_argument("--out", help="mặc định <root>/report")
    args = parser.parse_args(argv)
    setup_logging()
    return run(args) if args.command == "run" else report(args)


if __name__ == "__main__":
    main()
