package com.abhyasmitra.ai.domain.model

/** A file chosen by the student and copied into app-private cache for reliable upload. */
data class UploadFile(
    val file: java.io.File,
    val originalName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val extension: String,
) {
    val readableSize: String
        get() = when {
            sizeBytes >= 1_048_576 -> String.format(java.util.Locale.US, "%.1f MB", sizeBytes / 1_048_576.0)
            sizeBytes >= 1024 -> String.format(java.util.Locale.US, "%.0f KB", sizeBytes / 1024.0)
            else -> "$sizeBytes B"
        }
}

sealed interface FileValidation {
    data class Valid(val file: UploadFile) : FileValidation
    data class Invalid(val reason: String) : FileValidation
}

enum class JobStatus {
    QUEUED, PROCESSING, COMPLETED, FAILED, CANCELLED;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED

    companion object {
        fun fromApi(value: String?): JobStatus = when (value?.lowercase()) {
            "queued" -> QUEUED
            "processing", "running" -> PROCESSING
            "completed", "complete", "done" -> COMPLETED
            "failed", "error" -> FAILED
            "cancelled", "canceled" -> CANCELLED
            else -> QUEUED
        }
    }
}

/** Friendly, ordered processing steps shown in the progress screen. */
enum class ProcessingStage(val apiKey: String, val title: String, val description: String) {
    EXTRACTING("extracting", "Extracting text", "Reading every page of your document"),
    OCR("ocr", "Running OCR", "Recognising text from scanned pages"),
    PREPROCESSING("preprocessing", "Cleaning text", "Removing noise and splitting into chunks"),
    SUMMARIZING("summarizing", "AI summarisation", "Understanding and condensing your notes"),
    QUESTIONS("questions", "Generating questions", "Creating important, 2-mark and 5-mark questions"),
    MCQS("mcqs", "Building MCQs", "Creating practice questions with explanations"),
    REVISION("revision", "Revision material", "Extracting definitions, key points and notes"),
    TRANSLATING("translating", "Translating", "Preparing your selected language"),
    FINALIZING("finalizing", "Finalising", "Saving your study material");

    companion object {
        fun fromKey(key: String?): ProcessingStage? {
            if (key.isNullOrBlank()) return null
            val normalized = key.trim().lowercase()
            return entries.firstOrNull { it.apiKey.equals(normalized, ignoreCase = true) }
                ?: when {
                    "ocr" in normalized -> OCR
                    "extract" in normalized || "reading" in normalized -> EXTRACTING
                    "preprocess" in normalized || "loading" in normalized || "analyz" in normalized -> PREPROCESSING
                    "summariz" in normalized -> SUMMARIZING
                    "question" in normalized -> QUESTIONS
                    "mcq" in normalized -> MCQS
                    "revision" in normalized -> REVISION
                    "translat" in normalized -> TRANSLATING
                    "finaliz" in normalized || "complet" in normalized -> FINALIZING
                    else -> null
                }
        }

        /** Steps shown while a job is running, in display order. */
        val visibleSteps: List<ProcessingStage> = listOf(
            EXTRACTING, OCR, PREPROCESSING, SUMMARIZING, QUESTIONS, MCQS, REVISION, TRANSLATING
        )
    }
}
