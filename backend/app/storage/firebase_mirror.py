"""Optional Firebase Firestore mirror.

The local JSON store is the source of truth. When Firebase credentials are
present the same metadata is mirrored to Firestore so multiple devices can see
their own history through the backend. Any Firebase problem is surfaced as a
warning and falls back to local storage instead of breaking the app.
"""

from __future__ import annotations

import logging
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)


class FirebaseMirror:
    def __init__(self, credentials_path: str, project_id: str, collection: str) -> None:
        self.collection_name = collection
        self.enabled = False
        self.error: str | None = None
        self._client = None

        if not credentials_path:
            self.error = "Firebase is not configured (ABHYAS_FIREBASE_CREDENTIALS is empty)."
            return
        path = Path(credentials_path)
        if not path.is_file():
            self.error = f"Firebase credentials file was not found: {credentials_path}"
            return

        try:
            import firebase_admin
            from firebase_admin import credentials, firestore

            if not firebase_admin._apps:
                options = {"projectId": project_id} if project_id else {}
                cred = credentials.Certificate(str(path))
                firebase_admin.initialize_app(cred, options)
            self._client = firestore.client()
            self.enabled = True
            logger.info("Firebase Firestore mirror enabled for collection %s", collection)
        except Exception as exc:  # pragma: no cover - depends on external SDK
            self.error = f"Firebase could not be initialised: {exc}"
            logger.warning(self.error)
            self._client = None

    @property
    def configured(self) -> bool:
        return self.enabled

    def upsert(self, payload: dict[str, Any]) -> None:
        if not self.enabled or not self._client:
            return
        try:
            self._client.collection(self.collection_name).document(payload["job_id"]).set(
                payload, merge=True
            )
        except Exception as exc:  # pragma: no cover - network dependent
            self.error = f"Firebase write failed: {exc}"
            logger.warning(self.error)

    def delete(self, job_id: str) -> None:
        if not self.enabled or not self._client:
            return
        try:
            self._client.collection(self.collection_name).document(job_id).delete()
        except Exception as exc:  # pragma: no cover - network dependent
            self.error = f"Firebase delete failed: {exc}"
            logger.warning(self.error)

    def list_for_client(self, client_id: str) -> list[dict[str, Any]]:
        if not self.enabled or not self._client or not client_id:
            return []
        try:
            query = self._client.collection(self.collection_name).where(
                "client_id", "==", client_id
            )
            docs = [doc.to_dict() for doc in query.stream()]
            docs.sort(key=lambda item: item.get("created_at") or "", reverse=True)
            return docs[:200]
        except Exception as exc:  # pragma: no cover - network dependent
            self.error = f"Firebase read failed: {exc}"
            logger.warning(self.error)
            return []
