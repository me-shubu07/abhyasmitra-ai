"""Thread-safe job store with local JSON persistence and optional Firebase sync."""

from __future__ import annotations

import copy
import json
import logging
import threading
from pathlib import Path
from typing import Any

from ..errors import NotFoundError
from ..job_models import Job
from ..utils import utc_now_iso
from .firebase_mirror import FirebaseMirror

logger = logging.getLogger(__name__)


class JobStore:
    def __init__(self, jobs_dir: Path, firebase: FirebaseMirror | None = None) -> None:
        self.jobs_dir = Path(jobs_dir)
        self.jobs_dir.mkdir(parents=True, exist_ok=True)
        self.firebase = firebase
        self._lock = threading.RLock()
        self._jobs: dict[str, Job] = {}
        self._load_existing()

    @property
    def storage_mode(self) -> str:
        return "firebase" if self.firebase and self.firebase.enabled else "local"

    @property
    def firebase_configured(self) -> bool:
        return bool(self.firebase and self.firebase.enabled)

    def _path(self, job_id: str) -> Path:
        return self.jobs_dir / f"{job_id}.json"

    def _load_existing(self) -> None:
        for path in sorted(self.jobs_dir.glob("*.json")):
            try:
                payload = json.loads(path.read_text(encoding="utf-8"))
                job = Job.from_dict(payload)
                if job.job_id:
                    self._jobs[job.job_id] = job
            except Exception as exc:  # pragma: no cover - corrupt file recovery
                logger.warning("Skipping unreadable job file %s: %s", path.name, exc)

    def create(self, job: Job) -> Job:
        with self._lock:
            self._jobs[job.job_id] = job
            self._persist(job)
            self._mirror(job)
            return job

    def get(self, job_id: str, *, required: bool = True) -> Job | None:
        with self._lock:
            job = self._jobs.get(job_id)
            if job is None and required:
                raise NotFoundError(
                    "That processing job was not found. It may have expired — upload the document again.",
                    code="JOB_NOT_FOUND",
                )
            return job

    def snapshot(self, job_id: str) -> dict[str, Any]:
        with self._lock:
            job = self._jobs.get(job_id)
            if job is None:
                raise NotFoundError("That processing job was not found.", code="JOB_NOT_FOUND")
            return copy.deepcopy(job.status_payload())

    def result(self, job_id: str) -> dict[str, Any]:
        with self._lock:
            job = self._jobs.get(job_id)
            if job is None:
                raise NotFoundError("That processing job was not found.", code="JOB_NOT_FOUND")
            if job.result is None:
                return {}
            return copy.deepcopy(job.result)

    def update(self, job_id: str, **changes: Any) -> Job:
        with self._lock:
            job = self._jobs.get(job_id)
            if job is None:
                raise NotFoundError("That processing job was not found.", code="JOB_NOT_FOUND")
            for key, value in changes.items():
                if hasattr(job, key):
                    setattr(job, key, value)
            self._persist(job)
            self._mirror(job)
            return job

    def mark_cancelled(self, job_id: str) -> Job:
        with self._lock:
            job = self._jobs.get(job_id)
            if job is None:
                raise NotFoundError("That processing job was not found.", code="JOB_NOT_FOUND")
            if job.is_terminal and job.status != "cancelled":
                return job
            job.cancel_requested = True
            job.status = "cancelled"
            job.error = None
            job.error_code = None
            job.completed_at = job.completed_at or utc_now_iso()
            self._persist(job)
            self._mirror(job)
            return job

    def cancel_requested(self, job_id: str) -> bool:
        with self._lock:
            job = self._jobs.get(job_id)
            return bool(job and job.cancel_requested)

    def list_for_client(self, client_id: str) -> list[dict[str, Any]]:
        with self._lock:
            local = [
                copy.deepcopy(job.history_payload())
                for job in self._jobs.values()
                if job.client_id == client_id
            ]
        local.sort(key=lambda item: item.get("created_at") or "", reverse=True)

        if not self.firebase or not self.firebase.enabled:
            return local[:200]

        remote = self.firebase.list_for_client(client_id)
        merged: dict[str, dict[str, Any]] = {item["job_id"]: item for item in local}
        for item in remote:
            job_id = item.get("job_id")
            if not job_id:
                continue
            if job_id not in merged:
                merged[job_id] = {
                    "job_id": job_id,
                    "status": item.get("status", "completed"),
                    "progress": item.get("progress", 100),
                    "current_stage": item.get("current_stage"),
                    "error": item.get("error"),
                    "warnings": item.get("warnings", []),
                    "document_name": item.get("document_name"),
                    "language": item.get("language_actual", item.get("language", "en")),
                    "language_requested": item.get(
                        "language_requested", item.get("language", "en")
                    ),
                    "created_at": item.get("created_at"),
                    "completed_at": item.get("completed_at"),
                    "file_type": item.get("file_type", ""),
                    "size_bytes": item.get("size_bytes", 0),
                }
        combined = list(merged.values())
        combined.sort(key=lambda item: item.get("created_at") or "", reverse=True)
        return combined[:200]

    def delete(self, job_id: str, client_id: str) -> None:
        with self._lock:
            job = self._jobs.get(job_id)
            if job is None or (client_id and job.client_id != client_id):
                raise NotFoundError(
                    "That document was not found in this device's history.",
                    code="HISTORY_NOT_FOUND",
                )
            self._jobs.pop(job_id, None)
            path = self._path(job_id)
            try:
                path.unlink(missing_ok=True)
            except OSError as exc:  # pragma: no cover - filesystem specific
                logger.warning("Could not delete job file %s: %s", path, exc)
            if self.firebase:
                self.firebase.delete(job_id)

    def active_count(self) -> int:
        with self._lock:
            return sum(1 for job in self._jobs.values() if not job.is_terminal)

    def _persist(self, job: Job) -> None:
        payload = job.to_dict()
        target = self._path(job.job_id)
        temporary = target.with_suffix(".json.tmp")
        try:
            temporary.write_text(
                json.dumps(payload, ensure_ascii=False, indent=2),
                encoding="utf-8",
            )
            temporary.replace(target)
        except OSError as exc:  # pragma: no cover - disk errors
            logger.error("Could not persist job %s: %s", job.job_id, exc)

    def _mirror(self, job: Job) -> None:
        if self.firebase and self.firebase.enabled:
            self.firebase.upsert(job.to_dict())
