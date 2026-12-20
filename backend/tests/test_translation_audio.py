"""Translation and audio endpoint tests (provider calls are faked)."""

from __future__ import annotations

from conftest import FakeAudio, FakeTranslator, build_app, upload_document, wait_for_job


def _completed_job(client):
    created = upload_document(client).get_json()
    job_id = created["job_id"]
    status = wait_for_job(client, job_id)
    assert status["status"] == "completed", status
    return job_id


def test_translate_completed_result(tmp_path):
    app = build_app(tmp_path, translator=FakeTranslator(True))
    try:
        client = app.test_client()
        job_id = _completed_job(client)

        response = client.post(
            f"/api/v1/jobs/{job_id}/translate", json={"language": "hi"}
        )
        assert response.status_code == 200
        payload = response.get_json()
        assert payload["document"]["language_actual"] == "hi"
        assert payload["document"]["translation_status"] == "completed"
        assert payload["language"] == "hi"
        assert payload["summary"]["text"].startswith("[hi]")

        status = client.get(f"/api/v1/jobs/{job_id}").get_json()
        assert status["language"] == "hi"

        # The translated result is cached.
        cached = client.get(f"/api/v1/jobs/{job_id}/result").get_json()
        assert cached["document"]["language_actual"] == "hi"
    finally:
        app.extensions["abhyas"]["manager"].shutdown(wait=True)


def test_translate_failure_keeps_english_with_warning(tmp_path):
    class FailingTranslator(FakeTranslator):
        def translate_result(self, result, target):
            from app.errors import TranslationError

            raise TranslationError("provider offline", code="TRANSLATION_PROVIDER_ERROR")

    app = build_app(tmp_path, translator=FailingTranslator(True))
    try:
        client = app.test_client()
        job_id = _completed_job(client)
        response = client.post(
            f"/api/v1/jobs/{job_id}/translate", json={"language": "mr"}
        )
        assert response.status_code == 200
        payload = response.get_json()
        assert payload["document"]["language_actual"] == "en"
        assert payload["document"]["translation_status"] == "failed"
        assert any("failed" in warning.lower() for warning in payload["warnings"])
    finally:
        app.extensions["abhyas"]["manager"].shutdown(wait=True)


def test_translate_single_retries_on_rate_limit(monkeypatch):
    from app.services import translator as translator_module

    monkeypatch.setattr(translator_module.time, "sleep", lambda _seconds: None)

    class FlakyTranslator:
        def __init__(self):
            self.calls = 0

        def translate(self, text):
            self.calls += 1
            if self.calls == 1:
                raise RuntimeError("TooManyRequests: 429 rate limit")
            return f"translated {text}"

    flaky = FlakyTranslator()
    result = translator_module._translate_single(flaky, "hello")
    assert result == "translated hello"
    assert flaky.calls == 2


def test_translate_requires_completed_job(client):
    from app.errors import ApiError  # noqa: F401

    response = client.post(
        "/api/v1/jobs/missing/translate", json={"language": "hi"}
    )
    assert response.status_code == 404


def test_translate_validates_language(client):
    response = client.post(
        "/api/v1/jobs/missing/translate", json={"language": "fr"}
    )
    assert response.status_code == 400


def test_audio_from_completed_job(tmp_path):
    app = build_app(tmp_path, audio=FakeAudio())
    try:
        client = app.test_client()
        job_id = _completed_job(client)
        response = client.post(
            "/api/v1/audio", json={"job_id": job_id, "language": "en"}
        )
        assert response.status_code == 200
        assert response.mimetype == "audio/mpeg"
        assert response.data.startswith(b"ID3")
    finally:
        app.extensions["abhyas"]["manager"].shutdown(wait=True)


def test_audio_requires_text_or_job(client):
    response = client.post("/api/v1/audio", json={"language": "en"})
    assert response.status_code == 400
    assert response.get_json()["error"]["code"] == "NO_AUDIO_TEXT"
