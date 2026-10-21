"""Registry model: đọc các bản ghi ai_model_versions (mặc định status DEPLOYED) trong weather_db, nạp plugin từ artifactPath.

- artifactPath tuyệt đối, hoặc tương đối so với AI_ENGINE_ARTIFACTS_ROOT; thư mục phải có model.json.
- entrypoint "module.path:ClassName": tìm file module trong thư mục artifact trước (nạp dưới tên module riêng theo id model
  để hai artifact trùng tên module không đè nhau), không có thì import bình thường (vd. models_impl.unet_emulator).
- Lần nạp lại giữ nguyên instance nếu artifact không đổi (cùng thư mục, cùng mtime của model.json và file trọng số),
  model không còn trong danh sách thì bị gỡ (close()).
- Mongo lỗi: giữ nguyên các model đang chạy, đánh dấu mongoReachable = false.
- Không có model nào được đóng gói sẵn (quyết định của người dùng): chưa triển khai thì không có gì để chạy.
"""

from __future__ import annotations

import importlib
import importlib.util
import json
import logging
import re
import sys
import threading
from dataclasses import dataclass, field, replace
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Callable, Optional

from pymongo import MongoClient
from pymongo.collection import Collection
from pymongo.errors import PyMongoError

from app.config import ENGINE_ROOT, Settings
from app.errors import EngineError, ModelExecutionError, ModelUnavailableError
from app.models.base import ModelMeta, WeatherModel
from app.schemas import FailedModelInfo, LoadedModelInfo

log = logging.getLogger(__name__)

# Collection danh mục model trong weather_db.
MODEL_COLLECTION = "ai_model_versions"
MANIFEST_FILE = "model.json"
STATUS_DEPLOYED = "DEPLOYED"
_ENTRYPOINT_RE = re.compile(r"^[A-Za-z_][\w]*(\.[A-Za-z_][\w]*)*:[A-Za-z_]\w*$")

# Để import được models_impl.* / training.* khi server chạy từ thư mục khác.
if str(ENGINE_ROOT) not in sys.path:
    sys.path.insert(0, str(ENGINE_ROOT))


@dataclass
class LoadedModel:
    """Một model đã nạp, kèm khóa để chạy tuần tự từng request."""

    meta: ModelMeta
    model: WeatherModel
    fingerprint: tuple
    deployed_at: Optional[datetime] = None
    lock: threading.Lock = field(default_factory=threading.Lock)

    def info(self) -> LoadedModelInfo:
        return LoadedModelInfo(id=self.meta.id, name=self.meta.name, version=self.meta.version,
                               purpose=self.meta.purpose)


class ModelRegistry:
    """Danh sách model đang phục vụ; an toàn khi nhiều request đọc trong lúc nạp lại."""

    def __init__(self, settings: Settings, collection_factory: Optional[Callable[[], Collection]] = None) -> None:
        self._settings = settings
        self._collection_factory = collection_factory
        self._client: Optional[MongoClient] = None
        self._models: dict[str, LoadedModel] = {}
        self._failed: list[FailedModelInfo] = []
        self._reload_lock = threading.Lock()
        self.last_reload_at: Optional[datetime] = None
        self.mongo_reachable: Optional[bool] = None

    # ------------------------------------------------------------------ truy vấn

    def loaded(self) -> list[LoadedModelInfo]:
        return [m.info() for m in sorted(self._models.values(), key=lambda m: (m.meta.purpose, m.meta.name))]

    def failed(self) -> list[FailedModelInfo]:
        return list(self._failed)

    def resolve(self, purpose: str, model_version_id: Optional[str] = None) -> LoadedModel:
        """Model theo id (phải đang được nạp) hoặc model đang triển khai mới nhất của purpose; không có -> 503."""
        models = self._models
        if model_version_id:
            found = models.get(model_version_id)
            if found is None:
                raise ModelUnavailableError(
                    f"Model {model_version_id} chưa được nạp (chưa triển khai, đã gỡ hoặc nạp lỗi)")
            return found
        candidates = [m for m in models.values() if m.meta.purpose == purpose]
        if not candidates:
            raise ModelUnavailableError(f"Chưa có model AI nào được triển khai cho mục đích {purpose}")
        epoch = datetime.min.replace(tzinfo=timezone.utc)
        candidates.sort(key=lambda m: (m.meta.status == STATUS_DEPLOYED, m.deployed_at or epoch), reverse=True)
        return candidates[0]

    def run(self, loaded: LoadedModel, method: str, request: Any) -> Any:
        """Gọi simulate / forecast trên model (tuần tự theo model), quy lỗi về EngineError."""
        with loaded.lock:
            try:
                return getattr(loaded.model, method)(request)
            except NotImplementedError as exc:
                raise ModelUnavailableError(str(exc) or f"Model không hỗ trợ {method}") from exc
            except EngineError:
                raise
            except Exception as exc:  # noqa: BLE001 - mọi lỗi của plugin đều trả 500 model.failed
                log.exception("Model %s %s chạy %s lỗi", loaded.meta.name, loaded.meta.version, method)
                raise ModelExecutionError(
                    f"Model {loaded.meta.name} {loaded.meta.version} chạy lỗi: {type(exc).__name__}: {exc}") from exc

    # ------------------------------------------------------------------ nạp lại

    def reload(self) -> None:
        """Đọc lại danh sách model từ Mongo và đồng bộ các instance đang chạy."""
        with self._reload_lock:
            statuses = self._settings.statuses_to_load
            try:
                rows = list(self._collection().find({"status": {"$in": statuses}}))
                self.mongo_reachable = True
            except PyMongoError as exc:
                self.mongo_reachable = False
                log.warning("Không đọc được %s, giữ nguyên %d model đang chạy: %s", MODEL_COLLECTION,
                            len(self._models), exc)
                return

            current = dict(self._models)
            next_models: dict[str, LoadedModel] = {}
            failed: list[FailedModelInfo] = []
            for row in rows:
                model_id = str(row.get("_id"))
                try:
                    next_models[model_id] = self._load_row(row, current.get(model_id))
                except Exception as exc:  # noqa: BLE001 - một model lỗi không chặn các model khác
                    log.error("Nạp model %s (%s %s) lỗi: %s", model_id, row.get("name"), row.get("version"), exc)
                    failed.append(FailedModelInfo(id=model_id, name=row.get("name"), version=row.get("version"),
                                                  purpose=row.get("purpose"), error=f"{type(exc).__name__}: {exc}"))

            self._models = next_models
            self._failed = failed
            self.last_reload_at = datetime.now(timezone.utc)
            for model_id, old in current.items():
                kept = next_models.get(model_id)
                if kept is None or kept.model is not old.model:
                    self._close(old)
            log.info("Nạp model xong", extra={"loaded": len(next_models), "failed": len(failed),
                                              "statuses": statuses})

    def close(self) -> None:
        """Gỡ mọi model, đóng kết nối Mongo (khi tắt server)."""
        with self._reload_lock:
            for loaded in self._models.values():
                self._close(loaded)
            self._models = {}
            if self._client is not None:
                self._client.close()
                self._client = None

    # ------------------------------------------------------------------ nội bộ

    def _collection(self) -> Collection:
        if self._collection_factory is not None:
            return self._collection_factory()
        if self._client is None:
            timeout = self._settings.mongo_timeout_ms
            self._client = MongoClient(self._settings.mongodb_uri, serverSelectionTimeoutMS=timeout,
                                       connectTimeoutMS=timeout, tz_aware=True, appname="ai-engine")
        database = self._client.get_default_database(default=self._settings.mongodb_default_db)
        return database[MODEL_COLLECTION]

    def _load_row(self, row: dict[str, Any], existing: Optional[LoadedModel]) -> LoadedModel:
        model_id = str(row.get("_id"))
        purpose = str(row.get("purpose") or "").upper()
        if not purpose:
            raise ValueError("bản ghi thiếu purpose")
        artifact_dir = self._artifact_dir(row.get("artifactPath"))
        manifest_path = artifact_dir / MANIFEST_FILE
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        if not isinstance(manifest, dict):
            raise ValueError(f"{MANIFEST_FILE} phải là object JSON")
        supported = _manifest_purposes(manifest)
        if supported and purpose not in supported:
            raise ValueError(f"artifact chỉ hỗ trợ {sorted(supported)}, bản ghi có purpose {purpose}")

        meta = ModelMeta(id=model_id, name=str(row.get("name") or model_id), version=str(row.get("version") or ""),
                         purpose=purpose, status=str(row.get("status") or ""), artifact_dir=artifact_dir,
                         manifest=manifest, device=self._settings.device)
        deployed_at = _as_utc(row.get("deployedAt"))
        fingerprint = _fingerprint(artifact_dir, manifest, purpose)
        if existing is not None and existing.fingerprint == fingerprint:
            # Artifact không đổi: giữ instance, chỉ cập nhật thông tin hiển thị (tên, version, status...).
            existing.model.purpose = purpose
            return replace(existing, meta=meta, deployed_at=deployed_at, lock=existing.lock)

        model_cls = _import_entrypoint(str(manifest.get("entrypoint") or ""), artifact_dir, model_id)
        model = model_cls()
        model.load(artifact_dir, meta)
        model.purpose = purpose
        log.info("Đã nạp model", extra={"modelId": model_id, "modelName": meta.name, "modelVersion": meta.version,
                                        "purpose": purpose, "artifact": str(artifact_dir)})
        return LoadedModel(meta=meta, model=model, fingerprint=fingerprint, deployed_at=deployed_at)

    def _artifact_dir(self, artifact_path: Any) -> Path:
        if not artifact_path or not str(artifact_path).strip():
            raise ValueError("artifactPath trống")
        path = Path(str(artifact_path).strip()).expanduser()
        if not path.is_absolute():
            path = Path(self._settings.artifacts_root) / path
        path = path.resolve()
        if not path.is_dir():
            raise FileNotFoundError(f"không thấy thư mục artifact {path}")
        if not (path / MANIFEST_FILE).is_file():
            raise FileNotFoundError(f"thư mục artifact {path} thiếu {MANIFEST_FILE}")
        return path

    @staticmethod
    def _close(loaded: LoadedModel) -> None:
        try:
            loaded.model.close()
        except Exception as exc:  # noqa: BLE001
            log.warning("Gỡ model %s lỗi: %s", loaded.meta.id, exc)


def _manifest_purposes(manifest: dict[str, Any]) -> set[str]:
    """purpose của manifest: chuỗi ("SIMULATION", "SIMULATION|FORECAST") hoặc danh sách; thiếu = không giới hạn."""
    raw = manifest.get("purpose")
    if raw is None:
        return set()
    items = raw if isinstance(raw, list) else str(raw).split("|")
    return {str(item).strip().upper() for item in items if str(item).strip()}


def _fingerprint(artifact_dir: Path, manifest: dict[str, Any], purpose: str) -> tuple:
    """Dấu vết artifact: đổi file manifest hoặc trọng số thì nạp lại instance."""
    parts: list[Any] = [str(artifact_dir), purpose, (artifact_dir / MANIFEST_FILE).stat().st_mtime_ns]
    weights = manifest.get("weights")
    if isinstance(weights, str) and (artifact_dir / weights).is_file():
        parts.append((artifact_dir / weights).stat().st_mtime_ns)
    return tuple(parts)


def _as_utc(value: Any) -> Optional[datetime]:
    if not isinstance(value, datetime):
        return None
    return value.replace(tzinfo=timezone.utc) if value.tzinfo is None else value.astimezone(timezone.utc)


def _import_entrypoint(entrypoint: str, artifact_dir: Path, model_id: str) -> type[WeatherModel]:
    """Import lớp model từ thư mục artifact (ưu tiên) hoặc từ sys.path (models_impl, gói đã cài)."""
    if not _ENTRYPOINT_RE.match(entrypoint):
        raise ValueError(f"entrypoint không hợp lệ: {entrypoint!r} (cần dạng 'package.module:ClassName')")
    module_name, class_name = entrypoint.split(":")
    relative = Path(*module_name.split("."))
    local_file = artifact_dir / relative.with_suffix(".py")
    local_package = artifact_dir / relative / "__init__.py"
    if local_file.is_file() or local_package.is_file():
        source = local_file if local_file.is_file() else local_package
        unique = f"_wt_artifact_{re.sub(r'[^0-9A-Za-z_]', '_', model_id)}_{module_name.replace('.', '_')}"
        spec = importlib.util.spec_from_file_location(
            unique, source, submodule_search_locations=[str(source.parent)] if source.name == "__init__.py" else None)
        if spec is None or spec.loader is None:
            raise ImportError(f"không nạp được {source}")
        module = importlib.util.module_from_spec(spec)
        sys.modules[unique] = module
        # Cho phép module trong artifact import các file anh em trong cùng thư mục.
        sys.path.insert(0, str(artifact_dir))
        try:
            spec.loader.exec_module(module)
        except Exception:
            sys.modules.pop(unique, None)
            raise
        finally:
            try:
                sys.path.remove(str(artifact_dir))
            except ValueError:
                pass
    else:
        module = importlib.import_module(module_name)
    model_cls = getattr(module, class_name, None)
    if not isinstance(model_cls, type) or not issubclass(model_cls, WeatherModel):
        raise TypeError(f"{entrypoint} không phải lớp con của WeatherModel")
    return model_cls
