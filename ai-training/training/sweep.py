"""Dò thông số một kiến trúc bằng Optuna (TPE) trên tập val - cùng ngân sách cho mọi kiến trúc để so sánh công bằng.

    python -m training.sweep --config configs/unet.yaml --trials 12 --epochs 8 \\
        --train-range 2018-01-01 2021-12-31T18:00:00 --out runs/sweep/unet

Mỗi lượt thử: train ngắn (--epochs, dữ liệu train rút gọn --train-range cho nhanh; val giữ nguyên) với một bộ thông số
lấy từ không gian dò của model.type, điểm = selectScore (sai số chuẩn hóa khi cuộn 24-72 h trên val, xem train.py).
Kết quả: <out>/study.db (chạy lại để tiếp tục khi Colab ngắt), trials.csv, best.yaml (lớp cấu hình thông số tốt nhất -
training.benchmark tự áp khi train đủ dữ liệu). Mặc định xóa checkpoint của các lượt thử để tiết kiệm Drive.
"""

from __future__ import annotations

import argparse
import json
import logging
import math
from pathlib import Path
from typing import Any, Callable, Optional

from training.common import deep_merge, load_config, parse_overrides, resolve_path, save_yaml, setup_logging

log = logging.getLogger("training.sweep")


def _common(trial: Any) -> dict[str, Any]:
    return {"train.lr": trial.suggest_float("lr", 2e-4, 3e-3, log=True),
            "train.weight_decay": trial.suggest_categorical("weight_decay", [1e-5, 1e-4, 1e-3])}


def _swin(trial: Any) -> dict[str, Any]:
    embed = trial.suggest_categorical("embed_dim", [32, 48, 64])
    depths = [int(v) for v in trial.suggest_categorical("depths", ["2,2,2", "2,2,6", "2,4,2"]).split(",")]
    return {**_common(trial), "model.embed_dim": embed, "model.depths": depths,
            "model.heads": [max(1, embed * (2 ** i) // 16) for i in range(len(depths))],
            "model.window_size": trial.suggest_categorical("window_size", [4, 6])}


# Không gian dò theo model.type: tên tham số Optuna -> khóa cấu hình.
SEARCH_SPACES: dict[str, Callable[[Any], dict[str, Any]]] = {
    "unet": lambda t: {**_common(t), "model.base_channels": t.suggest_categorical("base_channels", [24, 32, 48]),
                       "model.depth": t.suggest_int("depth", 2, 4)},
    "unet_attn": lambda t: {**_common(t), "model.base_channels": t.suggest_categorical("base_channels", [24, 32, 48]),
                            "model.depth": t.suggest_int("depth", 2, 4),
                            "model.attn_blocks": t.suggest_categorical("attn_blocks", [1, 2, 4]),
                            "model.attn_heads": t.suggest_categorical("attn_heads", [4, 8])},
    "swin_unet": _swin,
    "convlstm": lambda t: {**_common(t), "model.hidden_channels": t.suggest_categorical("hidden_channels", [32, 64, 96]),
                           "model.layers": t.suggest_int("layers", 1, 3)},
}


def to_set_args(values: dict[str, Any]) -> list[str]:
    """{"model.depth": 3} -> ["--set", "model.depth=3"] (giá trị viết dạng JSON = YAML hợp lệ)."""
    out: list[str] = []
    for key, value in values.items():
        out += ["--set", f"{key}={json.dumps(value)}"]
    return out


def nested(values: dict[str, Any]) -> dict[str, Any]:
    """{"model.depth": 3, "train.lr": 1e-3} -> {"model": {"depth": 3}, "train": {"lr": 0.001}}."""
    out: dict[str, Any] = {}
    for key, value in values.items():
        out = deep_merge(out, parse_overrides([f"{key}={json.dumps(value)}"]))
    return out


def main(argv: Optional[list[str]] = None) -> dict[str, Any]:
    parser = argparse.ArgumentParser(description="Dò thông số một kiến trúc bằng Optuna")
    parser.add_argument("--config", required=True)
    parser.add_argument("--trials", type=int, default=12, help="tổng số lượt thử (kể cả các lượt đã chạy)")
    parser.add_argument("--epochs", type=int, default=8, help="số epoch mỗi lượt thử")
    parser.add_argument("--train-range", nargs=2, metavar=("START", "END"), help="rút gọn tập train cho lượt thử")
    parser.add_argument("--out", help="thư mục kết quả (mặc định runs/sweep/<run_name>)")
    parser.add_argument("--set", action="append", default=[], help="ghi đè cấu hình chung cho mọi lượt thử")
    parser.add_argument("--seed", type=int, default=0, help="seed của bộ lấy mẫu TPE")
    parser.add_argument("--keep-checkpoints", action="store_true")
    args = parser.parse_args(argv)
    setup_logging()

    import optuna

    from training import train

    cfg = load_config(args.config, parse_overrides(args.set))
    model_type = str((cfg.get("model") or {}).get("type", "unet"))
    if model_type not in SEARCH_SPACES:
        raise SystemExit(f"Chưa có không gian dò cho model.type = {model_type}")
    name = str(cfg.get("run_name", model_type))
    out = resolve_path(args.out or f"runs/sweep/{name}")
    out.mkdir(parents=True, exist_ok=True)
    common = list(args.set)
    if args.train_range:
        common.append(f"data.split.train={json.dumps(list(args.train_range))}")

    def objective(trial: Any) -> float:
        params = SEARCH_SPACES[model_type](trial)
        run_dir = out / f"trial_{trial.number:03d}"
        argv_trial = ["--config", str(args.config), "--out-dir", str(run_dir), "--epochs", str(args.epochs),
                      *[a for item in common for a in ("--set", item)], *to_set_args(params)]
        try:
            train.main(argv_trial)
        except RuntimeError as exc:
            if "out of memory" in str(exc).lower():
                log.warning("Lượt %d hết bộ nhớ GPU: bỏ qua (%s)", trial.number, params)
                raise optuna.TrialPruned() from exc
            raise
        metrics = json.loads((run_dir / "metrics.json").read_text(encoding="utf-8"))
        info = json.loads((run_dir / "train_info.json").read_text(encoding="utf-8"))
        trial.set_user_attr("parameters", info.get("parameters"))
        trial.set_user_attr("minutes", info.get("minutes"))
        trial.set_user_attr("overrides", params)
        if not args.keep_checkpoints:
            for ckpt in ("best.pt", "last.pt"):
                (run_dir / ckpt).unlink(missing_ok=True)
        score = float(metrics.get("selectScore", metrics.get("valLoss")))
        return score if math.isfinite(score) else float("inf")

    storage = f"sqlite:///{(out / 'study.db').as_posix()}"
    study = optuna.create_study(study_name=name, storage=storage, load_if_exists=True, direction="minimize",
                                sampler=optuna.samplers.TPESampler(seed=args.seed))
    done = len([t for t in study.trials if t.state.is_finished()])
    if done < args.trials:
        log.info("Dò %s (%s): %d lượt đã xong, chạy thêm %d", name, model_type, done, args.trials - done)
        study.optimize(objective, n_trials=args.trials - done)
    complete = [t for t in study.trials if t.state == optuna.trial.TrialState.COMPLETE]
    if not complete:
        raise SystemExit("Không có lượt thử nào hoàn tất")
    rows = ["trial,score,parameters,minutes," + ",".join(sorted(complete[0].params))]
    for t in sorted(complete, key=lambda t: t.value):
        rows.append(",".join([str(t.number), f"{t.value:.6f}", str(t.user_attrs.get("parameters")),
                              str(t.user_attrs.get("minutes"))] + [str(t.params.get(k)) for k in sorted(complete[0].params)]))
    (out / "trials.csv").write_text("\n".join(rows) + "\n", encoding="utf-8")
    best = study.best_trial
    overlay = nested(best.user_attrs.get("overrides") or {})
    save_yaml({**overlay, "sweep": {"trial": best.number, "score": best.value, "trials": len(complete),
                                    "epochs": args.epochs, "trainRange": args.train_range}}, out / "best.yaml")
    log.info("Tốt nhất: lượt %d, điểm %.5f, %s -> %s", best.number, best.value, best.params, out / "best.yaml")
    return {"best": best.params, "score": best.value, "overlay": overlay}


if __name__ == "__main__":
    main()
