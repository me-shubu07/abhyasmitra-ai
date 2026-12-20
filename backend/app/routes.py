"""HTTP routes for the AbhyasMitra AI backend."""

from __future__ import annotations

import logging
import uuid
from pathlib import Path
from typing import Any

from flask import Blueprint, Response, current_app, jsonify, request

from .errors import (
    ConflictError,
    NotFoundError,
    TranslationError,
    ValidationError,
)
from .job_models import Job
from .utils import safe_filename, truncate, utc_now_iso

logger = logging.getLogger(__name__)

api = Blueprint("api", __name__, url_prefix="/api/v1")


# --------------------------------------------------------------------- helpers
def services() -> dict[str, Any]:
    return current_app.extensions["abhyas"]


def _bool_field(name: str, default: bool = True) -> bool:
    raw = request.form.get(name)
    if raw is None:
        return default
    return str(raw).strip().lower() in {"1", "true", "yes", "on"}


def _client_id() -> str:
    value = (
        request.form.get("client_id")
        or request.headers.get("X-Client-Id")
        or request.args.get("client_id")
        or ""
    ).strip()
    return value[:120]


def _require_client_id() -> str:
    client_id = _client_id()
    if not client_id:
        raise ValidationError(
            "A client_id is required so history can be tied to this device.",
            code="MISSING_CLIENT_ID",
        )
    return client_id


def _version() -> str:
    return current_app.config.get("APP_VERSION", "1.0.0")


# ---------------------------------------------------------------------- health
@api.get("/health")
def health():
    bundle = services()
    store = bundle["store"]
    registry = bundle["registry"]
    extractor = bundle["extractor"]
    translator = bundle["translator"]
    audio = bundle["audio"]
    config = current_app.config

    ocr_available, ocr_languages, ocr_message = extractor.ocr_status()
    translation_status = translator.status()
    audio_status = audio.status()

    warnings: list[str] = []
    if not registry.transformers_available():
        warnings.append(
            "AI models are not installed. Install backend/requirements-ml.txt to "
            "enable summaries and questions."
        )
    if not ocr_available and ocr_message:
        warnings.append(ocr_message)
    if not translation_status.get("enabled"):
        warnings.append(
            translation_status.get("message")
            or "Translation is not enabled on this backend."
        )
    if not audio_status.get("enabled"):
        warnings.append(audio_status.get("message") or "Audio is not enabled.")
    firebase = store.firebase
    if firebase is not None and firebase.error and config.get("FIREBASE_CREDENTIALS"):
        warnings.append(firebase.error)

    payload = {
        "status": "ok",
        "version": _version(),
        "storage_mode": store.storage_mode,
        "firebase_configured": store.firebase_configured,
        "models": registry.health(),
        "ocr": {
            "available": ocr_available,
            "languages": ocr_languages,
            "message": ocr_message,
        },
        "translation": translation_status,
        "audio": {
            "enabled": audio_status.get("enabled", False),
            "message": audio_status.get("message"),
        },
        "active_jobs": store.active_count(),
        "warnings": warnings,
    }
    return jsonify(payload)


@api.get("")
@api.get("/")
def api_root():
    return jsonify(
        {
            "name": "AbhyasMitra AI backend",
            "version": _version(),
            "endpoints": [
                "GET /api/v1/health",
                "POST /api/v1/jobs",
                "GET /api/v1/jobs/<job_id>",
                "GET /api/v1/jobs/<job_id>/result",
                "POST /api/v1/jobs/<job_id>/cancel",
                "POST /api/v1/jobs/<job_id>/translate",
                "GET /api/v1/history?client_id=...",
                "DELETE /api/v1/history/<job_id>?client_id=...",
                "POST /api/v1/audio",
            ],
        }
    )


# ------------------------------------------------------------------------ jobs
@api.post("/jobs")
def create_job():
    if "file" not in request.files:
        raise ValidationError(
            "No document was uploaded. Choose a PDF, DOCX, JPG, JPEG or PNG file.",
            code="NO_FILE",
        )
    upload = request.files["file"]
    if not upload or not upload.filename:
        raise ValidationError("The uploaded file does not have a name.", code="EMPTY_FILE")

    original_name = safe_filename(upload.filename)
    extension = Path(original_name).suffix.lower().lstrip(".")
    allowed = set(current_app.config["ALLOWED_EXTENSIONS"])
    if extension not in allowed:
        raise ValidationError(
            "Unsupported file type. Please upload a PDF, DOCX, JPG, JPEG or PNG file.",
            code="UNSUPPORTED_FILE_TYPE",
        )

    language = (request.form.get("language") or "en").strip().lower()
    if language not in set(current_app.config["ALLOWED_LANGUAGES"]):
        raise ValidationError(
            "Language must be one of: en, hi, mr.", code="UNSUPPORTED_LANGUAGE"
        )
    summary_length = (request.form.get("summary_length") or "medium").strip().lower()
    if summary_length not in set(current_app.config["ALLOWED_SUMMARY_LENGTHS"]):
        raise ValidationError(
            "summary_length must be short, medium or detailed.",
            code="UNSUPPORTED_SUMMARY_LENGTH",
        )

    client_id = _require_client_id()
    generate_questions = _bool_field("generate_questions", True)
    generate_mcqs = _bool_field("generate_mcqs", True)

    job_id = uuid.uuid4().hex
    stored_filename = f"{job_id}.{extension}"
    upload_path = Path(current_app.config["UPLOAD_DIR"]) / stored_filename
    upload_path.parent.mkdir(parents=True, exist_ok=True)
    upload.save(upload_path)

    size_bytes = upload_path.stat().st_size
    if size_bytes == 0:
        upload_path.unlink(missing_ok=True)
        raise ValidationError("The uploaded file is empty.", code="EMPTY_FILE")
    limit = int(current_app.config["MAX_UPLOAD_MB"]) * 1024 * 1024
    if size_bytes > limit:
        upload_path.unlink(missing_ok=True)
        raise ValidationError(
            f"The uploaded file is larger than the {current_app.config['MAX_UPLOAD_MB']} MB limit.",
            code="FILE_TOO_LARGE",
        )

    job = Job(
        job_id=job_id,
        client_id=client_id,
        status="queued",
        progress=0,
        current_stage="queued",
        document_name=original_name,
        stored_filename=stored_filename,
        file_type=extension,
        size_bytes=size_bytes,
        language_requested=language,
        language_actual="en",
        summary_length=summary_length,
        generate_questions=generate_questions,
        generate_mcqs=generate_mcqs,
    )
    bundle = services()
    bundle["store"].create(job)
    bundle["manager"].submit(job_id)
    logger.info(
        "Created job %s (%s, %.1f KB) for client %s",
        job_id,
        original_name,
        size_bytes / 1024,
        client_id[:8],
    )
    return (
        jsonify(
            {
                "job_id": job_id,
                "status": "queued",
                "progress": 0,
                "current_stage": "queued",
                "document_name": original_name,
                "language": language,
            }
        ),
        202,
    )


@api.get("/jobs/<job_id>")
def get_job(job_id: str):
    return jsonify(services()["store"].snapshot(job_id))


@api.get("/jobs/<job_id>/result")
def get_result(job_id: str):
    store = services()["store"]
    job = store.get(job_id)
    if job.status != "completed":
        if job.status == "failed":
            raise ConflictError(
                job.error or "This document could not be processed.",
                code="JOB_FAILED",
            )
        if job.status == "cancelled":
            raise ConflictError("This job was cancelled.", code="JOB_CANCELLED")
        raise ConflictError(
            "The study material is not ready yet. Try again in a moment.",
            code="RESULT_NOT_READY",
        )
    result = store.result(job_id)
    if not result:
        raise NotFoundError("The result for this job is not available.", code="RESULT_MISSING")
    return jsonify(result)


@api.post("/jobs/<job_id>/cancel")
def cancel_job(job_id: str):
    store = services()["store"]
    job = store.get(job_id)
    if job.is_terminal and job.status != "cancelled":
        return jsonify(job.status_payload())
    store.mark_cancelled(job_id)
    return jsonify(store.snapshot(job_id))


@api.post("/jobs/<job_id>/translate")
def translate_job(job_id: str):
    payload = request.get_json(silent=True) or {}
    language = str(payload.get("language") or "").strip().lower()
    if language not in set(current_app.config["ALLOWED_LANGUAGES"]):
        raise ValidationError(
            "language must be one of: en, hi, mr.", code="UNSUPPORTED_LANGUAGE"
        )

    bundle = services()
    store = bundle["store"]
    job = store.get(job_id)
    if job.status != "completed":
        raise ConflictError(
            "Translation is only available after the study material is ready.",
            code="RESULT_NOT_READY",
        )
    original = store.result(job_id)
    if not original:
        raise NotFoundError("The result for this job is not available.", code="RESULT_MISSING")

    if language == job.language_actual and original.get("document", {}).get(
        "translation_status"
    ) == "completed":
        return jsonify(original)

    if language == "en" and job.language_actual == "en":
        original.setdefault("document", {})["translation_status"] = "not_requested"
        original["document"]["language_actual"] = "en"
        original["language"] = "en"
        return jsonify(original)

    try:
        translated = bundle["translator"].translate_result(original, language)
        store.update(
            job_id,
            result=translated,
            language_actual=translated["document"]["language_actual"],
            translation_status=translated["document"]["translation_status"],
        )
        return jsonify(translated)
    except TranslationError as exc:
        logger.warning("Translation endpoint failed for %s: %s", job_id, exc.message)
        warnings = list(original.get("warnings", []))
        warning = (
            f"Translation to {language} failed, so the material is still in English. "
            f"{exc.message}"
        )
        if warning not in warnings:
            warnings.append(warning)
        original.setdefault("document", {})
        original["document"]["language_requested"] = language
        original["document"]["language_actual"] = "en"
        original["document"]["translation_status"] = "failed"
        original["document"]["warnings"] = warnings
        original["language"] = language
        original["warnings"] = warnings
        store.update(
            job_id,
            result=original,
            language_actual="en",
            translation_status="failed",
            warnings=warnings,
        )
        return jsonify(original)


# --------------------------------------------------------------------- history
@api.get("/history")
def history():
    client_id = _require_client_id()
    store = services()["store"]
    return jsonify(
        {
            "jobs": store.list_for_client(client_id),
            "storage_mode": store.storage_mode,
        }
    )


@api.delete("/history/<job_id>")
def delete_history(job_id: str):
    client_id = _require_client_id()
    services()["store"].delete(job_id, client_id)
    return jsonify({"deleted": True, "job_id": job_id})


# ----------------------------------------------------------------------- audio
@api.post("/audio")
def audio():
    payload = request.get_json(silent=True) or {}
    language = str(payload.get("language") or "en").strip().lower()
    if language not in set(current_app.config["ALLOWED_LANGUAGES"]):
        raise ValidationError(
            "language must be one of: en, hi, mr.", code="UNSUPPORTED_LANGUAGE"
        )

    bundle = services()
    text = str(payload.get("text") or "").strip()
    job_id = str(payload.get("job_id") or "").strip()

    if not text and job_id:
        job = bundle["store"].get(job_id)
        if job.status != "completed":
            raise ConflictError(
                "Audio can be generated only after the study material is ready.",
                code="RESULT_NOT_READY",
            )
        result = bundle["store"].result(job_id)
        if not result:
            raise NotFoundError("The result for this job is not available.", code="RESULT_MISSING")
        text = result.get("summary", {}).get("text", "").strip()
        if not text:
            text = result.get("document", {}).get("filename", "").strip()
        actual = result.get("document", {}).get("language_actual", "en")
        if text and language != actual:
            try:
                text = bundle["translator"].translate_text(text, language)
            except TranslationError as exc:
                raise ConflictError(
                    f"Audio in {language} is not available because translation failed. "
                    f"{exc.message}",
                    code="AUDIO_TRANSLATION_FAILED",
                ) from exc

    if not text:
        raise ValidationError(
            "Provide text or a completed job_id to generate audio.", code="NO_AUDIO_TEXT"
        )

    data = bundle["audio"].generate(text, language)
    filename = f"abhyasmitra-{job_id or 'study'}-{language}.mp3"
    return Response(
        data,
        mimetype="audio/mpeg",
        headers={
            "Content-Disposition": f'attachment; filename="{filename}"',
            "Cache-Control": "no-store",
        },
    )
