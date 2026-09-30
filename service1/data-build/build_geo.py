"""Dựng tài nguyên địa lý tĩnh cho service1 (src/main/resources/geo/**).

Chạy:  python build_geo.py
Cần:   Python 3.10 + shapely>=2, Node (npx mapshaper@0.6), bộ tải về thanglequoc v5.2.0.

Kết quả:
  geo/provinces.geojson.gz            34 tỉnh, hiển thị (mapshaper 5% weighted keep-shapes, 1e-4)
  geo/communes/{pc}.geojson.gz        3.321 xã/phường/đặc khu, hiển thị (10%, 1e-5, không -clean)
  geo/pip/provinces-pip.geojson.gz    tỉnh cho 2dsphere $geoIntersects (8%, đã sửa hình học)
  geo/pip/communes-pip.geojson.gz     xã cho 2dsphere $geoIntersects (15%, đã sửa hình học)
  geo/special-zones.geojson           vùng phủ Hoàng Sa / Trường Sa
  geo/units-index.json.gz             chỉ mục tìm kiếm 34 tỉnh + 3.321 xã
"""
import math
import re
from collections import Counter

from shapely import make_valid, set_precision
from shapely.geometry import MultiPolygon, Point, Polygon, box, mapping, shape
from shapely.geometry.polygon import orient
from shapely.ops import unary_union

from common import (EXPECTED_COMMUNES, HOANG_SA, OUT, REGION_OF, TLQ, TRUONG_SA, WORK, NAMLEE,
                    RESEARCH, dump_json, load_json, mapshaper, province_dirs, search_name, utf8_stdout)

FORBIDDEN = re.compile(r"[一-鿿]|sansha|xisha|nansha|zhongsha|hainan|china|trung quốc|taiwan|đài loan|"
                       r"paracel|spratly|woody|pattle", re.IGNORECASE)


# ---------------------------------------------------------------- helpers
def r5(x, nd=5):
    return round(x, nd)


def polygons_of(g):
    if g.is_empty:
        return []
    if isinstance(g, Polygon):
        return [g]
    if isinstance(g, MultiPolygon):
        return list(g.geoms)
    if hasattr(g, "geoms"):
        return [p for sub in g.geoms for p in polygons_of(sub)]
    return []  # Point / LineString sinh ra từ make_valid -> bỏ


def dedupe_ring(coords, nd):
    out = []
    for x, y in coords:
        pt = (round(x, nd), round(y, nd))
        if not out or out[-1] != pt:
            out.append(pt)
    if out[0] != out[-1]:
        out.append(out[0])
    return out


def repair(geom, grid=1e-5):
    """Sửa hình học cho MongoDB 2dsphere: hợp lệ, vòng ngoài CCW, không đỉnh trùng, vòng khép kín."""
    nd = round(-math.log10(grid))
    g = make_valid(geom)
    g = set_precision(g, grid)            # bám lưới -> không còn đỉnh gần trùng, giữ tính hợp lệ
    g = make_valid(g)
    polys = []
    for p in polygons_of(g):
        if p.area <= 0:
            continue
        p = orient(p, 1.0)                # exterior CCW, holes CW
        ext = dedupe_ring(p.exterior.coords, nd)
        if len(ext) < 4:
            continue
        holes = [dedupe_ring(h.coords, nd) for h in p.interiors]
        holes = [h for h in holes if len(h) >= 4 and Polygon(h).area > 0]
        polys.append((ext, holes))
    assert polys, "hình học rỗng sau khi sửa"
    return {"type": "MultiPolygon",
            "coordinates": [[[list(c) for c in ext]] + [[list(c) for c in h] for h in holes] for ext, holes in polys]}


def bbox_of(g):
    minx, miny, maxx, maxy = g.bounds
    return [r5(minx), r5(miny), r5(maxx), r5(maxy)]


def unit_type_from_full_name(full):
    for prefix in ("Phường", "Xã", "Đặc khu"):
        if full.lower().startswith(prefix.lower() + " "):
            return prefix, prefix + full[len(prefix):]
    raise ValueError(f"không xác định được loại đơn vị: {full}")


# ---------------------------------------------------------------- step 0: đọc nguồn
def load_sources():
    WORK.mkdir(parents=True, exist_ok=True)
    pdirs = province_dirs()
    provinces, wards = {}, {}
    for pc, d in pdirs.items():
        fc = load_json(d / f"{d.name}.geojson")
        f = fc["features"][0]
        provinces[pc] = {"props": f["properties"], "geometry": f["geometry"], "bbox": fc["bbox"]}
        for wf in sorted((d / "wards").glob("*.geojson")):
            wfc = load_json(wf)
            w = wfc["features"][0]
            p = w["properties"]
            wards[p["code"]] = {"props": p, "provinceCode": pc, "geometry": w["geometry"], "bbox": wfc["bbox"]}
    assert len(wards) == EXPECTED_COMMUNES, f"cần {EXPECTED_COMMUNES} xã, có {len(wards)}"
    namlee = {f["properties"]["ma_tinh"]: f["properties"] for f in load_json(NAMLEE)["features"]}
    assert set(namlee) == set(provinces), "mã tỉnh NamLee1810 không khớp thanglequoc"
    oad = {w["id"]: w for w in load_json(RESEARCH / "oad_wards.json")}
    print(f"nguồn: {len(provinces)} tỉnh, {len(wards)} xã, NamLee {len(namlee)}, open-admin-data {len(oad)}")
    return provinces, wards, namlee, oad


def write_fc(features, path):
    dump_json({"type": "FeatureCollection", "features": features}, path)


# ---------------------------------------------------------------- step 1: mapshaper
def run_mapshaper(provinces):
    prov_in = WORK / "prov_in.geojson"
    write_fc([{"type": "Feature", "properties": {"code": pc}, "geometry": p["geometry"]}
              for pc, p in sorted(provinces.items())], prov_in)
    mapshaper("-i", prov_in, "-simplify", "5%", "weighted", "keep-shapes",
              "-o", "precision=0.0001", "format=geojson", WORK / "prov_display.geojson", "force")
    mapshaper("-i", prov_in, "-simplify", "8%", "weighted", "keep-shapes",
              "-o", "precision=0.00001", "format=geojson", WORK / "prov_pip_raw.geojson", "force")
    all_wards = TLQ / "all_wards.geojson"
    mapshaper("-i", all_wards, "-filter-fields", "code,provinceCode",
              "-simplify", "15%", "weighted", "keep-shapes",
              "-o", "precision=0.00001", "format=geojson", WORK / "communes_pip_raw.geojson", "force")
    prov_dir = TLQ / "out" / "prov"
    if not prov_dir.exists() or len(list(prov_dir.glob("*.json"))) != 34:
        # tái tạo tlq/out/prov: 10% weighted keep-shapes, KHÔNG -clean
        mapshaper("-i", all_wards, "-filter-fields", "code,name,fullName,provinceCode,areaKm2",
                  "-simplify", "10%", "weighted", "keep-shapes",
                  "-o", "precision=0.00001", "format=geojson", WORK / "wards_10.geojson", "force")
        feats = load_json(WORK / "wards_10.geojson")["features"]
        prov_dir.mkdir(parents=True, exist_ok=True)
        by = {}
        for f in feats:
            by.setdefault(f["properties"]["provinceCode"], []).append(f)
        for pc, fs in by.items():
            write_fc(fs, prov_dir / f"{pc}.json")


# ---------------------------------------------------------------- step 2: tỉnh hiển thị
def build_provinces(provinces, namlee):
    feats = {f["properties"]["code"]: f for f in load_json(WORK / "prov_display.geojson")["features"]}
    assert len(feats) == 34
    out = []
    for pc in sorted(provinces):
        src, nl, g = provinces[pc]["props"], namlee[pc], feats[pc]["geometry"]
        hq = (nl.get("tru_so") or "").strip()
        merged = (nl.get("sap_nhap") or "").strip()
        name = nl.get("ten_tinh") or src["name"]
        # tên hiển thị theo DB (NamLee1810), vd 'Khánh Hòa' thay cho 'Khánh Hoà' của nguồn
        full = src["fullName"] if name.startswith("TP.") else src["fullName"].replace(src["name"], name)
        props = {
            "code": pc,
            "name": name,
            "fullName": full,
            "unitType": nl.get("loai") or src["fullName"].split(" ")[0],
            "areaKm2": src.get("areaKm2") or nl.get("dien_tich_km2"),
            "population": nl.get("dan_so"),
            "headquarters": None if (not hq or hq == "Đang cập nhật") else hq,
            "mergedFrom": [] if (not merged or merged.lower() == "không sáp nhập") else [s.strip() for s in merged.split(",")],
            "region": REGION_OF[pc],
            "centroid": [r5(nl["lon"]), r5(nl["lat"])],
        }
        shp = shape(g)
        assert shp.contains(Point(props["centroid"])) or shp.distance(Point(props["centroid"])) < 0.01, f"tâm tỉnh {pc} ngoài ranh giới"
        props["bbox"] = bbox_of(shp)
        out.append({"type": "Feature", "id": pc, "properties": props, "geometry": g})
    b = {f["id"]: f["properties"]["bbox"] for f in out}
    assert b["48"][2] > 112.5, f"Đà Nẵng mất phần Hoàng Sa: {b['48']}"
    assert b["56"][2] > 117 and b["56"][1] < 7.5, f"Khánh Hòa mất phần Trường Sa: {b['56']}"
    size = dump_json({"type": "FeatureCollection", "features": out}, OUT / "provinces.geojson.gz", gz=True)
    print(f"provinces.geojson.gz: 34 feature, {size/1e6:.2f} MB giải nén; bbox 48={b['48']} 56={b['56']}")
    return out


# ---------------------------------------------------------------- step 3: xã hiển thị
def build_communes(wards, oad, provinces_out):
    prov_name = {f["id"]: f["properties"]["name"] for f in provinces_out}
    all_feats, codes, stats = [], set(), Counter()
    per_prov = {}
    for pc in sorted(prov_name):
        fc = load_json(TLQ / "out" / "prov" / f"{pc}.json")
        fs = []
        for f in fc["features"]:
            p = f["properties"]
            code = p["code"]
            assert len(code) == 5 and code.isdigit(), code
            assert code not in codes, f"trùng mã {code}"
            codes.add(code)
            w = wards[code]
            assert w["provinceCode"] == pc == p["provinceCode"], code
            unit, full = unit_type_from_full_name(p["fullName"])
            if full != p["fullName"]:
                stats["fullName chuẩn hoá hoa"] += 1
            orig = shape(w["geometry"])
            special = {"20333": HOANG_SA, "22736": TRUONG_SA}.get(code)
            centroid = None
            if special:
                centroid = special["centroid"]
                assert orig.distance(Point(centroid)) < 0.05, f"tâm đặc khu {code} không nằm trên đảo"
                stats["centroid đặc khu (đảo chính)"] += 1
            else:
                o = oad.get(code)
                if o and o.get("geo") and o["geo"].get("lat"):
                    pt = [float(o["geo"]["lon"]), float(o["geo"]["lat"])]
                    if orig.contains(Point(pt)):
                        centroid = pt
                        stats["centroid open-admin-data"] += 1
                if centroid is None:
                    ps = orig.representative_point()
                    centroid = [ps.x, ps.y]
                    stats["centroid point-on-surface"] += 1
            props = {"code": code, "name": p["name"], "fullName": full, "unitType": unit, "provinceCode": pc,
                     "areaKm2": p.get("areaKm2") if p.get("areaKm2") is not None else w["props"].get("areaKm2"),
                     "centroid": [r5(centroid[0]), r5(centroid[1])]}
            fs.append({"type": "Feature", "id": code, "properties": props, "geometry": f["geometry"]})
        per_prov[pc] = fs
        all_feats.extend(fs)
    assert len(all_feats) == EXPECTED_COMMUNES, len(all_feats)
    by = {f["id"]: f["properties"] for f in all_feats}
    assert by["20333"]["provinceCode"] == "48" and by["20333"]["fullName"] == "Đặc khu Hoàng Sa"
    assert by["22736"]["provinceCode"] == "56" and by["22736"]["fullName"] == "Đặc khu Trường Sa"
    assert "04402" in by and "04423" in by
    total = 0
    for pc, fs in per_prov.items():
        total += dump_json({"type": "FeatureCollection", "features": fs}, OUT / "communes" / f"{pc}.geojson.gz", gz=True)
    print(f"communes/*.geojson.gz: 34 file, {len(all_feats)} feature, mã duy nhất, {total/1e6:.1f} MB giải nén; {dict(stats)}")
    print("  loại:", dict(Counter(f["properties"]["unitType"] for f in all_feats)))
    return all_feats, prov_name


# ---------------------------------------------------------------- step 4: PIP
def build_pip(provinces_out, communes_out):
    pmeta = {f["id"]: f["properties"] for f in provinces_out}
    cmeta = {f["id"]: f["properties"] for f in communes_out}
    report = Counter()

    def fix(features, key, meta, props_fn):
        out = []
        for f in features:
            code = f["properties"][key]
            g0 = shape(f["geometry"])
            if not g0.is_valid:
                report["invalid trước khi sửa"] += 1
            g = repair(g0)
            out.append({"type": "Feature", "id": code, "properties": props_fn(code, meta[code]), "geometry": g})
        return out

    provs = fix(load_json(WORK / "prov_pip_raw.geojson")["features"], "code", pmeta,
                lambda c, m: {"code": c, "name": m["name"], "level": "PROVINCE"})
    comms = fix(load_json(WORK / "communes_pip_raw.geojson")["features"], "code", cmeta,
                lambda c, m: {"code": c, "name": m["name"], "fullName": m["fullName"], "level": "COMMUNE",
                              "provinceCode": m["provinceCode"]})
    assert len(provs) == 34 and len(comms) == EXPECTED_COMMUNES and len({f["id"] for f in comms}) == EXPECTED_COMMUNES
    s1 = dump_json({"type": "FeatureCollection", "features": provs}, OUT / "pip" / "provinces-pip.geojson.gz", gz=True)
    s2 = dump_json({"type": "FeatureCollection", "features": comms}, OUT / "pip" / "communes-pip.geojson.gz", gz=True)
    print(f"pip: provinces {len(provs)} ({s1/1e6:.1f} MB), communes {len(comms)} ({s2/1e6:.1f} MB) giải nén; {dict(report)}")
    return provs, comms


# ---------------------------------------------------------------- step 5: đặc khu
# Vùng loại trừ bờ biển Palawan/Balabac (Philippines) và Borneo (Malaysia, Brunei), có biên an toàn.
FOREIGN_COAST = Polygon([(116.6, 7.4), (116.8, 8.1), (117.1, 8.5), (117.6, 9.1), (118.2, 9.8),
                         (118.8, 10.5), (119.2, 11.3), (119.5, 12.5), (121, 12.5), (121, 4.0), (113.5, 4.0),
                         (113.5, 6.5), (116.6, 6.5)])


def build_special_zones(wards, communes_pip):
    zones = []
    for z in (HOANG_SA, TRUONG_SA):
        g = shape(wards[z["communeCode"]]["geometry"])
        hull = g.convex_hull.buffer(0.3, quad_segs=8)
        if z["zone"] == "TRUONG_SA":
            hull = hull.intersection(box(109.0, 6.8, 118.3, 12.0)).difference(FOREIGN_COAST)
        hull = orient(hull.simplify(0.01), 1.0)
        assert isinstance(hull, Polygon) and hull.is_valid
        n = len(hull.exterior.coords)
        assert n < 200, n
        assert hull.contains(g), f"{z['zone']} không phủ hết đặc khu"
        assert hull.contains(Point(z["labelPoint"])), z["zone"]
        zones.append((z, hull))

    ts = zones[1][1]
    for name, pt in {"Puerto Princesa": (118.73, 9.74), "Kota Kinabalu": (116.07, 5.98), "Brunei": (114.94, 4.94),
                     "Balabac/Palawan nam": (117.3, 8.1), "Brooke's Point": (117.83, 8.78),
                     "Quezon Palawan": (117.99, 9.23), "Đất liền VN (Nha Trang)": (109.2, 12.2)}.items():
        for z, poly in zones:
            assert not poly.contains(Point(pt)), f"{z['zone']} phủ {name}"
    # không đè lên bất kỳ xã nào khác (đất liền, Côn Đảo, Phú Quý, Lý Sơn...)
    for z, poly in zones:
        for f in communes_pip:
            if f["id"] == z["communeCode"]:
                continue
            inter = poly.intersection(shape(f["geometry"])).area
            assert inter < 1e-9, f"{z['zone']} đè lên xã {f['id']} ({inter})"

    feats = []
    for z, poly in zones:
        props = {k: z[k] for k in ("zone", "communeCode", "provinceCode", "communeLabel", "mapLabel", "labelPoint")}
        coords = [[r5(x, 4), r5(y, 4)] for x, y in poly.exterior.coords]
        feats.append({"type": "Feature", "id": z["zone"], "properties": props,
                      "geometry": {"type": "Polygon", "coordinates": [coords]}})
        print(f"special-zones {z['zone']}: {len(coords)} đỉnh, bbox {bbox_of(poly)}")
    fc = {"type": "FeatureCollection", "features": feats}
    txt = (OUT / "special-zones.geojson")
    import json
    txt.write_text(json.dumps(fc, ensure_ascii=False, indent=1), encoding="utf-8")
    return feats


# ---------------------------------------------------------------- step 6: chỉ mục tìm kiếm
def build_units_index(provinces, wards, provinces_out, communes_out):
    items = []
    for f in provinces_out:
        p = f["properties"]
        items.append({"code": p["code"], "name": p["name"], "fullName": p["fullName"],
                      "level": "PROVINCE", "unitType": p["unitType"], "provinceCode": p["code"],
                      "provinceName": p["name"], "searchName": search_name(p["name"]),
                      "lat": p["centroid"][1], "lon": p["centroid"][0],
                      "bbox": [r5(v) for v in provinces[p["code"]]["bbox"]]})
    pname = {f["id"]: f["properties"]["name"] for f in provinces_out}
    for f in communes_out:
        p = f["properties"]
        items.append({"code": p["code"], "name": p["name"], "fullName": p["fullName"], "level": "COMMUNE",
                      "unitType": p["unitType"], "provinceCode": p["provinceCode"],
                      "provinceName": pname[p["provinceCode"]], "searchName": search_name(p["name"]),
                      "lat": p["centroid"][1], "lon": p["centroid"][0],
                      "bbox": [r5(v) for v in wards[p["code"]]["bbox"]]})
    assert len(items) == 34 + EXPECTED_COMMUNES
    size = dump_json(items, OUT / "units-index.json.gz", gz=True)
    print(f"units-index.json.gz: {len(items)} mục, {size/1e6:.2f} MB giải nén")
    return items


def sovereignty_scan():
    """Không chuỗi nào trong tài nguyên được chứa tên/địa danh Trung Quốc hoặc tên nước ngoài của hai quần đảo."""
    import gzip
    for p in sorted(OUT.rglob("*")):
        if not p.is_file():
            continue
        raw = gzip.decompress(p.read_bytes()) if p.suffix == ".gz" else p.read_bytes()
        txt = raw.decode("utf-8")
        # chỉ quét phần chữ (bỏ toạ độ)
        m = FORBIDDEN.search(re.sub(r"[-0-9.,\[\]{}\s]+", " ", txt))
        assert m is None, f"{p.name}: chuỗi cấm '{m.group(0)}'"
    print("sovereignty scan: OK (không có tên Trung Quốc/Paracel/Spratly trong tài nguyên)")


def main():
    utf8_stdout()
    provinces, wards, namlee, oad = load_sources()
    run_mapshaper(provinces)
    provinces_out = build_provinces(provinces, namlee)
    communes_out, _ = build_communes(wards, oad, provinces_out)
    _, comms_pip = build_pip(provinces_out, communes_out)
    build_special_zones(wards, comms_pip)
    build_units_index(provinces, wards, provinces_out, communes_out)
    sovereignty_scan()


if __name__ == "__main__":
    main()
