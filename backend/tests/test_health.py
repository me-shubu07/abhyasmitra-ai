"""Health endpoint contract tests."""

from __future__ import annotations


def test_health_reports_required_contract(client):
    response = client.get("/api/v1/health")
    assert response.status_code == 200
    payload = response.get_json()

    assert payload["status"] == "ok"
    assert payload["version"]
    assert payload["storage_mode"] in {"local", "firebase"}
    assert isinstance(payload["firebase_configured"], bool)

    models = payload["models"]
    for key in (
        "summarization_model",
        "question_model",
        "summarization_loaded",
        "question_model_loaded",
        "transformers_available",
    ):
        assert key in models

    assert set(payload["ocr"]) >= {"available", "languages", "message"}
    assert set(payload["translation"]) >= {"provider", "enabled", "message"}
    assert payload["active_jobs"] >= 0
    assert isinstance(payload["warnings"], list)


def test_root_endpoint(client):
    response = client.get("/api/v1/")
    assert response.status_code == 200
    assert response.get_json()["name"] == "AbhyasMitra AI backend"


def test_unknown_route_returns_json_envelope(client):
    response = client.get("/api/v1/unknown")
    assert response.status_code == 404
    payload = response.get_json()
    assert payload["error"]["code"]
    assert payload["error"]["message"]
