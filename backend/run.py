"""Development entry point: python run.py"""

from __future__ import annotations

import os
from pathlib import Path

# Load backend/.env automatically so `python run.py` behaves the same as
# start_backend.bat. The .env file is authoritative when it exists.
try:
    from dotenv import load_dotenv

    load_dotenv(Path(__file__).with_name(".env"), override=True)
except ImportError:  # python-dotenv is optional
    pass

from app import create_app  # noqa: E402

app = create_app()


if __name__ == "__main__":
    host = os.getenv("ABHYAS_HOST", "0.0.0.0")
    port = int(os.getenv("ABHYAS_PORT", "5000"))
    debug = os.getenv("ABHYAS_DEBUG", "false").strip().lower() in {"1", "true", "yes"}
    app.run(host=host, port=port, debug=debug, threaded=True)
