"""Upload validation and job lifecycle tests."""

from __future__ import annotations

import io

from conftest import make_docx_bytes, upload_document, wait_for_job


def test_rejects_missing_file(client):
    response = client.post(
        "/api/v1/jobs",
        data={"client_id": "c1", "language": "en"},
        content_type="multipart/form-data",
    )
    assert response.status_code == 400
    assert response.get_json()["error"]["code"] == "NO_FILE"


def test_rejects_unsupported_file_type(client):
    response = client.post(
        "/api/v1/jobs",
        data={
            "file": (io.BytesIO(b"hello"), "notes.txt"),
            "client_id": "c1",
            "language": "en",
        },
        content_type="multipart/form-data",
    )
    assert response.status_code == 400
    assert response.get_json()["error"]["code"] == "UNSUPPORTED_FILE_TYPE"


def test_rejects_missing_client_id(client):
    response = client.post(
        "/api/v1/jobs",
        data={
            "file": (make_docx_bytes(), "biology.docx"),
            "language": "en",
        },
        content_type="multipart/form-data",
    )
    assert response.status_code == 400
    assert response.get_json()["error"]["code"] == "MISSING_CLIENT_ID"


def test_rejects_unknown_language(client):
    response = client.post(
        "/api/v1/jobs",
        data={
            "file": (make_docx_bytes(), "biology.docx"),
            "client_id": "c1",
            "language": "fr",
        },
        content_type="multipart/form-data",
    )
    assert response.status_code == 400
    assert response.get_json()["error"]["code"] == "UNSUPPORTED_LANGUAGE"


def test_full_job_lifecycle(client):
    response = upload_document(client)
    assert response.status_code == 202, response.get_json()
    created = response.get_json()
    job_id = created["job_id"]
    assert created["status"] == "queued"

    status = wait_for_job(client, job_id)
    assert status["status"] == "completed", status
    assert status["progress"] == 100
    assert status["document_name"] == "biology.docx"

    result_response = client.get(f"/api/v1/jobs/{job_id}/result")
    assert result_response.status_code == 200
    result = result_response.get_json()

    assert result["job_id"] == job_id
    assert result["summary"]["text"]
    assert isinstance(result["summary"]["key_concepts"], list)
    assert result["document"]["filename"] == "biology.docx"
    assert result["document"]["pages_processed"] >= 1
    assert result["document"]["translation_status"] == "not_requested"

    questions = result["questions"]
    assert questions["important"], result
    assert isinstance(questions["two_mark"], list)
    assert isinstance(questions["five_mark"], list)
    for question in questions["important"]:
        assert question["question"].endswith("?")
        assert question["answer"]
        assert question["marks"] in {2, 5}

    assert result["mcqs"], "expected practice MCQs"
    for mcq in result["mcqs"]:
        assert len(mcq["options"]) == 4
        assert 0 <= mcq["correct_index"] < 4
        assert mcq["options"][mcq["correct_index"]] == mcq["answer"]
        assert mcq["explanation"]

    assert result["definitions"], "definition sentences should be extracted"
    assert result["key_points"]
    assert result["short_notes"]
    assert result["quick_revision"]

    history = client.get("/api/v1/history?client_id=test-client").get_json()
    assert any(job["job_id"] == job_id for job in history["jobs"])

    delete = client.delete(f"/api/v1/history/{job_id}?client_id=test-client")
    assert delete.status_code == 200
    assert client.get(f"/api/v1/jobs/{job_id}").status_code == 404


def test_result_is_conflict_before_completion(client, app):
    from app.storage import JobStore
    from app.job_models import Job

    store: JobStore = app.extensions["abhyas"]["store"]
    store.create(Job(job_id="pending", client_id="c", status="processing"))
    response = client.get("/api/v1/jobs/pending/result")
    assert response.status_code == 409
    assert response.get_json()["error"]["code"] == "RESULT_NOT_READY"


def test_cancel_job(client, app):
    import threading

    from conftest import SlowRegistry, build_app

    gate = threading.Event()
    app2 = build_app(client.application.config["DATA_DIR"], registry=SlowRegistry(gate))
    try:
        test_client = app2.test_client()
        created = upload_document(test_client).get_json()
        job_id = created["job_id"]

        # Wait until the pipeline is inside the summarisation stage.
        for _ in range(200):
            status = test_client.get(f"/api/v1/jobs/{job_id}").get_json()
            if status["status"] == "cancelled" or status["current_stage"] == "summarizing":
                break
            threading.Event().wait(0.01)

        cancel = test_client.post(f"/api/v1/jobs/{job_id}/cancel")
        assert cancel.status_code == 200
        assert cancel.get_json()["status"] == "cancelled"
    finally:
        gate.set()
        app2.extensions["abhyas"]["manager"].shutdown(wait=True)


def test_job_not_found(client):
    assert client.get("/api/v1/jobs/missing").status_code == 404
    assert client.get("/api/v1/jobs/missing/result").status_code == 404
    assert client.post("/api/v1/jobs/missing/cancel").status_code == 404


def test_history_requires_client_id(client):
    response = client.get("/api/v1/history")
    assert response.status_code == 400
    assert response.get_json()["error"]["code"] == "MISSING_CLIENT_ID"
