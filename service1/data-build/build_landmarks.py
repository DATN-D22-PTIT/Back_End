"""Dựng geo/landmarks.json từ landmarks_seed.json.

Với mỗi địa danh (trừ đảo ở Hoàng Sa/Trường Sa, dùng toạ độ đã biết):
  1. Hỏi Nominatim (1 request/giây, User-Agent riêng, countrycodes=vn); kết quả được lưu cache
     trong cache/nominatim.json nên chạy lại không gọi mạng nữa.
  2. Chọn kết quả đầu tiên mà điểm-trong-đa-giác (ranh giới xã gốc, độ phân giải đầy đủ)
     rơi vào đúng tỉnh mới 2025 kỳ vọng; nếu không có thì dùng toạ độ đã biết nếu toạ độ đó đạt PIP.
  3. provinceCode / communeCode được TÍNH bằng PIP (không đoán); địa danh nào không qua PIP bị loại.
Chạy sau build_geo.py:  python build_landmarks.py [--offline]
"""
import json
import math
import sys
import time
import urllib.parse
import urllib.request

from shapely import STRtree
from shapely.geometry import Point, shape

from common import HERE, OUT, TLQ_GEOJSON, dump_json, load_json, province_dirs, search_name, utf8_stdout

UA = "WeatherTwinAI/1.0 (student capstone; https://github.com/DATN-D22-PTIT/Back_End)"
CACHE = HERE / "cache" / "nominatim.json"
NEAR_DEG = 0.01  # điểm ven biển/ven sông lệch khỏi đa giác <= ~1 km thì gán xã gần nhất
MAX_KM = 8       # kết quả Nominatim lệch xa hơn toạ độ tham chiếu -> coi là trùng tên, bỏ


def haversine_km(a, b):
    lon1, lat1, lon2, lat2 = map(math.radians, (a[0], a[1], b[0], b[1]))
    h = math.sin((lat2 - lat1) / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin((lon2 - lon1) / 2) ** 2
    return 6371 * 2 * math.asin(math.sqrt(h))


def slug(name):
    s = search_name(name)
    out = "".join(ch if ch.isalnum() else "-" for ch in s)
    while "--" in out:
        out = out.replace("--", "-")
    return out.strip("-")


class Pip:
    def __init__(self):
        self.codes, self.prov, geoms = [], [], []
        for pc, d in province_dirs().items():
            for wf in sorted((d / "wards").glob("*.geojson")):
                f = load_json(wf)["features"][0]
                self.codes.append(f["properties"]["code"])
                self.prov.append(pc)
                geoms.append(shape(f["geometry"]))
        self.geoms = geoms
        self.tree = STRtree(geoms)
        self.zones = [(f["properties"], shape(f["geometry"]))
                      for f in load_json(OUT / "special-zones.geojson")["features"]]

    def locate(self, lon, lat):
        """-> (provinceCode, communeCode, cách xác định) hoặc None."""
        p = Point(lon, lat)
        hits = [i for i in self.tree.query(p, predicate="intersects")]
        if hits:
            i = hits[0]
            return self.prov[i], self.codes[i], "pip"
        for props, g in self.zones:
            if g.contains(p):
                return props["provinceCode"], props["communeCode"], "special-zone"
        i = self.tree.nearest(p)
        if self.geoms[i].distance(p) <= NEAR_DEG:
            return self.prov[i], self.codes[i], "nearest<=1km"
        return None


def nominatim(q, cache, offline):
    if q in cache:
        return cache[q]
    if offline:
        return []
    url = "https://nominatim.openstreetmap.org/search?" + urllib.parse.urlencode(
        {"q": q, "format": "jsonv2", "countrycodes": "vn", "limit": 5, "accept-language": "vi"})
    time.sleep(1.1)  # chính sách Nominatim: tối đa 1 request/giây
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            res = json.loads(r.read().decode("utf-8"))
    except Exception as e:  # mạng lỗi -> không cache để lần sau thử lại
        print(f"  ! Nominatim lỗi '{q}': {e}")
        return []
    cache[q] = [{"lat": float(x["lat"]), "lon": float(x["lon"]), "display_name": x.get("display_name")} for x in res]
    return cache[q]


def main():
    utf8_stdout()
    offline = "--offline" in sys.argv
    seed = load_json(HERE / "landmarks_seed.json")
    cache = load_json(CACHE) if CACHE.exists() else {}
    pip = Pip()
    pname = {pc: None for pc in province_dirs()}
    for f in load_json(OUT / "provinces.geojson.gz")["features"]:
        pname[f["id"]] = f["properties"]["name"]
    out, dropped, notes = [], [], []
    ids = set()
    for s in seed:
        known = (s["lon"], s["lat"])
        chosen, src = None, None
        # Đảo thuộc Hoàng Sa/Trường Sa: KHÔNG hỏi Nominatim (trả về tên hành chính nước ngoài)
        if not s.get("island") and s.get("nominatim", True):
            for r in nominatim(s.get("q") or s["name"], cache, offline):
                loc = pip.locate(r["lon"], r["lat"])
                if loc and loc[0] == s["expect"] and haversine_km((r["lon"], r["lat"]), known) <= MAX_KM:
                    chosen, src = (r["lon"], r["lat"], loc), "nominatim"
                    s["_osm"] = r.get("display_name")
                    break
        if chosen is None:
            loc = pip.locate(*known)
            if loc and loc[0] == s["expect"]:
                chosen, src = (known[0], known[1], loc), "known"
        if chosen is None:
            dropped.append((s["name"], s["expect"], pip.locate(*known)))
            continue
        lon, lat, (pc, cc, how) = chosen
        d = haversine_km((lon, lat), known)
        if src == "nominatim":
            notes.append(f"{s['name']}: OSM '{(s.get('_osm') or '')[:80]}' lệch {d:.1f} km")
        if how != "pip":
            notes.append(f"{s['name']}: xác định xã bằng {how}")
        lid = slug(s["name"])
        assert lid not in ids, lid
        ids.add(lid)
        out.append({"id": lid, "name": s["name"], "category": s["category"],
                    "lat": round(lat, 5), "lon": round(lon, 5),
                    "provinceCode": pc, "provinceName": pname[pc], "communeCode": cc,
                    "description": s["description"], "coordSource": src})
    CACHE.parent.mkdir(parents=True, exist_ok=True)
    CACHE.write_text(json.dumps(cache, ensure_ascii=False, indent=1), encoding="utf-8")
    (OUT / "landmarks.json").write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
    provs = {x["provinceCode"] for x in out}
    print(f"landmarks.json: {len(out)} địa danh, {len(provs)}/34 tỉnh; nguồn toạ độ: "
          f"{ {k: sum(1 for x in out if x['coordSource'] == k) for k in ('nominatim', 'known')} }")
    for n in notes:
        print("  note:", n)
    for name, exp, loc in dropped:
        print(f"  DROP {name}: kỳ vọng {exp}, PIP toạ độ tham chiếu = {loc}")
    missing = sorted(set(pname) - provs)
    if missing:
        print("  THIẾU tỉnh:", missing)
    from build_geo import sovereignty_scan
    sovereignty_scan()


if __name__ == "__main__":
    main()
