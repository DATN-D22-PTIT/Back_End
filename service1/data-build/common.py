"""Tiện ích dùng chung cho các script dựng dữ liệu địa lý của service1.

Đường dẫn nguồn lấy từ biến môi trường WF_RESEARCH_DIR (thư mục chứa bộ tải về
thanglequoc `tlq/`, `oad_wards.json`, `islands.json`...) và WF_NAMLEE_GEOJSON
(file vn-34-provinces.geojson của NamLee1810 trong frontend).
"""
import gzip
import json
import os
import shutil
import subprocess
import sys
import unicodedata
from pathlib import Path

HERE = Path(__file__).resolve().parent
SERVICE1 = HERE.parent
OUT = SERVICE1 / "src" / "main" / "resources" / "geo"
WORK = Path(os.environ.get("WF_WORK_DIR", HERE / "work"))

RESEARCH = Path(os.environ.get(
    "WF_RESEARCH_DIR",
    r"C:/Users/Admin/AppData/Local/Temp/claude/d--Ky-Cuoi-----n-Weather-Forecast-Backend/"
    r"46762b2c-f6e4-4bcc-a7be-a478bf2f1bc7/scratchpad/research"))
TLQ = RESEARCH / "tlq"
TLQ_GEOJSON = TLQ / "json" / "geojson"
NAMLEE = Path(os.environ.get(
    "WF_NAMLEE_GEOJSON",
    SERVICE1.parent.parent / "weather_forecast_frontend" / "public" / "geo" / "vn-34-provinces.geojson"))

DATASET_VERSION = "thanglequoc/vietnamese-provinces-database v5.2.0 (NQ 388/NQ-UBTVQH16)"
EXPECTED_COMMUNES = 3321

REGIONS = {
    "Miền Bắc": "01 04 08 11 12 14 15 19 20 22 24 25 31 33 37".split(),
    "Miền Trung": "38 40 42 44 46 48 51 56".split(),
    "Tây Nguyên": "52 66 68".split(),
    "Miền Nam": "75 79 80 82 86 91 92 96".split(),
}
REGION_OF = {pc: r for r, pcs in REGIONS.items() for pc in pcs}

# Hai đặc khu hải đảo: nhãn chuẩn (chủ quyền Việt Nam).
HOANG_SA = {"zone": "HOANG_SA", "communeCode": "20333", "provinceCode": "48",
            "communeLabel": "Đặc khu Hoàng Sa, TP. Đà Nẵng",
            "mapLabel": "Quần đảo Hoàng Sa (TP. Đà Nẵng)", "labelPoint": [112.0, 16.5],
            # Tâm dùng cho tra cứu thời tiết: đảo Hoàng Sa (Pattle)
            "centroid": [111.6071, 16.5333]}
TRUONG_SA = {"zone": "TRUONG_SA", "communeCode": "22736", "provinceCode": "56",
             "communeLabel": "Đặc khu Trường Sa, tỉnh Khánh Hòa",
             "mapLabel": "Quần đảo Trường Sa (tỉnh Khánh Hòa)", "labelPoint": [114.3, 10.0],
             # Tâm dùng cho tra cứu thời tiết: đảo Trường Sa Lớn
             "centroid": [111.9202, 8.6451]}


def search_name(s):
    """Chuẩn hoá giống toSearchName() trong database/mongodb/03_seed_weather_db.js."""
    s = unicodedata.normalize("NFD", s)
    s = "".join(ch for ch in s if unicodedata.category(ch) != "Mn")
    s = s.replace("đ", "d").replace("Đ", "D").lower()
    return " ".join(s.split())


def load_json(path):
    p = Path(path)
    opener = gzip.open if p.suffix == ".gz" else open
    with opener(p, "rt", encoding="utf-8") as f:
        return json.load(f)


def dump_json(obj, path, gz=False):
    p = Path(path)
    p.parent.mkdir(parents=True, exist_ok=True)
    text = json.dumps(obj, ensure_ascii=False, separators=(",", ":"))
    if gz:
        # mtime=0 -> file gzip ổn định giữa các lần build
        with open(p, "wb") as raw, gzip.GzipFile(fileobj=raw, mode="wb", mtime=0, compresslevel=9) as f:
            f.write(text.encode("utf-8"))
    else:
        p.write_text(text, encoding="utf-8")
    return len(text.encode("utf-8"))


def mapshaper(*args):
    """Chạy mapshaper 0.6 qua npx. KHÔNG bao giờ dùng -clean (làm mất xã 04402, 04423)."""
    assert "-clean" not in args, "-clean bị cấm: làm mất xã 04402 và 04423"
    npx = shutil.which("npx") or shutil.which("npx.cmd")
    cmd = [npx, "-y", "mapshaper@0.6", *[str(a) for a in args]]
    print("  $ mapshaper", " ".join(str(a) for a in args), flush=True)
    env = dict(os.environ, NODE_OPTIONS="--max-old-space-size=8192")
    subprocess.run(cmd, check=True, env=env)


def province_dirs():
    """{mã tỉnh: thư mục tỉnh} của bộ thanglequoc."""
    res = {}
    for d in sorted(TLQ_GEOJSON.iterdir()):
        if d.is_dir() and d.name[:2].isdigit():
            res[d.name[:2]] = d
    assert len(res) == 34, f"cần 34 tỉnh, có {len(res)}"
    return res


def utf8_stdout():
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except Exception:
        pass
