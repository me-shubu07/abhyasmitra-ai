"""Shared pytest fixtures.

The real models are never downloaded during tests. A deterministic registry
stands in for the HuggingFace pipelines so the HTTP and pipeline wiring can be
tested quickly and offline.
"""

from __future__ import annotations

import copy
import io
import time
from pathlib import Path

import pytest
from docx import Document

from app import create_app


SAMPLE_PARAGRAPHS = [
    "Photosynthesis is the process by which green plants prepare their own food using sunlight.",
    "Chlorophyll is the green pigment present in chloroplasts that absorbs light energy.",
    "Carbon dioxide enters the leaves through tiny pores called stomata.",
    "Water is absorbed by the roots and transported to the leaves through xylem vessels.",
    "The Calvin cycle occurs in the stroma of the chloroplast and fixes carbon dioxide into glucose.",
    "Glucose is a simple sugar that stores chemical energy for the plant.",
    "Oxygen is released as a by-product of photosynthesis and supports respiration.",
    "Respiration is the process by which cells release energy from glucose.",
    "Mitochondria are the organelles where aerobic respiration takes place.",
    "Stomata are small openings on the leaf surface that regulate gas exchange.",
    "Xylem is the tissue that carries water upward from the roots to the stem and leaves.",
    "Phloem is the tissue that transports glucose and other nutrients throughout the plant.",
]


class FakeRegistry:
    """Deterministic stand-in for the HuggingFace models (tests only)."""

    summarization_model = "test-summarizer"
    question_model = "test-question-generator"

    def __init__(self) -> None:
        self.summarize_calls = 0

    def transformers_available(self) -> bool:
        return True

    def health(self) -> dict:
        return {
            "summarization_model": self.summarization_model,
            "question_model": self.question_model,
            "summarization_loaded": True,
            "question_model_loaded": True,
            "transformers_available": True,
        }

    @property
    def summarizer_loaded(self) -> bool:
        return True

    @property
    def question_model_loaded(self) -> bool:
        return True

    def summarize(self, text: str, length: str = "medium") -> str:
        self.summarize_calls += 1
        return (
            "Photosynthesis is how plants convert light energy into chemical energy. "
            "Chlorophyll absorbs light, carbon dioxide is fixed in the Calvin cycle, "
            "and oxygen is released. Respiration releases energy from glucose."
        )

    def generate_questions(self, sentences, answer_spans, *, limit: int = 12):
        generated = []
        for sentence in sentences[:limit]:
            span = answer_spans.get(sentence, "")
            if not span:
                continue
            generated.append(
                {
                    "question": f"What is the role of {span} in this process?",
                    "answer_span": span,
                    "source": sentence,
                }
            )
        return generated


class SlowRegistry(FakeRegistry):
    def __init__(self, gate) -> None:
        super().__init__()
        self.gate = gate

    def summarize(self, text: str, length: str = "medium") -> str:
        self.gate.wait(timeout=10)
        return super().summarize(text, length)


class FakeTranslator:
    def __init__(self, enabled: bool = True) -> None:
        self.enabled = enabled

    def status(self) -> dict:
        return {
            "provider": "test-translator",
            "enabled": self.enabled,
            "message": None if self.enabled else "Translation is disabled.",
        }

    def translate_text(self, text: str, target: str) -> str:
        return f"[{target}] {text}"

    def translate_result(self, result: dict, target: str):
        translated = copy.deepcopy(result)
        translated["summary"]["text"] = f"[{target}] {translated['summary']['text']}"
        document = translated.setdefault("document", {})
        document["language_actual"] = target
        document["translation_status"] = "completed"
        translated["language"] = target
        return translated


class FakeAudio:
    def status(self) -> dict:
        return {"enabled": True, "message": None}

    def generate(self, text: str, language: str) -> bytes:
        return b"ID3\x03\x00\x00\x00\x00\x00\x00" + text.encode("utf-8")[:64]


def make_docx_bytes(paragraphs: list[str] | None = None) -> io.BytesIO:
    paragraphs = paragraphs or SAMPLE_PARAGRAPHS
    document = Document()
    for paragraph in paragraphs:
        document.add_paragraph(paragraph)
    buffer = io.BytesIO()
    document.save(buffer)
    buffer.seek(0)
    return buffer


def build_app(tmp_path: Path, *, registry=None, translator=None, audio=None):
    overrides = {
        "TESTING": True,
        "DATA_DIR": tmp_path,
        "UPLOAD_DIR": tmp_path / "uploads",
        "JOBS_DIR": tmp_path / "jobs",
        "AUDIO_DIR": tmp_path / "audio",
        "TRANSLATION_ENABLED": True,
    }
    services = {"registry": registry or FakeRegistry()}
    if translator is not None:
        services["translator"] = translator
    if audio is not None:
        services["audio"] = audio
    app = create_app(overrides, service_overrides=services)
    return app


@pytest.fixture
def app(tmp_path):
    application = build_app(tmp_path)
    yield application
    application.extensions["abhyas"]["manager"].shutdown(wait=True)


@pytest.fixture
def client(app):
    return app.test_client()


def upload_document(client, *, language="en", summary_length="medium", name="biology.docx"):
    payload = {
        "file": (make_docx_bytes(), name),
        "language": language,
        "summary_length": summary_length,
        "generate_questions": "true",
        "generate_mcqs": "true",
        "client_id": "test-client",
    }
    return client.post(
        "/api/v1/jobs", data=payload, content_type="multipart/form-data"
    )


def wait_for_job(client, job_id, timeout=15.0):
    deadline = time.monotonic() + timeout
    payload = None
    while time.monotonic() < deadline:
        response = client.get(f"/api/v1/jobs/{job_id}")
        assert response.status_code == 200
        payload = response.get_json()
        if payload["status"] in {"completed", "failed", "cancelled"}:
            return payload
        time.sleep(0.05)
    raise AssertionError(f"Job did not finish in time: {payload}")
