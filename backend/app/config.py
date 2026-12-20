"""Application configuration.

Every value can be overridden with an environment variable so the same code
runs on a laptop, in Docker, or behind a reverse proxy. No credentials are
hard-coded anywhere in the project.
"""

from __future__ import annotations

import os
from pathlib import Path


BASE_DIR = Path(__file__).resolve().parent.parent


def _env_bool(name: str, default: bool) -> bool:
    raw = os.getenv(name)
    if raw is None:
        return default
    return raw.strip().lower() in {"1", "true", "yes", "on"}


def _env_int(name: str, default: int) -> int:
    raw = os.getenv(name)
    if raw is None:
        return default
    try:
        return int(raw)
    except ValueError:
        return default


class Config:
    """Default configuration used by ``create_app``."""

    SECRET_KEY = os.getenv("ABHYAS_SECRET_KEY", "abhyasmitra-local-development")

    MAX_UPLOAD_MB = _env_int("ABHYAS_MAX_UPLOAD_MB", 25)
    MAX_CONTENT_LENGTH = MAX_UPLOAD_MB * 1024 * 1024

    DATA_DIR = Path(os.getenv("ABHYAS_DATA_DIR", str(BASE_DIR / "data")))
    UPLOAD_DIR = DATA_DIR / "uploads"
    JOBS_DIR = DATA_DIR / "jobs"
    AUDIO_DIR = DATA_DIR / "audio"
    MODEL_CACHE_DIR = Path(os.getenv("ABHYAS_MODEL_CACHE", str(BASE_DIR / "models")))

    ALLOWED_EXTENSIONS = {"pdf", "docx", "jpg", "jpeg", "png"}
    ALLOWED_LANGUAGES = {"en", "hi", "mr"}
    ALLOWED_SUMMARY_LENGTHS = {"short", "medium", "detailed"}

    SUMMARIZATION_MODEL = os.getenv(
        "ABHYAS_SUMMARIZATION_MODEL", "sshleifer/distilbart-cnn-12-6"
    )
    QUESTION_MODEL = os.getenv(
        "ABHYAS_QUESTION_MODEL", "valhalla/t5-small-qg-hl"
    )
    SUMMARIZATION_MAX_INPUT_CHARS = _env_int("ABHYAS_SUMMARY_CHUNK_CHARS", 2800)

    TRANSLATION_ENABLED = _env_bool("ABHYAS_TRANSLATION_ENABLED", True)
    TRANSLATION_PROVIDER = "deep-translator (Google)"
    AUDIO_ENABLED = _env_bool("ABHYAS_AUDIO_ENABLED", True)

    OCR_LANGUAGES = os.getenv("ABHYAS_OCR_LANGUAGES", "eng+hin+mar")
    OCR_DPI = _env_int("ABHYAS_OCR_DPI", 200)
    TESSERACT_CMD = os.getenv("ABHYAS_TESSERACT_CMD", "").strip()
    TESSDATA_DIR = os.getenv("ABHYAS_TESSDATA_DIR", "").strip()

    JOB_WORKERS = max(1, _env_int("ABHYAS_JOB_WORKERS", 2))
    JOB_RETENTION_DAYS = _env_int("ABHYAS_JOB_RETENTION_DAYS", 30)
    KEEP_UPLOADS = _env_bool("ABHYAS_KEEP_UPLOADS", False)

    FIREBASE_CREDENTIALS = os.getenv("ABHYAS_FIREBASE_CREDENTIALS", "").strip()
    FIREBASE_PROJECT_ID = os.getenv("ABHYAS_FIREBASE_PROJECT_ID", "").strip()
    FIREBASE_COLLECTION = os.getenv("ABHYAS_FIREBASE_COLLECTION", "abhyas_jobs")

    CORS_ORIGINS = os.getenv("ABHYAS_CORS_ORIGINS", "*")
    LOG_LEVEL = os.getenv("ABHYAS_LOG_LEVEL", "INFO")
    JSON_SORT_KEYS = False
    TESTING = False
    DEBUG = _env_bool("ABHYAS_DEBUG", False)
    AI_PROVIDER = os.getenv("ABHYAS_AI_PROVIDER", "local")
    GEMINI_API_KEY = os.getenv("GEMINI_API_KEY", "").strip()
    GEMINI_MODEL = os.getenv("ABHYAS_GEMINI_MODEL", "gemini-3-flash-preview")
    GEMINI_FALLBACK_MODELS = os.getenv(
        "ABHYAS_GEMINI_FALLBACK_MODELS",
        "gemini-flash-lite-latest,gemini-3.1-flash-lite,gemini-flash-latest,gemini-3.5-flash,gemini-3.6-flash,gemini-3.7-flash,gemini-3.8-flash",
    )

    @classmethod
    def ensure_directories(cls) -> None:
        for path in (cls.DATA_DIR, cls.UPLOAD_DIR, cls.JOBS_DIR, cls.AUDIO_DIR):
            path.mkdir(parents=True, exist_ok=True)
        if os.getenv("HF_HOME") is None:
            # Keep downloaded models inside the project instead of the user profile.
            os.environ.setdefault("HF_HOME", str(cls.MODEL_CACHE_DIR))
