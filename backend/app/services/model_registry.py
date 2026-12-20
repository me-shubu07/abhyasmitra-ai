"""Lazy HuggingFace model loading for summarisation and question generation.

The models are loaded on first use so the backend starts quickly and the health
endpoint stays responsive. If ``transformers``/``torch`` are missing, or a model
cannot be downloaded, an explicit :class:`ModelUnavailableError` is raised. No
template or hard-coded summary is ever returned as if it were AI output.
"""

from __future__ import annotations

import importlib.util
import hashlib
import json
import logging
import os
import re
import threading
import time
from typing import Any

from ..errors import ModelUnavailableError
from ..utils import chunk_text, clean_text, normalize_inline

logger = logging.getLogger(__name__)


class ModelRegistry:
    def __init__(
        self,
        summarization_model: str,
        question_model: str,
        *,
        chunk_chars: int = 2800,
        cache_dir: str | None = None,
        ai_provider: str = "local",
        gemini_api_key: str = "",
        gemini_model: str = "gemini-3-flash-preview",
        gemini_fallbacks: str = "",
    ) -> None:
        self.summarization_model = summarization_model
        self.question_model = question_model
        self.chunk_chars = chunk_chars
        self.cache_dir = cache_dir
        # AI provider abstraction: "local" keeps the existing HuggingFace
        # BART/T5 implementation, "gemini" routes generation through the Gemini
        # API. The key is always supplied via the environment / constructor.
        self.ai_provider = (ai_provider or "local").strip().lower()
        self.gemini_api_key = (gemini_api_key or os.getenv("GEMINI_API_KEY") or "").strip()
        self.gemini_model = (
            gemini_model
            or os.getenv("ABHYAS_GEMINI_MODEL")
            or "gemini-3-flash-preview"
        ).strip() or "gemini-3-flash-preview"
        # Google retires models and overloads individual ones. When the primary
        # model is unavailable (404 retired / 503 high demand) the same prompt
        # is retried on the next model in this chain.
        fallback_text = (
            gemini_fallbacks
            or os.getenv("ABHYAS_GEMINI_FALLBACK_MODELS")
            or "gemini-flash-lite-latest,gemini-3.1-flash-lite,gemini-flash-latest,gemini-3.5-flash,gemini-3.6-flash,gemini-3.7-flash,gemini-3.8-flash"
        )
        self.gemini_fallbacks = [
            item.strip() for item in fallback_text.split(",") if item.strip()
        ]
        # Small in-process cache so retrying the same document (or reloading the
        # result screen) does not spend the 20-requests/day free quota again.
        self._gemini_cache: dict[str, str] = {}
        self._summarizer: Any = None
        self._question_generator: Any = None
        self._summarizer_error: str | None = None
        self._question_error: str | None = None
        self._lock = threading.Lock()

    # ------------------------------------------------------------------ health
    @staticmethod
    def transformers_available() -> bool:
        return (
            importlib.util.find_spec("transformers") is not None
            and importlib.util.find_spec("torch") is not None
        )

    @property
    def summarizer_loaded(self) -> bool:
        return self._summarizer is not None

    @property
    def question_model_loaded(self) -> bool:
        return self._question_generator is not None

    def health(self) -> dict[str, Any]:
        return {
            "summarization_model": self.summarization_model,
            "question_model": self.question_model,
            "summarization_loaded": self.summarizer_loaded,
            "question_model_loaded": self.question_model_loaded,
            "transformers_available": self.transformers_available(),
            "ai_provider": self.ai_provider,
            "gemini_configured": bool(self.gemini_api_key),
            "gemini_model": self.gemini_model,
        }

    # ----------------------------------------------------------------- gemini
    def gemini_configured(self) -> bool:
        """True when a Gemini API key is available for the current provider."""
        return bool(self.gemini_api_key)

    def _gemini_api_key(self) -> str:
        if not self.gemini_api_key:
            raise ModelUnavailableError(
                "The Gemini API key is not configured on the backend. Set the "
                "GEMINI_API_KEY environment variable to enable AI generation.",
                code="GEMINI_KEY_MISSING",
            )
        return self.gemini_api_key

    def _gemini_model_chain(self) -> list[str]:
        chain: list[str] = []
        for name in [self.gemini_model, *self.gemini_fallbacks]:
            name = (name or "").strip()
            if name and name not in chain:
                chain.append(name)
        return chain

    def _gemini_generate(
        self,
        prompt: str,
        *,
        max_output_tokens: int = 1024,
        temperature: float = 0.2,
        attempts_per_model: int = 2,
    ) -> str:
        """Call the Gemini generateContent API with retries and fallbacks.

        Google retires models and temporarily overloads others, so the prompt is
        tried on the primary model and then on the configured fallback chain.
        Each failure is translated into a clear :class:`ModelUnavailableError`.
        """
        try:
            import requests
        except Exception as exc:  # pragma: no cover - environment specific
            raise ModelUnavailableError(
                "The Gemini client library is not installed on the backend.",
                code="GEMINI_DEPENDENCY_MISSING",
                details=str(exc),
            ) from exc

        api_key = self._gemini_api_key()
        last_error: ModelUnavailableError | None = None

        cache_key = hashlib.sha256(
            f"{self.gemini_model}|{temperature}|{max_output_tokens}|{prompt}".encode("utf-8")
        ).hexdigest()
        cached = self._gemini_cache.get(cache_key)
        if cached is not None:
            logger.info("Gemini cache hit; free-tier quota preserved.")
            return cached

        for model in self._gemini_model_chain():
            for attempt in range(attempts_per_model):
                try:
                    result = self._gemini_request(
                        requests,
                        model,
                        api_key,
                        prompt,
                        max_output_tokens=max_output_tokens,
                        temperature=temperature,
                    )
                    if len(self._gemini_cache) >= 64:
                        self._gemini_cache.clear()
                    self._gemini_cache[cache_key] = result
                    return result
                except ModelUnavailableError as exc:
                    last_error = exc
                    logger.warning(
                        "Gemini request failed (model=%s, attempt=%s): %s [%s]",
                        model,
                        attempt + 1,
                        exc.code,
                        (exc.details or "")[:200],
                    )
                    if exc.code in {
                        "GEMINI_KEY_MISSING",
                        "GEMINI_DEPENDENCY_MISSING",
                        "GEMINI_MODEL_NOT_FOUND",
                        "GEMINI_QUOTA_EXCEEDED",
                    }:
                        # No point retrying the same model; move to the next one.
                        break
                    if exc.code == "GEMINI_RATE_LIMITED":
                        # Short per-minute limit: wait briefly, retry this model.
                        wait = min(float(getattr(exc, "retry_after", 5) or 5), 15.0)
                        logger.info("Gemini rate limited; retrying in %.1fs", wait)
                        time.sleep(wait)
                        continue
                    if attempt + 1 < attempts_per_model:
                        time.sleep(0.8 * (attempt + 1))
                    else:
                        break

        if last_error is not None:
            raise last_error
        raise ModelUnavailableError(
            "The Gemini API request failed for an unknown reason.",
            code="GEMINI_SERVER_ERROR",
        )

    def _gemini_request(
        self,
        requests_module: Any,
        model: str,
        api_key: str,
        prompt: str,
        *,
        max_output_tokens: int,
        temperature: float,
        use_thinking_config: bool = True,
    ) -> str:
        """One HTTP call to Gemini. Raises ModelUnavailableError on failure."""
        url = (
            "https://generativelanguage.googleapis.com/v1beta/models/"
            f"{model}:generateContent"
        )
        generation_config: dict[str, Any] = {
            "temperature": temperature,
            "maxOutputTokens": max_output_tokens,
        }
        # Gemini 2.5+/3.x spend the output budget on hidden "thinking" by
        # default. That truncated summaries mid-sentence, so thinking is turned
        # off wherever the model allows it.
        if use_thinking_config:
            generation_config["thinkingConfig"] = {"thinkingBudget": 0}

        payload = {
            "contents": [{"parts": [{"text": prompt}]}],
            "generationConfig": generation_config,
        }
        try:
            # Auth keys (AQ. prefix) are rejected on the ?key= query parameter
            # path; the x-goog-api-key header works for both standard AIza keys
            # and the newer authorization keys.
            response = requests_module.post(
                url,
                headers={"x-goog-api-key": api_key},
                json=payload,
                timeout=30,
            )
        except Exception as exc:
            raise ModelUnavailableError(
                "The Gemini API could not be reached from the backend.",
                code="GEMINI_NETWORK_ERROR",
                details=str(exc),
            ) from exc

        status_code = int(getattr(response, "status_code", 0) or 0)
        body_text = getattr(response, "text", "") or ""

        if status_code == 400 and use_thinking_config:
            # Some models (notably the Flash-Lite family) reject thinkingConfig
            # with a generic "invalid argument" body. Retry once without it so a
            # fallback model is not wasted on an optional optimisation.
            return self._gemini_request(
                requests_module,
                model,
                api_key,
                prompt,
                max_output_tokens=max_output_tokens,
                temperature=temperature,
                use_thinking_config=False,
            )

        if status_code == 429:
            info = _quota_error_info(body_text)
            if info["per_day"]:
                hours = int(round(info["retry_after"] / 3600)) if info["retry_after"] else 0
                when = f" It resets in about {hours} hour(s)." if hours else ""
                raise ModelUnavailableError(
                    "Gemini free-tier quota for today is finished for this model "
                    f"(limit: {info['limit'] or 'daily'} requests per day).{when} "
                    "The app can retry later, or set another model in "
                    "ABHYAS_GEMINI_MODEL / ABHYAS_GEMINI_FALLBACK_MODELS.",
                    code="GEMINI_QUOTA_EXCEEDED",
                    details=f"HTTP {status_code}: {body_text[:400]}",
                )
            error = ModelUnavailableError(
                "Gemini is temporarily rate limiting requests. Please try again in a "
                "few seconds.",
                code="GEMINI_RATE_LIMITED",
                details=f"HTTP {status_code}: {body_text[:400]}",
            )
            error.retry_after = info["retry_after"] or 5  # type: ignore[attr-defined]
            raise error
        if status_code == 404:
            raise ModelUnavailableError(
                f"The Gemini model '{model}' was not found or is not "
                "available for this API key.",
                code="GEMINI_MODEL_NOT_FOUND",
                details=f"HTTP {status_code}: {body_text[:300]}",
            )
        if status_code == 503:
            raise ModelUnavailableError(
                f"The Gemini model '{model}' is temporarily overloaded.",
                code="GEMINI_SERVER_ERROR",
                details=f"HTTP {status_code}: {body_text[:300]}",
            )
        if status_code != 200:
            raise ModelUnavailableError(
                "The Gemini API returned an error response.",
                code="GEMINI_SERVER_ERROR",
                details=f"HTTP {status_code}: {body_text[:300]}",
            )

        try:
            data = response.json()
        except Exception as exc:
            raise ModelUnavailableError(
                "The Gemini API returned an invalid response shape.",
                code="GEMINI_INVALID_RESPONSE",
                details=str(exc),
            ) from exc

        candidates = data.get("candidates") or [{}]
        candidate = candidates[0] or {}
        parts = (candidate.get("content") or {}).get("parts") or []
        generated = "".join(
            part.get("text") or "" for part in parts if isinstance(part, dict)
        ).strip()
        finish_reason = candidate.get("finishReason")

        if not generated:
            raise ModelUnavailableError(
                "The Gemini API returned an empty response.",
                code="GEMINI_EMPTY_RESPONSE",
            )
        if finish_reason == "MAX_TOKENS" and len(generated) < 80:
            raise ModelUnavailableError(
                "The Gemini API stopped before finishing the answer.",
                code="GEMINI_TRUNCATED",
                details=(
                    f"model={model} finishReason=MAX_TOKENS "
                    f"chars={len(generated)}"
                ),
            )
        return generated

    def generate_text(
        self,
        prompt: str,
        *,
        max_output_tokens: int = 2048,
        temperature: float = 0.2,
    ) -> str:
        """Provider-agnostic text generation for other services (e.g. translation)."""
        if self.ai_provider == "gemini":
            return self._gemini_generate(
                prompt,
                max_output_tokens=max_output_tokens,
                temperature=temperature,
            )
        raise ModelUnavailableError(
            "Text generation is only available when ABHYAS_AI_PROVIDER=gemini.",
            code="PROVIDER_UNSUPPORTED",
        )

    # --------------------------------------------------------------- loading
    def _import_transformers(self):
        if not self.transformers_available():
            raise ModelUnavailableError(
                "AI models are not installed on the backend. Install the ML "
                "dependencies with: pip install -r backend/requirements-ml.txt",
                details="transformers and/or torch could not be imported.",
            )
        try:
            from transformers import pipeline

            return pipeline
        except Exception as exc:  # pragma: no cover - environment specific
            raise ModelUnavailableError(
                "The AI runtime could not be initialised on the backend.",
                details=str(exc),
            ) from exc

    def _ensure_summarizer(self):
        if self._summarizer is not None:
            return self._summarizer
        with self._lock:
            if self._summarizer is not None:
                return self._summarizer
            pipeline = self._import_transformers()
            logger.info("Loading summarisation model %s", self.summarization_model)
            started = time.time()
            try:
                self._summarizer = pipeline(
                    "summarization",
                    model=self.summarization_model,
                    tokenizer=self.summarization_model,
                    device=-1,
                )
            except Exception as exc:  # pragma: no cover - network/model specific
                self._summarizer_error = str(exc)
                raise ModelUnavailableError(
                    f"Could not load the summarisation model "
                    f"'{self.summarization_model}'.",
                    details=(
                        f"{exc}. Check internet access to huggingface.co or "
                        "pre-download the model into the backend model cache."
                    ),
                ) from exc
            logger.info("Summarisation model ready in %.1fs", time.time() - started)
            return self._summarizer

    def _ensure_question_generator(self):
        if self._question_generator is not None:
            return self._question_generator
        with self._lock:
            if self._question_generator is not None:
                return self._question_generator
            pipeline = self._import_transformers()
            logger.info("Loading question-generation model %s", self.question_model)
            started = time.time()
            try:
                self._question_generator = pipeline(
                    "text2text-generation",
                    model=self.question_model,
                    tokenizer=self.question_model,
                    device=-1,
                )
            except Exception as exc:  # pragma: no cover - network/model specific
                self._question_error = str(exc)
                raise ModelUnavailableError(
                    f"Could not load the question-generation model "
                    f"'{self.question_model}'.",
                    details=(
                        f"{exc}. Check internet access to huggingface.co or "
                        "pre-download the model into the backend model cache."
                    ),
                ) from exc
            logger.info("Question model ready in %.1fs", time.time() - started)
            return self._question_generator

    def warm_up(self) -> None:
        """Optional: load both models now instead of during the first job."""
        self._ensure_summarizer()
        self._ensure_question_generator()

    # ------------------------------------------------------------ generation
    def summarize(self, text: str, length: str = "medium") -> str:
        text = clean_text(text)
        if not text:
            raise ModelUnavailableError(
                "There was no text for the summarisation model to read.",
                code="EMPTY_DOCUMENT",
            )
        if self.ai_provider == "gemini":
            return self.summarize_via_gemini(text, length=length)
        summarizer = self._ensure_summarizer()
        chunks = chunk_text(text, self.chunk_chars)
        if not chunks:
            raise ModelUnavailableError("No readable text was found to summarise.")

        settings = {
            "short": (85, 35),
            "medium": (170, 70),
            "detailed": (300, 120),
        }
        max_length, min_length = settings.get(length, settings["medium"])

        partials: list[str] = []
        for index, chunk in enumerate(chunks):
            try:
                output = summarizer(
                    chunk,
                    max_length=max_length,
                    min_length=min_length,
                    do_sample=False,
                    truncation=True,
                )
            except Exception as exc:  # pragma: no cover - inference errors
                raise ModelUnavailableError(
                    "The summarisation model failed while processing this document.",
                    details=str(exc),
                ) from exc
            summary = output[0].get("summary_text", "") if output else ""
            summary = normalize_inline(summary)
            if summary:
                partials.append(summary)
            logger.debug("Summarised chunk %d/%d", index + 1, len(chunks))

        if not partials:
            raise ModelUnavailableError(
                "The summarisation model returned an empty summary for this document.",
                details="Try a document with more text or check the backend logs.",
            )

        combined = " ".join(partials).strip()
        if len(partials) > 1 and len(combined) > self.chunk_chars:
            # A second pass keeps long documents readable instead of returning a
            # concatenation of disconnected chunk summaries.
            try:
                reduced = summarizer(
                    combined[: self.chunk_chars * 2],
                    max_length=max_length,
                    min_length=min_length,
                    do_sample=False,
                    truncation=True,
                )
                if reduced and reduced[0].get("summary_text"):
                    combined = normalize_inline(reduced[0]["summary_text"])
            except Exception as exc:  # pragma: no cover - inference errors
                logger.warning("Second-pass summary failed, using chunk summaries: %s", exc)
        return _clean_summary(combined)

    def summarize_via_gemini(self, text: str, *, length: str = "medium") -> str:
        """Summarise text through Gemini as structured, point-wise Markdown.

        The model is deliberately asked to create the sections and points, not
        to rewrite a prose paragraph with bullet characters added afterwards.
        """
        text = clean_text(text)
        if not text:
            raise ModelUnavailableError(
                "There was no text for the summarisation model to read.",
                code="EMPTY_DOCUMENT",
            )
        settings = {
            "short": (140, 90),
            "medium": (260, 170),
            "detailed": (420, 280),
        }
        word_target, min_words = settings.get(length, settings["medium"])
        instruction = _structured_summary_instruction(word_target, min_words)
        # Gemini accepts a large context. Sending the whole document in one
        # request keeps the output coherent and saves free-tier quota.
        chunk_size = max(self.chunk_chars, 120000)
        chunks = chunk_text(text, chunk_size) or [text]
        partials: list[str] = []
        for chunk in chunks:
            prompt = f"{instruction}\n\nStudy text:\n{chunk}"
            summary = self._gemini_generate(
                prompt,
                max_output_tokens=max(2048, int(word_target * 5)),
                temperature=0.2,
            )
            partials.append(
                self._ensure_structured_summary(
                    summary,
                    max_output_tokens=max(2048, int(word_target * 5)),
                )
            )
        if len(partials) == 1:
            combined = partials[0]
        else:
            combined = self._merge_structured_summaries(
                partials,
                word_target=word_target,
                max_output_tokens=max(2048, int(word_target * 5)),
            )
        if not combined:
            raise ModelUnavailableError(
                "The summarisation provider returned an empty summary for this document.",
                details="Try a document with more text or check the backend logs.",
            )
        return combined

    def _ensure_structured_summary(
        self, raw: str, *, max_output_tokens: int
    ) -> str:
        """Validate the Markdown layout, repairing it once through the model."""
        cleaned = _clean_structured_summary(raw)
        if _summary_is_structured(cleaned):
            return cleaned

        logger.warning("Gemini returned an unstructured summary; asking it to reformat.")
        repair_prompt = (
            "Rewrite the summary below into the required point-wise Markdown "
            "structure. Keep every fact, definition and term from the summary, "
            "but separate them into headings, numbered points and bullets. Do not "
            "add new facts and do not return one continuous paragraph.\n\n"
            "Required sections:\n"
            "## 1. <topic title>\n"
            "Short introduction.\n\n"
            "## 2. Key Points\n"
            "1. **Keyword:** point\n"
            "2. **Keyword:** point\n\n"
            "## 3. Important Definitions\n"
            "- **Term:** definition\n\n"
            "## 4. Important Terms\n"
            "- **Term** – meaning\n\n"
            "## 5. Quick Revision\n"
            "- short revision point\n\n"
            "Return ONLY Markdown. No code fences, preamble or extra sections.\n\n"
            f"Summary to reformat:\n{raw}"
        )
        repaired = self._gemini_generate(
            repair_prompt,
            max_output_tokens=max_output_tokens,
            temperature=0.1,
        )
        cleaned = _clean_structured_summary(repaired)
        if not _summary_is_structured(cleaned):
            raise ModelUnavailableError(
                "The AI returned a summary without the required headings and "
                "point-wise sections. Please retry the job.",
                code="GEMINI_INVALID_FORMAT",
            )
        return cleaned

    def _merge_structured_summaries(
        self,
        sections: list[str],
        *,
        word_target: int,
        max_output_tokens: int,
    ) -> str:
        """Merge chunk summaries without repeating headings or facts."""
        joined = "\n\n---\n\n".join(sections)
        prompt = (
            "Merge the sectioned study summaries below into ONE structured "
            "Markdown summary. Remove duplicate points and repeated headings, keep "
            "all unique facts, and keep the exact five-section layout. Do not add "
            "new facts. Return ONLY Markdown, no code fences or preamble.\n\n"
            "Required layout:\n"
            "## 1. <topic title>\n"
            "Short introduction.\n\n"
            "## 2. Key Points\n"
            "1. **Keyword:** point\n\n"
            "## 3. Important Definitions\n"
            "- **Term:** definition\n\n"
            "## 4. Important Terms\n"
            "- **Term** – meaning\n\n"
            "## 5. Quick Revision\n"
            "- short revision point\n\n"
            f"Target length: about {word_target} words.\n\n"
            f"Sectioned summaries:\n{joined}"
        )
        merged = self._gemini_generate(
            prompt,
            max_output_tokens=max_output_tokens,
            temperature=0.15,
        )
        return self._ensure_structured_summary(
            merged, max_output_tokens=max_output_tokens
        )

    def generate_questions(
        self,
        sentences: list[str],
        answer_spans: dict[str, str],
        *,
        limit: int = 12,
    ) -> list[dict[str, str]]:
        """Generate questions with T5, highlighting the answer span.

        Returns dictionaries with ``question``, ``answer_span`` and ``source``.
        Only questions that the model actually produced are returned.
        """
        if not sentences:
            return []
        if self.ai_provider == "gemini":
            return self.generate_questions_via_gemini(
                sentences, answer_spans, limit=limit
            )
        generator = self._ensure_question_generator()
        generated: list[dict[str, str]] = []
        seen: set[str] = set()
        for sentence in sentences:
            if len(generated) >= limit:
                break
            span = answer_spans.get(sentence, "")
            if not span or span not in sentence:
                continue
            highlighted = sentence.replace(span, f"<hl> {span} </hl>", 1)
            prompt = f"generate question: {highlighted}"
            try:
                output = generator(
                    prompt,
                    max_new_tokens=64,
                    num_beams=4,
                    do_sample=False,
                    truncation=True,
                )
            except Exception as exc:  # pragma: no cover - inference errors
                raise ModelUnavailableError(
                    "The question-generation model failed while creating questions.",
                    details=str(exc),
                ) from exc
            question = output[0].get("generated_text", "") if output else ""
            question = normalize_inline(question)
            question = re.sub(r"</?hl>|/?hl>", "", question)
            question = re.sub(r"\s+", " ", question).strip()
            if not _valid_question(question, span):
                continue
            if not question.endswith("?"):
                question = question.rstrip(".") + "?"
            key = question.lower()
            if key in seen:
                continue
            seen.add(key)
            generated.append(
                {"question": question, "answer_span": span, "source": sentence}
            )
        return generated

    def generate_questions_via_gemini(
        self,
        sentences: list[str],
        answer_spans: dict[str, str],
        *,
        limit: int = 12,
    ) -> list[dict[str, str]]:
        """Generate exam questions through Gemini in ONE batched request.

        A per-sentence loop used to send up to 16 API calls per document, which
        quickly hits the free-tier requests-per-minute limit. All facts are now
        sent together and Gemini returns a JSON array.
        """
        candidates = [
            (sentence, answer_spans.get(sentence, ""))
            for sentence in sentences
            if answer_spans.get(sentence)
        ]
        candidates = [
            (sentence, span) for sentence, span in candidates if span in sentence
        ][: max(limit, 1)]
        if not candidates:
            return []

        numbered: list[str] = []
        for index, (sentence, span) in enumerate(candidates, start=1):
            marked = sentence.replace(span, f"[{span}]", 1)
            numbered.append(f"{index}. {marked}")

        prompt = (
            "You are an exam question generator for school and college study "
            "material. For every numbered fact below, write ONE clear exam-style "
            "question whose answer is the word inside square brackets. Rules:\n"
            "- Use only the given facts. Never invent facts, dates or numbers.\n"
            "- The question must end with a question mark.\n"
            "- Return ONLY a JSON array, no markdown fences, no explanation.\n"
            '- Format: [{"id": 1, "question": "..."}]\n\n'
            "Facts:\n" + "\n".join(numbered)
        )

        generated: list[dict[str, str]] = []
        seen: set[str] = set()
        try:
            raw = self._gemini_generate(
                prompt,
                max_output_tokens=2048,
                temperature=0.25,
            )
            entries = _extract_json_entries(raw)
        except ModelUnavailableError:
            raise
        except Exception as exc:  # pragma: no cover - defensive
            logger.warning("Gemini question parsing failed: %s", exc)
            entries = []

        for entry in entries:
            if len(generated) >= limit:
                break
            try:
                position = int(entry.get("id"))
            except (TypeError, ValueError):
                continue
            if not 1 <= position <= len(candidates):
                continue
            sentence, span = candidates[position - 1]
            question = _clean_question(str(entry.get("question") or ""))
            if not _valid_question(question, span):
                continue
            key = question.lower()
            if key in seen:
                continue
            seen.add(key)
            generated.append(
                {"question": question, "answer_span": span, "source": sentence}
            )

        if generated:
            return generated

        # Graceful degradation: if the model answered in an unexpected format we
        # still build exam-style questions from the same facts, so the whole
        # document does not fail just because one response was malformed.
        logger.warning(
            "Gemini returned no usable questions; using rule-based fallback "
            "questions for %d facts.",
            len(candidates),
        )
        for sentence, span in candidates:
            if len(generated) >= limit:
                break
            question = f'What is meant by "{span}"?'
            key = question.lower()
            if key in seen:
                continue
            seen.add(key)
            generated.append(
                {"question": question, "answer_span": span, "source": sentence}
            )
        return generated


_SUMMARY_HEADING_RE = re.compile(r"^#{1,6}\s*(\d+)[.)]\s*\S", re.MULTILINE)
_SUMMARY_BULLET_RE = re.compile(r"^\s*[-•*]\s+\S", re.MULTILINE)
_SUMMARY_NUMBERED_RE = re.compile(r"^\s*\d+[.)]\s+\S", re.MULTILINE)
_SUMMARY_SPACE_RE = re.compile(r"[ \t\f\v]+")


def _structured_summary_instruction(word_target: int, min_words: int) -> str:
    return (
        "You are an expert exam assistant. Turn the study text into a structured, "
        "point-wise study summary in Markdown. The model must think in sections and "
        "write each point separately; do not write one long paragraph.\n\n"
        "Use exactly this five-section layout. Replace the angle-bracket text with "
        "the actual topic, term or point from the document. Do not output angle "
        "brackets or the labels 'Point 1' literally.\n\n"
        "## 1. <Actual Topic Title>\n"
        "Write a brief introduction to the topic in 2-3 short sentences.\n\n"
        "## 2. Key Points\n"
        "1. **<Important keyword>:** <short explanation of the first important concept.>\n"
        "2. **<Important keyword>:** <second concept.>\n"
        "3. **<Important keyword>:** <third concept.>\n"
        "4. **<Important keyword>:** <other important information.>\n\n"
        "## 3. Important Definitions\n"
        "- **<Term>:** <simple, clear definition from the document.>\n"
        "- **<Term>:** <another definition.>\n\n"
        "## 4. Important Terms\n"
        "- **<Term>** – <short meaning>\n"
        "- **<Term>** – <short meaning>\n"
        "- **<Term>** – <short meaning>\n\n"
        "## 5. Quick Revision\n"
        "- <short revision point for exam preparation.>\n"
        "- <short revision point.>\n"
        "- <short revision point.>\n\n"
        "Rules:\n"
        "- Never write the whole summary as one continuous paragraph.\n"
        "- Put every numbered point and every bullet on its own line.\n"
        "- Keep each point short, clear and meaningful (usually under 25 words).\n"
        "- Bold important keywords with **double asterisks**.\n"
        "- Keep the original meaning and accuracy; do not invent facts, dates or numbers.\n"
        "- Include all important information from the study material.\n"
        "- Use simple, student-friendly language.\n"
        "- Do not repeat the same point in different sections.\n"
        "- If the document does not clearly define a term, write 'Not explicitly "
        "defined in the document.' instead of inventing a definition.\n"
        "- Use the same language as the study text. The app will translate the "
        "finished summary when another output language is selected.\n"
        "- Return ONLY the Markdown summary: no preamble, conclusion, code fences or "
        "extra sections.\n"
        f"- Target length: about {word_target} words. Minimum: about {min_words} words.\n"
    )


def _clean_structured_summary(text: str) -> str:
    """Preserve Markdown line structure while removing model artefacts."""
    raw = (text or "").replace("\r\n", "\n").replace("\r", "\n").strip()
    raw = re.sub(r"^```(?:markdown|md)?\s*", "", raw, flags=re.IGNORECASE)
    raw = re.sub(r"\s*```$", "", raw).strip()

    lines: list[str] = []
    for raw_line in raw.splitlines():
        line = _SUMMARY_SPACE_RE.sub(" ", raw_line).strip()
        if not line:
            if lines and lines[-1] != "":
                lines.append("")
            continue

        # Models sometimes wrap a heading in bold instead of using '#'. Convert
        # that to a real Markdown heading so the app and PDF share one parser.
        bold_heading = re.match(r"^\*\*(\d+\.\s+.+?)\*\*$", line)
        if bold_heading:
            line = "## " + bold_heading.group(1).strip()
        heading = re.match(r"^#{1,6}\s*(.+)$", line)
        if heading:
            title = heading.group(1).strip().strip("*").strip()
            title = re.sub(r"^[•*-]\s*", "", title)
            line = f"## {title}"

        # Normalise list markers without touching the item text.
        if re.match(r"^[•*]\s+", line):
            line = "- " + re.sub(r"^[•*]\s+", "", line)
        numbered = re.match(r"^(\d+)[)]\s+(.+)$", line)
        if numbered:
            line = f"{numbered.group(1)}. {numbered.group(2)}"
        lines.append(line)

    while lines and lines[0] == "":
        lines.pop(0)
    while lines and lines[-1] == "":
        lines.pop()

    # Drop an explanatory preamble before the first real section heading.
    first_heading = next(
        (index for index, line in enumerate(lines) if line.startswith("## ")),
        None,
    )
    if first_heading is not None and first_heading > 0:
        lines = lines[first_heading:]

    cleaned = "\n".join(lines).strip()
    cleaned = re.sub(r"\n{3,}", "\n\n", cleaned)
    return cleaned


def _summary_is_structured(text: str) -> bool:
    """Require all five numbered sections plus both list styles."""
    headings = {match.group(1) for match in _SUMMARY_HEADING_RE.finditer(text)}
    if not {"1", "2", "3", "4", "5"}.issubset(headings):
        return False
    if not _SUMMARY_NUMBERED_RE.search(text):
        return False
    if not _SUMMARY_BULLET_RE.search(text):
        return False
    return len(text.splitlines()) >= 12


def _quota_error_info(body_text: str) -> dict[str, Any]:
    """Read Google's quota details so users get an accurate retry message."""
    info: dict[str, Any] = {"per_day": False, "retry_after": 0.0, "limit": ""}
    try:
        data = json.loads(body_text)
    except Exception:
        return info
    error = data.get("error") or {}
    for detail in error.get("details") or []:
        if not isinstance(detail, dict):
            continue
        kind = str(detail.get("@type") or "")
        if kind.endswith("QuotaFailure"):
            for violation in detail.get("violations") or []:
                quota_id = str(violation.get("quotaId") or "")
                if "perday" in quota_id.lower():
                    info["per_day"] = True
                if violation.get("quotaValue"):
                    info["limit"] = str(violation.get("quotaValue"))
        elif kind.endswith("RetryInfo"):
            raw = str(detail.get("retryDelay") or "").rstrip("s")
            try:
                info["retry_after"] = float(raw)
            except (TypeError, ValueError):
                pass
    return info


def _extract_json_entries(raw: str) -> list[dict[str, Any]]:
    """Pull a JSON array of objects out of a model response."""
    text = (raw or "").strip()
    text = re.sub(r"^```(?:json)?", "", text).strip()
    text = re.sub(r"```$", "", text).strip()
    start = text.find("[")
    end = text.rfind("]")
    if start == -1 or end == -1 or end <= start:
        return []
    try:
        data = json.loads(text[start : end + 1])
    except Exception:
        return []
    if not isinstance(data, list):
        return []
    return [item for item in data if isinstance(item, dict)]


def _clean_question(question: str) -> str:
    question = normalize_inline(question)
    question = re.sub(r"</?hl>|/?hl>", "", question)
    question = re.sub(r"^\d+[\.\)]\s*", "", question)
    question = re.sub(r"\s+", " ", question).strip().strip('"')
    if question and not question.endswith("?"):
        question = question.rstrip(".") + "?"
    return question


def _valid_question(question: str, answer_span: str) -> bool:
    if not 8 <= len(question) <= 220:
        return False
    if "?" not in question and len(question.split()) < 4:
        return False
    lowered = question.lower()
    if lowered.count("<hl>") or lowered.count("</hl>"):
        return False
    if "generate question" in lowered:
        return False
    # Reject degenerate output that merely echoes the answer.
    if lowered.strip(" ?.") == answer_span.lower().strip(" ?."):
        return False
    return len(question.split()) >= 4


def _clean_summary(text: str) -> str:
    text = normalize_inline(text)
    text = text.replace(" .", ".").replace(" ,", ",")
    text = text.replace("..", ".")
    if text and text[0].islower():
        text = text[0].upper() + text[1:]
    if text and text[-1] not in ".!?।":
        text += "."
    return text
