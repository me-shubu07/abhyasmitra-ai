package com.abhyasmitra.ai.domain.model

data class DocumentInfo(
    val id: String,
    val fileName: String,
    val fileType: String,
    val sizeBytes: Long,
    val pagesProcessed: Int,
    val charactersExtracted: Int,
    val ocrUsed: Boolean,
    val languageRequested: Language,
    val languageActual: Language,
    val translationStatus: String,
    val warnings: List<String>,
) {
    val translationFallback: Boolean
        get() = translationStatus == "failed"
}

data class Summary(
    val text: String,
    val keyConcepts: List<String>,
)

data class QuestionItem(
    val id: String,
    val question: String,
    val answer: String,
    val marks: Int,
    val source: String = "",
)

data class QuestionBundle(
    val important: List<QuestionItem>,
    val twoMark: List<QuestionItem>,
    val fiveMark: List<QuestionItem>,
) {
    val totalCount: Int get() = important.size + twoMark.size + fiveMark.size
}

data class McqItem(
    val id: String,
    val question: String,
    val options: List<String>,
    val correctIndex: Int,
    val answer: String,
    val explanation: String,
)

data class DefinitionItem(val term: String, val definition: String)

data class ShortNote(val heading: String, val points: List<String>)

data class StudyResult(
    val jobId: String,
    val document: DocumentInfo,
    val summary: Summary,
    val questions: QuestionBundle,
    val mcqs: List<McqItem>,
    val definitions: List<DefinitionItem>,
    val keyPoints: List<String>,
    val shortNotes: List<ShortNote>,
    val quickRevision: List<String>,
    val createdAt: String? = null,
    val completedAt: String? = null,
)

/** Lightweight history entry backed by Room; the full result is stored as JSON. */
data class StudyDocument(
    val jobId: String,
    val fileName: String,
    val fileType: String,
    val sizeBytes: Long,
    val languageRequested: Language,
    val languageActual: Language,
    val status: JobStatus,
    val createdAtMillis: Long,
    val completedAtMillis: Long?,
    val errorMessage: String?,
    val hasResult: Boolean,
) {
    val statusLabel: String
        get() = when (status) {
            JobStatus.QUEUED -> "Queued"
            JobStatus.PROCESSING -> "Processing"
            JobStatus.COMPLETED -> "Completed"
            JobStatus.FAILED -> "Failed"
            JobStatus.CANCELLED -> "Cancelled"
        }
}

data class HealthInfo(
    val status: String,
    val version: String,
    val storageMode: String,
    val firebaseConfigured: Boolean,
    val summarizationModel: String,
    val questionModel: String,
    val modelsLoaded: Boolean,
    val ocrAvailable: Boolean,
    val translationConfigured: Boolean,
    val activeJobs: Int,
    val warnings: List<String>,
) {
    val isHealthy: Boolean get() = status.equals("ok", ignoreCase = true)
}

data class JobProgress(
    val jobId: String,
    val status: JobStatus,
    val progress: Int,
    val currentStage: String?,
    val documentName: String?,
    val error: String?,
    val warnings: List<String>,
    val language: Language,
)

data class JobCreated(
    val jobId: String,
    val status: JobStatus,
    val progress: Int,
    val currentStage: String?,
)
