"""Text-to-speech audio generation with gTTS."""

from __future__ import annotations

import hashlib
import importlib.util
import logging
from io import BytesIO
from pathlib import Path

from ..errors import AudioError
from ..utils import chunk_text

logger = logging.getLogger(__name__)

SUPPORTED = {"en": "en", "hi": "hi", "mr": "mr"}


class AudioService:
    def __init__(self, audio_dir: Path, *, enabled: bool = True) -> None:
        self.audio_dir = Path(audio_dir)
        self.audio_dir.mkdir(parents=True, exist_ok=True)
        self.enabled = enabled
        self._available = importlib.util.find_spec("gtts") is not None

    def status(self) -> dict:
        message = None
        if not self.enabled:
            message = "Audio generation is disabled on the backend."
        elif not self._available:
            message = "gTTS is not installed. Run: pip install gTTS"
        return {"enabled": bool(self.enabled and self._available), "message": message}

    def generate(self, text: str, language: str) -> bytes:
        if not self.enabled:
            raise AudioError("Audio generation is disabled on this backend.")
        if not self._available:
            raise AudioError(
                "Audio is unavailable because gTTS is not installed on the backend."
            )
        if language not in SUPPORTED:
            raise AudioError(f"Audio is not available for language '{language}'.")
        cleaned = (text or "").strip()
        if len(cleaned) < 20:
            raise AudioError("There is not enough text to create audio.")

        cache_key = hashlib.sha256(f"{language}:{cleaned}".encode("utf-8")).hexdigest()
        target = self.audio_dir / f"{cache_key}.mp3"
        if target.is_file() and target.stat().st_size > 0:
            return target.read_bytes()

        try:
            from gtts import gTTS
        except Exception as exc:  # pragma: no cover
            raise AudioError("gTTS could not be imported on the backend.", details=str(exc)) from exc

        chunks = chunk_text(cleaned, max_chars=1800)
        if not chunks:
            raise AudioError("There is not enough text to create audio.")
        audio = BytesIO()
        try:
            for index, chunk in enumerate(chunks):
                kwargs = {"lang": language, "slow": False}
                if language == "en":
                    kwargs["tld"] = "co.in"  # Indian English pronunciation
                tts = gTTS(text=chunk, **kwargs)
                part = BytesIO()
                tts.write_to_fp(part)
                part.seek(0)
                audio.write(part.read())
                logger.debug("Generated audio chunk %d/%d", index + 1, len(chunks))
        except Exception as exc:  # pragma: no cover - network dependent
            raise AudioError(
                "The audio service could not be reached. Check the backend's internet "
                "connection and try again.",
                details=str(exc),
            ) from exc

        data = audio.getvalue()
        if not data:
            raise AudioError("The audio service returned an empty file.")
        try:
            target.write_bytes(data)
        except OSError as exc:  # pragma: no cover
            logger.warning("Could not cache audio file: %s", exc)
        return data
