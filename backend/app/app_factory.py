"""Flask application factory."""

from __future__ import annotations

import atexit
import logging
import os
from pathlib import Path
from typing import Any

from flask import Flask, jsonify
from flask_cors import CORS

from .config import Config
from .errors import register_error_handlers
from .job_models import Job  # noqa: F401  (re-exported for tests)
from .routes import api
from .services import AudioService, Extractor, JobManager, ModelRegistry, Pipeline, Translator
from .services.text_analysis import (  # noqa: F401
    build_mcqs,
    build_quick_revision,
    build_short_notes,
    extract_definitions,
    extract_key_points,
    keywords,
    split_questions,
)
from .storage import FirebaseMirror, JobStore


def _coerce_paths(app: Flask) -> None:
    for key in ("DATA_DIR", "UPLOAD_DIR", "JOBS_DIR", "AUDIO_DIR", "MODEL_CACHE_DIR"):
        app.config[key] = Path(app.config[key])
    for key in ("UPLOAD_DIR", "JOBS_DIR", "AUDIO_DIR", "DATA_DIR"):
        app.config[key].mkdir(parents=True, exist_ok=True)


def create_app(
    config_overrides: dict[str, Any] | None = None,
    *,
    service_overrides: dict[str, Any] | None = None,
) -> Flask:
    app = Flask(__name__)
    app.config.from_object(Config)

    if config_overrides:
        app.config.update(config_overrides)

    if "MAX_CONTENT_LENGTH" not in (config_overrides or {}):
        app.config["MAX_CONTENT_LENGTH"] = (
            int(app.config["MAX_UPLOAD_MB"]) * 1024 * 1024
        )
    if "APP_VERSION" not in app.config:
        app.config["APP_VERSION"] = "1.0.0"

    _coerce_paths(app)
    if os.getenv("HF_HOME") is None and not app.config.get("TESTING"):
        os.environ.setdefault("HF_HOME", str(app.config["MODEL_CACHE_DIR"]))

    logging.basicConfig(
        level=getattr(logging, str(app.config.get("LOG_LEVEL", "INFO")).upper(), logging.INFO),
        format="%(asctime)s %(levelname)s %(name)s: %(message)s",
    )
    app.json.sort_keys = False
    app.json.ensure_ascii = False

    overrides = service_overrides or {}

    firebase = overrides.get("firebase")
    if firebase is None:
        firebase = FirebaseMirror(
            app.config.get("FIREBASE_CREDENTIALS", ""),
            app.config.get("FIREBASE_PROJECT_ID", ""),
            app.config.get("FIREBASE_COLLECTION", "abhyas_jobs"),
        )
    store = overrides.get("store") or JobStore(app.config["JOBS_DIR"], firebase)

    extractor = overrides.get("extractor") or Extractor(
        ocr_languages=app.config.get("OCR_LANGUAGES", "eng+hin+mar"),
        ocr_dpi=int(app.config.get("OCR_DPI", 200)),
        tesseract_cmd=app.config.get("TESSERACT_CMD", ""),
    )
    registry = overrides.get("registry") or ModelRegistry(
        app.config["SUMMARIZATION_MODEL"],
        app.config["QUESTION_MODEL"],
        chunk_chars=int(app.config.get("SUMMARIZATION_MAX_INPUT_CHARS", 2800)),
        cache_dir=str(app.config.get("MODEL_CACHE_DIR", "")),
        ai_provider=app.config.get("AI_PROVIDER") or "local",
        gemini_api_key=app.config.get("GEMINI_API_KEY") or "",
        gemini_model=app.config.get("GEMINI_MODEL") or "gemini-3.5-flash",
        gemini_fallbacks=app.config.get("GEMINI_FALLBACK_MODELS") or "",
    )
    gemini_generate = None
    if (app.config.get("AI_PROVIDER") or "").strip().lower() == "gemini":
        candidate = getattr(registry, "generate_text", None)
        if callable(candidate):
            gemini_generate = candidate
    translator = overrides.get("translator") or Translator(
        enabled=bool(app.config.get("TRANSLATION_ENABLED", True)),
        gemini_generate=gemini_generate,
    )
    audio = overrides.get("audio") or AudioService(
        app.config["AUDIO_DIR"], enabled=bool(app.config.get("AUDIO_ENABLED", True))
    )

    pipeline = overrides.get("pipeline") or Pipeline(
        store=store,
        extractor=extractor,
        registry=registry,
        translator=translator,
        audio=audio,
        upload_dir=app.config["UPLOAD_DIR"],
        keep_uploads=bool(app.config.get("KEEP_UPLOADS", False)),
    )
    manager = overrides.get("manager") or JobManager(
        pipeline, workers=int(app.config.get("JOB_WORKERS", 2))
    )

    app.extensions["abhyas"] = {
        "store": store,
        "extractor": extractor,
        "registry": registry,
        "translator": translator,
        "audio": audio,
        "pipeline": pipeline,
        "manager": manager,
    }

    origins = app.config.get("CORS_ORIGINS", "*")
    if isinstance(origins, str):
        origins = [item.strip() for item in origins.split(",") if item.strip()]
    CORS(app, resources={r"/api/*": {"origins": origins or "*"}})

    register_error_handlers(app)
    app.register_blueprint(api)

    @app.get("/")
    def index():
        return jsonify(
            {
                "name": "AbhyasMitra AI backend",
                "status": "ok",
                "version": app.config["APP_VERSION"],
                "health": "/api/v1/health",
            }
        )

    @app.after_request
    def add_security_headers(response):
        response.headers.setdefault("X-Content-Type-Options", "nosniff")
        response.headers.setdefault("X-Frame-Options", "DENY")
        response.headers.setdefault("Referrer-Policy", "no-referrer")
        return response

    if not app.config.get("TESTING"):
        atexit.register(manager.shutdown, False)

    return app
