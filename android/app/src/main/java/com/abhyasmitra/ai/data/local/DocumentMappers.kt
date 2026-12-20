package com.abhyasmitra.ai.data.local

import com.abhyasmitra.ai.domain.model.JobStatus
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.StudyDocument

fun DocumentEntity.toDomain(): StudyDocument = StudyDocument(
    jobId = jobId,
    fileName = fileName,
    fileType = fileType,
    sizeBytes = sizeBytes,
    languageRequested = Language.fromCode(languageRequested),
    languageActual = Language.fromCode(languageActual),
    status = runCatching { JobStatus.valueOf(status) }.getOrDefault(JobStatus.QUEUED),
    createdAtMillis = createdAtMillis,
    completedAtMillis = completedAtMillis,
    errorMessage = errorMessage,
    hasResult = !resultJson.isNullOrBlank(),
)
