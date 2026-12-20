"""Translation of study results with deep-translator.

The backend translates a completed result in place. If the provider is not
reachable the caller keeps the English material and adds an explicit warning;
nothing is silently presented as translated.
"""

from __future__ import annotations

import copy
import importlib.util
import json
import logging
import re
import time
from typing import Any

from ..errors import TranslationError
from ..utils import chunk_text, clean_text

logger = logging.getLogger(__name__)

LANGUAGE_NAMES = {"en": "English", "hi": "Hindi", "mr": "Marathi"}

# Google's public endpoint throttles around five requests per second. Spacing
# calls keeps normal study packs under the limit and avoids "TooManyRequests".
_REQUEST_SPACING = 0.3
_RATE_LIMIT_HINTS = ("too many", "429", "rate limit", "too_many", "quota", "throttl")


class _FallbackTranslator:
    """Try several providers in order so one throttled service is not fatal."""

    def __init__(self, providers: list[tuple[str, Any]]) -> None:
        self.providers = providers

    def translate(self, text: str) -> str:
        last: Exception | None = None
        for name, provider in self.providers:
            try:
                output = provider.translate(text)
                if output and output.strip():
                    return output.strip()
            except Exception as exc:  # provider/network specific
                last = exc
                logger.info("Translation provider %s failed: %s", name, exc)
        if last is not None:
            raise last
        raise RuntimeError("No translation provider is configured.")


def _build_translators(target: str) -> list[tuple[str, Any]]:
    """Build the ordered provider list for a target language."""
    from deep_translator import GoogleTranslator, MyMemoryTranslator

    providers: list[tuple[str, Any]] = []
    try:
        providers.append(("google", GoogleTranslator(source="en", target=target)))
    except Exception as exc:  # pragma: no cover - import/config specific
        logger.info("Google translator unavailable: %s", exc)
    locale = {"hi": "hi-IN", "mr": "mr-IN"}.get(target)
    if locale:
        try:
            providers.append(
                ("mymemory", MyMemoryTranslator(source="en-GB", target=locale))
            )
        except Exception as exc:  # pragma: no cover - import/config specific
            logger.info("MyMemory translator unavailable: %s", exc)
    if not providers:
        raise TranslationError(
            "No translation provider is available on this backend.",
            code="TRANSLATION_UNAVAILABLE",
        )
    return providers


def _translate_single(translator: Any, text: str, *, attempts: int = 5) -> str:
    """Translate one string, retrying with backoff when the provider throttles."""
    delay = 1.0
    last: Exception | None = None
    for attempt in range(attempts):
        try:
            result = translator.translate(text)
            if result and result.strip():
                return result.strip()
            raise RuntimeError("The translation provider returned an empty result.")
        except Exception as exc:  # network/provider specific
            last = exc
            message = str(exc).lower()
            throttled = any(hint in message for hint in _RATE_LIMIT_HINTS)
            if throttled and attempt < attempts - 1:
                logger.info("Translation rate limited, retrying in %.1fs", delay)
                time.sleep(delay)
                delay *= 2
                continue
            raise
    if last is not None:
        raise last
    raise RuntimeError("Translation failed for unknown reasons.")

# Values that must never be translated.
SKIP_KEYS = {
    "job_id",
    "id",
    "status",
    "language",
    "language_requested",
    "language_actual",
    "translation_status",
    "file_type",
    "filename",
    "document_name",
    "stored_filename",
    "created_at",
    "completed_at",
    "correct_index",
    "marks",
    "code",
}


class Translator:
    def __init__(self, *, enabled: bool = True, gemini_generate: Any = None) -> None:
        self.enabled = enabled
        self._available = importlib.util.find_spec("deep_translator") is not None
        # Optional callable (prompt, **kwargs) -> text provided by the AI
        # provider. When present it is used first because it needs a single
        # request per batch and is not affected by the free public endpoint's
        # strict rate limits.
        self.gemini_generate = gemini_generate

    def status(self) -> dict[str, Any]:
        message = None
        if not self.enabled:
            message = "Translation is disabled with ABHYAS_TRANSLATION_ENABLED=false."
        elif not self._available:
            message = (
                "Translation is unavailable because deep-translator is not installed. "
                "Run: pip install deep-translator"
            )
        return {
            "provider": "deep-translator (Google, MyMemory fallback)",
            "enabled": bool(self.enabled and self._available),
            "message": message,
        }

    def _gemini_translate_many(
        self, texts: list[str], target: str
    ) -> dict[str, str] | None:
        """Translate many strings in a few Gemini calls.

        Returns ``{original: translation}`` or ``None`` when unavailable or
        incomplete, so the caller can fall back to deep-translator.
        """
        if not self.gemini_generate or not texts:
            return None
        language = LANGUAGE_NAMES.get(target)
        if not language:
            return None

        translations: dict[str, str] = {}
        batch_size = 40
        for start in range(0, len(texts), batch_size):
            batch = texts[start : start + batch_size]
            numbered = "\n".join(f"{i + 1}. {text}" for i, text in enumerate(batch))
            prompt = (
                f"Translate each numbered item into {language}. Keep the exact "
                "meaning, keep numbers, units and technical terms accurate, and do "
                "not merge items. Preserve Markdown structure exactly: keep line "
                "breaks, headings that start with #, numbered list prefixes, bullet "
                "prefixes (-), and **bold** markers. Return ONLY a JSON object "
                "mapping the item number to its translation, for example "
                '{"1": "..."}.\n\n'
                f"{numbered}"
            )
            raw = self.gemini_generate(
                prompt, max_output_tokens=8192, temperature=0.1
            )
            mapping = _parse_translation_map(raw)
            for index, original in enumerate(batch, start=1):
                translated = mapping.get(index)
                if translated:
                    translations[original] = translated

        if len(translations) < len(texts):
            logger.warning(
                "Gemini translated %d/%d strings; falling back to deep-translator.",
                len(translations),
                len(texts),
            )
            return None
        return translations

    def translate_text(self, text: str, target: str) -> str:
        """Translate a single block of text (used for TTS)."""
        if target == "en" or not text.strip():
            return text
        if target not in LANGUAGE_NAMES:
            raise TranslationError(f"Unsupported language: {target}")
        if not self.enabled or not self._available:
            raise TranslationError(
                "Translation is unavailable on this backend, so audio in the requested "
                "language cannot be prepared.",
                code="TRANSLATION_UNAVAILABLE",
            )
        pieces = chunk_text(text, max_chars=3000) or [text]
        if self.gemini_generate:
            try:
                mapping = self._gemini_translate_many(
                    [piece for piece in pieces if piece.strip()], target
                )
                if mapping:
                    return " ".join(
                        mapping[piece] for piece in pieces if mapping.get(piece)
                    ).strip()
            except Exception as exc:  # provider specific
                logger.warning(
                    "Gemini translation failed for audio, falling back: %s", exc
                )
        try:
            translator = _FallbackTranslator(_build_translators(target))
            translated = []
            for piece in pieces:
                if not piece.strip():
                    continue
                translated.append(_translate_single(translator, piece))
                time.sleep(_REQUEST_SPACING)
            return " ".join(piece.strip() for piece in translated if piece and piece.strip())
        except Exception as exc:  # pragma: no cover - network dependent
            raise TranslationError(
                "The translation service could not be reached while preparing audio.",
                details=str(exc),
                code="TRANSLATION_PROVIDER_ERROR",
            ) from exc

    def translate_result(self, result: dict[str, Any], target: str) -> dict[str, Any]:
        if target not in LANGUAGE_NAMES:
            raise TranslationError(f"Unsupported language: {target}")
        translated = copy.deepcopy(result)
        if target == "en":
            document = translated.get("document", {})
            document["language_actual"] = "en"
            document["translation_status"] = "not_requested"
            translated["language"] = "en"
            return translated

        if not self.enabled:
            raise TranslationError(
                "Translation is disabled on this backend. Set "
                "ABHYAS_TRANSLATION_ENABLED=true to enable it.",
                code="TRANSLATION_DISABLED",
            )
        if not self._available:
            raise TranslationError(
                "Translation is unavailable because the deep-translator package is "
                "not installed on the backend.",
                code="TRANSLATION_UNAVAILABLE",
            )

        paths: list[tuple[tuple[str | int, ...], str]] = []
        _collect_strings(translated, (), paths)
        unique: list[str] = []
        index_by_text: dict[str, int] = {}
        for _path, value in paths:
            cleaned = clean_text(value)
            if not cleaned:
                continue
            if cleaned not in index_by_text:
                index_by_text[cleaned] = len(unique)
                unique.append(cleaned)
        if not unique:
            document = translated.get("document", {})
            document["language_actual"] = "en"
            document["translation_status"] = "failed"
            raise TranslationError("There was no text in this result to translate.")

        logger.info("Translating %d unique strings to %s", len(unique), target)
        translations: dict[str, str] = {}
        gemini_done = False
        if self.gemini_generate:
            try:
                gemini_map = self._gemini_translate_many(unique, target)
                if gemini_map:
                    translations = gemini_map
                    gemini_done = True
                    logger.info("Translated %d strings with the AI provider.", len(gemini_map))
            except Exception as exc:  # provider specific
                logger.warning(
                    "AI translation failed, falling back to deep-translator: %s", exc
                )
        try:
            if not gemini_done:
                translator = _FallbackTranslator(_build_translators(target))
                # Long strings are split on sentence boundaries. Short strings
                # are translated one at a time with light throttling so the
                # provider's per-second limit is respected.
                long_items = [text for text in unique if len(text) > 4000]
                short_items = [text for text in unique if len(text) <= 4000]

                for text in short_items:
                    translated_text = _translate_single(translator, text)
                    if translated_text:
                        translations[text] = translated_text
                    time.sleep(_REQUEST_SPACING)

                for text in long_items:
                    pieces = chunk_text(text, max_chars=3500)
                    translated_pieces = []
                    for piece in pieces:
                        if not piece.strip():
                            continue
                        translated_pieces.append(_translate_single(translator, piece))
                        time.sleep(_REQUEST_SPACING)
                    translations[text] = " ".join(
                        piece.strip()
                        for piece in translated_pieces
                        if piece and piece.strip()
                    )
        except Exception as exc:  # pragma: no cover - network dependent
            logger.warning("Translation provider failed: %s", exc)
            raise TranslationError(
                "The translation service could not be reached. Your material stays "
                "in English for now — check the server's internet connection and try "
                "the Translate action again.",
                details=str(exc),
                code="TRANSLATION_PROVIDER_ERROR",
            ) from exc

        missing = [text for text in unique if text not in translations]
        if missing:
            raise TranslationError(
                "The translation service returned an incomplete result. Your material "
                "stays in English for now.",
                details=f"{len(missing)} text fragments were not translated.",
                code="TRANSLATION_INCOMPLETE",
            )

        for path, value in paths:
            cleaned = clean_text(value)
            if cleaned and cleaned in translations:
                _set_path(translated, path, translations[cleaned])

        document = translated.setdefault("document", {})
        document["language_actual"] = target
        document["translation_status"] = "completed"
        translated["language"] = target
        return translated


def _parse_translation_map(raw: str) -> dict[int, str]:
    """Parse ``{"1": "...", "2": "..."}`` from a model reply."""
    text = (raw or "").strip()
    text = re.sub(r"^```(?:json)?", "", text).strip()
    text = re.sub(r"```$", "", text).strip()
    start = text.find("{")
    end = text.rfind("}")
    mapping: dict[int, str] = {}
    if start != -1 and end > start:
        try:
            data = json.loads(text[start : end + 1])
        except Exception:
            data = None
        if isinstance(data, dict):
            for key, value in data.items():
                try:
                    index = int(str(key).strip())
                except (TypeError, ValueError):
                    continue
                if isinstance(value, str) and value.strip():
                    mapping[index] = value.strip()
    if mapping:
        return mapping

    # Fallback: parse numbered lines ("1. text").
    for line in text.splitlines():
        match = re.match(r"^\s*(\d+)\s*[\.\)\:]\s*(.+)$", line)
        if match:
            mapping[int(match.group(1))] = match.group(2).strip()
    return mapping


def _collect_strings(
    value: Any,
    path: tuple[str | int, ...],
    paths: list[tuple[tuple[str | int, ...], str]],
) -> None:
    if isinstance(value, dict):
        for key, child in value.items():
            if key in SKIP_KEYS:
                continue
            _collect_strings(child, path + (key,), paths)
    elif isinstance(value, list):
        for index, child in enumerate(value):
            _collect_strings(child, path + (index,), paths)
    elif isinstance(value, str):
        if value.strip():
            paths.append((path, value))


def _set_path(container: Any, path: tuple[str | int, ...], value: str) -> None:
    current = container
    for key in path[:-1]:
        current = current[key]
    current[path[-1]] = value
