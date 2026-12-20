"""Tests for Gemini-backed translation inside Translator."""

from __future__ import annotations

import json
import re

from app.services.translator import Translator


def _fake_gemini(prompt: str, **kwargs) -> str:
    ids = re.findall(r"^(\d+)\. ", prompt, flags=re.M)
    return json.dumps({index: f"anuvad-{index}" for index in ids})


def test_translate_text_uses_gemini_first():
    translator = Translator(enabled=True, gemini_generate=_fake_gemini)
    output = translator.translate_text("Photosynthesis is a process.", "mr")
    assert output == "anuvad-1"


def test_translate_result_translates_every_string_in_batches():
    translator = Translator(enabled=True, gemini_generate=_fake_gemini)
    result = {
        "summary": {"text": "Plants make food."},
        "questions": {
            "important": [{"question": "What is photosynthesis?"}],
            "two_mark": [],
            "five_mark": [],
        },
        "mcqs": [{"question": "What absorbs light?", "options": ["Chlorophyll", "Water"]}],
        "definitions": [{"term": "Chlorophyll", "definition": "A green pigment."}],
    }
    translated = translator.translate_result(result, "hi")
    assert translated["document"]["translation_status"] == "completed"
    assert translated["document"]["language_actual"] == "hi"
    assert translated["summary"]["text"] == "anuvad-1"
    assert translated["mcqs"][0]["options"][0] == "anuvad-4"


def test_incomplete_gemini_translation_is_rejected():
    translator = Translator(
        enabled=True, gemini_generate=lambda prompt, **kwargs: '{"1": "only one"}'
    )
    assert translator._gemini_translate_many(["first", "second"], "hi") is None


def test_unparseable_gemini_reply_is_rejected():
    translator = Translator(
        enabled=True, gemini_generate=lambda prompt, **kwargs: "sorry, no json here"
    )
    assert translator._gemini_translate_many(["first"], "hi") is None


def test_translation_prompt_preserves_markdown_structure():
    captured: dict = {}

    def _fake(prompt: str, **kwargs) -> str:
        captured["prompt"] = prompt
        ids = re.findall(r"^(\d+)\. ", prompt, flags=re.M)
        return json.dumps({index: f"anuvad-{index}" for index in ids})

    translator = Translator(enabled=True, gemini_generate=_fake)
    translator.translate_result(
        {
            "summary": {
                "text": "## 1. Topic\n\n## 2. Key Points\n1. **Sunlight:** Plants use it.\n\n"
                        "## 3. Important Definitions\n- **Chlorophyll:** green pigment"
            },
            "questions": {"important": [], "two_mark": [], "five_mark": []},
            "mcqs": [],
            "definitions": [],
        },
        "hi",
    )
    assert "Preserve Markdown structure exactly" in captured["prompt"]
    assert "headings that start with #" in captured["prompt"]
    assert "**bold**" in captured["prompt"]


def test_multiline_summary_translation_keeps_line_breaks():
    translated_markdown = (
        "## 1. प्रकाश संश्लेषण\n\n## 2. मुख्य बिंदु\n1. **सूर्यप्रकाश:** पौधे इसका उपयोग करते हैं।"
    )

    def _fake(prompt: str, **kwargs) -> str:
        ids = re.findall(r"^(\d+)\. ", prompt, flags=re.M)
        return json.dumps({index: translated_markdown if index == "1" else "अनुवाद" for index in ids})

    translator = Translator(enabled=True, gemini_generate=_fake)
    result = translator.translate_result(
        {
            "summary": {"text": "## 1. Photosynthesis\n\n## 2. Key Points\n1. **Sunlight:** Plants use it."},
            "questions": {"important": [], "two_mark": [], "five_mark": []},
            "mcqs": [],
            "definitions": [],
        },
        "hi",
    )
    assert "\n## 2." in result["summary"]["text"]
    assert "**सूर्यप्रकाश:**" in result["summary"]["text"]
