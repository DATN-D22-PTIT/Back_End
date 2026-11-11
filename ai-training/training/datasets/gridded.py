"""Kho dữ liệu lưới đã tiền xử lý (ERA5 hoặc tổng hợp) + Dataset PyTorch cho emulator.

Định dạng thư mục kho (do data/preprocess_era5.py hoặc datasets/synthetic.py ghi):
    meta.json    {"variables": [...], "units": {...}, "lat": [...], "lon": [...], "stepHours": 6,
                  "staticNames": [...], "source": "ERA5" | "SYNTHETIC", ...}
    data.npy     (T, C, H, W) float32, state vật lý (đơn vị xem models_impl/emulator_core.py)
    times.npy    (T,) int64 giây kể từ 1970-01-01 UTC, tăng dần (có thể có khoảng trống)
    static.npy   (S, H, W) float32 (tùy chọn): lsm, orography (m)...
Đọc bằng memmap nên kho vài GB vẫn chạy được trên Colab.
"""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any, Iterable, Optional, Sequence

import numpy as np

from models_impl.emulator_core import Normalizer, VariableSpec, climatology_slot, time_features
from training.common import variable_defaults

META_FILE = "meta.json"
DATA_FILE = "data.npy"
TIMES_FILE = "times.npy"
STATIC_FILE = "static.npy"


class StoreWriter:
    """Ghi kho theo từng đoạn thời gian (memmap), meta.json ghi khi finalize()."""

    def __init__(self, root: Path, variables: Sequence[str], lat: np.ndarray, lon: np.ndarray, times: np.ndarray,
                 step_hours: int, source: str, units: Optional[dict[str, str]] = None) -> None:
        self.root = Path(root)
        self.root.mkdir(parents=True, exist_ok=True)
        self.variables = list(variables)
        self.lat = np.asarray(lat, dtype=np.float64)
        self.lon = np.asarray(lon, dtype=np.float64)
        self.times = np.asarray(times).astype("datetime64[s]")
        self.step_hours = step_hours
        self.source = source
        self.units = units or {v: variable_defaults(v)["unit"] for v in self.variables}
        shape = (len(self.times), len(self.variables), len(self.lat), len(self.lon))
        self.data = np.lib.format.open_memmap(self.root / DATA_FILE, mode="w+", dtype=np.float32, shape=shape)
        self.static_names: list[str] = []

    def write(self, start: int, block: np.ndarray) -> None:
        self.data[start:start + block.shape[0]] = block.astype(np.float32)

    def write_static(self, names: Sequence[str], static: np.ndarray) -> None:
        self.static_names = list(names)
        np.save(self.root / STATIC_FILE, static.astype(np.float32))

    def finalize(self, extra: Optional[dict[str, Any]] = None) -> Path:
        self.data.flush()
        del self.data
        np.save(self.root / TIMES_FILE, self.times.astype(np.int64))
        meta = {"variables": self.variables, "units": self.units, "lat": self.lat.tolist(), "lon": self.lon.tolist(),
                "stepHours": self.step_hours, "staticNames": self.static_names, "source": self.source,
                "count": int(len(self.times)),
                "start": str(self.times[0]) + "Z" if len(self.times) else None,
                "end": str(self.times[-1]) + "Z" if len(self.times) else None}
        meta.update(extra or {})
        (self.root / META_FILE).write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
        return self.root


def crop_slices(lat: np.ndarray, lon: np.ndarray, crop: Optional[Sequence[float]]) -> tuple[slice, slice]:
    """(hàng, cột) của vùng con [N, W, S, E] trên lưới đều (lat có thể giảm dần). crop None -> cả lưới."""
    if not crop:
        return slice(None), slice(None)
    north, west, south, east = (float(v) for v in crop)
    eps = 1e-6
    rows = np.nonzero((lat >= south - eps) & (lat <= north + eps))[0]
    cols = np.nonzero((lon >= west - eps) & (lon <= east + eps))[0]
    if rows.size < 2 or cols.size < 2:
        raise ValueError(f"Vùng cắt {list(crop)} không nằm trong lưới của kho")
    return slice(int(rows[0]), int(rows[-1]) + 1), slice(int(cols[0]), int(cols[-1]) + 1)


class GriddedStore:
    """Đọc kho lưới, chia tập theo thời gian, tính thống kê chuẩn hóa và khí hậu (chỉ trên chỉ số được truyền vào).

    crop = [N, W, S, E]: chỉ dùng vùng con của kho (vd. thí nghiệm vùng hẹp cắt từ dữ liệu vùng tính toán) - đọc lười qua
    memmap, không chép dữ liệu."""

    def __init__(self, root: str | Path, crop: Optional[Sequence[float]] = None) -> None:
        self.root = Path(root)
        self.meta = json.loads((self.root / META_FILE).read_text(encoding="utf-8"))
        self.variables: list[str] = list(self.meta["variables"])
        full_lat = np.asarray(self.meta["lat"], dtype=np.float64)
        full_lon = np.asarray(self.meta["lon"], dtype=np.float64)
        self.crop = [float(v) for v in crop] if crop else None
        self._rows, self._cols = crop_slices(full_lat, full_lon, self.crop)
        self.lat = full_lat[self._rows]
        self.lon = full_lon[self._cols]
        self.step_hours = int(self.meta.get("stepHours", 6))
        self.data = self._open_data()
        self.times = np.load(self.root / TIMES_FILE).astype("datetime64[s]")
        static_path = self.root / STATIC_FILE
        self.static_names: list[str] = list(self.meta.get("staticNames") or [])
        self.static = np.load(static_path).astype(np.float32)[:, self._rows, self._cols] if static_path.exists() else \
            np.zeros((0, len(self.lat), len(self.lon)), dtype=np.float32)
        if self.static.shape[0] != len(self.static_names):
            self.static_names = [f"static{i}" for i in range(self.static.shape[0])]

    def _open_data(self) -> np.ndarray:
        return np.load(self.root / DATA_FILE, mmap_mode="r")[:, :, self._rows, self._cols]

    def __getstate__(self) -> dict[str, Any]:
        # Worker DataLoader trên Windows (spawn) pickle dataset: không chép cả memmap, mở lại ở tiến trình con.
        state = dict(self.__dict__)
        state["data"] = None
        return state

    def __setstate__(self, state: dict[str, Any]) -> None:
        self.__dict__.update(state)
        self.data = self._open_data()

    @property
    def shape(self) -> tuple[int, int, int, int]:
        return tuple(self.data.shape)  # type: ignore[return-value]

    def sample_indices(self, start: Optional[str], end: Optional[str], rollout_steps: int = 1) -> np.ndarray:
        """Chỉ số i hợp lệ làm mốc "t": có t - step và t + k*step (k = 1..rollout_steps) liền mạch, t trong [start, end]."""
        step = np.timedelta64(self.step_hours * 3600, "s")
        t = self.times
        n = len(t)
        lo = np.datetime64(start, "s") if start else t[0]
        hi = np.datetime64(end, "s") if end else t[-1]
        ok = np.zeros(n, dtype=bool)
        ok[1:n - rollout_steps] = True
        diffs = np.diff(t) == step  # diffs[i] = (t[i+1] - t[i] == step)
        for i in np.nonzero(ok)[0]:
            ok[i] = diffs[i - 1] and all(diffs[i + k] for k in range(rollout_steps))
        # Mọi mốc dùng tới (t - step .. t + R*step) đều phải trong [start, end] để không rò dữ liệu giữa các tập.
        within = (t >= lo) & (t <= hi)
        idx = [i for i in np.nonzero(ok)[0] if within[i - 1] and within[i + rollout_steps]]
        return np.asarray(idx, dtype=np.int64)

    def compute_stats(self, indices: np.ndarray, chunk: int = 64) -> list[VariableSpec]:
        """Trung bình / độ lệch chuẩn (không gian biến đổi) và độ lệch chuẩn của phần dư một bước, chỉ trên indices."""
        c = len(self.variables)
        defaults = [variable_defaults(v) for v in self.variables]
        log1p = np.array([d["transform"] == "log1p" for d in defaults])
        s1 = np.zeros(c)
        s2 = np.zeros(c)
        d2 = np.zeros(c)
        count = 0
        dcount = 0
        idx = np.asarray(indices, dtype=np.int64)
        for k in range(0, len(idx), chunk):
            sel = idx[k:k + chunk]
            x = _transform(np.asarray(self.data[sel], dtype=np.float64), log1p)
            nxt = _transform(np.asarray(self.data[sel + 1], dtype=np.float64), log1p)
            s1 += x.sum(axis=(0, 2, 3))
            s2 += (x ** 2).sum(axis=(0, 2, 3))
            d2 += ((nxt - x) ** 2).sum(axis=(0, 2, 3))
            per = x.shape[0] * x.shape[2] * x.shape[3]
            count += per
            dcount += per
        if count == 0:
            raise ValueError("Tập train rỗng: kiểm tra data.split")
        mean = s1 / count
        std = np.sqrt(np.maximum(s2 / count - mean ** 2, 1e-12))
        diff_std = np.sqrt(np.maximum(d2 / dcount, 1e-12))
        return [VariableSpec(name=v, mean=float(mean[i]), std=float(std[i]), diff_std=float(diff_std[i]),
                             transform=defaults[i]["transform"], unit=self.meta.get("units", {}).get(v) or
                             defaults[i]["unit"], min=defaults[i]["min"], max=defaults[i]["max"])
                for i, v in enumerate(self.variables)]

    def compute_climatology(self, indices: np.ndarray, slots_per_day: int = 4, chunk: int = 64) -> np.ndarray:
        """(12, slots, C, H, W) trung bình vật lý theo tháng và khung giờ; khung thiếu dữ liệu lấy trung bình tháng,
        tháng thiếu lấy trung bình chung."""
        _, c, h, w = self.data.shape
        sums = np.zeros((12, slots_per_day, c, h, w))
        counts = np.zeros((12, slots_per_day))
        idx = np.asarray(indices, dtype=np.int64)
        months, slots = climatology_slot(self.times[idx], slots_per_day)
        for k in range(0, len(idx), chunk):
            sel = idx[k:k + chunk]
            block = np.asarray(self.data[sel], dtype=np.float64)
            for j in range(len(sel)):
                sums[months[k + j], slots[k + j]] += block[j]
                counts[months[k + j], slots[k + j]] += 1
        overall = sums.sum(axis=(0, 1)) / max(counts.sum(), 1)
        clim = np.empty_like(sums)
        for m in range(12):
            month_count = counts[m].sum()
            month_mean = sums[m].sum(axis=0) / month_count if month_count else overall
            for s in range(slots_per_day):
                clim[m, s] = sums[m, s] / counts[m, s] if counts[m, s] else month_mean
        return clim.astype(np.float32)

    def static_stats(self) -> list[dict[str, Any]]:
        return [{"name": name, "mean": float(self.static[i].mean()), "std": float(max(self.static[i].std(), 1e-6))}
                for i, name in enumerate(self.static_names)]

    def static_normalized(self) -> np.ndarray:
        stats = self.static_stats()
        if not stats:
            return self.static[:0]
        return np.stack([(self.static[i] - s["mean"]) / s["std"] for i, s in enumerate(stats)]).astype(np.float32)


def _transform(x: np.ndarray, log1p: np.ndarray) -> np.ndarray:
    if log1p.any():
        x = x.copy()
        x[:, log1p] = np.log1p(np.maximum(x[:, log1p], 0.0))
    return x


class EmulatorDataset:
    """Mẫu huấn luyện: (state t - step, state t, R state tiếp theo, đặc trưng thời gian của R mốc đầu vào), đều ở không
    gian biến đổi (log1p cho tp), chưa chuẩn hóa (EmulatorStepper chuẩn hóa trên GPU)."""

    def __init__(self, store: GriddedStore, indices: Iterable[int], normalizer: Normalizer,
                 rollout_steps: int = 1) -> None:
        self.store = store
        self.indices = np.asarray(list(indices), dtype=np.int64)
        self.normalizer = normalizer
        self.rollout_steps = rollout_steps
        self.order = [store.variables.index(v) for v in normalizer.variables]

    def __len__(self) -> int:
        return len(self.indices)

    def __getitem__(self, k: int):
        import torch

        i = int(self.indices[k])
        r = self.rollout_steps
        block = np.asarray(self.store.data[i - 1:i + r + 1], dtype=np.float32)[:, self.order]
        trans = self.normalizer.encode(block)
        tfeat = time_features(self.store.times[i:i + r])
        return (torch.from_numpy(trans[0]), torch.from_numpy(trans[1]), torch.from_numpy(trans[2:]),
                torch.from_numpy(tfeat))
