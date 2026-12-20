"""Tests for the Gemini AI provider inside ModelRegistry.

The local HuggingFace BART/T5 implementation stays untouched and remains the
fallback; these tests cover the new Gemini code path (provider: "gemini").
"""

from __future__ import annotations

import json

import pytest

from app.errors import ModelUnavailableError
from app.services.model_registry import ModelRegistry


class FakeGeminiResponse:
    def __init__(self, status_code: int, payload: dict | None = None, text: str = "") -> None:
        self.status_code = status_code
        self._payload = payload
        self.text = text

    def json(self):
        if self._payload is None:
            raise ValueError("invalid json body")
        return self._payload


def make_gemini_registry(monkeypatch, *, key: str = "test-gemini-key") -> ModelRegistry:
    return ModelRegistry(
        "local-summarizer",
        "local-question-generator",
        ai_provider="gemini",
        gemini_api_key=key,
        gemini_model="gemini-3.5-flash",
        gemini_fallbacks="gemini-3.6-flash,gemini-flash-latest",
    )


STRUCTURED_SUMMARY = """## 1. Photosynthesis
Plants make their own food using sunlight.

## 2. Key Points
1. **Sunlight:** Plants use sunlight as an energy source.
2. **Chlorophyll:** It absorbs light inside the chloroplast.
3. **Water:** Water is taken up by the roots.
4. **Oxygen:** Oxygen is released during the process.

## 3. Important Definitions
- **Photosynthesis:** The process by which plants prepare food.
- **Chlorophyll:** The green pigment that absorbs light.

## 4. Important Terms
- **Chloroplast** – the part of the cell where photosynthesis happens
- **Stomata** – tiny pores used for gas exchange

## 5. Quick Revision
- Plants need sunlight, water and carbon dioxide.
- Oxygen is released as a by-product.
"""


def _candidate_response(text: str, finish_reason: str | None = "STOP") -> FakeGeminiResponse:
    candidate = {"content": {"parts": [{"text": text}]}}
    if finish_reason:
        candidate["finishReason"] = finish_reason
    return FakeGeminiResponse(200, payload={"candidates": [candidate]})


def test_gemini_provider_reports_status(monkeypatch):
    registry = make_gemini_registry(monkeypatch)
    assert registry.ai_provider == "gemini"
    assert registry.gemini_configured() is True
    assert registry.gemini_model == "gemini-3.5-flash"
    assert registry.gemini_fallbacks == ["gemini-3.6-flash", "gemini-flash-latest"]
    assert registry.health()["ai_provider"] == "gemini"


def test_gemini_missing_key_raises(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "")
    registry = make_gemini_registry(monkeypatch, key="")
    assert registry.gemini_configured() is False
    with pytest.raises(ModelUnavailableError) as excinfo:
        registry.summarize_via_gemini("Photosynthesis is the process by which plants make food.")
    assert excinfo.value.code == "GEMINI_KEY_MISSING"


def test_gemini_disables_thinking_and_caps_tokens(monkeypatch):
    """The truncation bug: thinking must be disabled and a real budget sent."""
    registry = make_gemini_registry(monkeypatch)
    captured: dict = {}

    def _capture(url, headers=None, json=None, timeout=None):
        captured.update(json)
        captured["_headers"] = headers
        return _candidate_response(STRUCTURED_SUMMARY)

    monkeypatch.setattr("requests.post", _capture)
    registry.summarize_via_gemini("Plants use sunlight to prepare food.", length="medium")

    generation = captured["generationConfig"]
    assert generation["thinkingConfig"] == {"thinkingBudget": 0}
    assert generation["maxOutputTokens"] >= 1024
    # AQ. authorization keys only work through the header, not ?key=.
    assert captured["_headers"]["x-goog-api-key"] == "test-gemini-key"


def test_gemini_falls_back_when_primary_is_overloaded(monkeypatch):
    """503 on the primary model must fall through to the next model."""
    registry = make_gemini_registry(monkeypatch)
    calls: list[str] = []

    def _post(url, headers=None, json=None, timeout=None):
        if "gemini-3.5-flash" in url:
            calls.append("3.5")
            return FakeGeminiResponse(503, text="high demand")
        calls.append("fallback")
        return _candidate_response(STRUCTURED_SUMMARY)

    monkeypatch.setattr("requests.post", _post)
    summary = registry.summarize_via_gemini("Plants make food using sunlight.", length="short")
    assert summary.strip()
    assert calls[0] == "3.5"
    assert "fallback" in calls


def test_gemini_network_failure_raises(monkeypatch):
    registry = make_gemini_registry(monkeypatch)

    def _boom(*args, **kwargs):
        raise ConnectionError("Gemini unreachable")

    monkeypatch.setattr("requests.post", _boom)
    with pytest.raises(ModelUnavailableError) as excinfo:
        registry.summarize_via_gemini("Photosynthesis is the process by which plants make food.")
    assert excinfo.value.code == "GEMINI_NETWORK_ERROR"


def test_gemini_daily_quota_exceeded_raises(monkeypatch):
    registry = make_gemini_registry(monkeypatch)

    daily_quota = json.dumps(
        {
            "error": {
                "code": 429,
                "status": "RESOURCE_EXHAUSTED",
                "details": [
                    {
                        "@type": "type.googleapis.com/google.rpc.QuotaFailure",
                        "violations": [
                            {
                                "quotaId": "GenerateRequestsPerDayPerProjectPerModel-FreeTier",
                                "quotaValue": "20",
                            }
                        ],
                    },
                    {
                        "@type": "type.googleapis.com/google.rpc.RetryInfo",
                        "retryDelay": "16000s",
                    },
                ],
            }
        }
    )

    def _quota(*args, **kwargs):
        return FakeGeminiResponse(429, text=daily_quota)

    monkeypatch.setattr("requests.post", _quota)
    with pytest.raises(ModelUnavailableError) as excinfo:
        registry.summarize_via_gemini("Photosynthesis is the process by which plants make food.")
    assert excinfo.value.code == "GEMINI_QUOTA_EXCEEDED"
    assert "20" in excinfo.value.message


def test_gemini_per_minute_limit_is_retried(monkeypatch):
    registry = make_gemini_registry(monkeypatch)
    rl = json.dumps(
        {
            "error": {
                "code": 429,
                "status": "RESOURCE_EXHAUSTED",
                "details": [
                    {
                        "@type": "type.googleapis.com/google.rpc.QuotaFailure",
                        "violations": [
                            {
                                "quotaId": "GenerateRequestsPerMinutePerProjectPerModel-FreeTier",
                                "quotaValue": "10",
                            }
                        ],
                    },
                    {
                        "@type": "type.googleapis.com/google.rpc.RetryInfo",
                        "retryDelay": "2s",
                    },
                ],
            }
        }
    )
    calls = {"count": 0}

    def _post(*args, **kwargs):
        calls["count"] += 1
        if calls["count"] == 1:
            return FakeGeminiResponse(429, text=rl)
        return _candidate_response(STRUCTURED_SUMMARY)

    monkeypatch.setattr("requests.post", _post)
    monkeypatch.setattr("time.sleep", lambda *_: None)
    summary = registry.summarize_via_gemini("Plants make food using sunlight.", length="short")
    assert summary.strip()
    assert calls["count"] >= 2


def test_gemini_response_cache_avoids_extra_calls(monkeypatch):
    registry = make_gemini_registry(monkeypatch)
    calls = {"count": 0}

    def _post(*args, **kwargs):
        calls["count"] += 1
        return _candidate_response(STRUCTURED_SUMMARY)

    monkeypatch.setattr("requests.post", _post)
    registry.summarize_via_gemini("Plants make food using sunlight.", length="short")
    registry.summarize_via_gemini("Plants make food using sunlight.", length="short")
    assert calls["count"] == 1


def test_gemini_invalid_response_raises(monkeypatch):
    registry = make_gemini_registry(monkeypatch)

    def _bad(*args, **kwargs):
        return FakeGeminiResponse(200, payload=None)

    monkeypatch.setattr("requests.post", _bad)
    with pytest.raises(ModelUnavailableError) as excinfo:
        registry.summarize_via_gemini("Photosynthesis is the process by which plants make food.")
    assert excinfo.value.code == "GEMINI_INVALID_RESPONSE"


def test_gemini_empty_response_raises(monkeypatch):
    registry = make_gemini_registry(monkeypatch)

    def _empty(*args, **kwargs):
        return FakeGeminiResponse(200, payload={"candidates": [{"content": {"parts": [{"text": "   "}]}}]})

    monkeypatch.setattr("requests.post", _empty)
    with pytest.raises(ModelUnavailableError) as excinfo:
        registry.summarize_via_gemini("Photosynthesis is the process by which plants make food.")
    assert excinfo.value.code == "GEMINI_EMPTY_RESPONSE"


def test_gemini_summarize_returns_structured_markdown(monkeypatch):
    registry = make_gemini_registry(monkeypatch)
    monkeypatch.setattr(
        "requests.post",
        lambda *args, **kwargs: _candidate_response("  " + STRUCTURED_SUMMARY + "  "),
    )
    summary = registry.summarize_via_gemini(
        "Plants use sunlight to make food through photosynthesis.",
        length="short",
    )
    assert summary.startswith("## 1.")
    for section in ("## 2. Key Points", "## 3. Important Definitions",
                    "## 4. Important Terms", "## 5. Quick Revision"):
        assert section in summary
    assert "\n1. **Sunlight:**" in summary
    assert "\n- **Photosynthesis:**" in summary
    # Points stay on separate lines instead of collapsing into one paragraph.
    assert len(summary.splitlines()) >= 12


def test_gemini_summary_prompt_requests_five_pointwise_sections(monkeypatch):
    registry = make_gemini_registry(monkeypatch)
    captured: dict = {}

    def _capture(url, headers=None, json=None, timeout=None):
        captured.update(json)
        return _candidate_response(STRUCTURED_SUMMARY)

    monkeypatch.setattr("requests.post", _capture)
    registry.summarize_via_gemini(
        "Plants use sunlight to make food through photosynthesis.",
        length="medium",
    )

    prompt = captured["contents"][0]["parts"][0]["text"]
    assert "## 1." in prompt
    assert "Key Points" in prompt
    assert "Important Definitions" in prompt
    assert "Important Terms" in prompt
    assert "Quick Revision" in prompt
    assert "Never write the whole summary as one continuous paragraph" in prompt


def test_gemini_repairs_unstructured_summary_once(monkeypatch):
    registry = make_gemini_registry(monkeypatch)
    calls = {"count": 0}

    def _post(*args, **kwargs):
        calls["count"] += 1
        if calls["count"] == 1:
            return _candidate_response("Plants use sunlight to make food in one long paragraph.")
        return _candidate_response(STRUCTURED_SUMMARY)

    monkeypatch.setattr("requests.post", _post)
    summary = registry.summarize_via_gemini(
        "Plants use sunlight to make food through photosynthesis.",
        length="short",
    )
    assert calls["count"] == 2
    assert summary.startswith("## 1.")


def test_gemini_invalid_structure_after_repair_raises(monkeypatch):
    registry = make_gemini_registry(monkeypatch)
    monkeypatch.setattr(
        "requests.post",
        lambda *args, **kwargs: _candidate_response(
            "Plants use sunlight to make food in one long paragraph."
        ),
    )
    with pytest.raises(ModelUnavailableError) as excinfo:
        registry.summarize_via_gemini(
            "Plants use sunlight to make food through photosynthesis.",
            length="short",
        )
    assert excinfo.value.code == "GEMINI_INVALID_FORMAT"


def test_gemini_batches_questions_in_one_request(monkeypatch):
    """One batched call, not one call per sentence (free-tier rate limits)."""
    registry = make_gemini_registry(monkeypatch)
    calls: list[int] = []

    def _post(url, headers=None, json=None, timeout=None):
        calls.append(1)
        body = json_array = [
            {"id": 1, "question": "What is photosynthesis?"},
            {"id": 2, "question": "What does chlorophyll absorb?"},
        ]
        return _candidate_response(__import__("json").dumps(json_array))

    monkeypatch.setattr("requests.post", _post)
    sentences = [
        "Photosynthesis is the process by which green plants prepare their own food.",
        "Chlorophyll absorbs light energy inside the chloroplast.",
    ]
    answer_spans = {"Photosynthesis is the process by which green plants prepare their own food.": "Photosynthesis"}
    # second answer span omitted on purpose -> only one fact is sent
    questions = registry.generate_questions_via_gemini(sentences, answer_spans, limit=5)
    assert len(calls) == 1
    assert len(questions) == 1
    assert questions[0]["question"].endswith("?")
    assert questions[0]["answer_span"] == "Photosynthesis"


def test_gemini_question_fallback_when_reply_is_not_json(monkeypatch):
    registry = make_gemini_registry(monkeypatch)
    monkeypatch.setattr(
        "requests.post",
        lambda *args, **kwargs: _candidate_response("Here are your questions: none, sorry."),
    )
    sentence = "Photosynthesis is the process by which green plants prepare their own food."
    questions = registry.generate_questions_via_gemini(
        [sentence], {sentence: "Photosynthesis"}, limit=3
    )
    assert len(questions) == 1
    assert questions[0]["answer_span"] == "Photosynthesis"
    assert questions[0]["question"].endswith("?")
