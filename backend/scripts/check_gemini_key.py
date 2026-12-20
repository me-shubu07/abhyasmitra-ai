"""Check the Gemini API key stored in ``backend/.env``.

Usage (from the backend directory):

    python scripts/check_gemini_key.py

What it does:

1. Reads ``backend/.env`` (no shell export needed).
2. Calls ``GET /v1beta/models`` with ``x-goog-api-key`` to verify the key.
3. Calls ``generateContent`` on a cheap model to verify real generation.
4. Prints a clear diagnosis if Google rejects the key.

Exit code 0 means the key works.
"""

from __future__ import annotations

import json
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path

BACKEND_DIR = Path(__file__).resolve().parents[1]


def load_env(path: Path) -> None:
    if not path.is_file():
        return
    for raw in path.read_text(encoding="utf-8", errors="replace").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        name, value = line.split("=", 1)
        name = name.strip()
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "\"'":
            value = value[1:-1]
        # Process-level only: never overwrite an intentionally exported value.
        os.environ.setdefault(name, value)


def api_call(url: str, key: str, payload: dict | None = None) -> tuple[int, dict | str]:
    data = json.dumps(payload).encode("utf-8") if payload is not None else None
    request = urllib.request.Request(url, data=data, method="POST" if data else "GET")
    request.add_header("x-goog-api-key", key)
    if data:
        request.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            return response.status, json.loads(response.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        body = exc.read().decode("utf-8", errors="replace")
        try:
            return exc.code, json.loads(body)
        except Exception:
            return exc.code, body
    except Exception as exc:  # network failure
        return 0, f"{type(exc).__name__}: {exc}"


def reason_of(body: dict | str) -> str:
    if not isinstance(body, dict):
        return ""
    details = (body.get("error") or {}).get("details") or []
    for detail in details:
        if isinstance(detail, dict) and detail.get("reason"):
            return str(detail["reason"])
    return ""


def main() -> int:
    load_env(BACKEND_DIR / ".env")
    key = (os.environ.get("GEMINI_API_KEY") or "").strip()
    model = (os.environ.get("ABHYAS_GEMINI_MODEL") or "gemini-2.5-flash-lite").strip()

    print(f"Key length: {len(key)} characters")
    print(f"Key prefix: {key[:3]!r}")
    if not key or key == "your_api_key_here":
        print("FAIL: GEMINI_API_KEY is empty or still the placeholder in backend/.env")
        return 1
    if any(ch.isspace() for ch in key):
        print("FAIL: the key contains a space or newline. Re-copy it cleanly.")
        return 1

    status, body = api_call(
        "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200", key
    )
    if status == 200 and isinstance(body, dict):
        names = [
            item["name"].replace("models/", "")
            for item in body.get("models", [])
            if "generateContent" in item.get("supportedGenerationMethods", [])
        ]
        print(f"OK: key accepted by the API. {len(names)} text models available.")
        preferred = [n for n in names if "flash" in n]
        print("Flash models: " + ", ".join(preferred[:10]))
        if model not in names:
            print(f"WARNING: '{model}' is not in the list; a fallback will be used.")
    else:
        print(f"FAIL: model list returned HTTP {status}")
        print(f"Reason: {reason_of(body) or 'n/a'}")
        print(json.dumps(body, indent=2)[:800] if isinstance(body, dict) else str(body)[:800])
        return 1

    status, body = api_call(
        f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent",
        key,
        {
            "contents": [{"parts": [{"text": "Reply with the single word OK."}]}],
            "generationConfig": {"temperature": 0, "maxOutputTokens": 32},
        },
    )
    if status == 200 and isinstance(body, dict):
        parts = (
            ((body.get("candidates") or [{}])[0].get("content") or {}).get("parts") or []
        )
        text = "".join(part.get("text", "") for part in parts if isinstance(part, dict))
        print(f"OK: generateContent works with {model}. Reply: {text.strip()!r}")
        return 0

    print(f"FAIL: generateContent returned HTTP {status}")
    print(f"Reason: {reason_of(body) or 'n/a'}")
    print(json.dumps(body, indent=2)[:800] if isinstance(body, dict) else str(body)[:800])
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
