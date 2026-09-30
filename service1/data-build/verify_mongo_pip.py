"""Kiểm chứng geo/pip/*.geojson.gz và geo/special-zones.geojson với MongoDB 2dsphere thật.

Chèn TỪNG feature vào DB tạm wf_test_s1_geo_<random> (có index 2dsphere trên geometry),
ghi lại feature nào bị Mongo từ chối, chạy $geoIntersects cho các điểm mẫu rồi DROP DB tạm.
Chạy:  python verify_mongo_pip.py [mongodb://localhost:27017]
"""
import secrets
import sys

from pymongo import GEOSPHERE, MongoClient
from pymongo.errors import PyMongoError

from common import OUT, load_json, utf8_stdout

POINTS = [
    ("Hồ Hoàn Kiếm", [105.8522, 21.0287], "01", None),
    ("Q.1 TP.HCM", [106.6981, 10.7725], "79", None),
    ("Đà Nẵng", [108.2208, 16.0678], "48", None),
    ("Hoàng Sa (biển gần Phú Lâm)", [112.3, 16.5], "48", "20333"),
    ("Trường Sa", [114.35, 10.38], "56", "22736"),
    ("Đảo Phú Lâm", [112.3409, 16.8341], "48", "20333"),
    ("Đảo Trường Sa Lớn", [111.9202, 8.6451], "56", "22736"),
    ("Đảo Song Tử Tây", [114.3313, 11.4288], "56", "22736"),
]


def insert_all(coll, features):
    rejected = []
    for f in features:
        doc = {"_id": f["id"], **f["properties"], "geometry": f["geometry"]}
        try:
            coll.insert_one(doc)
        except PyMongoError as e:
            rejected.append((f["id"], str(e)[:300]))
    return rejected


def main():
    utf8_stdout()
    uri = sys.argv[1] if len(sys.argv) > 1 else "mongodb://localhost:27017"
    client = MongoClient(uri, serverSelectionTimeoutMS=5000)
    name = f"wf_test_s1_geo_{secrets.token_hex(4)}"
    assert name.startswith("wf_test_s1_")
    db = client[name]
    ok = True
    try:
        sets = {
            "provinces": load_json(OUT / "pip" / "provinces-pip.geojson.gz")["features"],
            "communes": load_json(OUT / "pip" / "communes-pip.geojson.gz")["features"],
            "zones": load_json(OUT / "special-zones.geojson")["features"],
        }
        for cname, feats in sets.items():
            coll = db[cname]
            coll.create_index([("geometry", GEOSPHERE)])
            rejected = insert_all(coll, feats)
            print(f"{cname}: chèn {coll.count_documents({})}/{len(feats)}; bị từ chối {len(rejected)}")
            for code, err in rejected:
                ok = False
                print(f"  REJECT {code}: {err}")

        for label, pt, exp_p, exp_c in POINTS:
            q = {"geometry": {"$geoIntersects": {"$geometry": {"type": "Point", "coordinates": pt}}}}
            ps = [d["_id"] for d in db.provinces.find(q, {"_id": 1})]
            cs = [(d["_id"], d["fullName"]) for d in db.communes.find(q, {"_id": 1, "fullName": 1})]
            zs = [d["_id"] for d in db.zones.find(q, {"_id": 1})]
            resolved = ps[0] if ps else None
            if not ps and zs:
                resolved = {"HOANG_SA": "48", "TRUONG_SA": "56"}[zs[0]]
            status = "OK" if resolved == exp_p else "FAIL"
            if status == "FAIL":
                ok = False
            print(f"[{status}] {label} {pt}: tỉnh={ps} xã={cs} vùng-phủ={zs} -> {resolved} (kỳ vọng {exp_p}/{exp_c or '-'})")

        # một điểm nước ngoài không được rơi vào vùng phủ
        for label, pt in [("Puerto Princesa", [118.73, 9.74]), ("Kota Kinabalu", [116.07, 5.98]),
                          ("Brunei", [114.94, 4.94]), ("Hải Khẩu", [110.33, 20.03]), ("Tam Á", [109.51, 18.25])]:
            q = {"geometry": {"$geoIntersects": {"$geometry": {"type": "Point", "coordinates": pt}}}}
            hits = [d["_id"] for c in ("provinces", "communes", "zones") for d in db[c].find(q, {"_id": 1})]
            print(f"[{'OK' if not hits else 'FAIL'}] ngoài lãnh thổ {label}: {hits}")
            ok &= not hits
    finally:
        client.drop_database(name)
        left = [n for n in client.list_database_names() if n == name]
        print(f"đã drop {name}: {'OK' if not left else 'CÒN'}")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
