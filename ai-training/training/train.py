"""Huấn luyện emulator lưới (bước 6 giờ) trên kho đã tiền xử lý; kiến trúc chọn bằng model.type (unet, unet_attn,
swin_unet, convlstm - xem ai-engine/models_impl/networks).

    python -m training.train --config configs/unet.yaml [--out-dir runs/x] [--resume] [--epochs N] [--seed S]
        [--set train.lr=3e-4 --set model.base_channels=48] [--init-from runs/stage1/best.pt]

Thư mục run (out_dir) nhận: config.yaml (đã gộp), stats.json + climatology.npz + static.npz (tính trên TẬP TRAIN),
last.pt (resume), best.pt (bản tốt nhất theo train.select_by), history.json, metrics.json (chỉ số val của best: RMSE / MAE
theo biến và theo 6 chỉ số service2, so với persistence, + selectScore), train_info.json (thời gian, số tham số, GPU).
Có AMP (GPU), gradient clipping, early stopping, cosine LR + warmup.

train.select_by: "loss" (loss val của rollout_steps bước) hoặc "rollout" (sai số chuẩn hóa trung bình khi cuộn
select_steps bước trên select_samples mốc val, chỉ tính các hạn trong select_leads giờ - mặc định 24-72 h: chọn model theo
đúng thứ dùng khi mô phỏng). --init-from: chỉ nạp trọng số (optimizer, lịch LR, best làm lại từ đầu) - dùng để tinh chỉnh
cuộn nhiều bước từ model 1 bước.
"""

from __future__ import annotations

import argparse
import logging
import math
import time
from pathlib import Path
from typing import Any, Optional

import numpy as np

from training.common import (
    deep_merge,
    load_config,
    parse_overrides,
    resolve_device,
    resolve_path,
    save_json,
    save_yaml,
    seed_everything,
    setup_logging,
)

log = logging.getLogger("training.train")

# Biến state -> tên chỉ số service2 (gió, độ ẩm tính từ nhiều biến).
VARIABLE_TO_METRIC = {"t2m": "temp", "msl": "pressure", "tp": "precipitation", "tcc": "cloudCover"}


def prepare_store(cfg: dict[str, Any], out_dir: Path) -> Path:
    data = cfg.get("data") or {}
    if data.get("synthetic"):
        from training.datasets.synthetic import generate_store

        root = out_dir / "synthetic_store"
        if not (root / "meta.json").exists():
            log.info("Sinh kho dữ liệu tổng hợp tại %s", root)
            generate_store(root, data["synthetic"])
        return root
    if not data.get("store"):
        raise SystemExit("Thiếu data.store (thư mục kho do training.data.preprocess_era5 tạo) hoặc data.synthetic")
    return resolve_path(data["store"])


def write_run_artifacts(store, train_idx: np.ndarray, out_dir: Path, slots_per_day: int):
    """stats.json, climatology.npz, static.npz của run (export.py chép sang artifact)."""
    from models_impl.emulator_core import Normalizer

    stats_path = out_dir / "stats.json"
    if stats_path.exists():
        import json

        stats = json.loads(stats_path.read_text(encoding="utf-8"))
        return Normalizer.from_json(stats["variables"]), stats
    log.info("Tính thống kê chuẩn hóa + khí hậu trên %d mẫu train", len(train_idx))
    specs = store.compute_stats(train_idx)
    normalizer = Normalizer(specs)
    stats = {"variables": normalizer.to_json(), "static": store.static_stats(), "stepHours": store.step_hours,
             "timeFeatures": ["doy_sin", "doy_cos", "hod_sin", "hod_cos"],
             "trainSamples": int(len(train_idx)), "source": store.meta.get("source")}
    clim = store.compute_climatology(train_idx, slots_per_day)
    np.savez_compressed(out_dir / "climatology.npz", clim=clim, variables=np.array(store.variables))
    np.savez_compressed(out_dir / "static.npz", lat=store.lat, lon=store.lon, static=store.static,
                        static_names=np.array(store.static_names))
    save_json(stats, stats_path)
    return normalizer, stats


class MetricAccumulator:
    """Cộng dồn sai số (vật lý) theo biến và theo 6 chỉ số cho dự đoán và persistence."""

    def __init__(self, variables: list[str]) -> None:
        self.variables = variables
        self.sums: dict[str, dict[str, float]] = {}
        self.count = 0

    def _add(self, key: str, err: Any) -> None:
        bucket = self.sums.setdefault(key, {"se": 0.0, "ae": 0.0, "bias": 0.0, "n": 0.0})
        bucket["se"] += float((err ** 2).sum())
        bucket["ae"] += float(err.abs().sum())
        bucket["bias"] += float(err.sum())
        bucket["n"] += float(err.numel())

    def update(self, pred_phys: Any, truth_phys: Any, persist_phys: Any) -> None:
        for name, pred in (("model", pred_phys), ("persistence", persist_phys)):
            for i, var in enumerate(self.variables):
                self._add(f"{name}.{var}", pred[:, i] - truth_phys[:, i])
            for metric, p, t in _metric_pairs(self.variables, pred, truth_phys):
                self._add(f"{name}.metric.{metric}", p - t)

    def result(self) -> dict[str, dict[str, float]]:
        out: dict[str, dict[str, float]] = {}
        for key, b in self.sums.items():
            n = max(b["n"], 1.0)
            out[key] = {"rmse": math.sqrt(b["se"] / n), "mae": b["ae"] / n, "bias": b["bias"] / n}
        return out


def _metric_pairs(variables: list[str], pred: Any, truth: Any):
    import torch

    idx = {v: i for i, v in enumerate(variables)}
    for var, metric in VARIABLE_TO_METRIC.items():
        if var in idx:
            yield metric, pred[:, idx[var]], truth[:, idx[var]]
    if "u10" in idx and "v10" in idx:
        yield ("windSpeed", torch.hypot(pred[:, idx["u10"]], pred[:, idx["v10"]]),
               torch.hypot(truth[:, idx["u10"]], truth[:, idx["v10"]]))
    if "t2m" in idx and "d2m" in idx:
        yield "humidity", _rh(pred[:, idx["t2m"]], pred[:, idx["d2m"]]), _rh(truth[:, idx["t2m"]], truth[:, idx["d2m"]])


def _rh(t: Any, td: Any) -> Any:
    import torch

    es = lambda x: 6.1094 * torch.exp(17.625 * x / (x + 243.04))  # noqa: E731
    return torch.clamp(100.0 * es(td) / es(t), 0.0, 100.0)


def to_physical(stepper, trans: Any) -> Any:
    """Tensor biến đổi -> vật lý (expm1 cho biến log1p)."""
    import torch

    mask = torch.as_tensor(stepper.normalizer.log1p, device=trans.device).view(1, -1, 1, 1)
    return torch.where(mask, torch.expm1(torch.clamp(trans, min=0.0, max=30.0)), trans)


def flatten_metrics(result: dict[str, dict[str, float]], lead_hours: int) -> dict[str, float]:
    """Chỉ số phẳng (số) để lưu vào ai_model_versions.metrics: rmse_temp_6h, mae_temp_6h, rmse_persistence_temp_6h..."""
    flat: dict[str, float] = {}
    for key, values in result.items():
        source, _, name = key.partition(".")
        if not name.startswith("metric."):
            continue
        metric = name.split(".", 1)[1]
        suffix = f"{metric}_{lead_hours}h"
        if source == "model":
            flat[f"rmse_{suffix}"] = round(values["rmse"], 4)
            flat[f"mae_{suffix}"] = round(values["mae"], 4)
        else:
            flat[f"rmse_persistence_{suffix}"] = round(values["rmse"], 4)
    return dict(sorted(flat.items()))


def evaluate(net, loader, stepper, device, amp_dtype, rollout_steps: int) -> tuple[float, dict]:
    import torch

    net.eval()
    acc = MetricAccumulator(stepper.normalizer.variables)
    total, batches = 0.0, 0
    with torch.no_grad():
        for prev, curr, targets, tfeat in loader:
            prev, curr, targets, tfeat = prev.to(device), curr.to(device), targets.to(device), tfeat.to(device)
            loss, first_pred = rollout_loss(net, stepper, prev, curr, targets, tfeat, None, device, amp_dtype,
                                            rollout_steps)
            total += float(loss)
            batches += 1
            acc.update(to_physical(stepper, first_pred), to_physical(stepper, targets[:, 0]),
                       to_physical(stepper, curr))
    return total / max(batches, 1), acc.result()


def rollout_loss(net, stepper, prev, curr, targets, tfeat, weights, device, amp_dtype, rollout_steps: int):
    """MSE phần dư chuẩn hóa, trung bình trên R bước cuộn (R = rollout_steps). Trả (loss, dự đoán bước đầu)."""
    import torch

    loss = torch.zeros((), device=device)
    first = None
    for r in range(rollout_steps):
        target_res = stepper.residual_target(curr, targets[:, r])
        with torch.autocast(device_type=device.type, dtype=amp_dtype, enabled=amp_dtype is not None):
            out = net(stepper.make_input(prev, curr, tfeat[:, r]))
        out = out.float()
        sq = (out - target_res) ** 2
        if weights is not None:
            sq = sq * weights
        loss = loss + sq.mean()
        nxt = stepper.apply_residual(curr, out)
        if first is None:
            first = nxt.detach()
        prev, curr = curr, nxt
    return loss / rollout_steps, first


def select_indices(store, start: Optional[str], end: Optional[str], steps: int, samples: int) -> np.ndarray:
    """Tối đa `samples` mốc khởi tạo cách đều trong [start, end] đủ dài để cuộn `steps` bước."""
    idx = store.sample_indices(start, end, rollout_steps=steps)
    if len(idx) > samples > 0:
        idx = idx[np.linspace(0, len(idx) - 1, samples).round().astype(np.int64)]
    return idx


def rollout_score(net, stepper, store, indices: np.ndarray, steps: int, leads: tuple[float, float], device,
                  amp_dtype, batch: int) -> float:
    """Sai số chuẩn hóa (chia std từng biến, không gian biến đổi) dạng RMSE khi cuộn `steps` bước từ các mốc `indices`,
    chỉ tính các bước có hạn (giờ) trong [leads[0], leads[1]]. Thấp hơn = tốt hơn."""
    import torch

    from models_impl.emulator_core import time_features

    norm = stepper.normalizer
    order = [store.variables.index(v) for v in norm.variables]
    used = [k for k in range(1, steps + 1) if leads[0] <= k * store.step_hours <= leads[1]] or [steps]
    step_s = np.timedelta64(store.step_hours * 3600, "s")
    total, count = 0.0, 0

    def load(sel: np.ndarray) -> Any:
        return torch.as_tensor(norm.encode(np.asarray(store.data[sel], dtype=np.float32)[:, order]), device=device)

    net.eval()
    with torch.no_grad():
        for b in range(0, len(indices), batch):
            sel = np.asarray(indices[b:b + batch], dtype=np.int64)
            prev, curr = load(sel - 1), load(sel)
            for k in range(1, steps + 1):
                tfeat = torch.as_tensor(time_features(store.times[sel] + (k - 1) * step_s), device=device)
                with torch.autocast(device_type=device.type, dtype=amp_dtype, enabled=amp_dtype is not None):
                    nxt = stepper.step(net, prev, curr, tfeat)
                prev, curr = curr, nxt
                if k in used:
                    total += float((((curr - load(sel + k)) / stepper.std) ** 2).mean()) * len(sel)
                    count += len(sel)
    return math.sqrt(total / max(count, 1))


def main(argv: Optional[list[str]] = None) -> Path:
    parser = argparse.ArgumentParser(description="Huấn luyện emulator lưới WeatherTwin-Net")
    parser.add_argument("--config", required=True)
    parser.add_argument("--out-dir", help="ghi đè out_dir của cấu hình")
    parser.add_argument("--epochs", type=int, help="ghi đè train.epochs")
    parser.add_argument("--seed", type=int, help="ghi đè train.seed")
    parser.add_argument("--set", action="append", default=[], metavar="KHÓA=GIÁ_TRỊ",
                        help="ghi đè cấu hình, vd. --set train.lr=3e-4 --set model.depth=4 (lặp lại được)")
    parser.add_argument("--resume", action="store_true", help="tiếp tục từ last.pt trong out_dir")
    parser.add_argument("--init-from", help="nạp trọng số từ checkpoint (file .pt hoặc thư mục run -> best.pt)")
    args = parser.parse_args(argv)
    setup_logging()

    import torch
    from torch.utils.data import DataLoader

    from models_impl.emulator_core import EmulatorStepper
    from models_impl.networks import build_network, count_parameters, make_architecture
    from training.datasets.gridded import EmulatorDataset, GriddedStore

    overrides: dict[str, Any] = parse_overrides(args.set)
    if args.out_dir:
        overrides["out_dir"] = args.out_dir
    if args.epochs is not None:
        overrides = deep_merge(overrides, {"train": {"epochs": args.epochs}})
    if args.seed is not None:
        overrides = deep_merge(overrides, {"train": {"seed": args.seed}})
    cfg = load_config(args.config, overrides)
    tcfg = cfg.get("train") or {}
    out_dir = resolve_path(cfg.get("out_dir") or f"runs/{cfg.get('run_name', 'unet')}")
    out_dir.mkdir(parents=True, exist_ok=True)
    save_yaml(cfg, out_dir / "config.yaml")
    seed_everything(int(tcfg.get("seed", 42)))
    device = resolve_device(str(tcfg.get("device", "auto")))

    store = GriddedStore(prepare_store(cfg, out_dir), crop=(cfg.get("data") or {}).get("crop"))
    split = (cfg.get("data") or {}).get("split") or {}
    rollout_steps = int(tcfg.get("rollout_steps", 1))
    train_idx = store.sample_indices(*(split.get("train") or [None, None]), rollout_steps=rollout_steps)
    val_idx = store.sample_indices(*(split.get("val") or [None, None]), rollout_steps=rollout_steps)
    if len(train_idx) == 0 or len(val_idx) == 0:
        raise SystemExit(f"Tập train ({len(train_idx)}) hoặc val ({len(val_idx)}) rỗng: kiểm tra data.split")
    slots_per_day = max(1, 24 // store.step_hours)
    normalizer, _ = write_run_artifacts(store, train_idx, out_dir, slots_per_day)
    stepper = EmulatorStepper(normalizer, store.static_normalized(), device)

    mcfg = cfg.get("model") or {}
    arch = make_architecture(str(mcfg.get("type", "unet")), stepper.in_channels, normalizer.channels, mcfg)
    net = build_network(arch).to(device)
    n_params = count_parameters(net)
    log.info("Kiến trúc %s, thiết bị %s, lưới %dx%d, %d biến, %d tham số, train %d mẫu, val %d mẫu", arch["type"],
             device, len(store.lat), len(store.lon), normalizer.channels, n_params, len(train_idx), len(val_idx))
    if args.init_from:
        init_path = resolve_path(args.init_from)
        init_path = init_path / "best.pt" if init_path.is_dir() else init_path
        init_ckpt = torch.load(init_path, map_location=device, weights_only=False)
        if (init_ckpt.get("architecture") or {}).get("kwargs") != arch["kwargs"]:
            raise SystemExit(f"--init-from {init_path}: kiến trúc khác cấu hình hiện tại")
        net.load_state_dict(init_ckpt["model"])
        log.info("Nạp trọng số từ %s (epoch %s)", init_path, init_ckpt.get("epoch"))

    select_by = str(tcfg.get("select_by", "loss"))
    if select_by not in ("loss", "rollout"):
        raise SystemExit("train.select_by chỉ nhận loss | rollout")
    select_steps = int(tcfg.get("select_steps", 12))
    select_leads = tuple(float(v) for v in (tcfg.get("select_leads") or [24, 72]))
    select_idx = select_indices(store, *(split.get("val") or [None, None]), select_steps,
                                int(tcfg.get("select_samples", 64))) if select_by == "rollout" else np.array([])
    if select_by == "rollout" and len(select_idx) == 0:
        raise SystemExit(f"Tập val không có mốc nào đủ dài để cuộn {select_steps} bước (train.select_steps)")

    workers = int(tcfg.get("num_workers", 2))
    batch = int(tcfg.get("batch_size", 16))
    loader_kw = dict(num_workers=workers, pin_memory=device.type == "cuda", persistent_workers=workers > 0)
    train_loader = DataLoader(EmulatorDataset(store, train_idx, normalizer, rollout_steps), batch_size=batch,
                              shuffle=True, drop_last=len(train_idx) > batch, **loader_kw)
    val_loader = DataLoader(EmulatorDataset(store, val_idx, normalizer, rollout_steps), batch_size=batch,
                            shuffle=False, **loader_kw)

    weights_cfg = tcfg.get("loss_weights") or {}
    weights = torch.tensor([float(weights_cfg.get(v, 1.0)) for v in normalizer.variables],
                           device=device).view(1, -1, 1, 1)
    epochs = int(tcfg.get("epochs", 30))
    max_steps = tcfg.get("max_steps_per_epoch")
    steps_per_epoch = min(len(train_loader), int(max_steps)) if max_steps else len(train_loader)
    optimizer = torch.optim.AdamW(net.parameters(), lr=float(tcfg.get("lr", 1e-3)),
                                  weight_decay=float(tcfg.get("weight_decay", 1e-4)))
    warmup = int(float(tcfg.get("warmup_epochs", 1)) * steps_per_epoch)
    total_steps = max(1, epochs * steps_per_epoch)

    def lr_lambda(step: int) -> float:
        if step < warmup:
            return (step + 1) / max(1, warmup)
        progress = (step - warmup) / max(1, total_steps - warmup)
        return 0.5 * (1 + math.cos(math.pi * min(1.0, progress)))

    scheduler = torch.optim.lr_scheduler.LambdaLR(optimizer, lr_lambda)
    use_amp = bool(tcfg.get("amp", True)) and device.type == "cuda"
    # bf16 chỉ khi GPU hỗ trợ thật (Ampere trở lên, vd. A100 / RTX 30xx); T4 / P100 dùng fp16 + GradScaler.
    native_bf16 = use_amp and torch.cuda.get_device_capability(device)[0] >= 8
    amp_dtype = (torch.bfloat16 if native_bf16 else torch.float16) if use_amp else None
    scaler = torch.amp.GradScaler("cuda", enabled=use_amp and amp_dtype == torch.float16)
    grad_clip = float(tcfg.get("grad_clip", 1.0))
    patience = int(tcfg.get("patience", 5))

    start_epoch, best_loss, best_epoch, history = 0, float("inf"), -1, []
    last_path, best_path = out_dir / "last.pt", out_dir / "best.pt"
    if args.resume and last_path.exists():
        ckpt = torch.load(last_path, map_location=device, weights_only=False)
        net.load_state_dict(ckpt["model"])
        optimizer.load_state_dict(ckpt["optimizer"])
        scheduler.load_state_dict(ckpt["scheduler"])
        scaler.load_state_dict(ckpt["scaler"])
        start_epoch, best_loss, best_epoch = ckpt["epoch"] + 1, ckpt["best_loss"], ckpt["best_epoch"]
        history = ckpt.get("history", [])
        log.info("Tiếp tục từ epoch %d (best %.5f ở epoch %d)", start_epoch, best_loss, best_epoch)

    started = time.time()
    if device.type == "cuda":
        torch.cuda.reset_peak_memory_stats(device)
    for epoch in range(start_epoch, epochs):
        net.train()
        running, seen = 0.0, 0
        epoch_start = time.time()
        for step, (prev, curr, targets, tfeat) in enumerate(train_loader):
            if step >= steps_per_epoch:
                break
            prev, curr = prev.to(device, non_blocking=True), curr.to(device, non_blocking=True)
            targets, tfeat = targets.to(device, non_blocking=True), tfeat.to(device, non_blocking=True)
            loss, _ = rollout_loss(net, stepper, prev, curr, targets, tfeat, weights, device, amp_dtype,
                                   rollout_steps)
            optimizer.zero_grad(set_to_none=True)
            scaler.scale(loss).backward()
            scaler.unscale_(optimizer)
            torch.nn.utils.clip_grad_norm_(net.parameters(), grad_clip)
            scaler.step(optimizer)
            scaler.update()
            scheduler.step()
            running += float(loss.detach())
            seen += 1
        train_loss = running / max(seen, 1)
        val_loss, val_metrics = evaluate(net, val_loader, stepper, device, amp_dtype, rollout_steps)
        score = rollout_score(net, stepper, store, select_idx, select_steps, select_leads, device, amp_dtype, batch) \
            if select_by == "rollout" else val_loss
        lead = store.step_hours
        record = {"epoch": epoch, "trainLoss": train_loss, "valLoss": val_loss, "selectScore": score,
                  "lr": scheduler.get_last_lr()[0], "seconds": round(time.time() - epoch_start, 1),
                  "val": flatten_metrics(val_metrics, lead)}
        history.append(record)
        improved = score < best_loss - 1e-6
        if improved:
            best_loss, best_epoch = score, epoch
            torch.save({"model": net.state_dict(), "architecture": arch, "epoch": epoch, "valLoss": val_loss,
                        "selectScore": score, "valMetrics": val_metrics}, best_path)
            save_json({"bestEpoch": epoch, "valLoss": val_loss, "selectBy": select_by, "selectScore": score,
                       "selectLeads": list(select_leads), "leadHours": lead, "flat": flatten_metrics(val_metrics, lead),
                       "detail": val_metrics}, out_dir / "metrics.json")
        torch.save({"model": net.state_dict(), "optimizer": optimizer.state_dict(),
                    "scheduler": scheduler.state_dict(), "scaler": scaler.state_dict(), "epoch": epoch,
                    "best_loss": best_loss, "best_epoch": best_epoch, "history": history, "architecture": arch},
                   last_path)
        save_json(history, out_dir / "history.json")
        rmse_t = val_metrics.get("model.metric.temp", {}).get("rmse", float("nan"))
        rmse_tp = val_metrics.get("persistence.metric.temp", {}).get("rmse", float("nan"))
        log.info("epoch %d/%d train %.5f val %.5f%s | RMSE temp %dh: model %.3f, persistence %.3f%s", epoch + 1,
                 epochs, train_loss, val_loss, f" chọn ({select_by}) {score:.5f}" if select_by == "rollout" else "",
                 lead, rmse_t, rmse_tp, " *" if improved else "")
        if epoch - best_epoch >= patience:
            log.info("Dừng sớm: %d epoch không cải thiện", patience)
            break

    epoch_seconds = [h["seconds"] for h in history]
    info = {"modelType": arch["type"], "parameters": n_params, "device": str(device),
            "gpu": torch.cuda.get_device_name(0) if device.type == "cuda" else None,
            "peakGpuMemoryMb": round(torch.cuda.max_memory_allocated(device) / 2 ** 20, 1)
            if device.type == "cuda" else None,
            "minutes": round((time.time() - started) / 60, 2), "epochs": len(history),
            "secondsPerEpoch": round(float(np.mean(epoch_seconds)), 1) if epoch_seconds else None,
            "bestEpoch": best_epoch, "selectBy": select_by, "bestScore": best_loss,
            "initFrom": str(args.init_from) if args.init_from else None, "seed": int(tcfg.get("seed", 42))}
    save_json(info, out_dir / "train_info.json")
    log.info("Xong. Best epoch %d (%s %.5f). Bước tiếp: python -m training.export --run %s "
             "--out ../ai-engine/artifacts/<tên>", best_epoch, select_by, best_loss, out_dir)
    return out_dir


if __name__ == "__main__":
    main()
