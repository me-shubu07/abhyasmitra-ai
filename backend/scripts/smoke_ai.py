"""Real-model smoke test for the AbhyasMitra AI backend.

This script loads the actual HuggingFace models (no fakes) and prints a
summary, the answer spans it selects, and the generated questions. It is a
quick way to confirm the AI pipeline works on a machine after installing the
ML dependencies.

Usage (from the backend directory):

    python scripts/smoke_ai.py

The first run downloads the models into ``backend/models`` and can take several
minutes. Later runs reuse the cache and finish in under a minute on CPU.

Environment variables honoured:

* ``ABHYAS_SUMMARIZATION_MODEL`` (default ``sshleifer/distilbart-cnn-12-6``)
* ``ABHYAS_QUESTION_MODEL`` (default ``valhalla/t5-small-qg-hl``)
* ``ABHYAS_MODEL_CACHE`` (default ``<backend>/models``)
"""

from __future__ import annotations

import os
import sys
import time
from pathlib import Path

BACKEND_DIR = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(BACKEND_DIR))

os.environ.setdefault("HF_HOME", os.environ.get("ABHYAS_MODEL_CACHE", str(BACKEND_DIR / "models")))
os.environ.setdefault("TRANSFORMERS_NO_ADVISORY_WARNINGS", "1")

from app.services.model_registry import ModelRegistry  # noqa: E402
from app.services.text_analysis import (  # noqa: E402
    keywords,
    pick_answer_span,
    select_question_sentences,
)

TEXT = (
    "Photosynthesis is the process by which green plants prepare their own food using sunlight. "
    "Chlorophyll is the green pigment present in chloroplasts that absorbs light energy. "
    "Carbon dioxide enters the leaves through tiny pores called stomata. "
    "Water is absorbed by the roots and transported to the leaves through xylem vessels. "
    "The Calvin cycle occurs in the stroma of the chloroplast and fixes carbon dioxide into glucose. "
    "Glucose is a simple sugar that stores chemical energy for the plant. "
    "Oxygen is released as a by-product of photosynthesis and supports respiration. "
    "Respiration is the process by which cells release energy from glucose. "
    "Mitochondria are the organelles where aerobic respiration takes place."
)


def main() -> int:
    registry = ModelRegistry(
        os.environ.get("ABHYAS_SUMMARIZATION_MODEL", "sshleifer/distilbart-cnn-12-6"),
        os.environ.get("ABHYAS_QUESTION_MODEL", "valhalla/t5-small-qg-hl"),
    )

    started = time.time()
    print("Summarising (first run downloads the model) ...", flush=True)
    summary = registry.summarize(TEXT, "short")
    print(f"\nSUMMARY ({time.time() - started:.1f}s):\n{summary}\n")

    keyword_list = keywords(TEXT, 20)
    sentences = select_question_sentences(TEXT, keyword_list, 8)
    spans = {sentence: pick_answer_span(sentence, keyword_list) for sentence in sentences}
    for sentence, span in spans.items():
        print(f"SPAN: {span!r} <- {sentence}")

    started = time.time()
    questions = registry.generate_questions(sentences, spans, limit=6)
    print(f"\nQUESTIONS ({time.time() - started:.1f}s):")
    for item in questions:
        print(f"  Q: {item['question']}")
        print(f"     answer: {item['answer_span']}")

    if not summary.strip():
        print("\nFAILED: empty summary", file=sys.stderr)
        return 1
    if not questions:
        print("\nFAILED: no questions generated", file=sys.stderr)
        return 1
    print("\nOK: real models produced a summary and questions.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
