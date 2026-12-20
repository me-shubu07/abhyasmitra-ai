"""API error types and Flask error handlers.

The Android client understands the envelope::

    {"error": {"code": "MODEL_UNAVAILABLE", "message": "...", "details": "..."}}
"""

from __future__ import annotations

import logging
from typing import Any

from flask import Flask, jsonify
from werkzeug.exceptions import HTTPException, RequestEntityTooLarge

logger = logging.getLogger(__name__)


class ApiError(Exception):
    status_code = 500
    code = "INTERNAL_ERROR"

    def __init__(
        self,
        message: str,
        *,
        status_code: int | None = None,
        code: str | None = None,
        details: str | None = None,
        warnings: list[str] | None = None,
    ) -> None:
        super().__init__(message)
        self.message = message
        if status_code is not None:
            self.status_code = status_code
        if code is not None:
            self.code = code
        self.details = details
        self.warnings = warnings or []

    def to_dict(self) -> dict[str, Any]:
        error: dict[str, Any] = {"code": self.code, "message": self.message}
        if self.details:
            error["details"] = self.details
        payload: dict[str, Any] = {"error": error}
        if self.warnings:
            payload["warnings"] = self.warnings
        return payload


class ValidationError(ApiError):
    status_code = 400
    code = "VALIDATION_ERROR"


class NotFoundError(ApiError):
    status_code = 404
    code = "NOT_FOUND"


class ConflictError(ApiError):
    status_code = 409
    code = "NOT_READY"


class ModelUnavailableError(ApiError):
    status_code = 503
    code = "MODEL_UNAVAILABLE"


class ExtractionError(ApiError):
    status_code = 422
    code = "EXTRACTION_FAILED"


class ProcessingError(ApiError):
    status_code = 422
    code = "PROCESSING_FAILED"


class TranslationError(ApiError):
    status_code = 502
    code = "TRANSLATION_FAILED"


class AudioError(ApiError):
    status_code = 503
    code = "AUDIO_UNAVAILABLE"


def register_error_handlers(app: Flask) -> None:
    @app.errorhandler(ApiError)
    def handle_api_error(error: ApiError):
        return jsonify(error.to_dict()), error.status_code

    @app.errorhandler(RequestEntityTooLarge)
    def handle_too_large(_error: RequestEntityTooLarge):
        limit = app.config.get("MAX_UPLOAD_MB", 25)
        api_error = ValidationError(
            f"The uploaded file is larger than the {limit} MB limit.",
            code="FILE_TOO_LARGE",
        )
        return jsonify(api_error.to_dict()), 413

    @app.errorhandler(HTTPException)
    def handle_http_error(error: HTTPException):
        api_error = ApiError(
            error.description or "The request could not be completed.",
            status_code=error.code or 500,
            code=error.name.upper().replace(" ", "_"),
        )
        return jsonify(api_error.to_dict()), api_error.status_code

    @app.errorhandler(Exception)
    def handle_unexpected(error: Exception):
        logger.exception("Unhandled backend error")
        api_error = ApiError(
            "The backend hit an unexpected error while handling the request.",
            code="INTERNAL_ERROR",
            details=str(error) or error.__class__.__name__,
        )
        return jsonify(api_error.to_dict()), 500
