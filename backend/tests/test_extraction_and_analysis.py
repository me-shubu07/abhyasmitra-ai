"""Extraction and deterministic study-material tests (no models needed)."""

from __future__ import annotations

import io

import fitz
import pytest
from docx import Document

from app.errors import ExtractionError
from app.services.extractor import Extractor
from app.services.text_analysis import (
    build_mcqs,
    build_quick_revision,
    build_short_notes,
    extract_definitions,
    extract_key_points,
    key_concepts,
    keywords,
    pick_answer_span,
    split_sentences,
    split_questions,
    QuestionDraft,
)
from conftest import SAMPLE_PARAGRAPHS


def _docx_file(tmp_path, paragraphs=SAMPLE_PARAGRAPHS):
    document = Document()
    for paragraph in paragraphs:
        document.add_paragraph(paragraph)
    path = tmp_path / "notes.docx"
    document.save(path)
    return path


def _pdf_file(tmp_path):
    document = fitz.open()
    page = document.new_page()
    text = "\n".join(SAMPLE_PARAGRAPHS[:6])
    page.insert_text((54, 72), text, fontsize=10)
    path = tmp_path / "notes.pdf"
    document.save(path)
    document.close()
    return path


def test_extracts_docx_text(tmp_path):
    extractor = Extractor()
    result = extractor.extract(_docx_file(tmp_path), "docx")
    assert "Photosynthesis" in result.text
    assert result.pages_processed >= 1
    assert result.characters_extracted > 200
    assert not result.ocr_used


def test_extracts_pdf_text(tmp_path):
    extractor = Extractor()
    result = extractor.extract(_pdf_file(tmp_path), "pdf")
    assert "Photosynthesis" in result.text
    assert result.pages_processed == 1
    assert result.characters_extracted > 100


def test_rejects_empty_docx(tmp_path):
    extractor = Extractor()
    path = _docx_file(tmp_path, ["One short line."])
    with pytest.raises(ExtractionError):
        extractor.extract(path, "docx")


def test_image_without_ocr_raises_clear_error(tmp_path):
    from PIL import Image

    image_path = tmp_path / "scan.png"
    Image.new("RGB", (80, 30), "white").save(image_path)
    extractor = Extractor()
    available, _langs, _message = extractor.ocr_status()
    if available:
        pytest.skip("Tesseract OCR is available in this environment")
    with pytest.raises(ExtractionError) as info:
        extractor.extract(image_path, "png")
    assert "OCR" in str(info.value)


def test_sentence_splitting_supports_devanagari():
    text = "प्रकाश संश्लेषण ही प्रक्रिया आहे. वनस्पती अन्न तयार करतात. ही एक चाचणी आहे."
    sentences = split_sentences(text)
    assert len(sentences) >= 2


def test_keywords_and_key_concepts():
    text = " ".join(SAMPLE_PARAGRAPHS)
    word_list = keywords(text)
    assert any("photosynthesis" in word for word in word_list)
    concepts = key_concepts(word_list)
    assert any("Photosynthesis" == concept for concept in concepts)


def test_definitions_are_grounded_in_source():
    text = " ".join(SAMPLE_PARAGRAPHS)
    definitions = extract_definitions(text)
    terms = {item["term"].lower() for item in definitions}
    assert "photosynthesis" in terms
    assert "chlorophyll" in terms
    for definition in definitions:
        assert definition["definition"].endswith(".")


def test_revision_material_is_non_empty():
    text = " ".join(SAMPLE_PARAGRAPHS)
    word_list = keywords(text)
    points = extract_key_points(text, word_list)
    assert len(points) >= 5
    notes = build_short_notes(text, word_list, points)
    assert notes and notes[0]["points"]
    revision = build_quick_revision(points)
    assert revision


def test_answer_span_and_question_split():
    text = " ".join(SAMPLE_PARAGRAPHS)
    word_list = keywords(text)
    sentence = SAMPLE_PARAGRAPHS[4]
    span = pick_answer_span(sentence, word_list)
    assert span and span in sentence

    drafts = [
        QuestionDraft(
            question="What is chlorophyll?",
            answer_span="Chlorophyll",
            answer_sentence=SAMPLE_PARAGRAPHS[1],
            source=SAMPLE_PARAGRAPHS[1],
            marks=2,
            score=0.9,
        ),
        QuestionDraft(
            question="Explain the Calvin cycle.",
            answer_span="Calvin",
            answer_sentence=SAMPLE_PARAGRAPHS[4],
            source=SAMPLE_PARAGRAPHS[4],
            marks=5,
            score=0.8,
        ),
    ]
    split = split_questions(drafts)
    assert split["important"]
    assert all(item["id"] for item in split["important"])

    mcqs = build_mcqs(drafts, word_list, seed="test", limit=5)
    assert mcqs
    assert all(len(item["options"]) == 4 for item in mcqs)


def test_answer_span_extends_modifier_noun():
    word_list = ["chemical", "glucose", "plant", "sugar"]
    sentence = "Glucose is a simple sugar that stores chemical energy for the plant."
    assert pick_answer_span(sentence, word_list) == "chemical energy"


def test_answer_span_extends_capitalised_qualifier():
    word_list = ["dioxide", "carbon", "stomata", "leaves"]
    sentence = "Carbon dioxide enters the leaves through tiny pores called stomata."
    assert pick_answer_span(sentence, word_list) == "Carbon dioxide"


def test_answer_span_is_always_a_whole_word():
    text = " ".join(SAMPLE_PARAGRAPHS)
    word_list = keywords(text)
    for sentence in SAMPLE_PARAGRAPHS:
        span = pick_answer_span(sentence, word_list)
        if span:
            assert span in sentence
            assert sentence[sentence.index(span) - 1 : sentence.index(span)] in {"", " "}


def test_build_mcqs_returns_empty_without_enough_distractors():
    drafts = [
        QuestionDraft(
            question="What is X?",
            answer_span="X",
            answer_sentence="X is a thing.",
            source="X is a thing.",
            marks=2,
            score=0.9,
        )
    ]
    assert build_mcqs(drafts, ["X"], seed="seed") == []
