"""Dựng các đợt thời tiết có thật cho trang Mô phỏng: trạng thái ERA5 cả vùng tính toán tại t0 - 6 h và t0.

Đọc ẩn danh ARCO-ERA5 (Google Cloud; chậm hơn hiện tại khoảng một tuần), ghi ai-engine/artifacts/events/<id>/ (event.json,
state.npz ~3 MB). Mỗi đợt phải đọc ~1,2 GB qua mạng (biến tầng cao chia khối toàn cầu); file gốc giữ ở --cache-dir nên chạy
lại không tải lại. Đợt đã có thì bỏ qua (--force để dựng lại). Chạy trong ai-training/:

    ..\\ai-engine\\.venv\\Scripts\\python -m training.build_events --artifact ../ai-engine/artifacts/weathertwin-unet-1.0.0
"""

from __future__ import annotations

import argparse
import json
import logging
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Any, Optional

import numpy as np
import yaml

from training.common import COMPUTE_AREA, GRAVITY, PL_SHORT_TO_CDS, SINGLE_LEVEL_VARIABLES, resolve_path, setup_logging
from training.data.download_arco import ARCO_URL, area_positions, area_selector, coords_of, fetch, open_store, time_positions

log = logging.getLogger("training.build_events")
STEP_HOURS = 6
LEVELS = (850, 500)
WORKERS = 3


def _hour(value: str) -> np.datetime64:
    return np.datetime64(value.replace("Z", ""), "h")


def fields_needed(t: np.datetime64) -> list[tuple[str, np.datetime64]]:
    """(tên ngắn, giờ) cần đọc cho trạng thái tại t: mưa lấy đủ 6 giờ trước, tầng cao đánh dấu pl_."""
    out = []
    for short, _, _ in SINGLE_LEVEL_VARIABLES.values():
        out += [(short, t - k) for k in range(STEP_HOURS)] if short == "tp" else [(short, t)]
    return out + [(f"pl_{short}", t) for short in PL_SHORT_TO_CDS]


def download(times: list[np.datetime64], cache: Path) -> None:
    """Đọc các trường còn thiếu vào cache (mỗi trường một file .npy) + grid.npz."""
    cache.mkdir(parents=True, exist_ok=True)
    missing = [(n, t) for n, t in dict.fromkeys(f for t in times for f in fields_needed(t)) if not _path(cache, n, t).exists()]
    if not missing and (cache / "grid.npz").exists():
        return
    store = open_store(ARCO_URL)
    pos = area_positions(store, area_selector(tuple(COMPUTE_AREA)))
    lat, lon = coords_of(store, pos)
    np.savez(cache / "grid.npz", lat=lat, lon=lon)
    last = str(store.attrs.get("valid_time_stop_era5t") or store.attrs.get("valid_time_stop") or "")
    late = [str(t) for _, t in missing if last and str(t)[:10] > last]
    if late:
        raise SystemExit(f"ERA5 trên ARCO mới có tới {last}, chưa có {late[0]}")
    level_idx = store.indexes["level"].get_indexer(list(LEVELS))
    cds = {short: name for name, (short, _, _) in SINGLE_LEVEL_VARIABLES.items()}
    index = {t: time_positions(store, np.array([t])) for t in {t for _, t in missing}}

    def one(item: tuple[str, np.datetime64]) -> None:
        name, t = item
        upper = name.startswith("pl_")
        variable = PL_SHORT_TO_CDS[name[3:]] if upper else cds[name]
        values = fetch(store, variable, index[t], pos, 4, level_idx if upper else None)[0]
        part = _path(cache, name, t).with_suffix(".part.npy")
        np.save(part, values)
        part.replace(_path(cache, name, t))
        log.info("Đã tải %s %s", name, t)

    with ThreadPoolExecutor(WORKERS) as pool:
        list(pool.map(one, missing))


def _path(cache: Path, name: str, t: np.datetime64) -> Path:
    return cache / f"{name}_{t}.npy"


def state_at(cache: Path, t: np.datetime64, variables: list[str]) -> np.ndarray:
    """Trạng thái (C, H, W) theo đơn vị của kho huấn luyện (xem preprocess_era5.py), vĩ độ như trong cache."""
    read = lambda name, at=t: np.load(_path(cache, name, at))  # noqa: E731
    fields: dict[str, Any] = {
        "t2m": read("t2m") - 273.15, "d2m": read("d2m") - 273.15, "u10": read("u10"), "v10": read("v10"),
        "msl": read("msl") / 100.0, "tcc": read("tcc") * 100.0,
        "tp": np.mean([read("tp", t - k) for k in range(STEP_HOURS)], axis=0) * 1000.0,
    }
    convert = {"z": lambda a: a / GRAVITY, "t": lambda a: a - 273.15, "q": lambda a: a * 1000.0}
    for short in PL_SHORT_TO_CDS:
        values = convert.get(short, lambda a: a)(read(f"pl_{short}"))
        for i, level in enumerate(LEVELS):
            fields[f"{short}{level}"] = values[i]
    return np.stack([fields[v] for v in variables]).astype(np.float32)


def build(event: dict, forcing: dict, hours: int, cache: Path, out_dir: Path, variables: list[str], grid: tuple) -> None:
    t0 = _hour(event["start"])
    if int(str(t0)[11:13]) % STEP_HOURS:
        raise SystemExit(f"{event['id']}: start phải trùng mốc 00/06/12/18 UTC")
    download([t0 - STEP_HOURS, t0], cache)
    with np.load(cache / "grid.npz") as g:
        lat, lon = g["lat"], g["lon"]
    prev, curr = state_at(cache, t0 - STEP_HOURS, variables), state_at(cache, t0, variables)
    if (lat[0] > lat[-1]) != (grid[0][0] > grid[0][-1]):
        lat, prev, curr = lat[::-1], prev[:, ::-1], curr[:, ::-1]
    if lat.shape != grid[0].shape or not np.allclose(lat, grid[0]) or not np.allclose(lon, grid[1]):
        raise SystemExit("Lưới ERA5 không khớp lưới của model")
    out_dir.mkdir(parents=True, exist_ok=True)
    np.savez_compressed(out_dir / "state.npz", lat=lat, lon=lon, variables=np.array(variables), prev=prev, curr=curr)
    meta = {"id": event["id"], "type": event["type"], "start": event["start"], "hours": hours,
            "source": "ARCO-ERA5 (Google Cloud public dataset)", "forcing": forcing}
    (out_dir / "event.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
    log.info("Xong %s -> %s", event["id"], out_dir)


def main(argv: Optional[list[str]] = None) -> None:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--artifact", required=True, help="artifact model (lấy danh sách biến + lưới)")
    parser.add_argument("--config", default="configs/events.yaml")
    parser.add_argument("--cache-dir", default="data/era5_events")
    parser.add_argument("--out-dir", default="../ai-engine/artifacts/events")
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args(argv)
    setup_logging()
    artifact = resolve_path(args.artifact)
    variables = list(json.loads((artifact / "model.json").read_text(encoding="utf-8"))["outputs"])
    with np.load(artifact / "static.npz") as s:
        grid = (s["lat"].astype(np.float64), s["lon"].astype(np.float64))
    config = yaml.safe_load(resolve_path(args.config).read_text(encoding="utf-8"))
    for event in config["events"]:
        out_dir = resolve_path(args.out_dir) / event["id"]
        if (out_dir / "event.json").exists() and not args.force:
            log.info("Bỏ qua %s (đã có)", event["id"])
            continue
        build(event, config["forcing"], int(config["hours"]), resolve_path(args.cache_dir), out_dir, variables, grid)


if __name__ == "__main__":
    main()
