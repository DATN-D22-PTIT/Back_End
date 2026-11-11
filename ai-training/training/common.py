"""Tiện ích dùng chung của pipeline huấn luyện: cấu hình YAML, seed, thiết bị, log, định nghĩa biến ERA5."""

from __future__ import annotations

import copy
import json
import logging
import os
import random
import sys
from pathlib import Path
from typing import Any, Mapping, Optional

import numpy as np

# ai-training/ (gốc của đường dẫn tương đối trong cấu hình: data/, runs/, configs/).
TRAINING_ROOT = Path(__file__).resolve().parent.parent
REPO_ROOT = TRAINING_ROOT.parent
# ai-engine/ nằm cạnh: dùng chung models_impl (emulator_core, kiến trúc mạng) và app (kiểm tra artifact khi export).
# Thêm vào CUỐI sys.path để gói của ai-training (training, tests) không bị gói cùng tên bên ai-engine che mất.
ENGINE_ROOT = REPO_ROOT / "ai-engine"
if str(ENGINE_ROOT) not in sys.path:
    sys.path.append(str(ENGINE_ROOT))

# Vùng tính toán [N, W, S, E] theo quy ước "area" của CDS: Việt Nam + vùng đệm (không khí lạnh từ phía Bắc, bão từ Tây
# Thái Bình Dương, gió mùa Tây Nam). Kết quả chỉ đánh giá / hiển thị trong lãnh thổ Việt Nam (mặt nạ ranh giới tỉnh).
COMPUTE_AREA = (35.0, 90.0, 0.0, 130.0)
# Vùng hẹp ban đầu (đệm mỏng): chỉ dùng cho thí nghiệm so sánh kích thước vùng, cắt ra từ dữ liệu vùng tính toán.
NARROW_AREA = (25.0, 100.0, 5.0, 120.0)
GRAVITY = 9.80665

# Biến ERA5 single levels: tên CDS -> (tên ngắn trong NetCDF, tên state, đơn vị state).
SINGLE_LEVEL_VARIABLES: dict[str, tuple[str, str, str]] = {
    "2m_temperature": ("t2m", "t2m", "°C"),
    "2m_dewpoint_temperature": ("d2m", "d2m", "°C"),
    "10m_u_component_of_wind": ("u10", "u10", "m/s"),
    "10m_v_component_of_wind": ("v10", "v10", "m/s"),
    "mean_sea_level_pressure": ("msl", "msl", "hPa"),
    "total_precipitation": ("tp", "tp", "mm/h"),
    "total_cloud_cover": ("tcc", "tcc", "%"),
}
# Biến ERA5 pressure levels: tên CDS -> (tên ngắn NetCDF, tiền tố state, đơn vị state).
PRESSURE_LEVEL_VARIABLES: dict[str, tuple[str, str, str]] = {
    "geopotential": ("z", "z", "m"),
    "temperature": ("t", "t", "°C"),
    "u_component_of_wind": ("u", "u", "m/s"),
    "v_component_of_wind": ("v", "v", "m/s"),
    "specific_humidity": ("q", "q", "g/kg"),
}
PL_SHORT_TO_CDS = {short: cds for cds, (short, _, _) in PRESSURE_LEVEL_VARIABLES.items()}
STATIC_VARIABLES: dict[str, tuple[str, str]] = {
    "land_sea_mask": ("lsm", "lsm"),
    "geopotential": ("z", "orography"),
}


def variable_defaults(name: str) -> dict[str, Any]:
    """Đơn vị, phép biến đổi và giới hạn vật lý mặc định của một biến state."""
    if name == "tp":
        return {"unit": "mm/h", "transform": "log1p", "min": 0.0, "max": None}
    if name == "tcc":
        return {"unit": "%", "transform": "none", "min": 0.0, "max": 100.0}
    if name in ("t2m", "d2m"):
        return {"unit": "°C", "transform": "none", "min": None, "max": None}
    if name == "msl":
        return {"unit": "hPa", "transform": "none", "min": None, "max": None}
    if name in ("u10", "v10"):
        return {"unit": "m/s", "transform": "none", "min": None, "max": None}
    prefix = name.rstrip("0123456789")
    if prefix == "q":
        return {"unit": "g/kg", "transform": "none", "min": 0.0, "max": None}
    unit = {"z": "m", "t": "°C", "u": "m/s", "v": "m/s"}.get(prefix, "")
    return {"unit": unit, "transform": "none", "min": None, "max": None}


def utf8_stdout() -> None:
    """Console Windows mặc định cp1252 không in được tiếng Việt: chuyển stdout / stderr sang UTF-8."""
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")  # type: ignore[union-attr]
        except (AttributeError, ValueError):
            pass


def setup_logging(verbose: bool = False) -> logging.Logger:
    utf8_stdout()
    logging.basicConfig(level=logging.DEBUG if verbose else logging.INFO,
                        format="%(asctime)s %(levelname)-5s %(name)s - %(message)s", stream=sys.stdout, force=True)
    return logging.getLogger("training")


def deep_merge(base: Mapping[str, Any], override: Mapping[str, Any]) -> dict[str, Any]:
    out = copy.deepcopy(dict(base))
    for key, value in override.items():
        if isinstance(value, Mapping) and isinstance(out.get(key), Mapping):
            out[key] = deep_merge(out[key], value)
        else:
            out[key] = copy.deepcopy(value)
    return out


def parse_overrides(items: Optional[list[str]]) -> dict[str, Any]:
    """["train.lr=3e-4", "model.depths=[2,2,6]"] -> {"train": {"lr": 0.0003}, "model": {"depths": [2, 2, 6]}} (giá trị
    đọc như YAML)."""
    import yaml

    out: dict[str, Any] = {}
    for item in items or []:
        key, sep, raw = item.partition("=")
        if not sep or not key.strip():
            raise SystemExit(f"--set cần dạng khóa.con=giá_trị: {item}")
        node = out
        parts = key.strip().split(".")
        for part in parts[:-1]:
            node = node.setdefault(part, {})
        node[parts[-1]] = yaml.safe_load(raw)
    return out


def load_config(path: str | Path, overrides: Optional[Mapping[str, Any]] = None) -> dict[str, Any]:
    """Đọc YAML; khóa "extends" (đường dẫn tương đối) cho phép kế thừa file cấu hình khác. Đường dẫn không tồn tại thì
    thử tương đối so với ai-training/ (cho phép `--config configs/smoke.yaml` khi đứng ở thư mục khác)."""
    import yaml

    path = Path(path)
    if not path.exists() and (TRAINING_ROOT / path).exists():
        path = TRAINING_ROOT / path
    raw = yaml.safe_load(path.read_text(encoding="utf-8")) or {}
    parent = raw.pop("extends", None)
    if parent:
        raw = deep_merge(load_config(path.parent / parent), raw)
    if overrides:
        raw = deep_merge(raw, overrides)
    return raw


def save_yaml(data: Mapping[str, Any], path: Path) -> None:
    import yaml

    path.write_text(yaml.safe_dump(dict(data), sort_keys=False, allow_unicode=True), encoding="utf-8")


def save_json(data: Any, path: Path) -> None:
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2, default=str), encoding="utf-8")


def seed_everything(seed: int) -> None:
    random.seed(seed)
    np.random.seed(seed)
    os.environ["PYTHONHASHSEED"] = str(seed)
    try:
        import torch

        torch.manual_seed(seed)
        if torch.cuda.is_available():
            torch.cuda.manual_seed_all(seed)
    except ImportError:  # pragma: no cover
        pass


def resolve_device(name: str = "auto") -> Any:
    import torch

    if name == "auto":
        return torch.device("cuda" if torch.cuda.is_available() else "cpu")
    return torch.device(name)


def resolve_path(value: str | Path, base: Path = TRAINING_ROOT) -> Path:
    """Đường dẫn trong cấu hình: tuyệt đối giữ nguyên, tương đối tính từ thư mục ai-training/."""
    p = Path(value).expanduser()
    return p if p.is_absolute() else (base / p)
