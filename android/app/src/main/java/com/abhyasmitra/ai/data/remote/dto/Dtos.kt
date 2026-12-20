package com.abhyasmitra.ai.data.remote.dto

import com.google.gson.annotations.SerializedName

data class JobCreatedDto(
    @SerializedName("job_id") val jobId: String = "",
    val status: String = "queued",
    val progress: Int = 0,
    @SerializedName("current_stage") val currentStage: String? = null,
)

data class JobStatusDto(
    @SerializedName("job_id") val jobId: String = "",
    val status: String = "queued",
    val progress: Int = 0,
    @SerializedName("current_stage") val currentStage: String? = null,
    val error: String? = null,
    val warnings: List<String> = emptyList(),
    @SerializedName("document_name") val documentName: String? = null,
    val language: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("completed_at") val completedAt: String? = null,
)

data class DocumentDto(
    val id: String = "",
    val filename: String = "",
    @SerializedName("file_type") val fileType: String = "pdf",
    @SerializedName("size_bytes") val sizeBytes: Long = 0,
    @SerializedName("pages_processed") val pagesProcessed: Int = 0,
    @SerializedName("characters_extracted") val charactersExtracted: Int = 0,
    @SerializedName("ocr_used") val ocrUsed: Boolean = false,
    @SerializedName("language_requested") val languageRequested: String = "en",
    @SerializedName("language_actual") val languageActual: String = "en",
    @SerializedName("translation_status") val translationStatus: String = "not_requested",
    val warnings: List<String> = emptyList(),
)

data class SummaryDto(
    val text: String = "",
    @SerializedName("key_concepts") val keyConcepts: List<String> = emptyList(),
)

data class QuestionDto(
    val id: String = "",
    val question: String = "",
    val answer: String = "",
    val marks: Int = 2,
    val source: String = "",
)

data class QuestionsDto(
    val important: List<QuestionDto> = emptyList(),
    @SerializedName("two_mark") val twoMark: List<QuestionDto> = emptyList(),
    @SerializedName("five_mark") val fiveMark: List<QuestionDto> = emptyList(),
)

data class McqDto(
    val id: String = "",
    val question: String = "",
    val options: List<String> = emptyList(),
    @SerializedName("correct_index") val correctIndex: Int = 0,
    val answer: String = "",
    val explanation: String = "",
)

data class DefinitionDto(
    val term: String = "",
    val definition: String = "",
)

data class ShortNoteDto(
    val heading: String = "",
    val points: List<String> = emptyList(),
)

data class ResultDto(
    @SerializedName("job_id") val jobId: String = "",
    val status: String = "completed",
    val document: DocumentDto = DocumentDto(),
    val summary: SummaryDto = SummaryDto(),
    val questions: QuestionsDto = QuestionsDto(),
    val mcqs: List<McqDto> = emptyList(),
    val definitions: List<DefinitionDto> = emptyList(),
    @SerializedName("key_points") val keyPoints: List<String> = emptyList(),
    @SerializedName("short_notes") val shortNotes: List<ShortNoteDto> = emptyList(),
    @SerializedName("quick_revision") val quickRevision: List<String> = emptyList(),
    val language: String = "en",
    val warnings: List<String> = emptyList(),
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("completed_at") val completedAt: String? = null,
)

data class HealthDto(
    val status: String = "ok",
    val version: String = "1.0.0",
    @SerializedName("storage_mode") val storageMode: String = "local",
    @SerializedName("firebase_configured") val firebaseConfigured: Boolean = false,
    val models: HealthModelsDto = HealthModelsDto(),
    val ocr: HealthOcrDto = HealthOcrDto(),
    val translation: HealthTranslationDto = HealthTranslationDto(),
    @SerializedName("active_jobs") val activeJobs: Int = 0,
    val warnings: List<String> = emptyList(),
)

data class HealthModelsDto(
    @SerializedName("summarization_model") val summarizationModel: String = "",
    @SerializedName("question_model") val questionModel: String = "",
    @SerializedName("summarization_loaded") val summarizationLoaded: Boolean = false,
    @SerializedName("question_model_loaded") val questionModelLoaded: Boolean = false,
    @SerializedName("transformers_available") val transformersAvailable: Boolean = false,
)

data class HealthOcrDto(
    val available: Boolean = false,
    val languages: List<String> = emptyList(),
    val message: String? = null,
)

data class HealthTranslationDto(
    val provider: String = "google",
    val enabled: Boolean = true,
    val message: String? = null,
)

data class HistoryDto(
    val jobs: List<JobStatusDto> = emptyList(),
    @SerializedName("storage_mode") val storageMode: String = "local",
)

data class TranslateRequestDto(
    val language: String,
)

data class AudioRequestDto(
    @SerializedName("job_id") val jobId: String? = null,
    val language: String = "en",
    val text: String? = null,
)

data class ErrorEnvelopeDto(
    val error: ErrorBodyDto? = null,
)

data class ErrorBodyDto(
    val code: String = "",
    val message: String = "",
    val details: String? = null,
)
