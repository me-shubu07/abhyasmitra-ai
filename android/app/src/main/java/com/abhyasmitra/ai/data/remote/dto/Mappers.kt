package com.abhyasmitra.ai.data.remote.dto

import com.abhyasmitra.ai.domain.model.DefinitionItem
import com.abhyasmitra.ai.domain.model.DocumentInfo
import com.abhyasmitra.ai.domain.model.HealthInfo
import com.abhyasmitra.ai.domain.model.JobCreated
import com.abhyasmitra.ai.domain.model.JobProgress
import com.abhyasmitra.ai.domain.model.JobStatus
import com.abhyasmitra.ai.domain.model.Language
import com.abhyasmitra.ai.domain.model.McqItem
import com.abhyasmitra.ai.domain.model.QuestionBundle
import com.abhyasmitra.ai.domain.model.QuestionItem
import com.abhyasmitra.ai.domain.model.ShortNote
import com.abhyasmitra.ai.domain.model.StudyDocument
import com.abhyasmitra.ai.domain.model.StudyResult
import com.abhyasmitra.ai.domain.model.Summary
import java.time.Instant

fun JobCreatedDto.toDomain(): JobCreated = JobCreated(
    jobId = jobId,
    status = JobStatus.fromApi(status),
    progress = progress,
    currentStage = currentStage,
)

fun JobStatusDto.toDomain(fallbackLanguage: String = "en"): JobProgress = JobProgress(
    jobId = jobId,
    status = JobStatus.fromApi(status),
    progress = progress.coerceIn(0, 100),
    currentStage = currentStage,
    documentName = documentName,
    error = error,
    warnings = warnings,
    language = Language.fromCode(language ?: fallbackLanguage),
)

fun JobStatusDto.toStudyDocument(): StudyDocument = StudyDocument(
    jobId = jobId,
    fileName = documentName?.takeIf { it.isNotBlank() } ?: "Document",
    fileType = documentName?.substringAfterLast('.', "")?.lowercase().orEmpty(),
    sizeBytes = 0,
    languageRequested = Language.fromCode(language),
    languageActual = Language.fromCode(language),
    status = JobStatus.fromApi(status),
    createdAtMillis = parseIsoMillis(createdAt) ?: System.currentTimeMillis(),
    completedAtMillis = parseIsoMillis(completedAt),
    errorMessage = error,
    hasResult = JobStatus.fromApi(status) == JobStatus.COMPLETED,
)

fun ResultDto.toDomain(): StudyResult {
    val requested = Language.fromCode(document.languageRequested.ifBlank { language })
    val actual = Language.fromCode(document.languageActual.ifBlank { language })
    val docWarnings = (document.warnings + warnings).distinct()
    return StudyResult(
        jobId = jobId,
        document = DocumentInfo(
            id = document.id.ifBlank { jobId },
            fileName = document.filename.ifBlank { "Document" },
            fileType = document.fileType,
            sizeBytes = document.sizeBytes,
            pagesProcessed = document.pagesProcessed,
            charactersExtracted = document.charactersExtracted,
            ocrUsed = document.ocrUsed,
            languageRequested = requested,
            languageActual = actual,
            translationStatus = document.translationStatus,
            warnings = docWarnings,
        ),
        summary = Summary(text = summary.text, keyConcepts = summary.keyConcepts),
        questions = QuestionBundle(
            important = questions.important.map { it.toDomain() },
            twoMark = questions.twoMark.map { it.toDomain() },
            fiveMark = questions.fiveMark.map { it.toDomain() },
        ),
        mcqs = mcqs.map {
            McqItem(
                id = it.id,
                question = it.question,
                options = it.options,
                correctIndex = it.correctIndex,
                answer = it.answer,
                explanation = it.explanation,
            )
        },
        definitions = definitions.map { DefinitionItem(it.term, it.definition) },
        keyPoints = keyPoints,
        shortNotes = shortNotes.map { ShortNote(it.heading, it.points) },
        quickRevision = quickRevision,
        createdAt = createdAt,
        completedAt = completedAt,
    )
}

private fun QuestionDto.toDomain(): QuestionItem = QuestionItem(
    id = id,
    question = question,
    answer = answer,
    marks = marks,
    source = source,
)

fun HealthDto.toDomain(): HealthInfo = HealthInfo(
    status = status,
    version = version,
    storageMode = storageMode,
    firebaseConfigured = firebaseConfigured,
    summarizationModel = models.summarizationModel,
    questionModel = models.questionModel,
    modelsLoaded = models.summarizationLoaded || models.questionModelLoaded,
    ocrAvailable = ocr.available,
    translationConfigured = translation.enabled,
    activeJobs = activeJobs,
    warnings = warnings,
)

fun StudyResult.toDto(): ResultDto = ResultDto(
    jobId = jobId,
    status = "completed",
    document = DocumentDto(
        id = document.id,
        filename = document.fileName,
        fileType = document.fileType,
        sizeBytes = document.sizeBytes,
        pagesProcessed = document.pagesProcessed,
        charactersExtracted = document.charactersExtracted,
        ocrUsed = document.ocrUsed,
        languageRequested = document.languageRequested.apiCode,
        languageActual = document.languageActual.apiCode,
        translationStatus = document.translationStatus,
        warnings = document.warnings,
    ),
    summary = SummaryDto(
        text = summary.text,
        keyConcepts = summary.keyConcepts,
    ),
    questions = QuestionsDto(
        important = questions.important.map {
            QuestionDto(it.id, it.question, it.answer, it.marks, it.source)
        },
        twoMark = questions.twoMark.map {
            QuestionDto(it.id, it.question, it.answer, it.marks, it.source)
        },
        fiveMark = questions.fiveMark.map {
            QuestionDto(it.id, it.question, it.answer, it.marks, it.source)
        },
    ),
    mcqs = mcqs.map {
        McqDto(it.id, it.question, it.options, it.correctIndex, it.answer, it.explanation)
    },
    definitions = definitions.map { DefinitionDto(it.term, it.definition) },
    keyPoints = keyPoints,
    shortNotes = shortNotes.map { ShortNoteDto(it.heading, it.points) },
    quickRevision = quickRevision,
    language = document.languageActual.apiCode,
    warnings = document.warnings,
    createdAt = createdAt,
    completedAt = completedAt,
)

/** Parses an ISO-8601 timestamp defensively; bad dates should never crash history. */
fun parseIsoMillis(value: String?): Long? {
    if (value.isNullOrBlank()) return null
    return runCatching { Instant.parse(value).toEpochMilli() }
        .recoverCatching { java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli() }
        .getOrNull()
}
