"""Các kiến trúc so sánh (U-Net, U-Net + attention, Swin U-Net, ConvLSTM), cắt vùng, mặt nạ Việt Nam, tinh chỉnh cuộn nhiều
bước (--init-from) và đợt so sánh (dò thông số -> train nhiều seed -> báo cáo chọn model) trên dữ liệu TỔNG HỢP (CPU)."""

from __future__ import annotations

import json
from pathlib import Path

import numpy as np
import pytest

torch = pytest.importorskip("torch")
pytest.importorskip("yaml")

from training.common import TRAINING_ROOT  # noqa: E402

SMOKE = (TRAINING_ROOT / "configs" / "smoke.yaml").as_posix()
TINY = {"unet": "", "unet_attn": "  attn_heads: 2\n", "convlstm": "  hidden_channels: 16\n",
        "swin_unet": "  embed_dim: 16\n  depths: [2, 2]\n  heads: [2, 4]\n"}


def write_config(folder: Path, model_type: str, extra: str = "", name: str = "") -> Path:
    name = name or model_type
    path = folder / f"{name}.yaml"
    path.write_text(f"extends: {SMOKE}\nrun_name: {name}\nmodel:\n  type: {model_type}\n{TINY[model_type]}{extra}",
                    encoding="utf-8")
    return path


@pytest.mark.parametrize("model_type", ["unet", "unet_attn", "swin_unet", "convlstm"])
def test_networks_shape_and_persistence_start(model_type):
    from models_impl.networks import build_network, make_architecture

    options = {"base_channels": 8, "depth": 2, "attn_heads": 2, "embed_dim": 16, "depths": [2, 2], "heads": [2, 4],
               "hidden_channels": 16, "unknown_key": 1}
    arch = make_architecture(model_type, 20, 7, options)
    assert "unknown_key" not in arch["kwargs"]
    net = build_network(arch)
    for h, w in ((20, 20), (23, 31)):
        with torch.no_grad():
            y = net(torch.randn(2, 20, h, w))
        assert y.shape == (2, 7, h, w)
        assert float(y.abs().max()) == 0.0          # lớp cuối = 0: lúc đầu mạng là persistence
    with pytest.raises(ValueError):
        make_architecture("gru", 20, 7, {})


def test_crop_and_vietnam_mask(tmp_path):
    from training.data.provinces import vietnam_mask
    from training.datasets.gridded import GriddedStore
    from training.datasets.synthetic import generate_store

    root = generate_store(tmp_path / "store", {"height": 141, "width": 161, "steps": 8})
    full = GriddedStore(root)
    narrow = GriddedStore(root, crop=[25.0, 100.0, 5.0, 120.0])
    assert full.data.shape[-2:] == (141, 161) and narrow.data.shape[-2:] == (81, 81)
    assert narrow.static.shape[-2:] == (81, 81)
    assert np.allclose(narrow.data[0], full.data[0][:, 40:121, 40:121])
    wide_mask, narrow_mask = vietnam_mask(full.lat, full.lon), vietnam_mask(narrow.lat, narrow.lon)
    assert 400 < wide_mask.sum() == narrow_mask.sum() < 520   # cùng các ô trong lãnh thổ Việt Nam ở hai vùng
    hanoi = (np.abs(full.lat - 21.0).argmin(), np.abs(full.lon - 105.75).argmin())
    assert wide_mask[hanoi] and not wide_mask[np.abs(full.lat - 30).argmin(), np.abs(full.lon - 95).argmin()]
    with pytest.raises(ValueError):
        GriddedStore(root, crop=[60.0, 0.0, 50.0, 10.0])


def test_multistep_finetune_from_checkpoint(tmp_path):
    from training import rollout, train

    stage1 = train.main(["--config", SMOKE, "--out-dir", str(tmp_path / "s1"), "--epochs", "1"])
    stage2 = train.main(["--config", SMOKE, "--out-dir", str(tmp_path / "s2"), "--epochs", "1",
                         "--set", "train.rollout_steps=3", "--init-from", str(stage1)])
    info = json.loads((stage2 / "train_info.json").read_text(encoding="utf-8"))
    assert info["initFrom"] and info["selectBy"] == "rollout" and info["parameters"] > 0
    with pytest.raises(SystemExit):                  # kiến trúc khác -> từ chối
        train.main(["--config", SMOKE, "--out-dir", str(tmp_path / "s3"), "--epochs", "1",
                    "--set", "model.base_channels=16", "--init-from", str(stage1)])
    result = rollout.main(["--run", str(stage2), "--split", "val", "--steps", "4", "--stride", "4", "--save-maps"])
    all_region = result["regions"]["all"]
    assert set(all_region) == {"rmse", "acc", "csi"}
    assert set(all_region["csi"]) == {"0.1", "0.5", "2"} and "t2m" in all_region["acc"]
    assert result["secondsPerStep"] > 0 and (stage2 / "rollout_maps_val.npz").exists()


def test_sweep_benchmark_report(tmp_path):
    pytest.importorskip("optuna")
    pytest.importorskip("matplotlib")
    from training import benchmark, export, sweep

    cfg_dir = tmp_path / "cfg"
    cfg_dir.mkdir()
    configs = [write_config(cfg_dir, "unet"), write_config(cfg_dir, "swin_unet"),
               write_config(cfg_dir, "unet", "data:\n  crop: [25.0, 100.0, 5.0, 120.0]\nbenchmark:\n  sweep_name: unet\n",
                            name="unet_narrow")]
    best = sweep.main(["--config", str(configs[0]), "--trials", "2", "--epochs", "1", "--out", str(tmp_path / "sweep/unet")])
    assert (tmp_path / "sweep/unet/best.yaml").exists() and "lr" in best["best"]
    assert not list((tmp_path / "sweep/unet").glob("trial_*/best.pt"))       # checkpoint lượt thử đã xóa

    root = tmp_path / "bench"
    run_args = ["run", "--configs", *map(str, configs), "--seeds", "1", "2", "--steps", "12", "--stride", "2",
                "--max-samples", "4", "--sweep-root", str(tmp_path / "sweep"), "--root", str(root)]
    benchmark.main(run_args)
    for name in ("unet", "swin_unet", "unet_narrow"):
        for seed in (1, 2):
            final = root / name / f"seed{seed}" / "final"
            assert (final / "rollout_val.json").exists() and (final / "rollout_test.json").exists()
    benchmark.main(run_args)                         # chạy lại: bỏ qua phần đã xong, không lỗi
    info = json.loads((root / "unet_narrow" / "benchmark_info.json").read_text(encoding="utf-8"))
    assert info["overlay"]["train"]["lr"] == pytest.approx(best["best"]["lr"])   # vùng hẹp dùng thông số của unet

    result = benchmark.main(["report", "--root", str(root)])
    assert result["winner"] in {"unet", "swin_unet"} and result["winnerRun"]
    report = root / "report"
    text = (report / "results.md").read_text(encoding="utf-8")
    assert "Model được chọn" in text and "Thí nghiệm kích thước vùng" in text
    for name in ("rmse_temp.png", "acc_t2m.png", "cost_vs_skill.png", "domain_rmse_unet_narrow.png",
                 "domain_map_unet_narrow.png"):
        assert (report / name).is_file(), name

    # Model thắng xuất được artifact và UNetEmulator (ai-engine) nạp + mô phỏng được với kiến trúc bất kỳ.
    for name in ("swin_unet", "unet"):
        out = export.main(["--run", str(root / name / "seed1" / "final"), "--out", str(tmp_path / f"art_{name}")])
        manifest = json.loads((out / "model.json").read_text(encoding="utf-8"))
        assert manifest["architecture"]["type"] == name
