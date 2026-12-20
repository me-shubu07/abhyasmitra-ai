"""Small shared helpers."""

from __future__ import annotations

import re
import unicodedata
from datetime import datetime, timezone
from pathlib import Path


_WHITESPACE = re.compile(r"[ \t\f\v]+")
_BLANK_LINES = re.compile(r"\n{3,}")
_SENTENCE_BOUNDARY = re.compile(r"(?<=[.!?])\s+(?=[A-Z0-9\"'(\[\u0900-\u097F])")
_DEVANAGARI_SENTENCE_BOUNDARY = re.compile(r"(?<=[।!?])\s+")
_CONTROL = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]")


def utc_now() -> datetime:
    return datetime.now(timezone.utc)


def utc_now_iso() -> str:
    return utc_now().isoformat(timespec="seconds").replace("+00:00", "Z")


def to_iso(value: datetime | None) -> str | None:
    if value is None:
        return None
    if value.tzinfo is None:
        value = value.replace(tzinfo=timezone.utc)
    return value.astimezone(timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")


def clean_text(text: str) -> str:
    if not text:
        return ""
    text = unicodedata.normalize("NFKC", text)
    text = _CONTROL.sub(" ", text)
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    lines = []
    for line in text.split("\n"):
        line = _WHITESPACE.sub(" ", line).strip()
        if line:
            lines.append(line)
    text = "\n".join(lines)
    text = _BLANK_LINES.sub("\n\n", text)
    return text.strip()


def normalize_inline(text: str) -> str:
    return _WHITESPACE.sub(" ", text.replace("\n", " ")).strip()


def split_sentences(text: str) -> list[str]:
    """Sentence split that also understands the Devanagari danda."""
    text = normalize_inline(text)
    if not text:
        return []
    rough = _DEVANAGARI_SENTENCE_BOUNDARY.split(text)
    sentences: list[str] = []
    for chunk in rough:
        sentences.extend(_SENTENCE_BOUNDARY.split(chunk))
    cleaned = []
    for sentence in sentences:
        sentence = sentence.strip(" \t\n-•*")
        if len(sentence) < 3:
            continue
        if sentence[-1] not in ".!?।":
            sentence += "."
        cleaned.append(sentence)
    return cleaned


def chunk_text(text: str, max_chars: int = 2800) -> list[str]:
    """Split on sentence boundaries, never exceeding ``max_chars`` when possible."""
    text = clean_text(text)
    if len(text) <= max_chars:
        return [text] if text else []
    sentences = split_sentences(text)
    chunks: list[str] = []
    current: list[str] = []
    size = 0
    for sentence in sentences:
        if len(sentence) > max_chars:
            if current:
                chunks.append(" ".join(current))
                current, size = [], 0
            for start in range(0, len(sentence), max_chars):
                chunks.append(sentence[start:start + max_chars])
            continue
        if size + len(sentence) + 1 > max_chars and current:
            chunks.append(" ".join(current))
            current, size = [], 0
        current.append(sentence)
        size += len(sentence) + 1
    if current:
        chunks.append(" ".join(current))
    return chunks


def safe_filename(name: str, fallback: str = "document") -> str:
    name = Path(name or "").name
    name = re.sub(r"[^A-Za-z0-9._ -]", "_", name).strip(" .")
    return name[:150] or fallback


def truncate(text: str, limit: int) -> str:
    text = normalize_inline(text)
    if len(text) <= limit:
        return text
    cut = text[: limit - 1].rsplit(" ", 1)[0]
    return (cut or text[: limit - 1]).rstrip(" ,;:") + "…"


def truncate_multiline(text: str, limit: int) -> str:
    """Truncate on a line boundary while preserving Markdown structure."""
    text = clean_text(text)
    if len(text) <= limit:
        return text
    cut = text[:limit].rsplit("\n", 1)[0].rstrip()
    if not cut:
        cut = text[:limit].rstrip()
    return cut + "\n…"
