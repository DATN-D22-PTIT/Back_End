"""Dataset chuỗi giờ theo tỉnh (quan trắc Open-Meteo Archive / observed_weather_history, dự báo lưu trữ).

Đầu vào: parquet do data/backfill_openmeteo_archive.py hoặc data/export_mongo.py ghi (cột time UTC, regionCode và các
chỉ số service2: temp, humidity, precipitation, windSpeed, pressure, cloudCover...). Dùng để:
- đánh giá emulator tại tâm tỉnh (training/rollout.py --obs-parquet),
- huấn luyện / đánh giá hiệu chỉnh sai số (bias correction) cấp tỉnh: ProvinceWindowDataset cắt cửa sổ
  (lịch sử history_hours -> tương lai horizon_hours) đã chuẩn hóa theo thống kê tập train.
"""

from __future__ import annotations

from pathlib import Path
from typing import TYPE_CHECKING, Iterable, Optional, Sequence

import numpy as np

if TYPE_CHECKING:  # chỉ cho chú thích kiểu; pandas được import khi dùng
    import pandas as pd

CORE_METRICS: tuple[str, ...] = ("temp", "humidity", "precipitation", "windSpeed", "pressure", "cloudCover")


def load_observations(paths: Iterable[str | Path], regions: Optional[Iterable[str]] = None,
                      time_column: str = "time") -> pd.DataFrame:
    """Gộp các file / thư mục parquet thành bảng dài (time UTC, regionCode, chỉ số), bỏ trùng (giữ bản sau)."""
    import pandas as pd

    files: list[Path] = []
    for p in paths:
        p = Path(p)
        files.extend(sorted(p.rglob("*.parquet")) if p.is_dir() else [p])
    if not files:
        raise FileNotFoundError("Không có file parquet nào")
    frames = [pd.read_parquet(f) for f in files]
    df = pd.concat(frames, ignore_index=True)
    if time_column != "time":
        df = df.rename(columns={time_column: "time"})
    df["time"] = pd.to_datetime(df["time"], utc=True)
    df["regionCode"] = df["regionCode"].astype(str)
    if regions is not None:
        df = df[df["regionCode"].isin(set(regions))]
    return df.drop_duplicates(["regionCode", "time"], keep="last").sort_values(["regionCode", "time"])


def to_hourly_cube(df: pd.DataFrame, metrics: Sequence[str] = CORE_METRICS):
    """Bảng dài -> (times (T,) datetime64[s] UTC, regions (N,), cube (T, N, M) float32 NaN = thiếu) trên trục giờ đều."""
    import pandas as pd

    regions = sorted(df["regionCode"].unique())
    start, end = df["time"].min().floor("h"), df["time"].max().ceil("h")
    index = pd.date_range(start, end, freq="h", tz="UTC")
    cube = np.full((len(index), len(regions), len(metrics)), np.nan, dtype=np.float32)
    for j, code in enumerate(regions):
        part = df[df["regionCode"] == code].set_index("time").reindex(index)
        for k, m in enumerate(metrics):
            if m in part:
                cube[:, j, k] = part[m].to_numpy(dtype=np.float32, na_value=np.nan)
    times = index.tz_convert(None).to_numpy().astype("datetime64[s]")
    return times, np.array(regions), cube


class ProvinceWindowDataset:
    """Cửa sổ (lịch sử -> tương lai) theo tỉnh; chuẩn hóa bằng mean / std tính trên khoảng train (fit_range)."""

    def __init__(self, times: np.ndarray, regions: np.ndarray, cube: np.ndarray, history_hours: int = 48,
                 horizon_hours: int = 72, stride_hours: int = 6, time_range: Optional[tuple[str, str]] = None,
                 stats: Optional[dict[str, np.ndarray]] = None, max_missing: float = 0.1) -> None:
        self.times, self.regions, self.cube = times, regions, cube
        self.history, self.horizon = history_hours, horizon_hours
        if stats is None:
            stats = self.fit_stats(cube)
        self.mean, self.std = stats["mean"], stats["std"]
        lo = np.datetime64(time_range[0], "s") if time_range else times[0]
        hi = np.datetime64(time_range[1], "s") if time_range else times[-1]
        samples = []
        span = history_hours + horizon_hours
        for start in range(0, len(times) - span + 1, stride_hours):
            if times[start] < lo or times[start + span - 1] > hi:
                continue
            window = cube[start:start + span]
            missing = np.isnan(window).mean(axis=(0, 2))
            for j in np.nonzero(missing <= max_missing)[0]:
                samples.append((start, int(j)))
        self.samples = samples

    @staticmethod
    def fit_stats(cube: np.ndarray) -> dict[str, np.ndarray]:
        flat = cube.reshape(-1, cube.shape[-1])
        return {"mean": np.nanmean(flat, axis=0).astype(np.float32),
                "std": np.maximum(np.nanstd(flat, axis=0), 1e-6).astype(np.float32)}

    def __len__(self) -> int:
        return len(self.samples)

    def __getitem__(self, k: int) -> dict[str, np.ndarray]:
        start, j = self.samples[k]
        window = (self.cube[start:start + self.history + self.horizon, j] - self.mean) / self.std
        mask = ~np.isnan(window)
        window = np.nan_to_num(window, nan=0.0)
        return {"history": window[:self.history], "target": window[self.history:],
                "targetMask": mask[self.history:], "regionIndex": np.int64(j),
                "start": self.times[start].astype("datetime64[s]").astype(np.int64)}
