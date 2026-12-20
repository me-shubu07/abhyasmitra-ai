"""Gunicorn entry point for the AbhyasMitra AI backend."""

from __future__ import annotations

from pathlib import Path

# Render/Gunicorn does not read .env (secrets come from real environment
# variables there), but locally this keeps `gunicorn wsgi:application` working
# from the backend folder.
try:
    from dotenv import load_dotenv

    load_dotenv(Path(__file__).with_name(".env"), override=False)
except ImportError:  # python-dotenv is optional
    pass

from app import create_app  # noqa: E402

application = create_app()
