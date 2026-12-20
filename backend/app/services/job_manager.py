"""Background job execution."""

from __future__ import annotations

import logging
from concurrent.futures import ThreadPoolExecutor
from threading import Lock

from .pipeline import Pipeline

logger = logging.getLogger(__name__)


class JobManager:
    def __init__(self, pipeline: Pipeline, *, workers: int = 2) -> None:
        self.pipeline = pipeline
        self._executor = ThreadPoolExecutor(
            max_workers=max(1, workers), thread_name_prefix="abhyas-job"
        )
        self._lock = Lock()
        self._shutdown = False

    def submit(self, job_id: str) -> None:
        with self._lock:
            if self._shutdown:
                logger.warning("Job submitted after shutdown: %s", job_id)
                return
            self._executor.submit(self._run, job_id)

    def _run(self, job_id: str) -> None:
        try:
            self.pipeline.process(job_id)
        except Exception:  # pragma: no cover - pipeline handles its own errors
            logger.exception("Unhandled error in background job %s", job_id)

    def shutdown(self, wait: bool = False) -> None:
        with self._lock:
            self._shutdown = True
        self._executor.shutdown(wait=wait, cancel_futures=False)
