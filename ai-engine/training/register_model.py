"""Đăng ký artifact đã xuất vào weather_db.ai_model_versions với trạng thái DRAFT (không tự triển khai).

    python -m training.register_model --artifact artifacts/weathertwin-unet-1.0.0 --version 1.0.0 \\
        --purpose SIMULATION [--name WeatherTwin-Net] [--changelog "..."] [--mongo-uri mongodb://.../weather_db]

artifactPath lưu vào DB: đường dẫn tương đối so với ai-engine/artifacts nếu artifact nằm trong đó (khuyến nghị: không
phụ thuộc ổ đĩa), ngược lại là đường dẫn tuyệt đối; ghi đè bằng --artifact-path khi server ai-engine ở máy khác.
"""

from __future__ import annotations

import argparse
import json
import logging
import os
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Optional

from training.common import ENGINE_ROOT, resolve_path, setup_logging

log = logging.getLogger("training.register_model")
DEFAULT_MONGO_URI = "mongodb://localhost:27017/weather_db"
DEFAULT_ARTIFACTS_ROOT = ENGINE_ROOT / "artifacts"
PURPOSES = ("SIMULATION", "FORECAST", "NOWCAST")
COLLECTION = "ai_model_versions"


def default_artifact_path(artifact: Path, artifacts_root: Path = DEFAULT_ARTIFACTS_ROOT) -> str:
    artifact = artifact.resolve()
    try:
        return artifact.relative_to(artifacts_root.resolve()).as_posix()
    except ValueError:
        return str(artifact)


def build_document(manifest: dict[str, Any], args: argparse.Namespace, artifact_path: str) -> dict[str, Any]:
    now = datetime.now(timezone.utc)
    metrics = {k: v for k, v in (manifest.get("metrics") or {}).items() if isinstance(v, (int, float))}
    training = dict(manifest.get("training") or {})
    training.update({"grid": manifest.get("grid"), "stepHours": manifest.get("stepHours"),
                     "variables": manifest.get("outputs"), "format": manifest.get("format"),
                     "entrypoint": manifest.get("entrypoint"), "exportedAt": manifest.get("exportedAt")})
    return {
        "name": args.name or manifest.get("name") or "WeatherTwin-Net",
        "version": args.version,
        "purpose": args.purpose,
        "status": "DRAFT",
        "framework": args.framework or manifest.get("framework") or "pytorch",
        "artifactPath": artifact_path,
        "metrics": metrics,
        "changelog": args.changelog,
        "trainingInfo": json.loads(json.dumps(training, default=str)),
        "deployedAt": None,
        "createdBy": args.created_by,
        "createdAt": now,
        "updatedAt": now,
    }


def main(argv: Optional[list[str]] = None) -> str:
    parser = argparse.ArgumentParser(description="Đăng ký artifact vào ai_model_versions (DRAFT)")
    parser.add_argument("--artifact", required=True, help="thư mục artifact (có model.json)")
    parser.add_argument("--version", required=True)
    parser.add_argument("--purpose", required=True, choices=PURPOSES)
    parser.add_argument("--name")
    parser.add_argument("--changelog")
    parser.add_argument("--framework")
    parser.add_argument("--created-by", help="id (hex) người dùng ADMIN trong weather_auth_db.users (tùy chọn)")
    parser.add_argument("--artifact-path", help="giá trị artifactPath lưu vào DB (mặc định tự suy ra)")
    parser.add_argument("--mongo-uri", default=os.environ.get("WEATHER_MONGODB_URI", DEFAULT_MONGO_URI))
    parser.add_argument("--dry-run", action="store_true", help="chỉ in document, không ghi DB")
    args = parser.parse_args(argv)
    setup_logging()

    artifact = resolve_path(args.artifact)
    manifest_path = artifact / "model.json"
    if not manifest_path.is_file():
        raise SystemExit(f"Không thấy {manifest_path}")
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    supported = manifest.get("purpose")
    supported = supported if isinstance(supported, list) else str(supported or "").split("|")
    supported = {str(p).strip().upper() for p in supported if str(p).strip()}
    if supported and args.purpose not in supported:
        raise SystemExit(f"Artifact chỉ hỗ trợ {sorted(supported)}, không đăng ký được purpose {args.purpose}")

    doc = build_document(manifest, args, args.artifact_path or default_artifact_path(artifact))
    if args.dry_run:
        print(json.dumps(doc, ensure_ascii=False, indent=2, default=str))
        return ""

    from pymongo import MongoClient
    from pymongo.errors import DuplicateKeyError

    client = MongoClient(args.mongo_uri, serverSelectionTimeoutMS=5000, tz_aware=True)
    try:
        coll = client.get_default_database(default="weather_db")[COLLECTION]
        if coll.find_one({"name": doc["name"], "version": doc["version"]}, {"_id": 1}):
            raise SystemExit(f"Đã có model {doc['name']} {doc['version']} (name + version phải duy nhất)")
        try:
            model_id = str(coll.insert_one(doc).inserted_id)
        except DuplicateKeyError:
            raise SystemExit(f"Đã có model {doc['name']} {doc['version']} (name + version phải duy nhất)") from None
    finally:
        client.close()

    log.info("Đã đăng ký model %s %s (%s) id=%s, trạng thái DRAFT, artifactPath=%s", doc["name"], doc["version"],
             doc["purpose"], model_id, doc["artifactPath"])
    print(f"""
Bước tiếp theo:
  1. Đảm bảo ai-engine thấy artifact: artifactPath "{doc['artifactPath']}" (tương đối so với AI_ENGINE_ARTIFACTS_ROOT,
     mặc định ai-engine/artifacts) phải tồn tại trên máy chạy ai-engine.
  2. Trang "Dữ liệu & AI" > "Model AI" (ADMIN): chuyển model sang TESTING để kiểm tra, rồi DEPLOYED. Khi DEPLOYED,
     simulation-service gọi POST /v1/models/reload của ai-engine; model DEPLOYED cũ cùng purpose chuyển RETIRED.
  3. Kiểm tra: GET http://localhost:8090/health -> loadedModels có id {model_id}.
""", file=sys.stdout)
    return model_id


if __name__ == "__main__":
    main()
