"""Sửa hình học 34 tỉnh để MongoDB 2dsphere chấp nhận (tránh lỗi "Can't extract geo keys").

make_valid + orient (vỏ ngoài ngược chiều kim đồng hồ), bỏ đỉnh trùng liên tiếp, làm tròn 6 chữ số,
giữ MultiPolygon đảo (Hoàng Sa - 48, Trường Sa - 56).

    pip install shapely
    python database/mongodb/tools/repair_provinces.py [nguồn.geojson] [đích.geojson]
Mặc định nguồn: ../weather_forecast_frontend/public/geo/vn-34-provinces.geojson (cạnh thư mục backend).
"""
import json, sys, os
from shapely.geometry import shape, mapping, Polygon, MultiPolygon
from shapely.validation import make_valid
from shapely.geometry.polygon import orient
HERE = os.path.dirname(os.path.abspath(__file__))
SRC = sys.argv[1] if len(sys.argv) > 1 else os.path.join(
    HERE, '..', '..', '..', '..', 'weather_forecast_frontend', 'public', 'geo', 'vn-34-provinces.geojson')
DST = sys.argv[2] if len(sys.argv) > 2 else os.path.join(HERE, '..', 'data', 'provinces-34.geojson')
d = json.load(open(SRC, encoding='utf-8'))

def polys(g):
    if g.is_empty: return []
    if g.geom_type == 'Polygon': return [g]
    if g.geom_type in ('MultiPolygon', 'GeometryCollection'):
        return [p for sub in g.geoms for p in polys(sub)]
    return []  # bỏ LineString/Point sinh ra khi make_valid

def rnd(c):  # làm tròn 6 chữ số (~0.1 m), bỏ đỉnh trùng liên tiếp
    out = []
    for x, y in c:
        p = [round(x, 6), round(y, 6)]
        if not out or out[-1] != p: out.append(p)
    return out

feats = []
for f in d['features']:
    g = shape(f['geometry'])
    g = make_valid(g) if not g.is_valid else g
    ps = [orient(p, 1.0) for p in polys(g) if p.area > 0]
    # làm tròn rồi kiểm tra lại; nếu làm tròn gây lỗi thì make_valid lần nữa
    geoms = []
    for p in ps:
        ext = rnd(p.exterior.coords); ints = [rnd(r.coords) for r in p.interiors]
        ints = [r for r in ints if len(r) >= 4]
        if len(ext) < 4: continue
        q = Polygon(ext, ints)
        if not q.is_valid:
            geoms += [orient(x, 1.0) for x in polys(make_valid(q)) if x.area > 0]
        else:
            geoms.append(orient(q, 1.0))
    mp = MultiPolygon(geoms) if len(geoms) > 1 else geoms[0]
    if not mp.is_valid:
        mp = make_valid(mp); gs = [orient(x, 1.0) for x in polys(mp)]
        mp = MultiPolygon(gs) if len(gs) > 1 else gs[0]
    gj = mapping(mp)
    gj = json.loads(json.dumps(gj))  # tuple -> list
    feats.append({'type': 'Feature', 'properties': f['properties'], 'geometry': gj})
    print(f['properties']['ma_tinh'], gj['type'], mp.is_valid, [round(b, 3) for b in mp.bounds], file=sys.stderr)
json.dump({'type': 'FeatureCollection', 'features': feats}, open(DST, 'w', encoding='utf-8'), ensure_ascii=False, separators=(',', ':'))
