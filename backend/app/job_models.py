"""Job data model and JSON serialisation."""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any

from .utils import utc_now_iso


TERMINAL_STATUSES = {"completed", "failed", "cancelled"}


def _default_job_id() -> str:
    # Imported lazily to keep the model cheap to import in tests.
    from uuid import uuid4

    return uuid4().hex


@dataclass
class Job:
    job_id: str = field(default_factory=_default_job_id)
    client_id: str = ""
    status: str = "queued"
    progress: int = 0
    current_stage: str | None = "queued"
    error: str | None = None
    error_code: str | None = None
    warnings: list[str] = field(default_factory=list)

    document_name: str = ""
    stored_filename: str = ""
    file_type: str = ""
    size_bytes: int = 0
    pages_processed: int = 0
    characters_extracted: int = 0
    ocr_used: bool = False

    language_requested: str = "en"
    language_actual: str = "en"
    translation_status: str = "not_requested"
    summary_length: str = "medium"
    generate_questions: bool = True
    generate_mcqs: bool = True

    created_at: str = field(default_factory=utc_now_iso)
    completed_at: str | None = None
    result: dict[str, Any] | None = None
    cancel_requested: bool = False

    @property
    def is_terminal(self) -> bool:
        return self.status in TERMINAL_STATUSES

    def status_payload(self) -> dict[str, Any]:
        return {
            "job_id": self.job_id,
            "status": self.status,
            "progress": max(0, min(100, int(self.progress))),
            "current_stage": self.current_stage,
            "error": self.error,
            "error_code": self.error_code,
            "warnings": list(self.warnings),
            "document_name": self.document_name,
            "language": self.language_actual,
            "language_requested": self.language_requested,
            "created_at": self.created_at,
            "completed_at": self.completed_at,
        }

    def history_payload(self) -> dict[str, Any]:
        payload = self.status_payload()
        payload["file_type"] = self.file_type
        payload["size_bytes"] = self.size_bytes
        return payload

    def to_dict(self) -> dict[str, Any]:
        return {
            "job_id": self.job_id,
            "client_id": self.client_id,
            "status": self.status,
            "progress": self.progress,
            "current_stage": self.current_stage,
            "error": self.error,
            "error_code": self.error_code,
            "warnings": list(self.warnings),
            "document_name": self.document_name,
            "stored_filename": self.stored_filename,
            "file_type": self.file_type,
            "size_bytes": self.size_bytes,
            "pages_processed": self.pages_processed,
            "characters_extracted": self.characters_extracted,
            "ocr_used": self.ocr_used,
            "language_requested": self.language_requested,
            "language_actual": self.language_actual,
            "translation_status": self.translation_status,
            "summary_length": self.summary_length,
            "generate_questions": self.generate_questions,
            "generate_mcqs": self.generate_mcqs,
            "created_at": self.created_at,
            "completed_at": self.completed_at,
            "result": self.result,
            "cancel_requested": self.cancel_requested,
        }

    @classmethod
    def from_dict(cls, payload: dict[str, Any]) -> "Job":
        known = {field_name for field_name in cls.__dataclass_fields__}
        return cls(**{key: value for key, value in payload.items() if key in known})
