"""The end-to-end document processing pipeline."""

from __future__ import annotations

import logging
import re
from pathlib import Path
from typing import Any

from ..errors import (
    ApiError,
    ExtractionError,
    ModelUnavailableError,
    ProcessingError,
    TranslationError,
    ValidationError,
)
from ..job_models import Job
from ..storage import JobStore
from ..utils import clean_text, truncate, truncate_multiline, utc_now_iso
from .audio import AudioService
from .extractor import Extractor
from .model_registry import ModelRegistry
from .text_analysis import (
    QuestionDraft,
    assign_marks,
    build_mcqs,
    build_quick_revision,
    build_short_notes,
    extract_definitions,
    extract_key_points,
    key_concepts,
    keywords,
    pick_answer_span,
    require_text,
    select_question_sentences,
    split_questions,
)
from .translator import Translator

logger = logging.getLogger(__name__)

_DEVANAGARI = re.compile(r"[\u0900-\u097F]")


class _Cancelled(Exception):
    pass


class Pipeline:
    def __init__(
        self,
        *,
        store: JobStore,
        extractor: Extractor,
        registry: ModelRegistry,
        translator: Translator,
        audio: AudioService,
        upload_dir: Path,
        keep_uploads: bool = False,
    ) -> None:
        self.store = store
        self.extractor = extractor
        self.registry = registry
        self.translator = translator
        self.audio = audio
        self.upload_dir = Path(upload_dir)
        self.keep_uploads = keep_uploads

    def process(self, job_id: str) -> None:
        job = self.store.get(job_id)
        if job is None:
            return
        upload_path = self.upload_dir / job.stored_filename
        warnings = list(job.warnings)
        try:
            self._check_cancelled(job_id)
            self.store.update(
                job_id,
                status="processing",
                progress=4,
                current_stage="extracting",
                error=None,
                error_code=None,
                warnings=warnings,
            )

            extraction = self.extractor.extract(upload_path, job.file_type)
            warnings.extend(extraction.warnings)
            text = clean_text(extraction.text)
            require_text(text)

            if _DEVANAGARI.search(text):
                devanagari_chars = len(_DEVANAGARI.findall(text))
                if devanagari_chars / max(1, len(text)) > 0.15:
                    warnings.append(
                        "A large part of this document is in Devanagari script. The "
                        "English summarisation model may be less accurate; review the "
                        "generated material carefully."
                    )

            if extraction.ocr_used:
                ocr_stage = True
            else:
                ocr_stage = False
            if ocr_stage:
                self.store.update(
                    job_id,
                    progress=18,
                    current_stage="ocr",
                    ocr_used=True,
                    warnings=warnings,
                )
            self.store.update(
                job_id,
                progress=24,
                current_stage="preprocessing",
                pages_processed=extraction.pages_processed,
                characters_extracted=len(text),
                ocr_used=extraction.ocr_used,
                warnings=warnings,
            )
            self._check_cancelled(job_id)

            keyword_list = keywords(text, limit=24)
            concepts = key_concepts(keyword_list, limit=8)

            self.store.update(job_id, progress=32, current_stage="summarizing")
            summary_text = self.registry.summarize(text, job.summary_length)
            summary_text = clean_text(summary_text)
            if not summary_text:
                raise ModelUnavailableError(
                    "The summarisation model returned an empty summary."
                )
            self._check_cancelled(job_id)

            drafts: list[QuestionDraft] = []
            needs_questions = job.generate_questions or job.generate_mcqs
            if needs_questions:
                self.store.update(job_id, progress=52, current_stage="questions")
                sentences = select_question_sentences(text, keyword_list, limit=16)
                answer_map = {sentence: pick_answer_span(sentence, keyword_list) for sentence in sentences}
                generated = self.registry.generate_questions(
                    sentences,
                    answer_map,
                    limit=14,
                )
                for index, item in enumerate(generated):
                    draft = QuestionDraft(
                        question=item["question"],
                        answer_span=item["answer_span"],
                        answer_sentence=item["source"],
                        source=item["source"],
                        marks=assign_marks(item["source"], index, keyword_list),
                        score=max(0.2, 1.0 - index * 0.04),
                    )
                    drafts.append(draft)
                if not drafts:
                    raise ModelUnavailableError(
                        "The question-generation model could not create questions from "
                        "this document. Try a document with clearer explanatory sentences.",
                        details="T5 returned no valid questions for the selected sentences.",
                    )
                if not job.generate_questions:
                    logger.info("Questions generated only to build MCQs; hiding question lists")
            self._check_cancelled(job_id)

            question_lists = (
                split_questions(drafts)
                if job.generate_questions
                else {"important": [], "two_mark": [], "five_mark": []}
            )

            mcqs: list[dict[str, Any]] = []
            if job.generate_mcqs:
                self.store.update(job_id, progress=68, current_stage="mcqs")
                mcqs = build_mcqs(drafts, keyword_list, seed=job_id, limit=10)
                if not mcqs:
                    warnings.append(
                        "MCQs could not be created because the document did not contain "
                        "enough distinct terms. Questions and revision material are still "
                        "available."
                    )
            self._check_cancelled(job_id)

            self.store.update(job_id, progress=80, current_stage="revision")
            definitions = extract_definitions(text, keyword_list)
            key_point_list = extract_key_points(text, keyword_list, limit=12)
            short_notes = build_short_notes(text, keyword_list, key_point_list)
            quick_revision = build_quick_revision(key_point_list)

            if not definitions:
                warnings.append(
                    "No explicit definition sentences were found in this document, so the "
                    "Definitions section is empty."
                )

            result: dict[str, Any] = {
                "job_id": job_id,
                "status": "completed",
                "document": {
                    "id": job_id,
                    "filename": job.document_name,
                    "file_type": job.file_type,
                    "size_bytes": job.size_bytes,
                    "pages_processed": extraction.pages_processed,
                    "characters_extracted": len(text),
                    "ocr_used": extraction.ocr_used,
                    "language_requested": job.language_requested,
                    "language_actual": "en",
                    "translation_status": "not_requested",
                    "warnings": list(warnings),
                },
                "summary": {
                    "text": truncate_multiline(summary_text, 6000),
                    "key_concepts": concepts,
                },
                "questions": question_lists,
                "mcqs": mcqs,
                "definitions": definitions,
                "key_points": key_point_list,
                "short_notes": short_notes,
                "quick_revision": quick_revision,
                "language": job.language_requested,
                "warnings": list(warnings),
                "created_at": job.created_at,
                "completed_at": None,
            }

            if job.language_requested in {"hi", "mr"}:
                self.store.update(job_id, progress=90, current_stage="translating")
                try:
                    result = self.translator.translate_result(result, job.language_requested)
                    result["warnings"] = list(warnings)
                    result["document"]["warnings"] = list(warnings)
                except TranslationError as exc:
                    logger.warning("Translation failed for %s: %s", job_id, exc.message)
                    warnings.append(
                        f"Translation to {job.language_requested} failed, so the study "
                        f"material is in English. {exc.message}"
                    )
                    result["document"]["language_actual"] = "en"
                    result["document"]["translation_status"] = "failed"
                    result["language"] = job.language_requested
                    result["warnings"] = list(warnings)
                    result["document"]["warnings"] = list(warnings)

            self._check_cancelled(job_id)
            self.store.update(job_id, progress=96, current_stage="finalizing")
            result["warnings"] = list(warnings)
            result["document"]["warnings"] = list(warnings)
            result["completed_at"] = utc_now_iso()
            result["document"]["language_actual"] = result["document"].get(
                "language_actual", "en"
            )

            if self.store.cancel_requested(job_id):
                raise _Cancelled()

            self.store.update(
                job_id,
                status="completed",
                progress=100,
                current_stage="finalizing",
                warnings=warnings,
                language_actual=result["document"]["language_actual"],
                translation_status=result["document"]["translation_status"],
                result=result,
                completed_at=result["completed_at"],
            )
            logger.info("Job %s completed", job_id)
        except _Cancelled:
            logger.info("Job %s cancelled", job_id)
            try:
                self.store.update(
                    job_id,
                    status="cancelled",
                    current_stage="cancelled",
                    completed_at=utc_now_iso(),
                    warnings=warnings,
                    result=None,
                )
            except Exception:
                pass
        except ApiError as exc:
            logger.warning("Job %s failed: %s", job_id, exc.message)
            self._fail(job_id, exc.message, exc.code, warnings, details=exc.details)
        except Exception as exc:  # pragma: no cover - defensive
            logger.exception("Unexpected failure in job %s", job_id)
            self._fail(
                job_id,
                "The backend could not finish processing this document. Check the "
                "backend logs for details and try again.",
                "INTERNAL_ERROR",
                warnings,
                details=str(exc),
            )
        finally:
            if not self.keep_uploads:
                try:
                    upload_path.unlink(missing_ok=True)
                except OSError:
                    logger.warning("Could not remove upload %s", upload_path)

    # ------------------------------------------------------------------ utils
    def _check_cancelled(self, job_id: str) -> None:
        if self.store.cancel_requested(job_id):
            raise _Cancelled()

    def _fail(
        self,
        job_id: str,
        message: str,
        code: str | None,
        warnings: list[str],
        *,
        details: str | None = None,
    ) -> None:
        suffix = f" ({details})" if details else ""
        try:
            self.store.update(
                job_id,
                status="failed",
                progress=100,
                current_stage="failed",
                error=message + suffix,
                error_code=code or "PROCESSING_FAILED",
                completed_at=utc_now_iso(),
                warnings=warnings,
                result=None,
            )
        except Exception:
            logger.exception("Could not mark job %s as failed", job_id)
